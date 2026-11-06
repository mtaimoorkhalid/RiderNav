"""Checks an exported RiderNav ride-data zip (or its unzipped folder) for the pilot day.

    python tools/check_rides.py ridernav-rides-2026-11-05-2130.zip

Reports, per leg and overall: end reasons, GPS rate and gaps, accuracy, time in
picture-in-picture or background, and data size.
"""
import gzip
import io
import json
import statistics
import sys
import zipfile
from collections import Counter, defaultdict
from pathlib import Path


def load(path):
    """Yields (name, size, lines) for each log file; tiles are only counted."""
    p = Path(path)
    tiles = 0
    tile_bytes = 0
    logs = []
    if p.is_file():
        with zipfile.ZipFile(p) as z:
            for info in z.infolist():
                if info.filename.endswith(".jsonl"):
                    logs.append((info.filename, info.file_size, z.read(info).decode("utf-8")))
                elif info.filename.endswith(".jsonl.gz"):
                    logs.append((info.filename, info.file_size, gzip.decompress(z.read(info)).decode("utf-8")))
                elif info.filename.endswith(".pbf"):
                    tiles += 1
                    tile_bytes += info.file_size
    else:
        for f in sorted(p.rglob("*")):
            if f.suffix == ".jsonl":
                logs.append((f.name, f.stat().st_size, f.read_text("utf-8")))
            elif f.name.endswith(".jsonl.gz"):
                logs.append((f.name, f.stat().st_size, gzip.decompress(f.read_bytes()).decode("utf-8")))
            elif f.suffix == ".pbf":
                tiles += 1
                tile_bytes += f.stat().st_size
    return logs, tiles, tile_bytes


def parse(text):
    good, bad = [], 0
    for line in text.splitlines():
        if not line.strip():
            continue
        try:
            good.append(json.loads(line))
        except json.JSONDecodeError:
            bad += 1
    return good, bad


def pct(values, q):
    if not values:
        return None
    values = sorted(values)
    return values[min(len(values) - 1, int(q / 100 * len(values)))]


def fmt(seconds):
    seconds = int(seconds)
    return f"{seconds // 60}:{seconds % 60:02d}"


def report_app_log(app_logs):
    """Crashes, failures and timings from the app log (app-log-*.jsonl)."""
    rows = []
    for name, size, text in app_logs:
        rows += parse(text)[0]
    print("== App log: %d events in %d file(s)" % (len(rows), len(app_logs)))
    by = defaultdict(list)
    for r in rows:
        by[r.get("k")].append(r)
    for crash in by.get("crash", []):
        print("CRASH", crash.get("error"), "(app %s)" % crash.get("app"))
        print("   " + "\n   ".join(crash.get("stack", "").splitlines()[:6]))
    fails = by.get("route_failed", [])
    if fails:
        print("Route requests failed: %d %s" % (len(fails), Counter(str(f.get("reasons")) [:80] for f in fails).most_common(3)))
    routes = by.get("route", [])
    for purpose in sorted({r.get("purpose") for r in routes}):
        ms = [r["ms"] for r in routes if r.get("purpose") == purpose]
        print("Route '%s': %d requests, median %.1f s, slowest %.1f s, offline %d" % (
            purpose, len(ms), statistics.median(ms) / 1000, max(ms) / 1000,
            sum(1 for r in routes if r.get("purpose") == purpose and r.get("router") != "ONLINE")))
    fixes = by.get("fresh_fix", [])
    if fixes:
        ms = [f["ms"] for f in fixes]
        print("Fresh GPS before planning: %d, median %.1f s, slowest %.1f s, none found %d" % (
            len(fixes), statistics.median(ms) / 1000, max(ms) / 1000, sum(1 for f in fixes if not f.get("found"))))
    shown = [r["sinceOpen"] for r in by.get("routes_shown", []) if r.get("sinceOpen") is not None]
    if shown:
        print("Uber Open -> route on screen: median %.1f s, slowest %.1f s" % (statistics.median(shown) / 1000, max(shown) / 1000))
    tracks = by.get("tracks", [])
    if tracks:
        print("Cycle-track check: %s, median %.1f s" % (dict(Counter(t.get("outcome") for t in tracks)),
                                                        statistics.median(t["ms"] for t in tracks) / 1000))
    if by.get("replan"):
        print("Stale-point replans: %d" % len(by["replan"]))
    shownx = [r for r in by.get("cross_here_result", []) if r.get("shown")]
    if by.get("cross_here_check"):
        print("Cross here: %d loops checked, %d shown" % (len(by["cross_here_check"]), len(shownx)))
    for kind in ("http_failed", "tile_failed", "low_memory"):
        if by.get(kind):
            print("%s: %d" % (kind, len(by[kind])))
    print()


