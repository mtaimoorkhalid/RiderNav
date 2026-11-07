"""Route QA: was RiderNav's route actually good? Compares what the app suggested with what was ridden.

    python tools/route_qa.py ride-data            # all days
    python tools/route_qa.py ride-data 2026-11-07 # one day

Writes ride-data/qa/route-qa-<days>.md and prints a summary. Needs the Mapbox token in
local.properties for street names and road types (map tiles are read from ride-data/tiles first).

Checks, per real (non-practice) leg:
  1. Detours: where the rider left the route shown at that moment and rejoined it later (or reached
     the door): ridden vs suggested length and time, and on which streets.
  2. Road types the first route used: footway, pedestrian, steps, big roads (bad or not allowed on a
     klass II moped).
  3. Odd routes: far longer than the straight distance, U-turns, starting the wrong way.
  4. Route end vs the door pin.
  5. Arrival-time accuracy: Mapbox's estimate vs the real riding time.
  6. Turns missed or ignored, and false off-route alarms.
  7. Stretches suggested and avoided on more than one leg (possible closures or bad suggestions).
"""
import gzip
import json
import math
import os
import statistics
import sys
import urllib.request
from collections import defaultdict, Counter
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
LAT0 = 59.33
KX = 111320 * math.cos(math.radians(LAT0))
KY = 110540


def xy(lat, lon):
    return lon * KX, lat * KY


def dist(a, b):
    return math.hypot((a[0] - b[0]) * KY, (a[1] - b[1]) * KX)


def poly6(s):
    out, i, lat, lon = [], 0, 0, 0
    while i < len(s):
        for w in (0, 1):
            r = sh = 0
            while True:
                b = ord(s[i]) - 63; i += 1; r |= (b & 31) << sh; sh += 5
                if b < 32: break
            d = ~(r >> 1) if r & 1 else r >> 1
            if w == 0: lat += d
            else: lon += d
        out.append((lat / 1e6, lon / 1e6))
    return out


# ---------------------------------------------------------------- map tiles (street names, road types)
def token():
    for line in (ROOT / "local.properties").read_text().splitlines():
        if line.startswith("MAPBOX_ACCESS_TOKEN="):
            return line.split("=", 1)[1].strip()
    return os.environ.get("MAPBOX_ACCESS_TOKEN", "")


Z = 15
_tiles = {}


def _varint(b, i):
    r = s = 0
    while True:
        c = b[i]; i += 1; r |= (c & 0x7f) << s; s += 7
        if c < 0x80: return r, i


def _fields(b):
    i = 0
    while i < len(b):
        key, i = _varint(b, i); f, w = key >> 3, key & 7
        if w == 0: v, i = _varint(b, i)
        elif w == 1: v = b[i:i+8]; i += 8
        elif w == 2: l, i = _varint(b, i); v = b[i:i+l]; i += l
        elif w == 5: v = b[i:i+4]; i += 4
        else: raise ValueError(w)
        yield f, w, v


def _packed(b):
    i, out = 0, []
    while i < len(b): v, i = _varint(b, i); out.append(v)
    return out


def tile_of(lat, lon):
    n = 2 ** Z
    return int((lon + 180) / 360 * n), int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)


