#!/usr/bin/env python3
"""Which way each Blue Flag beach looks out to sea, for the "wind from land / from the sea" check.

    pip install shapely
    python3 tools/beach_facing.py /path/to/ne_10m_land.geojson /path/to/ne_10m_minor_islands.geojson

Natural Earth 10 m land (public domain). For every beach it looks at 72 directions at 0.6, 1.2 and 2.5 km
and averages the directions that are sea. Beaches where (almost) everything around is sea or land get no
direction (the check is then skipped for them). Writes app/src/main/assets/beach_facing.json {id: degrees}.
"""
import json, math, os, sys
from shapely.geometry import shape, Point
from shapely.ops import unary_union
from shapely.strtree import STRtree
from shapely.prepared import prep

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BOX = (19.0, 34.5, 30.0, 42.0)


def land(paths):
    geoms = []
    for p in paths:
        for f in json.load(open(p))['features']:
            g = shape(f['geometry'])
            if g.intersects(shape({'type': 'Polygon', 'coordinates': [[(BOX[0], BOX[1]), (BOX[2], BOX[1]), (BOX[2], BOX[3]), (BOX[0], BOX[3]), (BOX[0], BOX[1])]]})):
                geoms.append(g)
    return prep(unary_union(geoms))


def facing(lat, lon, L):
    vx = vy = 0.0
    sea = n = 0
    for r, w in ((0.6, 3), (1.2, 2), (2.5, 1)):
        for k in range(72):
            b = math.radians(k * 5)
            dlat = r / 111.0 * math.cos(b)
            dlon = r / (111.0 * math.cos(math.radians(lat))) * math.sin(b)
            n += 1
            if not L.contains(Point(lon + dlon, lat + dlat)):
                sea += 1
                vx += w * math.sin(b); vy += w * math.cos(b)
    frac = sea / n
    if frac < 0.08 or frac > 0.92 or math.hypot(vx, vy) < 1e-6:
        return None
    return round(math.degrees(math.atan2(vx, vy))) % 360


def main():
    L = land(sys.argv[1:])
    beaches = json.load(open(os.path.join(HERE, 'app/src/main/assets/beaches.json')))['beaches']
    out = {}
    for b in beaches:
        f = facing(b['lat'], b['lon'], L)
        if f is not None: out[b['id']] = f
    json.dump(out, open(os.path.join(HERE, 'app/src/main/assets/beach_facing.json'), 'w'), separators=(',', ':'), sort_keys=True)
    print(len(out), 'of', len(beaches), 'beaches have a direction')


if __name__ == '__main__':
    main()
