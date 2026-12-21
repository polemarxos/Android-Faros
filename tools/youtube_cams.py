#!/usr/bin/env python3
"""Find Greek webcams that are live on YouTube right now and write cams/youtube.json.

Runs in GitHub Actions every 3 hours with the repo secret YOUTUBE_API_KEY (YouTube Data API v3).
Only streams YouTube marks as embeddable are kept, so the app may play them inside Faros with
YouTube's own player. Each stream is placed on the map from its geotag, or from a Greek town
named in its title. Streams that cannot be placed in Greece are left out.
Standard library only. Without a key it does nothing.
"""
import json, os, re, sys, unicodedata, urllib.parse, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'cams', 'youtube.json')
TOWNS = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'towns.json')
API = 'https://www.googleapis.com/youtube/v3/'
# 8 searches x 100 quota units, every 3 hours = 6400 of the free 10000 a day.
QUERIES = ['live cam Greece', 'webcam live Greece', 'ζωντανή κάμερα', 'live camera Ελλάδα',
           'Crete live webcam', 'Santorini Mykonos live cam', 'Athens Thessaloniki live cam', 'Greek island port live cam']
CAMWORDS = re.compile(r'(?i)cam|κάμερα|καμερα|view|θέα|θεα|live\s*stream|ζωντανά|ζωντανα|harbou?r|port|beach|λιμάνι|παραλία')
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


def main():
    key = os.environ.get('YOUTUBE_API_KEY', '').strip()
    if not key:
        print('no YOUTUBE_API_KEY: skip'); return
    ids = []
    for q in QUERIES:
        try:
            r = get('search', part='id', type='video', eventType='live', videoEmbeddable='true', regionCode='GR', maxResults=50, q=q, key=key)
        except Exception as e:
            print('search failed:', q, e); continue
        for it in r.get('items', []):
            v = it.get('id', {}).get('videoId')
            if v and v not in ids: ids.append(v)
    print('found', len(ids), 'live videos')
    places = towns()
    cams = []
    for i in range(0, len(ids), 50):
        r = get('videos', part='snippet,status,liveStreamingDetails,recordingDetails', id=','.join(ids[i:i + 50]), key=key)
        for v in r.get('items', []):
            sn, st = v.get('snippet', {}), v.get('status', {})
            if sn.get('liveBroadcastContent') != 'live' or not st.get('embeddable'): continue
            title = sn.get('title', '')
            if not CAMWORDS.search(title) or NOTCAM.search(title + ' ' + sn.get('channelTitle', '')): continue
            loc = (v.get('recordingDetails') or {}).get('location') or {}
            lat, lon, name = loc.get('latitude'), loc.get('longitude'), None
            p = place(title, places) or place(sn.get('description', '')[:300], places)
            if lat is None or lon is None or not in_greece(lat, lon):
                if not p: continue
                name, lat, lon = p[0], p[1], p[2]
            elif p: name = p[0]
            if not in_greece(lat, lon): continue
            cams.append({'id': v['id'], 'title': title.strip(), 'channel': sn.get('channelTitle', ''), 'place': name or '',
                         'lat': round(lat, 5), 'lon': round(lon, 5)})
    cams.sort(key=lambda c: (c['place'], c['title']))
    old = {}
    if os.path.exists(OUT):
        try: old = json.load(open(OUT, encoding='utf-8'))
        except Exception: pass
    if [c['id'] for c in old.get('cams', [])] == [c['id'] for c in cams]:
        print('no change (%d streams)' % len(cams)); return
    import datetime
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump({'source': 'YouTube (embeddable live streams)', 'updated': datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds'),
                   'cams': cams}, f, ensure_ascii=False, indent=1)
    print('updated: %d streams' % len(cams))


if __name__ == '__main__':
    sys.exit(main())
