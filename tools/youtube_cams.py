#!/usr/bin/env python3
"""Find Greek webcams that are live on YouTube right now and write cams/youtube.json.

Runs in GitHub Actions every 3 hours with the repo secret YOUTUBE_API_KEY (YouTube Data API v3).
Only streams YouTube marks as embeddable are kept, so the app may play them inside Faros with
YouTube's own player. Checks per stream: public, embeddable, really on air now (started, not
ended), not blocked in Greece, a webcam (not news/music/church/games), not about another country.
Position: the video's own geotag if it is in Greece; otherwise the Greek town named in the title,
made exact with OpenStreetMap (Nominatim) from the rest of the title ("Old Port", "Palm Beach
Vasilikos") only when the found place's own name is in the title and it lies within 40 km of the town. Places found once are kept in
cams/youtube_places.json, so each stream is looked up only once. Streams found in an earlier run
are checked again even when today's searches miss them. cams/youtube_fix.json lets a stream (by
video or channel id) be hidden or put at a fixed place by hand.
Standard library only. Without a key it does nothing.
"""
import json, os, re, sys, unicodedata, urllib.parse, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'cams', 'youtube.json')
PLACES = os.path.join(ROOT, 'cams', 'youtube_places.json')
FIX = os.path.join(ROOT, 'cams', 'youtube_fix.json')
PLACES_V = 4   # raise when the way of placing changes, so every stream is placed again
TOWNS = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'towns.json')
API = 'https://www.googleapis.com/youtube/v3/'
# 8 searches x 100 quota units, every 3 hours = 6400 of the free 10000 a day.
QUERIES = ['live cam Greece', 'webcam live Greece', 'ζωντανή κάμερα', 'live camera Ελλάδα',
           'Crete live webcam', 'Santorini Mykonos live cam', 'Athens Thessaloniki live cam', 'Greek island port live cam']
CAMWORDS = re.compile(r'(?i)cam|κάμερα|καμερα|view|θέα|θεα|live\s*stream|ζωντανά|ζωντανα|harbou?r|port|beach|λιμάνι|παραλία')
FOREIGN = re.compile(r'(?i)\b(italy|italia|venice|venezia|rome|roma|germany|deutschland|spain|españa|espana|france|paris|portugal|turkey|türkiye|turkiye|istanbul|izmir|bodrum|cyprus|κύπρος|kibris|croatia|hrvatska|montenegro|albania|shqip|bulgaria|българия|serbia|romania|malta|usa|florida|new york|brazil|brasil|janeiro|copacabana|japan|tokyo|thailand|bali|dubai|egypt|israel|lebanon|uk|london|ireland|netherlands|austria|switzerland|schweiz|norway|sweden|finland|iceland|canada|mexico|australia)\b')
NOTCAM = re.compile(r'(?i)news|ειδήσεις|ειδησεις|δελτίο|radio|ραδιόφωνο|music|μουσική|church|εκκλησ|λειτουργ|θεία|gaming|game|ποδόσφαιρ|football|parliament|βουλή')


def get(path, **q):
    url = API + path + '?' + urllib.parse.urlencode(q)
    with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Faros-cams'}), timeout=40) as r:
        return json.load(r)


def plain(s):
    s = unicodedata.normalize('NFD', s.lower())
    return ''.join(c for c in s if unicodedata.category(c) != 'Mn').replace('ς', 'σ')


GR = dict(zip('αβγδεζηθικλμνξοπρστυφχψω', ['a', 'v', 'g', 'd', 'e', 'z', 'i', 'th', 'i', 'k', 'l', 'm', 'n', 'x', 'o', 'p', 'r', 's', 't', 'y', 'f', 'ch', 'ps', 'o']))


def latin(s):
    s = plain(s)
    for a, b in (('ου', 'ou'), ('αι', 'ai'), ('ει', 'ei'), ('οι', 'oi'), ('μπ', 'b'), ('ντ', 'nt'), ('γκ', 'gk')):
        s = s.replace(a, b)
    return ''.join(GR.get(c, c) for c in s)