def main(path):
    logs, tiles, tile_bytes = load(path)
    app_logs = [entry for entry in logs if entry[0].split("/")[-1].startswith("app-log-")]
    logs = [entry for entry in logs if not entry[0].split("/")[-1].startswith("app-log-")]
    if app_logs:
        report_app_log(app_logs)
    if not logs:
        print("No ride logs found.")
        return
    total_bytes = sum(size for _, size, _ in logs)
    records = []
    broken = 0
    for name, size, text in logs:
        lines, bad = parse(text)
        broken += bad
        records += lines
        print(f"{name}: {len(lines)} lines, {size / 1e6:.2f} MB" + (f", {bad} broken lines" if bad else ""))
    print(f"Map tiles archived: {tiles} ({tile_bytes / 1e6:.1f} MB)")
    sessions = [r for r in records if r.get("k") == "session"]
    if sessions:
        s = sessions[-1]
        print(f"App {s.get('app')} on {s.get('device')} (Android {s.get('android')}), schema {s.get('schema')}")

    legs = defaultdict(list)
    for r in records:
        if "leg" in r:
            legs[r["leg"]].append(r)
    addresses = [r for r in records if r.get("k") == "address_in"]
    print(f"\nAddresses received from other apps: {len(addresses)}")
    print(f"Legs: {len(legs)}\n")

    reasons = Counter()
    all_gaps = 0
    problems = []
    header = f"{'leg':<20} {'kind':<9} {'end':<14} {'time':>6} {'gps/s':>6} {'gaps>5s':>8} {'acc med/p90':>12} {'pip':>6} {'bg':>6} {'routes':>6} {'offroute':>8}"
    print(header)
    print("-" * len(header))
    for leg_id, rows in legs.items():
        rows.sort(key=lambda r: r["t"])
        start = next((r for r in rows if r["k"] == "leg_start"), None)
        end = next((r for r in rows if r["k"] == "leg_end"), None)
        reason = end.get("reason") + (f"/{end['by']}" if end and end.get("by") else "") if end else "OPEN"
        reasons[end.get("reason") if end else "open"] += 1
        practice = bool(start and start.get("practice"))
        t0 = rows[0]["t"]
        t1 = rows[-1]["t"]
        duration = (t1 - t0) / 1000
        gps = [r for r in rows if r["k"] == "gps"]
        times = [r.get("fix", r["t"]) for r in gps]
        intervals = [(b - a) / 1000 for a, b in zip(times, times[1:])]
        gaps = [i for i in intervals if i > 5]
        all_gaps += len(gaps)
        rate = len(gps) / duration if duration > 0 else 0
        acc = [r["acc"] for r in gps if "acc" in r]
        acc_text = f"{statistics.median(acc):.0f}/{pct(acc, 90):.0f} m" if acc else "-"
        # Time in picture-in-picture and in the background, from the app-state events.
        state, since, pip, bg = "foreground", t0, 0.0, 0.0
        for r in rows:
            if r["k"] == "event" and r.get("name") == "app":
                new = r.get("state")
                if state == "pip_on":
                    pip += (r["t"] - since) / 1000
                if state == "background":
                    bg += (r["t"] - since) / 1000
                if new in ("pip_on", "pip_off", "background", "foreground"):
                    state = "foreground" if new == "pip_off" else new
                    since = r["t"]
        if state == "pip_on":
            pip += (t1 - since) / 1000
        if state == "background":
            bg += (t1 - since) / 1000
        routes = sum(len(r.get("new", [])) for r in rows if r["k"] == "routes")
        offroute = sum(1 for r in rows if r["k"] == "event" and r.get("name") == "off_route")
        kind = "practice" if practice else (start.get("source", "?") if start else "?")
        print(f"{leg_id:<20} {kind:<9} {reason:<14} {fmt(duration):>6} {rate:>6.2f} {len(gaps):>8} {acc_text:>12} {fmt(pip):>6} {fmt(bg):>6} {routes:>6} {offroute:>8}")

        if not practice:
            if duration > 60 and rate < 0.8:
                problems.append(f"{leg_id}: only {rate:.2f} GPS fixes per second")
            if gaps:
                problems.append(f"{leg_id}: {len(gaps)} GPS gaps over 5 s (longest {max(gaps):.0f} s)")
            if acc and statistics.median(acc) > 10:
                problems.append(f"{leg_id}: median accuracy {statistics.median(acc):.0f} m (precise location off?)")
            if not gps:
                problems.append(f"{leg_id}: no GPS recorded at all")
        if not end:
            problems.append(f"{leg_id}: never ended (app killed?)")

    print(f"\nEnd reasons: {dict(reasons)}")
    days = len(logs)
    print(f"Size: {total_bytes / 1e6:.1f} MB logs over {days} day file(s), {tile_bytes / 1e6:.1f} MB tiles")
    if broken:
        problems.append(f"{broken} broken lines (normal only after a crash)")
    print("\nProblems:" if problems else "\nNo problems found.")
    for p in problems:
        print(" - " + p)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(1)
    main(sys.argv[1])
