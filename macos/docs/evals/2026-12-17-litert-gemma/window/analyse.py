"""Window A/B (2026-12-17): per arm, the scorecard (passes, latency, own peaks) and the app's `litert send` log
lines (prefill time, decode rate, KV), pulled from the unified log by the arm's own time span.
Usage: python3.12 -I analyse.py   (from this folder; writes <arm>.litert.log beside each JSON)."""

import json
import re
import statistics
import subprocess
from datetime import datetime, timedelta
from pathlib import Path

HERE = Path(__file__).resolve().parent
ARMS = ["lil-litert-e4b-w16k-c1", "lil-litert-e4b-w32k-d1", "lil-litert-e4b-w32k-d2", "lil-litert-e4b-w16k-c2"]
SEND = re.compile(
    r"^(\S+ \S+) .*M1K3\[(\d+):.*litert send (full|append) chars=(\d+)/(\d+) kv=(-?\d+) mirror=(\d+) generated=(\d+) "
    r".*window=(\d+) openMs=(\d+) firstMs=(-?\d+) sendMs=(\d+) pieces=(\d+)"
)


def passed(score: dict) -> bool:
    return not any(c.get("outcome") == "fail" for c in score.get("checks", []))


def span(arm: str) -> tuple[datetime, datetime] | None:
    """Start: the arm's .log birth time; end: its JSON's mtime. A minute of slack either side."""
    log, js = HERE / f"{arm}.log", HERE / f"{arm}.json"
    if not (log.exists() and js.exists()):
        return None
    start = datetime.fromtimestamp(log.stat().st_birthtime) - timedelta(minutes=1)
    end = datetime.fromtimestamp(js.stat().st_mtime) + timedelta(minutes=1)
    return start, end


def sends(arm: str) -> list[dict]:
    cache = HERE / f"{arm}.litert.log"
    if not cache.exists():
        s = span(arm)
        if s is None:
            return []
        out = subprocess.run(
            ["/usr/bin/log", "show", "--style", "compact", "--start", s[0].strftime("%Y-%m-%d %H:%M:%S"),
             "--end", s[1].strftime("%Y-%m-%d %H:%M:%S"), "--predicate",
             'subsystem == "app.m1k3" AND (category == "litert" OR category == "responder")'],
            capture_output=True, text=True, check=False,
        ).stdout
        cache.write_text(out)
    rows = []
    for line in cache.read_text().splitlines():
        m = SEND.match(line)
        if m:
            k = ["ts", "pid", "mode", "sent", "render", "kv", "mirror", "gen", "window", "openMs", "firstMs", "sendMs", "pieces"]
            r = dict(zip(k, m.groups()))
            rows.append({x: (r[x] if x in ("ts", "mode") else int(r[x])) for x in k})
    # One app process per arm: keep the pid with the most sends (a stray earlier launch would otherwise mix in).
    if rows:
        top = statistics.mode([r["pid"] for r in rows])
        rows = [r for r in rows if r["pid"] == top]
    return rows


def failures(arm: str) -> dict:
    """Sends that never reached the log line: the agent's fallback, a failed stream, a 3 s purge stall; and the
    engine's own window (LiteRT logs target_number when it sizes the KV)."""
    text = (HERE / f"{arm}.litert.log").read_text() if (HERE / f"{arm}.litert.log").exists() else ""
    stdout = (HERE / f"{arm}.log").read_text(errors="replace") if (HERE / f"{arm}.log").exists() else ""
    targets = sorted(set(re.findall(r"target_number=(\d+)", stdout)))
    return {
        "agentThrew": text.count("agent threw"), "agentEmpty": text.count("agent returned empty"),
        "streamFailed": text.count("litert streaming failed"), "stillHeld": text.count("still held"),
        "engineWindow": ",".join(targets) or "?",
    }


def load(arm: str) -> str:
    """Other sessions' CPU during the arm (watch.zsh, every 30 s): mean summed % of processes over 20% CPU that
    aren't the eval app, and the share of samples above 100%."""
    sp = span(arm)
    if sp is None or not (HERE / "watch.log").exists():
        return "load ?"
    day = sp[0].date()
    tot = []
    for line in (HERE / "watch.log").read_text().splitlines():
        m = re.match(r"(\d\d:\d\d:\d\d) .*heavy=\[(.*)\]", line)
        if not m:
            continue
        t = datetime.combine(day, datetime.strptime(m.group(1), "%H:%M:%S").time())
        if t < sp[0]:
            t += timedelta(days=1)  # past midnight
        if sp[0] + timedelta(minutes=1) <= t <= sp[1] - timedelta(minutes=1):
            tot.append(sum(float(x) for x in re.findall(r"@([\d.]+)", m.group(2))))
    if not tot:
        return "load ?"
    return f"other CPU mean {statistics.mean(tot):.0f}%, >100% in {sum(x > 100 for x in tot)}/{len(tot)} samples"


def med(xs):
    xs = [x for x in xs if x is not None]
    return statistics.median(xs) if xs else float("nan")


def main() -> None:
    print(f"{'arm':26} {'win':>6} {'pass':>7} {'med s':>6} {'own fp':>7} {'own rs':>7} | {'sends':>5} {'prefill s':>9} "
          f"{'decode/s':>8} {'pre t/s':>7} {'open ms':>7} {'kv max':>6} {'kv med':>6}  checks")
    for arm in ARMS:
        js = HERE / f"{arm}.json"
        if not js.exists():
            print(f"{arm:26} (not run yet)")
            continue
        d = json.loads(js.read_text())
        run = d["runs"][0]
        sc = run["scores"]
        pm = run["processMemory"]
        win = d["driver"]["env"].get("M1K3_SELFTEST_CHATEVAL_LITERT_WINDOW", "32000*")
        rows = sends(arm)
        dec = [(r["pieces"] - 1) / ((r["sendMs"] - r["firstMs"]) / 1000) for r in rows
               if r["pieces"] >= 20 and r["firstMs"] >= 0 and r["sendMs"] > r["firstMs"]]
        # Prefill rate on full sends: the KV after a full send is prompt + generated + 2 (the turn close), and
        # a streamed piece is one token here (pieces/s matches the standalone sweep), so prompt ≈ kv - 2 - pieces.
        pre = [(r["kv"] - 2 - r["pieces"]) / (r["firstMs"] / 1000) for r in rows
               if r["mode"] == "full" and r["firstMs"] > 0 and r["kv"] > r["pieces"] + 2]
        f = failures(arm)
        print(f"{arm:26} {win:>6} {sum(map(passed, sc)):>3}/{len(sc):<3} {med([s['latencyMS'] for s in sc]) / 1000:>6.2f} "
              f"{pm['peakFootprintMB'] - pm['footprintAtStartMB']:>7,} {pm['peakResidentMB'] - pm['residentAtStartMB']:>7,} | "
              f"{len(rows):>5} {med([r['firstMs'] for r in rows if r['firstMs'] >= 0]) / 1000:>9.2f} {med(dec):>8.1f} "
              f"{med(pre):>7.0f} {med([r['openMs'] for r in rows]):>7.0f} {max((r['kv'] for r in rows), default=0):>6} {med([r['kv'] for r in rows]):>6.0f}  {f}  {load(arm)}")
        windows = {r["window"] for r in rows}
        if rows and windows != {int(win.rstrip('*'))}:
            print(f"  ! log windows {windows} differ from the driver's {win}")
    print("* unset: the app's default, LiteRTWindow.max")


if __name__ == "__main__":
    main()