def in_greece(lat, lon):
    if not (34.6 <= lat <= 41.9 and 19.2 <= lon <= 29.8): return False
    if lon > 26.6 and lat > 40.3: return False            # Turkey (Thrace)
    if lon > 27.08 and 37.2 < lat < 40.3: return False      # Turkey (west coast)
    if lon > 28.3 and lat > 36.6: return False             # Turkey (south-west)
    if lat > 39.85 and lon < 20.6: return False            # Albania
    return True


# English names that do not come out of a letter-by-letter transliteration.
EXTRA = [('Αθήνα', 37.9756, 23.7348, ['athens', 'athina', 'acropolis', 'akropolis']), ('Φηρά', 36.4167, 25.4317, ['santorini', 'thira', 'fira']),
         ('Οία', 36.4618, 25.3753, ['oia']), ('Ρόδος', 36.4341, 28.2176, ['rhodes', 'rodos']), ('Κέρκυρα', 39.6243, 19.9217, ['corfu', 'kerkyra']),
         ('Ναύπλιο', 37.5673, 22.8015, ['nafplio', 'nafplion', 'nauplio']), ('Πειραιάς', 37.9420, 23.6465, ['piraeus', 'pireas']),
         ('Ηράκλειο', 35.3387, 25.1442, ['heraklion', 'iraklio', 'iraklion']), ('Θεσσαλονίκη', 40.6403, 22.9353, ['thessaloniki', 'salonica']),
         ('Ζάκυνθος', 37.7870, 20.8999, ['zakynthos', 'zante']), ('Κεφαλονιά', 38.1754, 20.4893, ['kefalonia', 'cephalonia']),
         ('Ιθάκη', 38.3664, 20.7188, ['ithaca', 'ithaki']), ('Πάρος', 37.0853, 25.1500, ['paros', 'parikia']), ('Νάξος', 37.1036, 25.3766, ['naxos']),
         ('Χαλκιδική', 40.2500, 23.5000, ['halkidiki', 'chalkidiki']), ('Μονεμβασιά', 36.6872, 23.0565, ['monemvasia']),
         ('Αράχωβα', 38.4797, 22.5856, ['arachova']), ('Δελφοί', 38.4824, 22.5010, ['delphi', 'delfoi']), ('Πήλιο', 39.4000, 23.0500, ['pelion', 'pilio']),
         ('Μετέωρα', 39.7217, 21.6306, ['meteora']), ('Κως', 36.8938, 27.2877, ['kos']), ('Ύδρα', 37.3496, 23.4655, ['hydra', 'idra']),
         ('Καλαμάτα', 37.0389, 22.1142, ['kalamata']), ('Χανιά', 35.5121, 24.0192, ['chania', 'hania', 'xania']), ('Μύκονος', 37.4450, 25.3260, ['mykonos'])]


# Town names that are also everyday words in titles from other countries ("Panorama", "Iris"...).
COMMON = {'panorama', 'πανοραμα', 'iris', 'ιρισ', 'vista', 'marina', 'μαρινα', 'center', 'centro', 'nea', 'nova', 'aria', 'αρια', 'limani'}


def towns():
    out = [(n, a, o, set(k)) for n, a, o, k in EXTRA]
    for t in json.load(open(TOWNS, encoding='utf-8')):
        n = t['n']
        keys = {plain(n), latin(n)}
        # common English spellings: "Chania" for Χανιά, "Nafplio" for Ναύπλιο
        keys |= {k.replace('y', 'i') for k in list(keys)} | {k.replace('ch', 'h') for k in list(keys)} | {k.replace('v', 'f') for k in list(keys)}
        out.append((n, t['a'], t['o'], {k for k in keys if len(k) >= 4 and k not in COMMON}))
    return out


def place(text, places):
    words = ' ' + re.sub(r'[^\w]+', ' ', plain(text)) + ' '
    words_l = ' ' + re.sub(r'[^\w]+', ' ', latin(text)) + ' '
    best = None
    for n, a, o, keys in places:
        for k in keys:
            if (' ' + k + ' ') in words or (' ' + k + ' ') in words_l:
                if best is None or len(k) > best[3]:
                    best = (n, a, o, len(k))
    return best


def load(path, default):
    try: return json.load(open(path, encoding='utf-8'))
    except Exception: return default


