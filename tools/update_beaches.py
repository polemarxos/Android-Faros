#!/usr/bin/env python3
"""
Brings data/beaches.json up to date with the Blue Flag register (FEE), without any manual work.

- Finds the map that blueflag.global/site-map shows, and the newest visible "Blue Flag Sites" layer in it
  (FEE makes a new layer for every award round, e.g. BF_Website_Map_Sites_24_09_2026).
- Keeps the Greek name, municipality, regional unit and corrected position of every beach we already have.
- Adds new beaches (English name until a Greek one is known; municipality / regional unit from the nearest
  beach of the same managing body) and drops beaches that lost the flag.
- Refuses to write anything that looks wrong (too few beaches, too many removed, positions outside Greece
  or far from their own area), so the app keeps the last good list.

Usage: python3 tools/update_beaches.py [data/beaches.json] [app/src/main/assets/beaches.json]
Exit code 0 = up to date or updated, 2 = refused (the reason is printed), 1 = could not read FEE's data.
Prints a summary for the GitHub run page and sets "changed=true|false" in $GITHUB_OUTPUT.
"""
import datetime
import json
import math
import os
import re
import sys
import urllib.parse
import urllib.request

SITE_MAP = "https://www.blueflag.global/site-map"
PORTAL = "https://feeglobal.maps.arcgis.com/sharing/rest/content/items/"
KNOWN_WEBMAP = "8c7e31ef77184d81bf19f425972525f3"
UA = {"User-Agent": "Aigialos beach list updater (github.com/polemarxos/Android-Aigialos)"}

# The FEE register has a few wrong positions (another place with the same name, or lon = lat).
FIX = {
    "BF19204": (37.9628, 23.1400),   # Kinetta/Kinetta Beach Resort & Spa (lon was the latitude)
    "BF18985": (39.0171, 26.5707),   # Niseli Charamidas, Lesvos (was in Athens)
    "BF17200": (38.58754, 25.93729), # Agiasmata, Chios
    "BF6485": (39.0350, 20.7000),    # Platania, Preveza (was in Crete; approximate)
    "BF5964": (40.3300, 23.9150),    # Kampos, Aristotelis (was in Crete; approximate)
}
# Greek names for beaches that FEE adds later; fill in when known (id → name).
NAMES_EL_FILE = os.path.join(os.path.dirname(__file__), "names_el.json")

MIN_BEACHES = 450         # Greece has had 550–630 Blue Flag beaches for years
MAX_REMOVED = 120         # a normal award round changes a few dozen
MAX_AREA_KM = 100         # a beach this far from every other beach of its regional unit is misplaced
GREECE = (34.7, 41.8, 19.3, 29.7)


def get(url, params=None):
    if params:
        url += "?" + urllib.parse.urlencode(params)
    with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
        return r.read().decode("utf-8", "replace")


