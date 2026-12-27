#!/usr/bin/env python3
"""Builds the list of HEDNO (ΔΕΔΔΗΕ) prefectures and municipalities with a map point.

HEDNO's planned power outage page (siteapps.deddie.gr/Outages2Public) lists outages per prefecture,
and names each outage's municipality the way its own list does (mostly the pre-2011 municipalities,
in the genitive: "ΑΓ.ΑΝΑΡΓΥΡΩΝ", "ΠΑΛ.ΦΑΛΗΡΟΥ"). The app needs a point for each of them, to put the
outage on the map and to know which prefectures to ask for near the user.

A point comes from, in order: a hand fix (FIX), a pharmacy area or town the app already has with the
same name stem in the same prefecture, or (with --osm) OpenStreetMap Nominatim limited to the
prefecture's box (answers cached in tools/power_areas_cache.json). Municipalities left without a point
are found by the phone's geocoder the first time the app needs them.

Writes data/power_areas.json and app/src/main/assets/power_areas.json.
Usage: python3 tools/power_areas.py [--osm]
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
OUT = os.path.join(ROOT, "data/power_areas.json")
ASSET = os.path.join(ROOT, "app/src/main/assets/power_areas.json")
CACHE = os.path.join(ROOT, "tools/power_areas_cache.json")
URL = "https://siteapps.deddie.gr/Outages2Public/?Length=4"
UA_SITE = "Mozilla/5.0 (X11; Linux x86_64) Faros/1.0"
UA_OSM = "Faros-tools/1.0 (polemarxos@users.noreply.github.com)"
FIX = {
    "ΙΩΑΝΝΙΝΩΝ|ΙΩΑΝΝΙΤΩΝ": [39.66502, 20.85374, "Ιωάννινα"],
    "ΤΡΙΚΑΛΩΝ|ΤΡΙΚΚΑΙΩΝ": [39.55493, 21.76837, "Τρίκαλα"],
}   # "ΝΟΜΟΣ|ΟΝΟΜΑ": [lat, lon]
OSM = "--osm" in sys.argv   # also ask Nominatim (slow: it limits how often it answers)

ABBR = {
    "ΑΓ": ["ΑΓΙΟΥ", "ΑΓΙΑΣ", "ΑΓΙΩΝ"], "ΠΑΛ": ["ΠΑΛΑΙΟΥ", "ΠΑΛΑΙΑΣ", "ΠΑΛΑΙΩΝ"], "Ν": ["ΝΕΑΣ", "ΝΕΟΥ", "ΝΕΩΝ"],
    "Κ": ["ΚΑΤΩ"], "Α": ["ΑΝΩ"], "ΒΟΡ": ["ΒΟΡΕΙΑΣ", "ΒΟΡΕΙΟΥ"], "ΔΥΤ": ["ΔΥΤΙΚΗΣ", "ΔΥΤΙΚΟΥ"], "ΑΝΑΤΟΛ": ["ΑΝΑΤΟΛΙΚΗΣ", "ΑΝΑΤΟΛΙΚΟΥ"],
    "ΑΠΟΣΤ": ["ΑΠΟΣΤΟΛΟΥ"], "ΕΜΜΑΝ": ["ΕΜΜΑΝΟΥΗΛ"], "ΚΩΝ/ΝΟΥ": ["ΚΩΝΣΤΑΝΤΙΝΟΥ"], "ΓΕΩΡ": ["ΓΕΩΡΓΙΟΥ"],
}


def plain(s):
    s = unicodedata.normalize("NFD", s.upper())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    # Latin look-alikes that HEDNO's list mixes in (ΑΛΕΞΑΝΔΡOYΠΟΛHΣ, ΛΑΣIΘΙΟΥ)
    return s.translate(str.maketrans("ABEZHIKMNOPTYXC", "ΑΒΕΖΗΙΚΜΝΟΡΤΥΧΣ")).replace("Ϊ", "Ι").replace("Ϋ", "Υ")


def clean(name):
    """The municipality part of a HEDNO list entry, as it appears in the outage table."""
    n = plain(html.unescape(name)).strip()
    n = re.sub(r"^(ΔΗΜΟΣ/ΚΟΙΝΟΤΗΤΑ|ΔΗΜΟΤΙΚΗ ΕΝΟΤΗΤΑ|ΔΗΜΟΣ|ΚΟΙΝΟΤΗΤΑ|ΚΟΙΝ\.|ΔΗΜ\.)\s*", "", n).strip()
    n = re.sub(r"^Δ\.\s*", "", n)
    n = re.sub(r"\s+", " ", n)
    w = n.split(" ")
    if len(w) == 2 and w[0] == w[1]:
        n = w[0]
    return n


def variants(n):
    """Names to look for: the parts after '/', inside and outside brackets, with abbreviations spelled out."""
    out = []
    parts = [p for p in re.split(r"[/()]", n) if p.strip()]
    for p in reversed(parts) if "/" in n else parts:
        p = p.strip(" -.")
        if not p:
            continue
        toks = re.split(r"[ .]+", p)
        opts = [[]]
        for t in toks:
            if not t:
                continue
            exp = ABBR.get(t, [t])
            opts = [o + [e] for o in opts for e in exp]
        for o in opts:
            v = " ".join(o)
            if v not in out:
                out.append(v)
        for h in p.split("-"):
            h = h.strip()
            if h and h not in out and len(h) > 3:
                out.append(h)
    return out


def stem_eq(a, b):
    ta, tb = a.split(), b.split()
    if len(ta) != len(tb):
        return False
    for x, y in zip(ta, tb):
        k = 0
        while k < min(len(x), len(y)) and x[k] == y[k]:
            k += 1
        if k < max(4, max(len(x), len(y)) - 3):
            return False
    return True


def post(pid):
    data = urllib.parse.urlencode({"PrefectureID": pid, "MunicipalityID": ""}).encode()
    req = urllib.request.Request(URL, data=data, headers={"User-Agent": UA_SITE, "X-Requested-With": "XMLHttpRequest"})
    return urllib.request.urlopen(req, timeout=40).read().decode("utf-8", "replace")


def options(page, sel_id):
    s = page[page.find(f'id="{sel_id}"'):]
    s = s[:s.find("</select>")]
    return [(int(i), html.unescape(n).strip()) for i, n in re.findall(r'value="(\d+)"[^>]*>([^<]+)<', s)]


cache = json.load(open(CACHE)) if os.path.exists(CACHE) else {}


def nominatim(q, box):
    key = q + "|" + ",".join("%.2f" % v for v in box)
    if key not in cache:
        params = {"q": q, "format": "json", "limit": 3, "countrycodes": "gr", "viewbox": "%f,%f,%f,%f" % (box[1], box[2], box[3], box[0]), "bounded": 1}
        req = urllib.request.Request("https://nominatim.openstreetmap.org/search?" + urllib.parse.urlencode(params), headers={"User-Agent": UA_OSM})
        for attempt in range(2):
            try:
                cache[key] = json.loads(urllib.request.urlopen(req, timeout=30).read())
                break
            except Exception as e:
                print("  nominatim error", q, e, file=sys.stderr)
                time.sleep(20)
        else:
            return None
        time.sleep(2.0)
        json.dump(cache, open(CACHE, "w"), ensure_ascii=False)
    for r in cache[key]:
        if r.get("class") in ("boundary", "place"):
            name = re.sub(r"^Δημοτική Ενότητα\s+", "", r.get("name") or "")
            return [round(float(r["lat"]), 5), round(float(r["lon"]), 5), name]
    return None


def main():
    known = []   # (plain name, prefecture plain or None, lat, lon)
    for a in json.load(open(os.path.join(ROOT, "app/src/main/assets/pharmacy_areas.json"))):
        known.append((plain(a["name"]), plain(a.get("pe", "")), a["lat"], a["lon"], a["name"]))
    for t in json.load(open(os.path.join(ROOT, "app/src/main/assets/towns.json"))):
        known.append((plain(t["n"]), None, t["a"], t["o"], t["n"]))

    home = post("")
    prefs = options(home, "PrefectureID")
    out = []
    for pid, pname in prefs:
        page = post(pid)
        muni = options(page, "MunicipalityID")
        pp = plain(pname)
        mine = [k for k in known if k[1] and stem_eq(k[1], pp)]
        if mine:
            lats = sorted(k[2] for k in mine); lons = sorted(k[3] for k in mine)
            box = [lats[0] - 0.15, lons[0] - 0.15, lats[-1] + 0.15, lons[-1] + 0.15]
        else:
            box = [34.7, 19.3, 41.8, 29.7]
        items, miss = [], 0
        for mid, mname in muni:
            n = clean(mname)
            pt = FIX.get(pp + "|" + n)
            if not pt:
                for v in variants(n):
                    hit = [k for k in known if stem_eq(k[0], v) and (k[1] is None or stem_eq(k[1], pp))
                           and box[0] <= k[2] <= box[2] and box[1] <= k[3] <= box[3]]
                    if hit:
                        pt = [hit[0][2], hit[0][3], hit[0][4]]
                        break
            if not pt and OSM:
                for v in variants(n)[:3]:
                    pt = nominatim("Δημοτική Ενότητα " + v, box) or nominatim(v, box)
                    if pt:
                        break
            if not pt:
                # The app finds these with the phone's geocoder the first time it needs them.
                miss += 1
                print("  no point:", pname, "|", mname, file=sys.stderr)
                items.append({"id": mid, "n": n})
                continue
            item = {"id": mid, "n": n, "a": pt[0], "o": pt[1]}
            if len(pt) > 2 and pt[2]:
                item["d"] = pt[2]       # how to show it (accented, as the town is called)
            items.append(item)
        print(pid, pname, len(muni), "→", len(items) - miss, "points", miss and f"({miss} missing)" or "", flush=True)
        if items:
            out.append({"id": pid, "n": plain(pname), "m": items})
        time.sleep(0.3)
    if sum(len(p["m"]) for p in out) < 800:
        sys.exit("too few points, not writing")
    for f in (OUT, ASSET):
        os.makedirs(os.path.dirname(f), exist_ok=True)
        with open(f, "w") as fh:
            json.dump(out, fh, ensure_ascii=False, separators=(",", ":"))
    print("written", sum(len(p["m"]) for p in out), "points in", len(out), "prefectures")


if __name__ == "__main__":
    main()