CLEAN = re.compile(r'(?i)🔴|\b(live|webcam|web cam|cam|camera|stream(ing)?|4k|hd|uhd|24/7|24h|real[- ]time|now|greece|greek|ελλάδα|ελλαδα|ζωντανή|ζωντανη|ζωντανά|ζωντανα|κάμερα|καμερα|μετάδοση|μεταδοση|view|θέα|island|νησί)\b|[|•·~]+')


def nominatim(q):
    url = 'https://nominatim.openstreetmap.org/search?' + urllib.parse.urlencode({'q': q, 'format': 'jsonv2', 'countrycodes': 'gr', 'limit': 5, 'namedetails': 1})
    req = urllib.request.Request(url, headers={'User-Agent': 'Faros-cams/1.0 (github.com/polemarxos/Android-Faros)'})
    import time; time.sleep(1.2)  # Nominatim usage policy: at most 1 request a second
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)


def km(a, b, c, d):
    import math
    x = math.radians(d - b) * math.cos(math.radians((a + c) / 2)); y = math.radians(c - a)
    return 6371 * math.hypot(x, y)


STOP = {'live', 'life', 'time', 'webcam', 'camera', 'stream', 'streaming', 'greece', 'greek', 'island', 'zante', 'cams', 'view', 'hotel', 'beach', 'port', 'harbour', 'harbor', 'bay', 'town', 'old', 'new', 'the', 'and', 'with', 'from', 'location',
        'channel', 'resort', 'leisure', 'wellness', 'rent', 'car', 'since', 'ship', 'spotting', 'paradise', 'square',
        'λιμάνι', 'λιμανι', 'παραλία', 'παραλια', 'πλατεία', 'πλατεια', 'της', 'του', 'των', 'στο', 'στη', 'παλιό', 'παλιο', 'νέο', 'νεο'}
# Kinds of place a webcam looks at; a hit of another kind (a road, a district) only counts when its name matches well.
GOOD = {'beach', 'hotel', 'harbour', 'marina', 'pier', 'ferry_terminal', 'village', 'hamlet', 'town', 'suburb', 'square',
        'viewpoint', 'peak', 'bay', 'cape', 'island', 'islet', 'locality', 'neighbourhood', 'attraction', 'resort', 'guest_house', 'apartment'}


def words(text):
    out = set()
    for w in re.split(r'[^\w]+', text):
        for k in (plain(w), latin(w)):
            k = k.replace('y', 'i').replace('ph', 'f').replace('v', 'f')
            if len(k) >= 4 and k not in STOP: out.add(k)
    return out


def candidates(title, desc):
    """Phrases that may name the exact spot: the parts of the title and of 'Location: …', most specific first."""
    text = CLEAN.sub(' ', title)
    out = []
    m = re.search(r'(?i)location\s*:\s*([^\n.]+)', title + '\n' + desc)
    if m: out += [p.strip() for p in reversed(m.group(1).split(','))]
    out += [p.strip() for p in re.split(r'[|\-–—:,()\[\]~]', text)]
    out += [p.strip() for p in re.split(r'[|\-–—:,()\[\]~\n]', CLEAN.sub(' ', desc[:200]))]
    # single unusual words too ("Arillas", "Vasilikos", "Palladium", "Amfilissos")
    out += [w for w in re.split(r'[^\w]+', text) if len(w) >= 5 and not CAMWORDS.fullmatch(w) and plain(w) not in STOP and latin(w).lower() not in STOP]
    seen, res = set(), []
    for p in out:
        p = re.sub(r'\s+', ' ', p).strip(' .')
        if len(p) >= 4 and p.lower() not in seen and words(p):
            seen.add(p.lower()); res.append(p)
    return res[:8]


