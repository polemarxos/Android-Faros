#!/usr/bin/env python3
"""Builds app/src/main/assets/pharmacy_areas.json: every vrisko.gr pharmacy area with a map point.

The app uses it to add the nearest areas to the user's own until enough pharmacies are open.
Areas come from vrisko's prefecture pages; points from OpenStreetMap Nominatim (1 request a second,
cached in tools/pharmacy_areas_cache.json so later runs only look up new areas).

Usage: python3 tools/pharmacy_areas.py
"""
import html
import json
import os
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app/src/main/assets/pharmacy_areas.json")
CACHE = os.path.join(ROOT, "tools/pharmacy_areas_cache.json")
UA_SITE = "Mozilla/5.0 (X11; Linux x86_64) Faros/1.0"
UA_OSM = "Faros-tools/1.0 (polemarxos@users.noreply.github.com)"
BASE = "https://www.vrisko.gr/efimeries-farmakeion"
# Nominatim picked the wrong place (or none) for these: fixed by hand.
FIX = {
    "ΔΩΔΕΚΑΝΗΣΩΝ|Λέρος": [37.14915, 26.85098],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Θεσσαλονίκη - Φάληρο": [40.59934, 22.95524],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Σταυρός": [40.66667, 23.69798],
    "ΘΕΣΣΑΛΟΝΙΚΗΣ|Ελευθέριο": [40.67301, 22.88211],
    "ΕΥΒΟΙΑΣ|Έξω Παναγίτσα": [38.45386, 23.58823],
    "ΜΕΣΣΗΝΙΑΣ|Χώρα Τριφυλίας": [37.05152, 21.72147],
    "ΡΕΘΥΜΝΟΥ|Πέραμα Ρεθύμνου": [35.36870, 24.70296],
    # From the positions of their own pharmacies (check of 21/12/2026):
    "ΑΡΚΑΔΙΑΣ|Λεωνίδι": [37.16607, 22.85799],
    "ΗΛΕΙΑΣ|Τραγανό": [37.89787, 21.31406],
    "ΑΧΑΪΑΣ|Παραλία Πατρών": [38.19443, 21.71189],
    "ΚΕΡΚΥΡΑΣ|Καστελλάνοι Μέσης": [39.48687, 19.92468],
    "ΧΑΛΚΙΔΙΚΗΣ|Πευκοχώρι": [40.01627, 23.52626],
}


def get(url, ua=UA_SITE):
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": ua, "Accept-Language": "el"})
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read().decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            if attempt == 3:
                raise
            print("  retry", url, e, file=sys.stderr)
            time.sleep(5 * (attempt + 1))


def plain(s):
    s = unicodedata.normalize("NFD", s)
    return "".join(c for c in s if unicodedata.category(c) != "Mn").upper()


def prefectures():
    page = get(BASE + "/")
    found = re.findall(r"SelectedPrefecture=([^'\"&]+)'>([^<]+)</a>", page)
    out = {}
    for code, name in found:
        out[urllib.parse.unquote(code)] = html.unescape(name).strip()
    return out


def areas_of(pref):
    page = get(BASE + "?SelectedPrefecture=" + urllib.parse.quote(pref))
    return [(slug, html.unescape(name).strip())
            for slug, name in re.findall(r"<a href=https://www\.vrisko\.gr/efimeries-farmakeion/([a-z0-9-]+)/>([^<]+)", page)]


def query_for(name):
    # "Αθήνα - Αμπελόκηποι" → "Αμπελόκηποι, Αθήνα"; "Αγία Παρασκευή Λέσβου" stays as it is.
    if " - " in name:
        town, part = name.split(" - ", 1)
        return f"{part}, {town}"
    return name


def geocode(name, pref, cache):
    key = f"{pref}|{name}"
    if key in FIX:
        return FIX[key]
    if key in cache:
        return cache[key]
    q = query_for(name)
    stem = plain(pref)[:5]
    hits = []
    for extra in ("&featureType=settlement", ""):
        url = ("https://nominatim.openstreetmap.org/search?format=json&limit=6&countrycodes=gr&accept-language=el"
               + extra + "&q=" + urllib.parse.quote(q))
        time.sleep(1.1)
        try:
            hits = json.loads(get(url, UA_OSM))
        except Exception as e:  # noqa: BLE001
            print("  nominatim failed", name, e, file=sys.stderr)
            hits = []
        if hits:
            break
    pick = next((h for h in hits if stem in plain(h.get("display_name", ""))), hits[0] if hits else None)
    point = [round(float(pick["lat"]), 5), round(float(pick["lon"]), 5)] if pick else None
    cache[key] = point
    return point


def main():
    cache = json.load(open(CACHE, encoding="utf-8")) if os.path.exists(CACHE) else {}
    prefs = prefectures()
    print(len(prefs), "prefectures")
    rows = []
    for code, pname in prefs.items():
        found = areas_of(code)
        print(pname, len(found))
        for slug, name in found:
            p = geocode(name, code, cache)
            rows.append({"slug": slug, "name": name, "pe": code, "lat": p[0] if p else None, "lon": p[1] if p else None})
        json.dump(cache, open(CACHE, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    # An area far from the other areas of its prefecture was placed wrongly: drop its point.
    by_pe = {}
    for r in rows:
        if r["lat"] is not None:
            by_pe.setdefault(r["pe"], []).append(r)
    for pe, rs in by_pe.items():
        lat = sorted(x["lat"] for x in rs)[len(rs) // 2]
        lon = sorted(x["lon"] for x in rs)[len(rs) // 2]
        for r in rs:
            if abs(r["lat"] - lat) * 111 > 200 or abs(r["lon"] - lon) * 88 > 200:
                print("  far from its prefecture, dropped:", r["name"], pe, file=sys.stderr)
                r["lat"] = r["lon"] = None
    rows = [r for r in rows if r["lat"] is not None]
    # vrisko lists only areas that have data right now: keep areas seen before, so one quiet day loses nothing.
    if os.path.exists(OUT):
        seen = {r["slug"] for r in rows}
        rows += [r for r in json.load(open(OUT, encoding="utf-8")) if r["slug"] not in seen]
    rows.sort(key=lambda r: r["slug"])
    json.dump(rows, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    print(len(rows), "areas written to", os.path.relpath(OUT, ROOT))


if __name__ == "__main__":
    main()
