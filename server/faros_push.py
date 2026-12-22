#!/usr/bin/env python3
"""Φάρος push helper: watches the public sources and sends Firebase (FCM) data messages to the phones.

Runs on the user's Oracle server next to the Warhammer Survivors helper and uses the same Firebase
service-account key (/etc/wsagent-fcm.json, project notifications-whs). Python standard library + openssl only.

Topics (the app subscribes to the ones it needs and decides itself what to show):
  faros_q              every Greek earthquake of magnitude 2.5 or more, from EMSC (checked every 30 s)
  faros_q_uoa          the same from the University of Athens Seismological Laboratory (every 60 s)
  faros_w_<AREA>       new EMY weather warnings for one of the 16 EMY areas (every 5 min)
  faros_f_<AREA>       new satellite fire spots in that area (every 20 min)
  faros_s              new public-transport strikes (apergia.gr, every 10 min) + a reminder the evening before
  faros_s_all          every new strike + reminder
  faros_test           test message (python3 faros_push.py --test)
"""
import base64, datetime, json, math, os, subprocess, sys, threading, time, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
KEY = os.environ.get('FAROS_FCM', '/etc/wsagent-fcm.json')
VAR = os.environ.get('FAROS_VAR', '/var/lib/faros-push')
UA = 'FarosPush/1.0 (+https://github.com/polemarxos/Android-Faros)'
os.makedirs(VAR, exist_ok=True)

def log(*a): print(datetime.datetime.now().strftime('%d/%m %H:%M:%S'), *a, flush=True)

# ---------------- geography (same data as the app) ----------------
REGIONS = json.load(open(os.path.join(HERE, 'regions.json'), encoding='utf-8'))
G = json.load(open(os.path.join(HERE, 'greece.json')))

def km(a1, o1, a2, o2):
    p = math.pi / 180
    a = math.sin((a2 - a1) * p / 2) ** 2 + math.cos(a1 * p) * math.cos(a2 * p) * math.sin((o2 - o1) * p / 2) ** 2
    return 12742 * math.asin(math.sqrt(a))

def inside(ring, lat, lon):
    c = False; j = len(ring) - 1
    for i in range(len(ring)):
        xi, yi = ring[i]; xj, yj = ring[j]
        if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi) + xi: c = not c
        j = i
    return c

def in_box(lat, lon): return 34 <= lat <= 42 and 19 <= lon <= 30
def on_land(lat, lon): return in_box(lat, lon) and any(inside(r, lat, lon) for r in G['land'])
def in_zone(lat, lon): return in_box(lat, lon) and (any(inside(r, lat, lon) for r in G['zone']) or on_land(lat, lon))

FOREIGN = ['TURKEY', 'ALBANIA', 'BULGARIA', 'MACEDONIA', 'ITALY', 'LIBYA', 'CYPRUS', 'SERBIA', 'MONTENEGRO']
GREEK = ['GREECE', 'AEGEAN', 'CRETE', 'DODECANESE', 'IONIAN', 'PELOPONNESE', 'GREEK', 'CYCLADES']
def greek_quake(lat, lon, region):
    if not in_zone(lat, lon): return False
    r = region.upper()
    if any(g in r for g in GREEK): return True
    if any(f in r for f in FOREIGN): return on_land(lat, lon)
    return True

def area_at(lat, lon):
    return min(REGIONS, key=lambda k: min(km(lat, lon, a, o) for a, o in REGIONS[k]['anchors']))

def area_named(name):
    n = name.lower()
    for k in sorted(REGIONS, key=lambda k: -max(len(x) for x in REGIONS[k]['keys'])):
        if any(x in n for x in REGIONS[k]['keys']): return k
    return None