def exact(title, desc, chan, town, budget):
    """Find the exact spot: a Nominatim hit within 40 km of the town whose own name shares a word with the title
    (or the channel, e.g. a hotel's name), preferring beaches, harbours, hotels and villages. None if nothing fits."""
    want = words(title) | words(chan) | words(desc[:200])
    twords = words(town[0])                                  # the town's own names (all spellings) do not count
    for n, a, o, keys in EXTRA:
        if n == town[0]: twords |= {k.replace('y', 'i').replace('ph', 'f').replace('v', 'f') for k in keys} | words(' '.join(keys))
    best, anchors = None, []                                  # anchors: villages/localities the title itself names
    for p in candidates(title, desc):
        if budget[0] <= 0: break
        for q in (p + ', ' + town[0], p):
            if budget[0] <= 0: break
            budget[0] -= 1
            try: hits = nominatim(q)
            except Exception as e: print('nominatim:', e); return best
            for h in hits:
                lat, lon = float(h['lat']), float(h['lon'])
                d = km(lat, lon, town[1], town[2])
                if d > 40: continue
                names = ' '.join([h.get('name') or ''] + list((h.get('namedetails') or {}).values()))
                common = (words(names) - twords) & want
                if not common: continue                       # the place's own name must be in the title
                kind = h.get('type') or ''
                if (h.get('category') or '') in BADCAT or kind in BADKIND: continue   # bus stops, roads, offices: never what a webcam shows
                if kind in PLACEKINDS and words(h.get('name') or '') & want: anchors.append((lat, lon, h.get('name') or p))
                score = 3 * len(common) + (2 if kind in GOOD else 0) + float(h.get('importance') or 0)
                if kind in ('hotel', 'resort', 'guest_house', 'apartment') and re.search(r'(?i)hotel|resort|ξενοδοχ|palladium|suites|villas', title + ' ' + chan): score += 3
                if best is None or score > best[3]:
                    best = (lat, lon, h.get('name') or p, score, kind)
    if best and not agrees(best, anchors):
        # The title names a village or area (e.g. "Vasilikos") and the best hit is far from it: trust the village.
        a = anchors[0]
        print('  hit', best[2], 'is', round(km(best[0], best[1], a[0], a[1]), 1), 'km from', a[2], '-> using', a[2])
        return (a[0], a[1], a[2], 4.0, 'village')
    return best


BADCAT = {'highway', 'railway', 'public_transport', 'office', 'shop', 'boundary', 'landuse'}
BADKIND = {'bus_stop', 'platform', 'stop_position', 'coast_guard', 'police', 'townhall', 'bar', 'pub', 'cafe', 'restaurant', 'fast_food'}
PLACEKINDS = {'village', 'hamlet', 'town', 'suburb', 'locality', 'neighbourhood', 'isolated_dwelling', 'quarter'}


def agrees(hit, anchors):
    """A hit agrees with the villages named in the title when it lies within 6 km of one of them (or none are named)."""
    return not anchors or any(km(hit[0], hit[1], a[0], a[1]) <= 6 for a in anchors)


COORD = re.compile(r'(?<![\d.])(3[4-9]|4[01])\.(\d{3,})\s*[,;/ ]\s*(19|2\d)\.(\d{3,})(?![\d.])')


def coords_in(text):
    """Coordinates written in the description or a Google Maps link (…@37.6991,26.7442 or "37.6991, 26.7442")."""
    m = COORD.search(text or '')
    if not m: return None
    lat, lon = float(m.group(1) + '.' + m.group(2)), float(m.group(3) + '.' + m.group(4))
    return (lat, lon) if in_greece(lat, lon) else None