def roads(x, y, tile_dirs):
    """Road lines of one tile as (props, [(lat, lon)...]), read from archived tiles or downloaded."""
    if (x, y) in _tiles: return _tiles[(x, y)]
    raw = None
    for d in tile_dirs:
        f = d / f"{Z}_{x}_{y}.pbf"
        if f.exists():
            raw = f.read_bytes(); break
    if raw is None:
        cache = ROOT / "ride-data" / "tiles" / "qa-cache"
        f = cache / f"{Z}_{x}_{y}.pbf"
        if f.exists(): raw = f.read_bytes()
        else:
            try:
                raw = urllib.request.urlopen(f"https://api.mapbox.com/v4/mapbox.mapbox-streets-v8/{Z}/{x}/{y}.vector.pbf?access_token={token()}", timeout=20).read()
                if raw[:2] == b'\x1f\x8b': raw = gzip.decompress(raw)
                cache.mkdir(parents=True, exist_ok=True); f.write_bytes(raw)
            except Exception:
                _tiles[(x, y)] = []; return []
    if raw[:2] == b'\x1f\x8b': raw = gzip.decompress(raw)
    n = 2 ** Z; out = []
    for fn, w, layer in _fields(raw):
        if fn != 3: continue
        name, keys, vals, feats, extent = None, [], [], [], 4096
        for lf, lw, lv in _fields(layer):
            if lf == 1: name = lv.decode()
            elif lf == 2: feats.append(lv)
            elif lf == 3: keys.append(lv.decode())
            elif lf == 4:
                val = None
                for vf, vw, vv in _fields(lv):
                    val = vv.decode() if vf == 1 else vv
                vals.append(val)
            elif lf == 5: extent = lv
        if name != 'road': continue
        for feat in feats:
            tags, geom, gtype = [], [], 0
            for ff, fw, fv in _fields(feat):
                if ff == 2: tags = _packed(fv)
                elif ff == 3: gtype = fv
                elif ff == 4: geom = _packed(fv)
            if gtype != 2: continue
            props = {keys[tags[k]]: vals[tags[k+1]] for k in range(0, len(tags) - 1, 2)}
            if props.get('class') in ('major_rail', 'minor_rail', 'service_rail', 'aerialway', 'ferry'): continue
            i = cx = cy = 0; lines = []
            zz = lambda v: (v >> 1) ^ -(v & 1)
            while i < len(geom):
                cmd, cnt = geom[i] & 7, geom[i] >> 3; i += 1
                for _ in range(cnt):
                    if i + 1 >= len(geom): break
                    cx += zz(geom[i]); cy += zz(geom[i+1]); i += 2
                    px, py = (x + cx / extent) / n, (y + cy / extent) / n
                    pt = (math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * py)))), px * 360 - 180)
                    if cmd == 1: lines.append([pt])
                    elif lines: lines[-1].append(pt)
            for ln in lines:
                if len(ln) > 1: out.append((props, ln))
    _tiles[(x, y)] = out
    return out


def nearest_way(p, tile_dirs, reach=12.0):
    """The road or path closest to p (within reach metres): its props, distance."""
    best = None
    for props, ln in roads(*tile_of(*p), tile_dirs):
        for a, b in zip(ln, ln[1:]):
            d = seg_dist(p, a, b)
            if d <= reach and (best is None or d < best[1]): best = (props, d)
    return best


def seg_dist(p, a, b):
    (px, py), (ax, ay), (bx, by) = xy(*p), xy(*a), xy(*b)
    dx, dy = bx - ax, by - ay; L = dx * dx + dy * dy
    t = 0 if L == 0 else max(0, min(1, ((px - ax) * dx + (py - ay) * dy) / L))
    return math.hypot(px - ax - t * dx, py - ay - t * dy)


def street_name(p, tile_dirs):
    w = nearest_way(p, tile_dirs, reach=25)
    if not w: return "?"
    props = w[0]
    return props.get('name') or props.get('name_en') or f"({props.get('type') or props.get('class')})"


def way_kind(props):
    c, t = props.get('class'), props.get('type')
    if t == 'cycleway': return 'cycle track'
    if t == 'steps': return 'steps'
    if c == 'pedestrian' or t == 'pedestrian': return 'pedestrian street'
    if c == 'path' and t in ('footway', 'path', 'crossing', 'sidewalk', 'corridor', 'platform'): return 'footpath'
    if c in ('motorway', 'trunk', 'motorway_link', 'trunk_link'): return 'motorway/trunk'
    if c in ('primary', 'secondary', 'primary_link', 'secondary_link'): return 'main road'
    if c == 'service': return 'service road'
    if c == 'track': return 'track'
    return 'street'


