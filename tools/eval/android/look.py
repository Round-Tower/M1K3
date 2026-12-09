#!/usr/bin/env python3
"""One picture through Big's LiteRT file on a phone, timed and weighed.

    ./look.py --device <serial>                       # the stock picture, CPU and GPU,
                                                      # three cells each
    ./look.py --device <serial> --backends gpu --picture my.jpg --ask "What colour is it?"

Each cell is one launch of the app's look probe (`LookProbeRequest` in the app): it loads Big's
LiteRT file on one backend, asks its question twice, and writes how long the load, each first
word and each whole answer took, and what the app weighed once it had answered. Three cells a
backend tell the costs apart: a look, wired like the app (the model loads for text alone, and the
first look loads it again with the encoders); the encoders loaded with the model but no picture
shown; and no encoders at all. The app's weight is read AFTER the answers: the weights are paged
in as they are used, so the weight straight after a load says little (the emulator read less for
a load with the encoders than for one without).

It passes the same door as an eval run (`EvalAccess`): on the build a person carries, the picture
goes into the app's own outside eval folder and the app deletes it as soon as it has read it.
Everything is taken off the phone afterwards. Leave the phone alone while it runs: a cell behind
another app runs on the small cores (the table says how many looks found it in front).

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file). It leans on run.py for adb, the transport and the phone's readings.
Context: Kev, 2026-12-07: "let's do lookthrough on LiteRT". Whether LiteRT loads its encoders
always or only for a look turns on what they cost on the Pixel.
Confidence: 0.7 (the command shapes and the table are tested; run on an emulator's CPU, on no
phone yet).

Review: Kev + claude-fable-5.2, 2026-12-09 — run on Kev's Pixel 9a (GPU twice, CPU once): on the
GPU the encoders cost a text answer 500-635 MB and about 1.5 s to its first word, so the app now
loads them at the first look. The table follows the probe: every cell asks twice ("asked again":
first word, whole answer), and a first look says what its second load took (`first_looks`).
The weight is now read after both answers. Confidence 0.7: tested; the new columns have not been
read off a phone yet.
"""

import argparse
import json
import shlex
import shutil
import sys
import tempfile
import time
from collections import namedtuple
from pathlib import Path

import look_shapes
import run

Paths = namedtuple("Paths", "picture result")
Cell = namedtuple("Cell", "name media show")
CELLS = (
    Cell("a look", True, True),
    Cell("encoders, no picture", True, False),
    Cell("no encoders", False, False),
)
KINDS = {".jpg", ".jpeg", ".png", ".wav", ".mp3", ".flac"}
DEVICE_TMP = "/data/local/tmp/m1k3_look"
CELL_TIMEOUT_S = 240
POLL_S = 1  # a cell on a phone is a few seconds: run.py's three would see it once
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


def may_fail(step):
    """Opening the folder to the app may be refused when the app already owns it; it reads its own."""
    return step[:3] == ["shell", "chmod", "777"]


def tally(front, cpuset, result_written):
    """A look counts while the probe is still answering: after it has written, its screen is closed."""
    run.tally_front(front, cpuset, in_flight=None if result_written else "look")


def cell_name(result):
    for cell in CELLS:
        if (cell.media, cell.show) == (bool(result.get("media")), bool(result.get("show", result.get("media")))):
            return cell.name
    return "?"


def launch_args(p, backend, media, ask, show=True):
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
    elif not show:
        args += ["--ez", "m1k3.eval.look.show", "false"]
    if ask:
        # adb joins its arguments with spaces and the phone's shell parses the line again.
        args += ["--es", "m1k3.eval.look.ask", shlex.quote(ask)]
    return args


def saw_the_shapes(said):
    """The stock picture counts as seen when two of its three shapes are named."""
    words = (said or "").lower()
    return sum(shape in words for shape in SHAPES) >= 2


def costs(results):
    """Per backend, from the app's weight AFTER each cell's answer: what having the encoders loaded
    adds to a text answer, what a look adds on top, and what the encoders add to the load time."""
    out = {}
    for backend in ("cpu", "gpu"):
        after = {cell_name(r): r for r in results if r.get("backend") == backend and r.get("pssAfterKb")}
        look_cell, unused, bare = after.get("a look"), after.get("encoders, no picture"), after.get("no encoders")
        if not unused:
            continue
        cost = {}
        if bare:
            cost["encodersKb"] = unused["pssAfterKb"] - bare["pssAfterKb"]
            cost["loadMs"] = unused["loadMs"] - bare["loadMs"]
        if look_cell:
            cost["lookKb"] = look_cell["pssAfterKb"] - unused["pssAfterKb"]
        out[backend] = dict(sorted(cost.items(), key=lambda kv: ("encodersKb", "lookKb", "loadMs").index(kv[0])))
    return out


def _seconds(ms):
    return "—" if ms is None else f"{ms / 1000:.1f} s"