def main():
    key = os.environ.get('YOUTUBE_API_KEY', '').strip()
    if not key:
        print('no YOUTUBE_API_KEY: skip'); return
    old = load(OUT, {})
    ids = [c['id'] for c in old.get('cams', [])]          # streams from the last run are checked again
    for q in QUERIES:
        try:
            r = get('search', part='id', type='video', eventType='live', videoEmbeddable='true', regionCode='GR', maxResults=50, q=q, key=key)
        except Exception as e:
            print('search failed:', q, e); continue
        for it in r.get('items', []):
            v = it.get('id', {}).get('videoId')
            if v and v not in ids: ids.append(v)
    print('checking', len(ids), 'live videos')
    places, known, fix = towns(), load(PLACES, {}), load(FIX, {})
    budget = [120]
    cams, why = [], {}
    def skip(reason): why[reason] = why.get(reason, 0) + 1
    for i in range(0, len(ids), 50):
        r = get('videos', part='snippet,status,liveStreamingDetails,recordingDetails,contentDetails', id=','.join(ids[i:i + 50]), key=key)
        for v in r.get('items', []):
            sn, st, ls = v.get('snippet', {}), v.get('status', {}), v.get('liveStreamingDetails', {})
            title, chan, cid = sn.get('title', '').strip(), sn.get('channelTitle', ''), sn.get('channelId', '')
            fx = fix.get(v['id']) or fix.get(cid) or {}
            if fx.get('hide'): skip('hidden by hand'); continue
            # A show that switches between many cameras (e.g. Snow Report TV) is not one place; snowreport.gr streams are listed apart anyway.
            if re.search(r'(?i)snow\s*report|snowreport|multi[- ]?cam|all cameras|όλες οι κάμερες', title + ' ' + chan): skip('multi-camera show'); continue
            if sn.get('liveBroadcastContent') != 'live' or not ls.get('actualStartTime') or ls.get('actualEndTime'): skip('not on air'); continue
            if not st.get('embeddable') or st.get('privacyStatus') != 'public': skip('not embeddable/public'); continue
            rr = (v.get('contentDetails') or {}).get('regionRestriction') or {}
            if 'GR' in rr.get('blocked', []) or ('allowed' in rr and 'GR' not in rr['allowed']): skip('blocked in Greece'); continue
            if not fx and (not CAMWORDS.search(title) or NOTCAM.search(title + ' ' + chan)): skip('not a webcam'); continue
            geo = (v.get('recordingDetails') or {}).get('location') or {}
            glat, glon = geo.get('latitude'), geo.get('longitude')
            if 'lat' in fx:
                lat, lon, name, how = fx['lat'], fx['lon'], fx.get('place', ''), 'by hand'
            elif glat is not None and glon is not None and not in_greece(glat, glon):
                skip('geotag outside Greece'); continue
            elif FOREIGN.search(title + ' ' + chan) and glat is None:
                skip('another country'); continue
            else:
                town = place(title, places) or place(chan, places) or place(sn.get('description', '')[:300], places)
                if glat is not None:
                    lat, lon, name, how = glat, glon, town[0] if town else '', 'geotag'
                elif not town:
                    skip('no Greek place'); continue
                elif v['id'] in known and known[v['id']].get('v') == PLACES_V:
                    k = known[v['id']]; lat, lon, name, how = k['lat'], k['lon'], k['place'], k['how']
                elif coords_in(sn.get('description', '')) and km(*coords_in(sn.get('description', '')), town[1], town[2]) <= 60:
                    (lat, lon), name, how = coords_in(sn.get('description', '')), town[0], 'description'
                    known[v['id']] = {'lat': round(lat, 5), 'lon': round(lon, 5), 'place': name, 'how': how, 'v': PLACES_V}
                    print('place:', title[:60], '-> coordinates in the description')
                else:
                    hit = exact(title, sn.get('description', ''), chan, town, budget)
                    lat, lon, how = (hit[0], hit[1], 'exact') if hit else (town[1], town[2], 'town')
                    print('place:', title[:60], '->', (hit[2], hit[4], round(hit[3], 1)) if hit else 'town ' + town[0])
                    name = town[0]
                    if hit or budget[0] > 0: known[v['id']] = {'lat': round(lat, 5), 'lon': round(lon, 5), 'place': name, 'how': how, 'v': PLACES_V}
            if not in_greece(lat, lon): skip('outside Greece'); continue
            cams.append({'id': v['id'], 'title': title, 'channel': chan, 'place': name or '', 'how': how,
                         'lat': round(lat, 5), 'lon': round(lon, 5)})
    print('kept', len(cams), '| left out:', why)
    cams.sort(key=lambda c: (c['place'], c['title']))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(PLACES, 'w', encoding='utf-8') as f: json.dump(known, f, ensure_ascii=False, indent=1, sort_keys=True)
    if not os.path.exists(FIX):
        with open(FIX, 'w', encoding='utf-8') as f:
            json.dump({}, f)
    if [(c['id'], c['lat'], c['lon']) for c in old.get('cams', [])] == [(c['id'], c['lat'], c['lon']) for c in cams]:
        print('no change (%d streams)' % len(cams)); return
    import datetime
    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump({'source': 'YouTube (embeddable live streams)', 'updated': datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds'),
                   'cams': cams}, f, ensure_ascii=False, indent=1)
    print('updated: %d streams' % len(cams))


if __name__ == '__main__':
    sys.exit(main())