# ---------------------------------------------------------------- routes
class Route:
    def __init__(self, js):
        self.js = js
        self.pts = poly6(js['geometry'])
        a = np.array([xy(*p) for p in self.pts])
        self.ax, self.ay = a[:-1, 0], a[:-1, 1]
        self.bx, self.by = a[1:, 0], a[1:, 1]
        seg = np.hypot(self.bx - self.ax, self.by - self.ay)
        self.cum = np.concatenate([[0], np.cumsum(seg)])
        self.length = float(self.cum[-1])
        # Mapbox's expected time per segment, from the annotations (fall back to even spread).
        dur = []
        for leg in js.get('legs', []):
            dur += leg.get('annotation', {}).get('duration', [])
        if len(dur) != len(seg):
            total = js.get('duration', 0) or 0
            dur = list(seg / max(self.length, 1) * total)
        self.tcum = np.concatenate([[0], np.cumsum(dur)])
        self.duration = float(js.get('duration', 0) or 0)
        self.coords = js.get('routeOptions', {}).get('coordinates', '').split(';')

    def project(self, p):
        """(distance to route, distance along route) for point p."""
        px, py = xy(*p)
        dx, dy = self.bx - self.ax, self.by - self.ay
        L = dx * dx + dy * dy
        t = np.where(L > 0, ((px - self.ax) * dx + (py - self.ay) * dy) / np.where(L > 0, L, 1), 0).clip(0, 1)
        cx, cy = self.ax + t * dx, self.ay + t * dy
        d = np.hypot(px - cx, py - cy)
        i = int(np.argmin(d))
        return float(d[i]), float(self.cum[i] + t[i] * math.sqrt(L[i]))

    def time_between(self, s0, s1):
        return float(np.interp(s1, self.cum, self.tcum) - np.interp(s0, self.cum, self.tcum))

    def point_at(self, s):
        i = int(np.searchsorted(self.cum, s).clip(1, len(self.pts) - 1))
        f = (s - self.cum[i - 1]) / max(self.cum[i] - self.cum[i - 1], 1e-9)
        a, b = self.pts[i - 1], self.pts[i]
        return (a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f)

    def uturns(self):
        return [st['maneuver'].get('location') for leg in self.js.get('legs', []) for st in leg.get('steps', [])
                if st['maneuver'].get('modifier') == 'uturn' or st['maneuver'].get('type') == 'uturn']


# ---------------------------------------------------------------- loading
def load_days(folder, only=None):
    days = {}
    for f in sorted(Path(folder).iterdir()):
        name = f.name
        if not name.startswith('rides-'): continue
        day = name[6:16]
        if only and day not in only: continue
        if name.endswith('.jsonl.gz'): days[day] = f          # packed copy wins
        elif name.endswith('.jsonl') and day not in days: days[day] = f
    out = {}
    for day, f in sorted(days.items()):
        text = gzip.decompress(f.read_bytes()).decode() if f.name.endswith('.gz') else f.read_text('utf-8')
        rows = []
        for line in text.splitlines():
            try: rows.append(json.loads(line))
            except Exception: pass
        out[day] = rows
    return out


def legs_of(rows):
    legs = defaultdict(list)
    for r in rows:
        if 'leg' in r: legs[r['leg']].append(r)
    for v in legs.values(): v.sort(key=lambda r: r['t'])
    return legs


