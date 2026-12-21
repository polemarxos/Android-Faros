#!/usr/bin/env python3
"""Builds the list of every vrisko.gr pharmacy area with a map point.

Writes data/pharmacy_areas.json (the app downloads it once a week) and the same file to
app/src/main/assets/pharmacy_areas.json (bundled, used until the first download).

Each area's point is the median position of its own pharmacies (vrisko's map pages, today's and
tomorrow's lists, up to 6 pharmacies), so it sits where the pharmacies really are. Only an area with
no pharmacy position yet falls back to its last pharmacy-based point, a hand-fixed point, or
OpenStreetMap Nominatim. Pharmacy positions and Nominatim answers are cached in tools/.

Usage: python3 tools/pharmacy_areas.py
"""
import html
import json
import math
import os
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "data/pharmacy_areas.json")
ASSET = os.path.join(ROOT, "app/src/main/assets/pharmacy_areas.json")
CACHE = os.path.join(ROOT, "tools/pharmacy_areas_cache.json")        # Nominatim answers
COORDS = os.path.join(ROOT, "tools/pharmacy_coords_cache.json")      # vrisko map id → [lat, lon]
UA_SITE = "Mozilla/5.0 (X11; Linux x86_64) Faros/1.0"
UA_OSM = "Faros-tools/1.0 (polemarxos@users.noreply.github.com)"
BASE = "https://www.vrisko.gr/efimeries-farmakeion"
PER_AREA = 6
BLOCKED = [0]          # 403 answers so far
TOMORROW = [True]      # tomorrow's lists (a POST) are skipped once vrisko refuses them
# Used only while an area has no pharmacy with a position (Nominatim picked the wrong place or none).
FIX = {
    "ΔΩΔΕΚΑΝΗΣΩΝ|Λέρος": [37.14915, 26.85098],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Θεσσαλονίκη - Φάληρο": [40.59934, 22.95524],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Σταυρός": [40.66667, 23.69798],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Ελευθέριο": [40.67301, 22.88211],
    "ΕΥΒΟΙΑΣ|Έξω Παναγίτσα": [38.45386, 23.58823],
    "ΜΕΣΣΗΝΙΑΣ|Χώρα Τριφυλίας": [37.05152, 21.72147],
    "ΡΕΘΥΜΝΟΥ|Πέραμα Ρεθύμνου": [35.36870, 24.70296],
    "ΑΡΚΑΔΙΑΣ|Λεωνίδι": [37.16607, 22.85799],
}


def get(url, ua=UA_SITE, data=None, ajax=False):
    for attempt in range(4):
        try:
            headers = {"User-Agent": ua, "Accept-Language": "el"}
            if ajax:
                headers["X-Requested-With"] = "XMLHttpRequest"
            with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=headers), timeout=30) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            # 403 = refused (this server or this kind of request is blocked): asking again only wastes time.
            if attempt == 3 or getattr(e, "code", None) == 403:
                print("  failed", url, e, file=sys.stderr)
                BLOCKED[0] += getattr(e, "code", None) == 403
                return ""
            time.sleep(5 * (attempt + 1))


def plain(s):
    s = unicodedata.normalize("NFD", s)
    return "".join(c for c in s if unicodedata.category(c) != "Mn").upper()


def prefectures():
    page = get(BASE + "/")
    return {urllib.parse.unquote(code): html.unescape(name).strip()
            for code, name in re.findall(r"SelectedPrefecture=([^'\"&]+)'>([^<]+)</a>", page)}


def areas_of(pref):
    page = get(BASE + "?SelectedPrefecture=" + urllib.parse.quote(pref))
    return [(slug, html.unescape(name).strip())
            for slug, name in re.findall(r"<a href=https://www\.vrisko\.gr/efimeries-farmakeion/([a-z0-9-]+)/>([^<]+)", page)]


def map_ids(text):
    text = text.replace("\\u0022", '"').replace('\\"', '"')
    return list(dict.fromkeys(re.findall(r'href="https://www\.vrisko\.gr/details/map/([^"]+)"', text)))


def pharmacy_ids(slug, pref):
    found = map_ids(get(f"{BASE}/{slug}/"))
    if TOMORROW[0]:
        data = urllib.parse.urlencode({"SelectedPrefecture": pref, "SelectedRegion": slug, "Regions": slug, "Dates": "Tomorrow"}).encode()
        before = BLOCKED[0]
        found += [i for i in map_ids(get(BASE + "/ApplyFilters", data=data, ajax=True)) if i not in found]
        if BLOCKED[0] > before:
            TOMORROW[0] = False
            print("  tomorrow's lists refused (403): using today's lists only", file=sys.stderr)
    return found


def pharmacy_point(i, coords):
    if i in coords:
        return coords[i]
    page = get("https://www.vrisko.gr/details/map/" + i)
    la = re.search(r'"DecLatitude"\s*:\s*"?([0-9.]+)', page)
    lo = re.search(r'"DecLongitude"\s*:\s*"?([0-9.]+)', page)
    p = [round(float(la.group(1)), 6), round(float(lo.group(1)), 6)] if la and lo else None
    if p and not (34.5 < p[0] < 42.0 and 19.0 < p[1] < 30.0):
        p = None   # outside Greece: a bad entry on vrisko
    if page:
        coords[i] = p
    return p