def _mb(kb):
    return "—" if not kb else f"{round(kb / 1024):,} MB"


def _again(r):
    """The second ask of a cell: its first word, then its whole answer."""
    if r.get("againFirstMs") is None or r.get("againTotalMs") is None:
        return "—"
    return f"{_seconds(r['againFirstMs'])}, {_seconds(r['againTotalMs'])}"


def first_looks(results):
    """One line for each first look that loaded the model again for its encoders, as the app does."""
    lines = []
    for r in results:
        if cell_name(r) != "a look" or r.get("reloadMs") is None or r.get("firstMs") is None:
            continue
        line = (f"{r.get('backend')}: the first look loaded the model again with its encoders "
                f"({_seconds(r['reloadMs'])} of its {_seconds(r['firstMs'])} to a first word)")
        if r.get("againFirstMs") is not None:
            line += f"; the look after it began at {_seconds(r['againFirstMs'])}"
        lines.append(line + ".")
    return lines


def table(results):
    lines = [
        "| backend | cell | load | first word | whole answer | asked again | app after | in front |",
        "|---|---|---|---|---|---|---|---|",
    ]
    notes = []
    for r in results:
        cell = cell_name(r)
        lines.append(
            f"| {r.get('backend')} | {cell} | {_seconds(r.get('loadMs'))} | {_seconds(r.get('firstMs'))} | {_seconds(r.get('totalMs'))} "
            f"| {_again(r)} | {_mb(r.get('pssAfterKb'))} | {r.get('inFront') or '—'} |"
        )
        if r.get("missing"):
            notes.append(f"{r.get('backend')} {cell}: no result came back")
        elif r.get("error"):
            notes.append(f"{r.get('backend')} {cell}: {r['error']}")
    return lines + ([""] + notes if notes else [])


def run_cell(serial, transport, p, local_picture, backend, cell, ask):
    run.stop_app(serial)
    run.adb(serial, *transport.shell("rm", "-f", p.result), check=False)
    # The app deletes the picture once it has read it, so every cell puts it back.
    for step in push_steps(transport, local_picture, p.picture):
        run.adb(serial, *step, check=not may_fail(step))
    run.adb(serial, *launch_args(p, backend, cell.media, ask, show=cell.show))
    front = run.new_front_tally()
    deadline = time.time() + CELL_TIMEOUT_S
    text = ""
    while time.time() < deadline:
        time.sleep(POLL_S)
        # Where the app is BEFORE whether it has written: the other order counts a look at a
        # probe that has finished and closed its screen.
        pid = run.device_pid(serial)
        cpuset = run.app_cpuset(serial, pid) if pid else None
        written = run.device_file_exists(serial, transport, p.result)
        tally(front, cpuset, result_written=written)
        if written:
            text = run.pull_text(serial, transport, p.result)
            break
        if not pid:
            break
    run.stop_app(serial)
    try:
        result = json.loads(text)
    except ValueError:
        result = {"backend": backend, "media": cell.media, "show": cell.show, "missing": True}
    checks = front["placeChecks"]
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
    parser.add_argument("--look-only", action="store_true", help="only the look itself: skip the two cells that weigh the encoders")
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
            for cell in CELLS[:1] if args.look_only else CELLS:
                print(f"{backend}: {cell.name} ...", file=sys.stderr, flush=True)
                results.append(run_cell(args.device, transport, p, args.picture, backend, cell, args.ask))
    finally:
        run.stop_app(args.device)
        if stay_awake_was.isdigit():
            run.adb(args.device, "shell", "settings", "put", "global", "stay_on_while_plugged_in", stay_awake_was, check=False)
        sweep(args.device, transport, p)
        if stock:
            shutil.rmtree(Path(args.picture).parent, ignore_errors=True)

    if args.out:
        Path(args.out).mkdir(parents=True, exist_ok=True)
        (Path(args.out) / "results.json").write_text(json.dumps(results, indent=2))
    print("\n".join(table(results)))
    for line in first_looks(results):
        print(f"\n{line}")
    for backend, cost in costs(results).items():
        said = []
        if "encodersKb" in cost:
            said.append(f"having the encoders loaded adds {cost['encodersKb'] // 1024:,} MB to a text answer and {cost['loadMs'] / 1000:.1f} s to the load")
        if "lookKb" in cost:
            said.append(f"a look adds {cost['lookKb'] // 1024:,} MB on top")
        print(f"\n{backend}: " + "; ".join(said) + ".")
    stock = stock and not args.ask
    for r in results:
        if cell_name(r) == "a look" and r.get("said") is not None:
            seen = f" [{'saw the shapes' if saw_the_shapes(r['said']) else 'DID NOT NAME THE SHAPES'}]" if stock else ""
            print(f"\n{r['backend']} said{seen}: {r['said']}")
    return 0 if all(not r.get("missing") and not r.get("error") for r in results) else 1


if __name__ == "__main__":
    sys.exit(main())
