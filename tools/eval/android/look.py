#!/usr/bin/env python3
"""One picture through Big's LiteRT file on a phone, timed and weighed.

    ./look.py --device <serial>                       # the stock picture, CPU and GPU,
                                                      # each with and without the encoders
    ./look.py --device <serial> --backends gpu --picture my.jpg --ask "What colour is it?"

Each cell is one launch of the app's look probe (`LookProbeRequest` in the app): it loads Big's
LiteRT file on one backend, shows it the picture, and writes how long the load, the first word
and the whole answer took, and what the app weighed. The "text only" cells load the same file
WITHOUT its picture and sound encoders, so the encoders' cost is the difference.

It passes the same door as an eval run (`EvalAccess`): on the build a person carries, the picture
goes into the app's own outside eval folder and the app deletes it as soon as it has read it.
Everything is taken off the phone afterwards. Leave the phone alone while it runs: a cell behind
another app runs on the small cores (the table says how many looks found it in front).

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file). It leans on run.py for adb, the transport and the phone's readings.
Context: Kev, 2026-12-07: "let's do lookthrough on LiteRT". Whether LiteRT loads its encoders
always or only for a look turns on what they cost on the Pixel.
Confidence: 0.7 (the command shapes and the table are tested; the first numbers are the Pixel's).
"""

import argparse
import json
import shlex
import sys
import tempfile
import time
from collections import namedtuple
from pathlib import Path

import look_shapes
import run

Paths = namedtuple("Paths", "picture result")
KINDS = {".jpg", ".jpeg", ".png", ".wav", ".mp3", ".flac"}
DEVICE_TMP = "/data/local/tmp/m1k3_look"
CELL_TIMEOUT_S = 240
SHAPES = ("circle", "square", "triangle")


def paths(transport, local_name):
    """Where the picture and the result sit on the phone: beside the eval's own files."""
    suffix = Path(local_name).suffix.lower()
    if suffix not in KINDS:
        raise ValueError(f"'{local_name}' is not a picture or a sound the app takes ({', '.join(sorted(KINDS))})")
    base = transport.results_path.rsplit("/", 1)[0]
    return Paths(f"{base}/m1k3_look{suffix}", f"{base}/m1k3_look_result.json")


def push_steps(transport, local_path, device_path):
    """The adb argument lists, in order, that put the picture where the app's door looks."""
    if transport.kind == "run-as":
        return [
            ["push", local_path, DEVICE_TMP],
            ["shell", "run-as", run.PACKAGE, "cp", DEVICE_TMP, device_path],
        ]
    return [
        ["shell", "mkdir", "-p", run.OUTSIDE_EVAL_DIR],
        ["shell", "chmod", "777", run.OUTSIDE_EVAL_DIR],
        ["push", local_path, device_path],
        ["shell", "chmod", "666", device_path],
    ]


def launch_args(p, backend, media, ask):
    if backend not in ("cpu", "gpu"):
        raise ValueError(f"unknown backend '{backend}'")
    args = [
        "shell", "am", "start", "-n", run.ACTIVITY,
        "--es", "m1k3.eval.look", p.picture,
        "--es", "m1k3.eval.out", p.result,
        "--es", "m1k3.eval.look.backend", backend,
    ]
    if not media:
        args += ["--ez", "m1k3.eval.look.media", "false"]
    if ask:
        # adb joins its arguments with spaces and the phone's shell parses the line again.
        args += ["--es", "m1k3.eval.look.ask", shlex.quote(ask)]
    return args


def saw_the_shapes(said):
    """The stock picture counts as seen when two of its three shapes are named."""
    words = (said or "").lower()
    return sum(shape in words for shape in SHAPES) >= 2


def encoders_cost(results):
    """Per backend: what loading with the encoders adds to the load time and to the app's weight."""
    cost = {}
    for backend in ("cpu", "gpu"):
        pair = {r.get("media"): r for r in results if r.get("backend") == backend and r.get("pssLoadedKb") and r.get("loadMs") is not None}
        if True in pair and False in pair:
            cost[backend] = {
                "loadMs": pair[True]["loadMs"] - pair[False]["loadMs"],
                "pssLoadedKb": pair[True]["pssLoadedKb"] - pair[False]["pssLoadedKb"],
            }
    return cost


def _seconds(ms):
    return "—" if ms is None else f"{ms / 1000:.1f} s"


def _mb(kb):
    return "—" if not kb else f"{round(kb / 1024):,} MB"