# ---------------- state ----------------
STATE_F = os.path.join(VAR, 'state.json')
try: S = json.load(open(STATE_F))
except Exception: S = {}
for k in ('q', 'qu', 'w', 'f', 's', 'sr'): S.setdefault(k, [])
S.setdefault('primed', [])
LOCK = threading.Lock()
def save():
    with LOCK:
        S['q'] = S['q'][-1000:]; S['qu'] = S['qu'][-1000:]; S['w'] = S['w'][-2000:]; S['f'] = S['f'][-6000:]; S['s'] = S['s'][-1000:]; S['sr'] = S['sr'][-1000:]
        tmp = STATE_F + '.tmp'
        json.dump(S, open(tmp, 'w')); os.replace(tmp, STATE_F)

# ---------------- Firebase ----------------
TOK = {'t': None, 'exp': 0}
def b64u(b): return base64.urlsafe_b64encode(b).rstrip(b'=').decode()
def fcm_conf(): return json.load(open(KEY))
def token():
    if TOK['t'] and time.time() < TOK['exp'] - 120: return TOK['t']
    K = fcm_conf()
    pem = os.path.join(VAR, 'fcm.pem')
    if not os.path.exists(pem):
        with open(os.open(pem, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), 'w') as f: f.write(K['private_key'])
    now = int(time.time())
    h = b64u(json.dumps({'alg': 'RS256', 'typ': 'JWT'}).encode())
    c = b64u(json.dumps({'iss': K['client_email'], 'scope': 'https://www.googleapis.com/auth/firebase.messaging',
                         'aud': K['token_uri'], 'iat': now, 'exp': now + 3600}).encode())
    sig = subprocess.run(['openssl', 'dgst', '-sha256', '-sign', pem], input=(h + '.' + c).encode(), capture_output=True, timeout=20)
    if sig.returncode: raise Exception('signing failed: ' + sig.stderr.decode()[:120])
    body = urllib.parse.urlencode({'grant_type': 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion': h + '.' + c + '.' + b64u(sig.stdout)}).encode()
    r = json.loads(urllib.request.urlopen(urllib.request.Request(K['token_uri'], body), timeout=20).read())
    TOK['t'] = r['access_token']; TOK['exp'] = time.time() + int(r.get('expires_in', 3600))
    return TOK['t']

def send(topic, data, ttl):
    """High-priority data message: the app wakes up and shows the notification itself."""
    data = {k: str(v) for k, v in data.items()}
    while len(json.dumps(data, ensure_ascii=False).encode()) > 3500 and len(data.get('tx', '')) > 50:
        data['tx'] = data['tx'][:int(len(data['tx']) * 0.8)] + '…'
    msg = {'message': {'topic': topic, 'data': data, 'android': {'priority': 'high', 'ttl': '%ds' % ttl}}}
    for attempt in range(3):
        try:
            K = fcm_conf()
            rq = urllib.request.Request('https://fcm.googleapis.com/v1/projects/%s/messages:send' % K['project_id'],
                                        json.dumps(msg).encode(), {'Authorization': 'Bearer ' + token(), 'Content-Type': 'application/json'})
            urllib.request.urlopen(rq, timeout=20).read()
            log('sent', topic, data.get('k'), data.get('id', '')[:40])
            return True
        except urllib.error.HTTPError as e:
            log('FCM HTTP', e.code, e.read().decode('utf-8', 'replace')[:200])
            if e.code == 401: TOK['t'] = None
        except Exception as e:
            log('FCM error', e)
        time.sleep(3 * (attempt + 1))
    return False

def get(url, timeout=40):
    return urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': UA}), timeout=timeout).read().decode('utf-8', 'replace')

def first_run(kind):
    """The first time a source is read, everything is remembered without sending (no flood after install)."""
    if kind in S['primed']: return False
    S['primed'].append(kind); return True

# ---------------- earthquakes (EMSC) ----------------
def check_quakes():
    start = (datetime.datetime.utcnow() - datetime.timedelta(hours=3)).strftime('%Y-%m-%dT%H:%M:%S')
    raw = get('https://www.seismicportal.eu/fdsnws/event/1/query?format=json&minlat=33.5&maxlat=42.2&minlon=19&maxlon=30'
              '&minmag=2.5&orderby=time&limit=100&starttime=' + start, 30)
    d = json.loads(raw) if raw.strip() else {}  # 204 No Content = no earthquakes
    prime = first_run('q'); seen = set(S['q']); new = []
    for f in d.get('features', []):
        p = f['properties']; qid = p.get('unid') or p.get('source_id')
        if not qid or qid in seen: continue
        if not greek_quake(p['lat'], p['lon'], p.get('flynn_region', '')): continue
        S['q'].append(qid); seen.add(qid)
        if not prime: new.append(p)
    for p in sorted(new, key=lambda p: p['time']):
        t = int(datetime.datetime.fromisoformat(p['time'].replace('Z', '+00:00')).timestamp() * 1000)
        send('faros_q', {'k': 'q', 'id': p.get('unid'), 't': t, 'la': p['lat'], 'lo': p['lon'], 'd': p.get('depth', 0),
                         'm': p.get('mag', 0), 'r': p.get('flynn_region', '')}, 6 * 3600)
    if new or prime: save()

# ---------------- earthquakes (University of Athens) ----------------
def check_quakes_uoa():
    """recent.html holds the last ~2 days as JSON ("events: [...]"); evid = "YYYY-MM-DD-HH-MM-SS" in UTC."""
    page = get('http://www.geophysics.geol.uoa.gr/stations/maps/recent.html', 30)
    i = page.find('events:')
    if i < 0: return
    events, _ = json.JSONDecoder().raw_decode(page[page.find('[', i):])
    prime = first_run('qu'); seen = set(S['qu']); new = []
    since = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=3)
    for e in events:
        try:
            t = datetime.datetime.strptime(e['evid'], '%Y-%m-%d-%H-%M-%S').replace(tzinfo=datetime.timezone.utc)
            lat, lon, mag = float(e['lat']), float(e['lon']), float(e.get('mag') or 0)
        except (KeyError, ValueError, TypeError): continue
        qid = 'uoa:' + e['evid']
        if qid in seen or mag < 2.5 or t < since or not greek_quake(lat, lon, ''): continue
        S['qu'].append(qid); seen.add(qid)
        if not prime: new.append((t, qid, lat, lon, float(e.get('dep') or 0), mag))
    for t, qid, lat, lon, dep, mag in sorted(new):
        send('faros_q_uoa', {'k': 'q', 'id': qid, 't': int(t.timestamp() * 1000), 'la': lat, 'lo': lon, 'd': dep, 'm': mag, 'r': ''}, 6 * 3600)
    if new or prime: save()

# ---------------- weather warnings (EMY via MeteoAlarm) ----------------
def iso_ms(s):
    try: return int(datetime.datetime.fromisoformat(s).timestamp() * 1000)
    except Exception: return 0

def check_warnings():
    d = json.loads(get('https://feeds.meteoalarm.org/api/v1/warnings/feeds-greece'))
    prime = first_run('w'); seen = set(S['w']); now = time.time() * 1000; out = []
    for w in d.get('warnings', []):
        al = w.get('alert', {})
        if al.get('msgType') == 'Cancel': continue
        infos = al.get('info', [])
        en = next((i for i in infos if i.get('language', '').startswith('en')), infos[0] if infos else None)
        el = next((i for i in infos if i.get('language', '').startswith('el')), en)
        if not en: continue
        par = {p.get('valueName'): p.get('value', '') for p in en.get('parameter', [])}
        try: level = int(par.get('awareness_level', '2').split(';')[0])
        except ValueError: level = 2
        if level < 2: continue
        typ = par.get('awareness_type', '').split(';')[-1].strip()
        exp = iso_ms(en.get('expires', ''))
        if exp and exp < now: continue
        for j, ar in enumerate(en.get('area', [])):
            code = (ar.get('geocode') or [{}])[0].get('value', '')
            area = area_named(ar.get('areaDesc', ''))
            wid = al.get('identifier', '') + '#' + code
            if wid in seen or not area: continue
            S['w'].append(wid); seen.add(wid)
            if prime: continue
            out.append((area, {'k': 'w', 'id': wid, 'h': typ, 'lv': level, 'a': area,
                               'on': iso_ms(en.get('onset', '') or en.get('effective', '')), 'ex': exp,
                               'ti': el.get('headline') or el.get('event', ''), 'tx': el.get('description', ''),
                               'tien': en.get('headline') or en.get('event', ''), 'txen': ''}))
    for area, data in out: send('faros_w_' + area, data, 12 * 3600)
    if out or prime: save()

# ---------------- fires (NASA FIRMS, public 24 h files) ----------------
FIRMS = ['https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-20-viirs-c2/csv/J1_VIIRS_C2_Europe_24h.csv',
         'https://firms.modaps.eosdis.nasa.gov/data/active_fire/suomi-npp-viirs-c2/csv/SUOMI_VIIRS_C2_Europe_24h.csv',
         'https://firms.modaps.eosdis.nasa.gov/data/active_fire/noaa-21-viirs-c2/csv/J2_VIIRS_C2_Europe_24h.csv']

def fire_key(lat, lon): return '%.2f,%.2f' % (round(lat * 100) / 100, round(lon * 100) / 100)

def check_fires():
    spots = []
    for u in FIRMS:
        try: rows = get(u, 60).splitlines()
        except Exception as e: log('fires', u.split('/')[-1], e); continue
        if not rows: continue
        h = rows[0].split(',')
        try: ia, io, idt, itm, ic, ifr = (h.index(x) for x in ('latitude', 'longitude', 'acq_date', 'acq_time', 'confidence', 'frp'))
        except ValueError: continue
        for r in rows[1:]:
            c = r.split(',')
            try: lat, lon = float(c[ia]), float(c[io])
            except (ValueError, IndexError): continue
            conf = c[ic]
            if conf in ('low', 'l') or (conf.isdigit() and int(conf) < 40): continue
            if not on_land(lat, lon): continue
            t = c[itm].zfill(4)
            ts = int(datetime.datetime.strptime(c[idt] + t, '%Y-%m-%d%H%M').replace(tzinfo=datetime.timezone.utc).timestamp() * 1000)
            if ts < (time.time() - 24 * 3600) * 1000: continue  # only what was seen in the last 24 hours
            spots.append((lat, lon, ts, float(c[ifr] or 0), conf in ('h', 'high') or (conf.isdigit() and int(conf) >= 80)))
    prime = first_run('f'); seen = set(S['f'])
    fresh = [s for s in spots if fire_key(s[0], s[1]) not in seen]
    groups = []
    for s in sorted(fresh, key=lambda s: s[2]):
        g = next((g for g in groups if any(km(s[0], s[1], x[0], x[1]) <= 2.5 for x in g)), None)
        (g.append(s) if g else groups.append([s]))
    # A group touching an already-seen spot is the same fire: no new message.
    old = [tuple(map(float, k.split(','))) for k in S['f'][-3000:]]
    for g in groups:
        power = sum(s[3] for s in g)
        # Small spots (< 10 MW in total, fewer than 3, none high-confidence) are usually field burning:
        # no message, and not marked seen, so a fire that grows from them still sends one.
        if power < 10 and len(g) < 3 and not any(s[4] for s in g): continue
        for s in g: S['f'].append(fire_key(s[0], s[1]))
        if prime or any(km(s[0], s[1], o[0], o[1]) <= 2.5 for s in g for o in old): continue
        top = max(g, key=lambda s: s[3])
        send('faros_f_' + area_at(top[0], top[1]), {'k': 'f', 'id': fire_key(top[0], top[1]), 't': top[2], 'la': top[0], 'lo': top[1],
                                                      'n': len(g), 'frp': top[3], 'p': round(power, 1)}, 6 * 3600)
    if spots or prime: save()

# ---------------- strikes (apergia.gr) ----------------
def athens_now():
    try:
        from zoneinfo import ZoneInfo
        return datetime.datetime.now(ZoneInfo('Europe/Athens'))
    except Exception:  # Python < 3.9: EU summer time rule (last Sunday of March → last Sunday of October)
        u = datetime.datetime.now(datetime.timezone.utc)
        def last_sunday(m): d = datetime.datetime(u.year, m, 31, 1, tzinfo=datetime.timezone.utc); return d - datetime.timedelta(days=(d.weekday() + 1) % 7)
        off = 3 if last_sunday(3) <= u < last_sunday(10) else 2
        return u.astimezone(datetime.timezone(datetime.timedelta(hours=off)))

def strike_html(t):
    import html, re
    t = re.sub(r'(?i)<br\s*/?>|</?p[^>]*>|</?div[^>]*>|</?li[^>]*>', '\n', t or '')
    t = html.unescape(re.sub(r'<[^>]+>', ' ', t))
    return '\n'.join(re.sub(r'\s+', ' ', x).strip() for x in t.split('\n') if x.strip())

def is_transport(e): return (e.get('categorySub') or '').startswith('mmm.') or e.get('category') == 'strikeTransportation'

def strike_msg(kind, e):
    to = e.get('dateToMs') or 0
    if to <= e['dateFromMs']: to = e['dateFromMs'] + 86400000
    return {'k': kind, 'id': e['id'], 'ti': (e.get('title') or '').strip(), 'tx': strike_html(e.get('description')),
            'c': e.get('category', ''), 'sub': e.get('categorySub', ''), 'u': e.get('url', ''), 'f': e['dateFromMs'], 'o': to}

def strike_send(kind, e):
    m = strike_msg(kind, e)
    if is_transport(e): send('faros_s', m, 24 * 3600)
    send('faros_s_all', m, 24 * 3600)

def check_strikes():
    now = athens_now(); today = now.date()
    d = json.loads(get('https://api.apergia.gr/api/v1/events/eventSearch?dateFrom=%s&dateTo=%s' % (today - datetime.timedelta(days=7), today + datetime.timedelta(days=90))))
    events = [e for e in d.get('listEvents', []) if e.get('dateFromMs') and e.get('id')]
    prime = first_run('s'); seen = set(map(str, S['s'])); changed = prime
    nowms = time.time() * 1000
    for e in events:
        sid = str(e['id'])
        if sid in seen: continue
        S['s'].append(sid); seen.add(sid); changed = True
        end = e.get('dateToMs') or e['dateFromMs'] + 86400000
        if not prime and end > nowms: strike_send('s', e)
    # Reminder for tomorrow's strikes, once, from 18:00 Athens time.
    if now.hour >= 18:
        tomorrow = today + datetime.timedelta(days=1)
        reminded = set(map(str, S['sr']))
        for e in events:
            day = datetime.datetime.fromtimestamp(e['dateFromMs'] / 1000, now.tzinfo).date()
            if day == tomorrow and str(e['id']) not in reminded:
                S['sr'].append(str(e['id'])); changed = True
                strike_send('sr', e)
    if changed: save()

# ---------------- main loop ----------------
def loop(name, fn, every):
    while True:
        t0 = time.time()
        try: fn()
        except Exception as e: log(name, 'error:', e)
        time.sleep(max(5, every - (time.time() - t0)))

if __name__ == '__main__':
    if '--test' in sys.argv:
        ok = send('faros_test', {'k': 'test', 't': int(time.time() * 1000), 'tx': 'Δοκιμή από τον server · ' + datetime.datetime.now().strftime('%H:%M')}, 600)
        print('test message sent' if ok else 'test message FAILED'); sys.exit(0 if ok else 1)
    if not os.path.exists(KEY): sys.exit('No Firebase key at %s (set FAROS_FCM)' % KEY)
    log('Φάρος push helper started, key', KEY)
    for name, fn, every in (('quakes', check_quakes, 30), ('quakes UoA', check_quakes_uoa, 60), ('warnings', check_warnings, 300), ('fires', check_fires, 1200), ('strikes', check_strikes, 600)):
        threading.Thread(target=loop, args=(name, fn, every), daemon=True).start()
    while True: time.sleep(3600)