def km(a, b):
    return math.hypot((a[0] - b[0]) * 111, (a[1] - b[1]) * 88)


def median(xs):
    xs = sorted(xs)
    n = len(xs)
    return xs[n // 2] if n % 2 else (xs[n // 2 - 1] + xs[n // 2]) / 2


def query_for(name):
    if " - " in name:  # "Αθήνα - Αμπελόκηποι" → "Αμπελόκηποι, Αθήνα"
        town, part = name.split(" - ", 1)
        return f"{part}, {town}"
    return name


def nominatim(name, pref, cache):
    key = f"{pref}|{name}"
    if key in cache:
        return cache[key]
    stem = plain(pref)[:5]
    hits = []
    for extra in ("&featureType=settlement", ""):
        time.sleep(1.1)
        url = ("https://nominatim.openstreetmap.org/search?format=json&limit=6&countrycodes=gr&accept-language=el"
               + extra + "&q=" + urllib.parse.quote(query_for(name)))
        try:
            hits = json.loads(get(url, UA_OSM) or "[]")
        except ValueError:
            hits = []
        if hits:
            break
    pick = next((h for h in hits if stem in plain(h.get("display_name", ""))), hits[0] if hits else None)
    cache[key] = [round(float(pick["lat"]), 5), round(float(pick["lon"]), 5)] if pick else None
    return cache[key]


def load(path, default):
    return json.load(open(path, encoding="utf-8")) if os.path.exists(path) else default


def main():
    cache, coords = load(CACHE, {}), load(COORDS, {})
    previous = {r["slug"]: r for r in load(OUT if os.path.exists(OUT) else ASSET, [])}
    prefs = prefectures()
    if len(prefs) < 30:
        sys.exit(f"only {len(prefs)} prefectures found: vrisko page changed or unreachable, nothing written")
    listed = []
    for code in prefs:
        listed += [(slug, name, code) for slug, name in areas_of(code)]
    print(len(prefs), "prefectures,", len(listed), "areas listed")
    if len(listed) < 300:
        sys.exit(f"only {len(listed)} areas found, nothing written")

    def one(item):
        slug, name, pref = item
        pts = [p for p in (pharmacy_point(i, coords) for i in pharmacy_ids(slug, pref)[:PER_AREA]) if p]
        return slug, name, pref, pts

    with ThreadPoolExecutor(4) as ex:
        results = list(ex.map(one, listed))
    if BLOCKED[0] > len(listed) // 2:
        sys.exit(f"vrisko.gr refused {BLOCKED[0]} requests (403): nothing written")
    rows, stats = [], {"from pharmacies": 0, "kept": 0, "hand-fixed": 0, "OpenStreetMap": 0, "none": 0}
    for slug, name, pref, pts in results:
        key = f"{pref}|{name}"
        if pts:
            # The town's own point (hand-fixed or OpenStreetMap) decides between pharmacies that disagree:
            # vrisko has a few wrong pins, and some areas also list pharmacies of nearby villages.
            ref = FIX.get(key) or nominatim(name, pref, cache)
            near = [p for p in pts if ref and km(p, ref) < 15]
            if not near:
                lat, lon = median([p[0] for p in pts]), median([p[1] for p in pts])
                near = [p for p in pts if km(p, [lat, lon]) < 15] or pts
                if ref:
                    print(f"  CHECK {name} ({pref}): pharmacies {near} are {round(km(near[0], ref))} km from the town point {ref}")
            point, src = [round(median([p[0] for p in near]), 5), round(median([p[1] for p in near]), 5)], "ph"
            stats["from pharmacies"] += 1
        elif previous.get(slug, {}).get("src") == "ph":
            point, src = [previous[slug]["lat"], previous[slug]["lon"]], "ph"
            stats["kept"] += 1
        elif key in FIX:
            point, src = FIX[key], "fix"
            stats["hand-fixed"] += 1
        else:
            point, src = nominatim(name, pref, cache), "osm"
            stats["OpenStreetMap" if point else "none"] += 1
        if point:
            rows.append({"slug": slug, "name": name, "pe": pref, "lat": point[0], "lon": point[1], "src": src})
        else:
            print("  no point for", name, pref, file=sys.stderr)
    seen = {r["slug"] for r in rows}
    old = [r for s, r in previous.items() if s not in seen]   # vrisko lists some areas only on days with data
    rows += old
    rows.sort(key=lambda r: r["slug"])
    print("points:", stats, "· kept from earlier lists:", len(old))
    for r in rows:
        if r.get("src") != "ph":
            print("  not from pharmacies yet:", r["name"], r["pe"], r.get("src"))
    text = json.dumps(rows, ensure_ascii=False, separators=(",", ":"))
    for path in (OUT, ASSET):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "w", encoding="utf-8").write(text)
    json.dump(cache, open(CACHE, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    json.dump(coords, open(COORDS, "w", encoding="utf-8"), separators=(",", ":"))
    print(len(rows), "areas written")


if __name__ == "__main__":
    main()
