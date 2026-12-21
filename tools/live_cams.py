#!/usr/bin/env python3
"""Keep cams/live.json up to date: the live mountain/ski-resort streams listed on snowreport.gr.

Runs every hour on GitHub Actions (.github/workflows/live-cams.yml). It reads the "live broadcasters
today" list, keeps which ones are on air right now (green) and adds/removes streams as the site does.
For a stream it has not seen before it opens its page once to read the name and the map position.
The file is only rewritten when something changed, so the repo is not touched every hour for nothing.
Standard library only.
"""
import html, json, os, re, sys, time, urllib.request

INDEX = "https://snowreport.gr/snowreporten.html"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "cams", "live.json")
UA = "Mozilla/5.0 (Faros live-cams list; +https://github.com/polemarxos/Android-Faros)"


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "el,en;q=0.8"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read().decode("utf-8", "replace")


def norm(url):
    url = url.replace("http://", "https://").replace("https://snowreport.gr", "https://www.snowreport.gr")
    return url.rstrip("/")


def parse_index(page):
    """[(url, english name, on air)] from the live-streams block of the home page."""
    i = page.find('id="meteocams"')
    if i < 0:
        raise SystemExit("live block not found: the page changed")
    j = page.find('id="snowcams"', i)
    block = page[i:j if j > 0 else i + 20000]
    out = []
    for m in re.finditer(r'<a\b([^>]*)href="([^"]+)"([^>]*)>(.*?)</a>', block, re.S):
        attrs = m.group(1) + m.group(3)
        url = norm(m.group(2))
        if "/snowcam/" not in url:
            continue
        name = html.unescape(re.sub(r"<[^>]+>", "", m.group(4))).strip()
        out.append((url, name, "btn-success" in attrs))
    return out


def parse_page(page):
    """(Greek name, lat, lon) from a stream page (its map frame carries them)."""
    m = re.search(r'map\.php\?xlat=([-\d.]+)&(?:amp;)?xlon=([-\d.]+)&(?:amp;)?name=([^"&]*)', page)
    if not m:
        return None
    return html.unescape(m.group(3)).strip(), float(m.group(1)), float(m.group(2))


def main():
    old = {}
    if os.path.exists(OUT):
        with open(OUT, encoding="utf-8") as f:
            old = {c["url"]: c for c in json.load(f).get("cams", [])}
    listed = parse_index(get(INDEX))
    cams = []
    for url, name, live in listed:
        c = dict(old.get(url, {}))
        if "lat" not in c:
            try:
                p = parse_page(get(url))
            except Exception as e:  # a page that does not open now is tried again next hour
                print("skip", url, e, file=sys.stderr)
                p = None
            if not p:
                continue
            c.update({"nameEl": p[0] or name, "lat": p[1], "lon": p[2]})
            time.sleep(1)
        c.update({"url": url, "name": name, "live": live})
        cams.append(c)
    cams.sort(key=lambda c: c["name"].lower())
    if [c for c in cams] == sorted(old.values(), key=lambda c: c["name"].lower()):
        print("no change (%d streams, %d on air)" % (len(cams), sum(c["live"] for c in cams)))
        return
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump({"source": "snowreport.gr", "updated": int(time.time() * 1000), "cams": cams}, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print("updated: %d streams, %d on air" % (len(cams), sum(c["live"] for c in cams)))


if __name__ == "__main__":
    main()