def km(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371 * math.asin(math.sqrt(h))


def layer_date(url):
    m = re.search(r"(\d{1,2})[._](\d{1,2})[._](\d{4})", url)
    return datetime.date(int(m.group(3)), int(m.group(2)), int(m.group(1))) if m else datetime.date(1970, 1, 1)


def find_layer():
    """URL of the feature layer the Blue Flag site map shows now."""
    ids = []
    try:
        ids = list(dict.fromkeys(re.findall(r"[0-9a-f]{32}", get(SITE_MAP))))
    except Exception as e:
        print(f"site map not readable ({e}), using the known map")
    if KNOWN_WEBMAP not in ids:
        ids.append(KNOWN_WEBMAP)
    for i in ids:
        try:
            item = json.loads(get(PORTAL + i, {"f": "json"}))
            if item.get("type") != "Web Map":
                continue
            data = json.loads(get(PORTAL + i + "/data", {"f": "json"}))
        except Exception:
            continue
        layers = [l for l in data.get("operationalLayers", []) if "FeatureServer" in (l.get("url") or "")]
        visible = [l for l in layers if l.get("visibility", True)] or layers
        if visible:
            best = max(visible, key=lambda l: layer_date(l["url"]))
            print(f"map {i}: layer \"{best.get('title')}\" {best['url']}")
            return best["url"]
    raise RuntimeError("no Blue Flag layer found")


def fetch_greece(layer):
    out, offset = [], 0
    while True:
        d = json.loads(get(layer + "/query", {
            "where": "Country='Greece'", "outFields": "*", "returnGeometry": "false",
            "resultOffset": offset, "resultRecordCount": 1000, "f": "json"}))
        if "error" in d:
            raise RuntimeError(d["error"])
        feats = [f["attributes"] for f in d.get("features", [])]
        out += feats
        if not d.get("exceededTransferLimit") or not feats:
            return out
        offset += len(feats)


def clean(s):
    return re.sub(r"\s+", " ", (s or "").strip())


def merge(old, fee, names_el):
    """New beach list from the current one and FEE's records. Returns (beaches, added, removed, notes)."""
    by_id = {b["id"]: b for b in old}
    beaches, added, notes = [], [], []
    for f in fee:
        if (f.get("Type") or "").lower() != "beach":
            continue
        i = clean(f.get("Unique_ID"))
        lat, lon = f.get("Latitude"), f.get("Longitude")
        if not i or lat is None or lon is None:
            continue
        if i in FIX:
            lat, lon = FIX[i]
        if i in by_id:
            b = dict(by_id[i])
            if i not in FIX and km((b["lat"], b["lon"]), (lat, lon)) > 0.2:
                notes.append(f"moved {i} {b['el']}: {km((b['lat'], b['lon']), (lat, lon)):.1f} km")
                b["lat"], b["lon"] = round(lat, 5), round(lon, 5)
            if names_el.get(i):
                b["el"] = names_el[i]
                b.pop("elAuto", None)
            beaches.append(b)
        else:
            en = clean(f.get("Site_Name"))
            body = clean(f.get("Management_Body")).title()
            p = (lat, lon)
            same = [b for b in old if b["dmEn"].lower() == body.lower()]
            near = min(same or old, key=lambda b: km(p, (b["lat"], b["lon"])))
            # A municipality we never had: keep FEE's (English) name for it, the regional unit of the nearest beach.
            dm = near["dm"] if same else body
            b = {"id": i, "el": names_el.get(i) or en, "en": en, "dm": dm, "dmEn": body or near["dmEn"],
                 "pe": near["pe"], "peEn": near["peEn"], "lat": round(lat, 5), "lon": round(lon, 5)}
            if not names_el.get(i):
                b["elAuto"] = True
            beaches.append(b)
            added.append(b)
    ids = {b["id"] for b in beaches}
    removed = [b for b in old if b["id"] not in ids]
    beaches.sort(key=lambda b: (b["pe"], b["el"]))
    return beaches, added, removed, notes


def problems(beaches, removed, old_count):
    p = []
    if len(beaches) < MIN_BEACHES:
        p.append(f"only {len(beaches)} beaches (at least {MIN_BEACHES} expected)")
    if len(removed) > MAX_REMOVED:
        p.append(f"{len(removed)} of {old_count} beaches would be removed (at most {MAX_REMOVED})")
    if len({b['id'] for b in beaches}) != len(beaches):
        p.append("duplicate ids")
    for b in beaches:
        if not (GREECE[0] <= b["lat"] <= GREECE[1] and GREECE[2] <= b["lon"] <= GREECE[3]):
            p.append(f"{b['id']} {b['en']} is outside Greece ({b['lat']}, {b['lon']})")
    by_pe = {}
    for b in beaches:
        by_pe.setdefault(b["pe"], []).append(b)
    for b in beaches:
        others = [o for o in by_pe[b["pe"]] if o is not b]
        if others:
            d = min(km((b["lat"], b["lon"]), (o["lat"], o["lon"])) for o in others)
            if d > MAX_AREA_KM:
                p.append(f"{b['id']} {b['en']} is {d:.0f} km from the rest of {b['peEn']}")
    return p


def main():
    data_path = sys.argv[1] if len(sys.argv) > 1 else "data/beaches.json"
    copies = sys.argv[2:] or ["app/src/main/assets/beaches.json"]
    out = os.environ.get("GITHUB_OUTPUT")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")

    def say(text, changed=False):
        print(text)
        if summary:
            with open(summary, "a") as s:
                s.write(text + "\n")
        if out:
            with open(out, "a") as o:
                o.write(f"changed={'true' if changed else 'false'}\n")

    cur = json.load(open(data_path, encoding="utf-8"))
    old = cur["beaches"]
    names_el = json.load(open(NAMES_EL_FILE, encoding="utf-8")) if os.path.exists(NAMES_EL_FILE) else {}
    try:
        layer = find_layer()
        fee = fetch_greece(layer)
    except Exception as e:
        say(f"Could not read the Blue Flag register: {e}")
        return 1

    beaches, added, removed, notes = merge(old, fee, names_el)
    bad = problems(beaches, removed, len(old))
    if bad:
        say("Not updated, the new list looks wrong:\n" + "\n".join("- " + x for x in bad[:30]))
        return 2
    if beaches == sorted(old, key=lambda b: (b["pe"], b["el"])):
        say(f"Beach list is up to date ({len(beaches)} beaches).")
        return 0

    year = max(cur.get("year", 0), layer_date(layer).year)
    new = {"year": year, "updated": datetime.date.today().isoformat(), "count": len(beaches), "beaches": beaches}
    text = json.dumps(new, ensure_ascii=False, separators=(",", ":"))
    for path in [data_path] + copies:
        os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
    lines = [f"Beach list updated: {len(old)} → {len(beaches)} beaches."]
    lines += [f"- added {b['id']} {b['en']} ({b['dmEn']}, {b['peEn']})" for b in added]
    lines += [f"- removed {b['id']} {b['el']} ({b['pe']})" for b in removed]
    lines += ["- " + n for n in notes]
    say("\n".join(lines), changed=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