# ---------------------------------------------------------------- analysis
def analyse_leg(leg_id, rows, tile_dirs):
    start = rows[0]
    if start.get('k') != 'leg_start' or start.get('practice'): return None
    routes = {}
    timeline = []  # (t, route_id)
    for r in rows:
        if r['k'] == 'routes':
            for js in r.get('new', []):
                rid = f"{js.get('requestUuid')}#{js.get('routeIndex')}"
                try: routes[rid] = Route(js)
                except Exception: pass
            if r.get('ids'): timeline.append((r['t'], r['ids'][0]))
    gps = [(r['t'], (r['lat'], r['lon']), r.get('acc', 99), r.get('speed') or 0) for r in rows
           if r['k'] == 'gps' and r.get('acc', 99) <= 20]
    end = next((r for r in rows if r['k'] == 'leg_end'), None)
    dest = start.get('destination') or {}
    pin = (dest['pin']['lat'], dest['pin']['lon']) if dest.get('pin') else None
    res = {'leg': leg_id, 'dest': dest.get('street', '?'), 'end': end.get('reason') if end else 'open',
           'issues': [], 'detours': []}
    if not timeline or len(gps) < 10: return res
    first = routes.get(timeline[0][1])
    if not first: return res

    def active_at(t):
        rid = None
        for tt, i in timeline:
            if tt <= t + 500: rid = i
            else: break
        return routes.get(rid)

    # --- 2. road types of the first route
    kinds = Counter(); spots = defaultdict(list)
    s = 0.0
    while s < first.length:
        p = first.point_at(s)
        w = nearest_way(p, tile_dirs, reach=8)
        k = way_kind(w[0]) if w else 'unknown'
        kinds[k] += 10
        if k in ('steps', 'pedestrian street', 'footpath', 'motorway/trunk'):
            spots[k].append((p, w[0].get('name') if w else None))
        s += 10
    res['kinds'] = kinds
    for k in ('steps', 'pedestrian street', 'footpath', 'motorway/trunk'):
        if kinds[k] >= (10 if k == 'steps' else 60):
            names = Counter(n for _, n in spots[k] if n).most_common(2)
            res['issues'].append(('road', f"route uses {k} for ~{kinds[k]} m" + (f" ({', '.join(n for n, _ in names)})" if names else ""), spots[k][0][0]))

    # --- 3. odd routes
    o = first.pts[0]; straight = dist(o, pin) if pin else dist(o, first.pts[-1])
    res['circuity'] = first.length / max(straight, 1)
    if straight > 300 and first.length > 1.7 * straight and first.length - straight > 500:
        res['issues'].append(('long', f"route {first.length:.0f} m for {straight:.0f} m straight ({first.length/straight:.1f}x)", o))
    for u in first.uturns():
        if dist(o, (u[1], u[0])) > 40:
            res['issues'].append(('uturn', "route includes a U-turn", (u[1], u[0])))
    moving = [g for g in gps[:15] if g[3] >= 2.5]
    if moving and len(first.pts) > 3:
        g = moving[0]
        hd = next((r.get('bearing') for r in rows if r['k'] == 'gps' and r['t'] == g[0]), None)
        a, b = first.pts[0], first.point_at(min(40, first.length))
        rb = math.degrees(math.atan2((b[1] - a[1]) * KX, (b[0] - a[0]) * KY)) % 360
        if hd is not None and abs((hd - rb + 540) % 360 - 180) > 120:
            res['issues'].append(('start', "route starts in the opposite direction to the rider's movement", a))

    # --- 4. route end vs the door
    if pin:
        gap = dist(first.pts[-1], pin)
        res['end_gap'] = gap
        if gap > 40: res['issues'].append(('end', f"route ends {gap:.0f} m from the door", first.pts[-1]))

    # --- 1. detours against the route shown at that moment
    state = 'on'; split = None; off_count = 0
    for i, (t, p, acc, sp) in enumerate(gps):
        route = active_at(t)
        if state == 'on':
            if not route: continue
            d, s_al = route.project(p)
            if d > 30:
                off_count += 1
                if off_count >= 3:
                    j = max(0, i - 3)
                    t0, p0 = gps[j][0], gps[j][1]
                    d0, s0 = route.project(p0)
                    split = {'route': route, 's0': s0, 't0': t0, 'p0': p0, 'i0': j}
                    state = 'off'
            else:
                off_count = 0
        else:
            r0 = split['route']
            d, s_al = r0.project(p)
            if d < 15 and s_al > split['s0'] + 30:
                ridden = sum(dist(gps[k][1], gps[k + 1][1]) for k in range(split['i0'], i) if dist(gps[k][1], gps[k + 1][1]) < 60)
                res['detours'].append(_detour(split, s_al, t, p, ridden, tile_dirs, gps, split['i0'], i, kind='rejoined'))
                state = 'on'; off_count = 0
            elif t - split['t0'] > 20 * 60_000:
                state = 'on'; off_count = 0
    if state == 'off' and end and end.get('reason') == 'arrived':
        r0 = split['route']; i = len(gps) - 1
        ridden = sum(dist(gps[k][1], gps[k + 1][1]) for k in range(split['i0'], i) if dist(gps[k][1], gps[k + 1][1]) < 60)
        res['detours'].append(_detour(split, r0.length, gps[-1][0], gps[-1][1], ridden, tile_dirs, gps, split['i0'], i, kind='to the door'))

    # --- 5. arrival-time accuracy (from first movement to arrival, if arrived)
    moved = next((g for g in gps if g[3] >= 3), None)
    if end and end.get('reason') == 'arrived' and moved:
        res['eta'] = (first.duration, (end['t'] - moved[0]) / 1000, first.length)

    # --- 6. missed / ignored turns and false off-route alarms
    steps = [r for r in rows if r['k'] == 'step' and r.get('at')]
    offs = [r for r in rows if r['k'] == 'event' and r.get('name') == 'off_route']
    for o_ev in offs:
        near = [g for g in gps if abs(g[0] - o_ev['t']) < 1500]
        route = active_at(o_ev['t'] - 2000)
        if near and route:
            d, _ = route.project(near[-1][1])
            if d < 15:
                res['issues'].append(('false-offroute', f"off-route alarm while only {d:.0f} m from the route", near[-1][1]))
        prev_steps = [s_ for s_ in steps if 0 < o_ev['t'] - s_['t'] < 60_000 and s_.get('type') in ('turn', 'end of road', 'fork', 'off ramp', 'roundabout', 'rotary')]
        if prev_steps and near:
            st = prev_steps[-1]; at = (st['at']['lat'], st['at']['lon'])
            if dist(at, near[-1][1]) < 80:
                res.setdefault('missed', []).append((st.get('instruction'), at))
    return res