def table(results):
    lines = [
        "| backend | cell | load | first word | whole answer | loaded | after | peak seen | in front |",
        "|---|---|---|---|---|---|---|---|---|",
    ]
    notes = []
    for r in results:
        cell = "picture" if r.get("media") else "text only"
        lines.append(
            f"| {r.get('backend')} | {cell} | {_seconds(r.get('loadMs'))} | {_seconds(r.get('firstMs'))} | {_seconds(r.get('totalMs'))} "
            f"| {_mb(r.get('pssLoadedKb'))} | {_mb(r.get('pssAfterKb'))} | {_mb(r.get('peakPssKb'))} | {r.get('inFront') or '—'} |"
        )
        if r.get("missing"):
            notes.append(f"{r.get('backend')} {cell}: no result came back")
        elif r.get("error"):
            notes.append(f"{r.get('backend')} {cell}: {r['error']}")
    return lines + ([""] + notes if notes else [])


def run_cell(serial, transport, p, local_picture, backend, media, ask):
    run.stop_app(serial)
    run.adb(serial, *transport.shell("rm", "-f", p.result), check=False)
    # The app deletes the picture once it has read it, so every cell puts it back.
    for step in push_steps(transport, local_picture, p.picture):
        run.adb(serial, *step)
    run.adb(serial, *launch_args(p, backend, media, ask))
    front = run.new_front_tally()
    peak = 0
    deadline = time.time() + CELL_TIMEOUT_S
    text = ""
    while time.time() < deadline:
        time.sleep(run.POLL_INTERVAL_S)
        pid = run.device_pid(serial)
        if pid:
            run.tally_front(front, run.app_cpuset(serial, pid), in_flight="look")
            peak = max(peak, run.app_memory_kb(serial) or 0)
        if run.device_file_exists(serial, transport, p.result):
            text = run.pull_text(serial, transport, p.result)
            break
        if not pid:
            break
    run.stop_app(serial)
    try:
        result = json.loads(text)
    except ValueError:
        result = {"backend": backend, "media": media, "missing": True}
    checks = front["placeChecks"]
    result["peakPssKb"] = peak or None
    result["inFront"] = f"{checks - front['behindChecks']} of {checks}" if checks else None
    return result


def sweep(serial, transport, p):
    """Takes the picture and the result off the phone: nothing is left for a later launch to run."""
    run.adb(serial, *transport.shell("rm", "-f", p.picture, p.result), check=False)
    run.adb(serial, "shell", "rm", "-f", DEVICE_TMP, check=False)
    if transport.kind == "outside":
        run.adb(serial, "shell", "rmdir", run.OUTSIDE_EVAL_DIR, check=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--device", required=True)
    parser.add_argument("--picture", default=None, help="a picture or sound; the stock shapes (look_shapes.py) when left out")
    parser.add_argument("--backends", default="cpu,gpu", help="comma list: cpu,gpu")
    parser.add_argument("--ask", default=None, help="the question; the app's stock one when left out")
    parser.add_argument("--no-text-only", action="store_true", help="skip the cells that load without the encoders")
    parser.add_argument("--out", default=None, help="a folder for results.json")
    args = parser.parse_args()

    backends = [b for b in args.backends.split(",") if b]
    stock = args.picture is None
    if stock:
        args.picture = str(Path(tempfile.mkdtemp(prefix="m1k3-look-")) / "shapes.png")
        Path(args.picture).write_bytes(look_shapes.png())
    transport = run.detect_transport(args.device)
    p = paths(transport, args.picture)
    stay_awake_was = run.adb(args.device, "shell", "settings", "get", "global", "stay_on_while_plugged_in", check=False).stdout.strip()
    results = []
    try:
        run.adb(args.device, "shell", "settings", "put", "global", "stay_on_while_plugged_in", "3", check=False)
        run.adb(args.device, "shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
        run.adb(args.device, "shell", "wm", "dismiss-keyguard", check=False)
        for backend in backends:
            for media in ([True] if args.no_text_only else [True, False]):
                print(f"{backend} {'picture' if media else 'text only'} ...", file=sys.stderr, flush=True)
                results.append(run_cell(args.device, transport, p, args.picture, backend, media, args.ask))
    finally:
        run.stop_app(args.device)
        if stay_awake_was.isdigit():
            run.adb(args.device, "shell", "settings", "put", "global", "stay_on_while_plugged_in", stay_awake_was, check=False)
        sweep(args.device, transport, p)

    if args.out:
        Path(args.out).mkdir(parents=True, exist_ok=True)
        (Path(args.out) / "results.json").write_text(json.dumps(results, indent=2))
    print("\n".join(table(results)))
    for backend, cost in encoders_cost(results).items():
        print(f"\n{backend}: the encoders add {_seconds(cost['loadMs'])} to the load and {_mb(cost['pssLoadedKb'])} to the app.")
    stock = stock and not args.ask
    for r in results:
        if r.get("media") and r.get("said") is not None:
            seen = f" [{'saw the shapes' if saw_the_shapes(r['said']) else 'DID NOT NAME THE SHAPES'}]" if stock else ""
            print(f"\n{r['backend']} said{seen}: {r['said']}")
    return 0 if all(not r.get("missing") and not r.get("error") for r in results) else 1


if __name__ == "__main__":
    sys.exit(main())