def _detour(split, s1, t1, p1, ridden, tile_dirs, gps, i0, i1, kind):
    r0 = split['route']
    sug_len = max(s1 - split['s0'], 0)
    sug_time = r0.time_between(split['s0'], s1)
    real_time = (t1 - split['t0']) / 1000
    mid = gps[(i0 + i1) // 2][1]
    sug_mid = r0.point_at((split['s0'] + s1) / 2)
    return {
        'kind': kind, 'from': split['p0'], 'to': p1, 'ridden_m': ridden, 'suggested_m': sug_len,
        'suggested_s': sug_time, 'real_s': real_time, 'saved_m': sug_len - ridden,
        'rider_street': street_name(mid, tile_dirs), 'suggested_street': street_name(sug_mid, tile_dirs),
        'mid': mid, 'sug_mid': sug_mid, 'from_street': street_name(split['p0'], tile_dirs),
    }


def gmaps(p):
    return f"https://www.google.com/maps?q={p[0]:.5f},{p[1]:.5f}"


def main():
    sys.stdout.reconfigure(encoding='utf-8')
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "ride-data"
    only = set(sys.argv[2:]) or None
    days = load_days(folder, only)
    tile_root = folder / "tiles"
    results = []
    for day, rows in days.items():
        tile_dirs = [tile_root / day] + sorted((d for d in tile_root.iterdir() if d.is_dir()), reverse=True) if tile_root.exists() else []
        for leg_id, rows_ in legs_of(rows).items():
            r = analyse_leg(leg_id, rows_, tile_dirs)
            if r: r['day'] = day; results.append(r)
    analysed = [r for r in results if 'circuity' in r]
    out = []
    w = out.append
    w(f"# Route QA: {', '.join(days)}\n")
    w(f"{len(analysed)} real legs analysed.\n")

    # Detours
    dets = [(r, d) for r in analysed for d in r['detours']]
    better = [(r, d) for r, d in dets if d['saved_m'] > 50]
    worse = [(r, d) for r, d in dets if d['saved_m'] < -50]
    w("## 1. Where you left the suggested route\n")
    w(f"{len(dets)} detours over 30 m from the route on screen. Your way was **shorter by 50 m+ in {len(better)}**, "
      f"longer by 50 m+ in {len(worse)}, about the same in {len(dets) - len(better) - len(worse)}.")
    if better:
        w(f"Total distance the app would have added on those {len(better)}: **{sum(d['saved_m'] for _, d in better)/1000:.1f} km**.\n")
    w("\n### Worst suggestions (your way much shorter)\n")
    w("| Day | Leg | From | App wanted | You took | App m | You m | Saved | Map |")
    w("|---|---|---|---|---|---|---|---|---|")
    for r, d in sorted(better, key=lambda x: -x[1]['saved_m'])[:25]:
        w(f"| {r['day'][5:]} | {r['leg'][9:13]} | {d['from_street']} | {d['suggested_street']} | {d['rider_street']} | "
          f"{d['suggested_m']:.0f} | {d['ridden_m']:.0f} | **{d['saved_m']:.0f} m** | [where]({gmaps(d['mid'])}) |")
    if worse:
        w("\n### Where you rode further than suggested (other side, cycle track, closure, or a better feel)\n")
        w("| Day | Leg | From | App wanted | You took | App m | You m | Map |")
        w("|---|---|---|---|---|---|---|---|")
        for r, d in sorted(worse, key=lambda x: x[1]['saved_m'])[:15]:
            w(f"| {r['day'][5:]} | {r['leg'][9:13]} | {d['from_street']} | {d['suggested_street']} | {d['rider_street']} | "
              f"{d['suggested_m']:.0f} | {d['ridden_m']:.0f} | [where]({gmaps(d['mid'])}) |")

    # Repeated avoided stretches
    cell = lambda p: (round(p[0] / 0.0006), round(p[1] / 0.0012))
    rep = defaultdict(list)
    for r, d in better:
        rep[(cell(d['from']), cell(d['to']))].append((r, d))
    reps = [v for v in rep.values() if len({r['leg'] for r, _ in v}) >= 2]
    w("\n## 7. Same suggestion avoided on more than one leg\n")
    if reps:
        for v in reps:
            r, d = v[0]
            w(f"- **{d['suggested_street']}** (from {d['from_street']}): avoided {len(v)}×, you took {d['rider_street']}, "
              f"saving ~{statistics.median(x['saved_m'] for _, x in v):.0f} m each time. [where]({gmaps(d['sug_mid'])})")
    else:
        w("None yet (needs more days).")

    # Road types
    total = Counter()
    for r in analysed: total.update(r['kinds'])
    allm = sum(total.values()) or 1
    w("\n## 2. What the suggested routes ride on\n")
    w("| Kind | km | share |"); w("|---|---|---|")
    for k, m in total.most_common():
        w(f"| {k} | {m/1000:.1f} | {100*m/allm:.0f}% |")
    road_issues = [(r, i) for r in analysed for i in r['issues'] if i[0] == 'road']
    if road_issues:
        w("\nLegs where the route used steps, footpaths, pedestrian streets or big roads:\n")
        for r, i in road_issues[:30]:
            w(f"- {r['day'][5:]} {r['leg'][9:13]} → {r['dest']}: {i[1]} [where]({gmaps(i[2])})")

    # Odd routes
    w("\n## 3. Odd routes\n")
    odd = [(r, i) for r in analysed for i in r['issues'] if i[0] in ('long', 'uturn', 'start')]
    for r, i in odd:
        w(f"- {r['day'][5:]} {r['leg'][9:13]} → {r['dest']}: {i[1]} [where]({gmaps(i[2])})")
    if not odd: w("None.")
    circ = [r['circuity'] for r in analysed]
    w(f"\nRoute length vs straight line: median {statistics.median(circ):.2f}×, worst {max(circ):.1f}×.")

    # Ends
    w("\n## 4. Does the route reach the door?\n")
    gaps = [r['end_gap'] for r in analysed if 'end_gap' in r]
    if gaps:
        w(f"Route end to door pin: median {statistics.median(gaps):.0f} m; over 40 m on {sum(g > 40 for g in gaps)} of {len(gaps)} legs.")
    for r in analysed:
        for i in r['issues']:
            if i[0] == 'end': w(f"- {r['day'][5:]} {r['leg'][9:13]} → {r['dest']}: {i[1]} [where]({gmaps(i[2])})")

    # ETA
    etas = [r['eta'] for r in analysed if 'eta' in r and r['eta'][1] > 30]
    w("\n## 5. Arrival-time estimates\n")
    if etas:
        ratios = [real / est for est, real, _ in etas if est > 0]
        w(f"On {len(etas)} arrived legs, your real time was **{100*statistics.median(ratios):.0f}%** of Mapbox's estimate "
          f"(middle half {100*np.percentile(ratios, 25):.0f}–{100*np.percentile(ratios, 75):.0f}%). "
          f"Your average riding speed: {3.6*sum(l for _, _, l in etas)/sum(r_ for _, r_, _ in etas):.1f} km/h; "
          f"Mapbox assumed {3.6*sum(l for _, _, l in etas)/sum(e for e, _, _ in etas):.1f} km/h.")

    # Turns and alarms
    w("\n## 6. Turns and off-route alarms\n")
    missed = [(r, m) for r in analysed for m in r.get('missed', [])]
    falses = [(r, i) for r in analysed for i in r['issues'] if i[0] == 'false-offroute']
    w(f"Off-route right after a turn instruction (turn missed or ignored): {len(missed)}. "
      f"Off-route alarms while within 15 m of the route (false alarms): {len(falses)}.")
    common = Counter(m[0] for _, m in missed).most_common(10)
    for text, n in common:
        w(f"- {n}× \"{text}\"")

    report = "\n".join(out) + "\n"
    qa = folder / "qa"; qa.mkdir(exist_ok=True)
    name = qa / f"route-qa-{'_'.join(d[5:] for d in days)}.md"
    name.write_text(report, encoding='utf-8')
    print(report)
    print(f"Written to {name}")


if __name__ == "__main__":
    main()
