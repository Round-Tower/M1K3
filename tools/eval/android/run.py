#!/usr/bin/env python3
"""Drive the M1K3-for-Android eval harness over adb, one matrix cell per launch.

    ./run.py --device 59021JEBF12282 \
        --models qwen35_0b8,qwen35_2b \
        --thinking off,on \
        --variants armv8.6_1,armv9.0_1 \
        --fixtures 'fixtures/*.json' \
        --out runs/2026-08-22

Each cell = one (model, thinking, cpu-variant) combination = one fresh
`am force-stop` + `am start` of MainActivity with `m1k3.eval.*` extras (see
`composeApp/.../eval/EvalHarness.kt`). A fresh process per cell matters for
two reasons: `ma_core`'s CPU-backend load is once-per-process (so the
cpu-variant override needs a clean slate to mean anything), and the
`SELECTED_M1K3_TIER` preference is only read when a fresh
`ChatScreenViewModel` is constructed.

Waits for EITHER the results file to appear on-device OR the app process to
exit (never a fixed sleep) — a crashed run leaves no file and a dead
process, which is recorded as its own cell status rather than silently
hanging or silently passing.

stdlib only, no deps beyond `adb` on PATH.

Signed: Kev + claude-fable-5, 2026-08-22, Confidence 0.7 (the launch
contract and JSON shapes are pinned by the Kotlin-side tests; the actual
device timing/behaviour — how long a cell really takes, whether force-stop
is enough to reset ma_core's once-per-process backend load — is
verify-by-run, not yet run against real hardware by this script itself).
Prior: Unknown.

Review: Kev + claude-fable-5.2, 2026-12-07 — a second way to reach the app's
files (`Transport`), because the R8 `optimized` build is not debuggable and has
no `run-as`: its fixtures and results live in the app's own outside eval folder,
which adb's shell can write and other apps cannot (the app refuses an eval whose
files are anywhere else: EvalAccess.kt). Also: `am stop-app` where the phone has
it (it does not put the package in the stopped state, which matters when the app
is the phone's home screen), the stay-awake setting is restored in a real
`finally`, and the pushed files are removed when the run ends. Run on a Pixel 9a
(Android 17) the same day; the run-as path was not re-run. Confidence 0.7.

Review: Kev + claude-fable-5.2, 2026-12-07 (afternoon) — every poll, the cell loop reads where
the app is (its cpuset) before it reads the report, and counts the look when the report names a
question in flight (`parse_cpuset`, `tally_front`). A run on the Pixel 9a sat behind another app
and answered five times slower; nothing recorded why. The first version counted every look and
flagged a clean run on the emulator: the look after the last answer finds the app behind,
because it has closed its own screen. Tested in test_run.py; on the emulator a clean run read
10 looks with none behind and one with Home pressed read 7 of 10. Not seen on the Pixel in
front: the reading there was only ever "background". Confidence 0.7.

Review: Kev + claude-opus-5.5, 2026-12-17 — `--fixtures read-blind` loads the Mac's read set, converted
by read_blind.py where it lives (no second copy). Confidence 0.8.
"""

import argparse
import glob
import json
import re
import subprocess
import sys
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

import answers
import read_blind

PACKAGE = "app.m1k3"
ACTIVITY = f"{PACKAGE}/.ai.assistant.MainActivity"
DEVICE_TMP_FIXTURES_PATH = "/data/local/tmp/m1k3_eval_fixtures.json"
FIXTURES_NAME = "m1k3_eval_fixtures.json"
RESULTS_NAME = "m1k3_eval_results.json"
# Mirrors EvalAccess.FOLDER (Kotlin): the only place a non-debuggable developer build reads an eval from.
OUTSIDE_EVAL_DIR = f"/storage/emulated/0/Android/data/{PACKAGE}/files/eval"


class Transport:
    """How the driver reaches the app's files on the phone.

    `run-as`: a debuggable build. Files sit in the app's private folder and
    every command runs as the app.

    `outside`: a developer build that is not debuggable (the R8 `optimized`
    one). Files sit in the app's own outside eval folder. adb's shell creates
    them, so they belong to the shell user: the folder and the fixtures file
    are opened to "others" so the app can use them. No other app can reach
    that folder, whatever its mode.
    """

    def __init__(self, kind):
        if kind not in ("run-as", "outside"):
            raise ValueError(f"unknown transport '{kind}'")
        self.kind = kind
        base = f"/data/data/{PACKAGE}/files" if kind == "run-as" else OUTSIDE_EVAL_DIR
        self.fixtures_path = f"{base}/{FIXTURES_NAME}"
        self.results_path = f"{base}/{RESULTS_NAME}"

    def shell(self, *command):
        """The adb arguments that run `command` where the files are."""
        prefix = ["shell", "run-as", PACKAGE] if self.kind == "run-as" else ["shell"]
        return prefix + list(command)

    def cat(self, path):
        prefix = ["exec-out", "run-as", PACKAGE] if self.kind == "run-as" else ["exec-out"]
        return prefix + ["cat", path]

    def push_steps(self, local_path):
        """The adb argument lists, in order, that put the fixtures file in place."""
        if self.kind == "run-as":
            return [
                ["push", local_path, DEVICE_TMP_FIXTURES_PATH],
                ["shell", "run-as", PACKAGE, "cp", DEVICE_TMP_FIXTURES_PATH, self.fixtures_path],
            ]
        return [
            ["shell", "mkdir", "-p", OUTSIDE_EVAL_DIR],
            ["shell", "chmod", "777", OUTSIDE_EVAL_DIR],
            ["push", local_path, self.fixtures_path],
            ["shell", "chmod", "666", self.fixtures_path],
        ]


def detect_transport(serial):
    """`run-as` when the installed build allows it, the outside folder when it does not."""
    probe = adb(serial, "shell", "run-as", PACKAGE, "true", check=False)
    return Transport("run-as" if probe.returncode == 0 else "outside")


def stop_app(serial):
    """Ends the app's processes. `stop-app` (Android 15+) leaves alarms, jobs and the
    package's started state alone; `force-stop` is the fallback."""
    gentle = adb(serial, "shell", "am", "stop-app", PACKAGE, check=False)
    if gentle.returncode != 0 or "Unknown command" in (gentle.stdout + gentle.stderr):
        adb(serial, "shell", "am", "force-stop", PACKAGE, check=False)

# Mirrors ma_core.cpp's kAndroidCpuBackendVariants — see that file's own
# comment for why armv8.6_1 is tried first in production (the Pixel 9a
# SVE2 broken-logits bug this harness exists to reproduce as a fixture).
VARIANT_FILENAMES = {
    "armv8.0_1": "libggml-cpu-android_armv8.0_1.so",
    "armv8.2_1": "libggml-cpu-android_armv8.2_1.so",
    "armv8.2_2": "libggml-cpu-android_armv8.2_2.so",
    "armv8.6_1": "libggml-cpu-android_armv8.6_1.so",
    "armv9.0_1": "libggml-cpu-android_armv9.0_1.so",
    "armv9.2_1": "libggml-cpu-android_armv9.2_1.so",
    "armv9.2_2": "libggml-cpu-android_armv9.2_2.so",
}

# Mirrors EvalModelKey (Kotlin) — the m1k3.eval.model extra's accepted values.
MODEL_KEYS = {"qwen35_0b8", "qwen35_2b", "gemma4_e2b", "gemma4_e2b_litert_cpu", "gemma4_e2b_litert_gpu"}

DEFAULT_CELL_TIMEOUT_S = 20 * 60
POLL_INTERVAL_S = 3
# A single fixture with no progress for this long is treated as a native hang
# (an uncancellable llama_decode — see EvalRunReport.inProgress): the process
# is killed and the cell resumes past it. Big's cold model load is exempted by
# only starting the clock once the first fixture is in-flight.
FIXTURE_STALL_S = 240
MAX_LAUNCHES_PER_CELL = 40


def adb(serial, *args, check=True, capture=True):
    cmd = ["adb", "-s", serial] + list(args)
    result = subprocess.run(cmd, capture_output=capture, text=True)
    if check and result.returncode != 0:
        raise RuntimeError(f"{' '.join(cmd)} failed (exit {result.returncode}): {result.stderr.strip()}")
    return result


# A fixture id travels to the phone inside `adb shell am start ...`, which the phone's shell
# parses: an id with a space, a quote or a `;` would break the command or run as one.
FIXTURE_ID = re.compile(r"[A-Za-z0-9._-]+")


def is_safe_id(value):
    return isinstance(value, str) and FIXTURE_ID.fullmatch(value) is not None


def known_id(value, all_ids):
    """An id read back from the phone's report, or None when it is not one of this run's own."""
    return value if value in all_ids else None


FIXTURES_DIR = Path(__file__).resolve().parent / "fixtures"
HELD_SUFFIX = "-held.json"
TUNING_SUFFIX = "-tuning.json"
STANDING = "standing"


def fixture_files(patterns, fixtures_dir=FIXTURES_DIR, note=print, held=False):
    """The fixture files a run was asked for, in order, each once.

    `standing` is the regression set: every file in fixtures/ but the held-out and the tuning ones,
    so a new fixture file joins it by being there.

    A held-out file (`*-held.json`) runs only with `--held`: its items are scored on a half nobody
    has read, and `'fixtures/*.json'` once swept it into a run whose scorecard printed what they
    expect. Without the flag it is left out and the run says so, whether a wildcard reached it here
    or the shell expanded one before this saw it. A file that is named and is not there stops the run.
    """
    files = []
    for pattern in patterns:
        if pattern == STANDING:
            found = sorted(fixtures_dir.glob("*.json"))
            found = [p for p in found if not p.name.endswith((HELD_SUFFIX, TUNING_SUFFIX))]
        elif any(ch in pattern for ch in "*?["):
            found = [Path(p) for p in sorted(glob.glob(pattern))]
        elif Path(pattern).exists():
            found = [Path(pattern)]
        else:
            sys.exit(f"no fixture file {pattern!r} (or `{STANDING}`, or a quoted wildcard)")
        for path in found:
            if path.name.endswith(HELD_SUFFIX) and not held:
                note(f"left out: {path.name} is held out; add --held to run it (counts only, never read)")
                continue
            resolved = str(path.resolve())
            if resolved not in files:
                files.append(resolved)
    return files


READ_BLIND = "read-blind"


def load_fixtures(patterns, held=False):
    """The fixtures a run was asked for, merged. `read-blind` is the Mac's read set (read_blind.py),
    converted here from where it lives, so it is never a second copy in fixtures/."""
    patterns = list(dict.fromkeys(patterns))
    read_blind_asked = READ_BLIND in patterns
    patterns = [p for p in patterns if p != READ_BLIND]
    files = fixture_files(patterns, held=held) if patterns else []
    if not files and not read_blind_asked:
        sys.exit(f"no files matched {patterns}")
    batches = [(path, json.loads(Path(path).read_text())) for path in files]
    if read_blind_asked:
        batches.append(("the read-blind set", read_blind.fixtures(read_blind.load_docs())))
    fixtures = []
    seen_ids = set()
    for source, batch in batches:
        for fixture in batch:
            fid = fixture["id"]
            if not is_safe_id(fid):
                sys.exit(f"fixture id {fid!r} in {source}: use letters, digits, '.', '_' and '-' only")
            if fid in seen_ids:
                sys.exit(f"duplicate fixture id '{fid}' — first seen before {source}")
            seen_ids.add(fid)
            fixtures.append(fixture)
    if not fixtures:
        sys.exit(f"{patterns} matched files but they contained zero fixtures")
    return fixtures


# KeptMemory.MAX_CHARS (Kotlin): the app would cut a longer line, and the run would not say so.
MAX_MEMORY_CHARS = 240


def parse_seed_memories(text):
    """The seed file: a JSON list of one-line strings, each a memory in the person's words."""
    data = json.loads(text)
    if not isinstance(data, list):
        raise ValueError("a seed file is a JSON list of strings")
    for line in data:
        if not isinstance(line, str) or not line.strip() or "\n" in line:
            raise ValueError(f"a seeded memory is one non-empty line, not {line!r}")
        if len(line) > MAX_MEMORY_CHARS:
            raise ValueError(f"a seeded memory is at most {MAX_MEMORY_CHARS} characters (KeptMemory.MAX_CHARS), not {len(line)}")
    return data


def with_seeded_memories(fixtures, memories):
    """Copies of the fixtures, each asked with [memories] kept behind it unless it names its own.

    The with-memories arm of an A/B: the same questions, a book that is not empty. The app seeds
    them into the run's own project, never the person's (EvalRunner).
    """
    if not memories:
        return fixtures
    return [fixture if "memories" in fixture else {**fixture, "memories": list(memories)} for fixture in fixtures]


def push_fixtures(serial, transport, fixtures):
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as handle:
        json.dump(fixtures, handle)
        local_path = handle.name
    try:
        for step in transport.push_steps(local_path):
            adb(serial, *step)
    finally:
        Path(local_path).unlink(missing_ok=True)
    return transport.fixtures_path


def remove_pushed(serial, transport):
    """Takes the fixtures and results off the phone: nothing is left for a later launch to run."""
    adb(serial, *transport.shell("rm", "-f", transport.fixtures_path, transport.results_path, transport.results_path + ".tmp"), check=False)
    adb(serial, "shell", "rm", "-f", DEVICE_TMP_FIXTURES_PATH, check=False)
    if transport.kind == "outside":
        # The folder was opened to every user for the run; empty now, it goes too (the app makes
        # it again when asked). `rmdir` leaves it if anything else is in it.
        adb(serial, "shell", "rmdir", OUTSIDE_EVAL_DIR, check=False)


def parse_total_pss_kb(meminfo):
    """The app's total PSS in kB from `dumpsys meminfo <package>`, or None.

    Two shapes are in the wild: "TOTAL PSS:  1234567  TOTAL RSS: ..." (the summary) and a
    "TOTAL  1234567  ..." table row on older releases.
    """
    for line in meminfo.splitlines():
        words = line.split()
        if words[:2] == ["TOTAL", "PSS:"] and len(words) > 2 and words[2].isdigit():
            return int(words[2])
    for line in meminfo.splitlines():
        words = line.split()
        if words[:1] == ["TOTAL"] and len(words) > 1 and words[1].isdigit():
            return int(words[1])
    return None


def parse_thermal_status(dump):
    """The phone's thermal status (0 = none ... 6 = shutdown) from `dumpsys thermalservice`, or None."""
    for line in dump.splitlines():
        if line.strip().startswith("Thermal Status:"):
            value = line.split(":", 1)[1].strip()
            return int(value) if value.isdigit() else None
    return None


def parse_cpuset(cgroup):
    """The cpuset a process is in ("top-app" in front, "background" behind another app) from
    its /proc/<pid>/cgroup, or None on a phone that does not list one there.

    Signed: Kev + claude-fable-5.2, 2026-12-07, Prior: none. A run on the Pixel sat behind
    another app (cpuset "background", the small cores) and answered five times slower; nothing
    recorded that. Confidence 0.7: read on one Pixel 9a and one emulator.
    """
    for line in cgroup.splitlines():
        parts = line.strip().split(":", 2)
        if len(parts) == 3 and "cpuset" in parts[1].split(","):
            return parts[2].strip("/").split("/")[0] or None
    return None


def new_front_tally():
    """placeChecks: looks at where the app was while a question was being answered.
    behindChecks: how many of those found it anywhere but in front."""
    return {"placeChecks": 0, "behindChecks": 0}


def tally_front(tally, cpuset, in_flight):
    """Count one check of where the app is. No reading is not a check, and neither is a look
    while no question is being answered: before the first one the screen may not be up yet,
    and after the last one the app closes its own screen and drops behind (seen on the
    emulator: a clean run read "background" once, at its end)."""
    if cpuset is None or in_flight is None:
        return
    tally["placeChecks"] += 1
    if cpuset != "top-app":
        tally["behindChecks"] += 1


def app_cpuset(serial, pid):
    return parse_cpuset(adb(serial, "shell", "cat", f"/proc/{pid}/cgroup", check=False).stdout)


def app_memory_kb(serial):
    return parse_total_pss_kb(adb(serial, "shell", "dumpsys", "meminfo", PACKAGE, check=False).stdout)


def thermal_status(serial):
    return parse_thermal_status(adb(serial, "shell", "dumpsys", "thermalservice", check=False).stdout)


def device_reachable(serial):
    return adb(serial, "get-state", check=False).stdout.strip() == "device"


def cleanup_lines(transport, stay_awake_was, serial="<serial>"):
    """What to run by hand when the phone dropped off adb mid-run and the sweep could not reach it."""
    stay = stay_awake_was if stay_awake_was.isdigit() else "0"
    lines = [
        f"adb -s {serial} shell am stop-app {PACKAGE}",
        f"adb -s {serial} shell settings put global stay_on_while_plugged_in {stay}",
        f"adb -s {serial} " + " ".join(transport.shell("rm", "-f", transport.fixtures_path, transport.results_path, transport.results_path + ".tmp")),
    ]
    if transport.kind == "outside":
        lines.append(f"adb -s {serial} shell rmdir {OUTSIDE_EVAL_DIR}")
    return lines


def device_pid(serial):
    """The app's main process id as a string of digits, or None."""
    words = adb(serial, "shell", "pidof", PACKAGE, check=False).stdout.split()
    return words[0] if words and words[0].isdigit() else None


def device_process_alive(serial):
    return device_pid(serial) is not None


def device_file_exists(serial, transport, path):
    result = adb(serial, *transport.shell("test", "-f", path), check=False)
    return result.returncode == 0


def pull_text(serial, transport, path):
    result = adb(serial, *transport.cat(path), check=False)
    return result.stdout


def _launch(serial, transport, model, thinking, variant, skip, push=None):
    stop_app(serial)
    adb(serial, *transport.shell("rm", "-f", transport.results_path, transport.results_path + ".tmp"), check=False)
    if push:
        # The app deletes the fixtures file once it has read it, so a file left in the folder
        # cannot start a run later. Every launch, a relaunch past a hang included, puts it back.
        push()
    args = [
        "shell", "am", "start", "-n", ACTIVITY,
        "--es", "m1k3.eval.fixtures", transport.fixtures_path,
        "--es", "m1k3.eval.out", transport.results_path,
    ]
    if model:
        args += ["--es", "m1k3.eval.model", model]
    if thinking is not None:
        args += ["--ez", "m1k3.eval.thinking", "true" if thinking else "false"]
    if variant:
        args += ["--es", "m1k3.eval.cpu_variant", VARIANT_FILENAMES[variant]]
    skip = sorted(fid for fid in (skip or ()) if is_safe_id(fid))
    if skip:
        args += ["--es", "m1k3.eval.skip", ",".join(skip)]
    adb(serial, *args)


def _read_report(serial, transport):
    if not device_file_exists(serial, transport, transport.results_path):
        return None
    raw = pull_text(serial, transport, transport.results_path)
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        return None


def run_cell(serial, transport, model, thinking, variant, cell_timeout, all_ids, push=None):
    """Run one matrix cell to completion, surviving native hangs.

    The app writes its results file after every fixture, naming the in-flight
    fixture in `inProgress`. We watchdog that: a fixture that stays in-flight
    while the completed-results count doesn't grow for FIXTURE_STALL_S is a
    native hang (a stuck llama_decode no coroutine timeout can cancel). We kill
    the process, record the fixture as `hung`, and relaunch with it added to
    the skip set — resuming the cell instead of losing it.
    """
    done = {}            # fixture id -> result dict (from the app)
    hung = {}            # fixture id -> synthetic hung result
    meta = None
    front = new_front_tally()   # was the app in front each time we looked?
    cell_deadline = time.time() + cell_timeout
    launches = 0

    while len(done) + len(hung) < len(all_ids) and launches < MAX_LAUNCHES_PER_CELL:
        if time.time() >= cell_deadline:
            break
        skip = set(done) | set(hung)
        _launch(serial, transport, model, thinking, variant, skip, push=push)
        launches += 1

        last_progress = time.time()
        last_count = len(done)
        last_inflight = None

        while True:
            time.sleep(POLL_INTERVAL_S)
            # Where the app is, read BEFORE the report: if the report then names a question in
            # flight, the run was still going when we looked.
            pid = device_pid(serial)
            cpuset = app_cpuset(serial, pid) if pid else None
            report = _read_report(serial, transport)
            alive = device_process_alive(serial)

            if report is not None:
                if report.get("run"):
                    meta = report["run"]
                for r in report.get("results", []):
                    done[r["fixtureId"]] = r
                # The report is the phone's word. Results are kept as written (a crashed run
                # reports under an id of its own); the one id acted on, the fixture in flight,
                # must be one this run sent. What reaches the phone's shell is checked at launch.
                inflight = known_id(report.get("inProgress"), all_ids)
                tally_front(front, cpuset, inflight)
                if len(done) > last_count or inflight != last_inflight:
                    last_progress = time.time()
                    last_count = len(done)
                    last_inflight = inflight

                # Completed cleanly. The authoritative signal is the report
                # itself: every fixture has a result and nothing is in flight.
                # We must NOT wait for the process to die — after the harness
                # finishes its Activity the process lingers as an Android cached
                # process, so `pidof` keeps returning it and a "wait for exit"
                # check burns the whole cell timeout on an already-finished run.
                if inflight is None and len(done) >= len(all_ids):
                    # Read while the brain is still loaded: what the engine holds after a full run.
                    memory_kb = app_memory_kb(serial)
                    stop_app(serial)
                    return {"meta": meta, "done": done, "hung": hung, "launches": launches, "memoryKb": memory_kb, **front}
                # Fallback: process gone with the marker cleared (older harness).
                if inflight is None and not alive:
                    return {"meta": meta, "done": done, "hung": hung, "launches": launches, **front}

                # Stalled on one fixture past the grace window → hang.
                if inflight is not None and time.time() - last_progress > FIXTURE_STALL_S:
                    print(f"    ! {answers.shown([inflight])[0]} hung ({FIXTURE_STALL_S}s no progress) — skipping")
                    hung[inflight] = {
                        "fixtureId": inflight, "kind": None, "passed": False,
                        "failedChecks": ["native-hang"], "answer": "", "thinking": None,
                        "toolsCalled": [], "chars": 0, "tokens": 0,
                        "generateMs": int((time.time() - last_progress) * 1000),
                        "firstTokenMs": None, "error": "native hang (killed by watchdog)",
                    }
                    # A hung native call ignores a polite stop.
                    adb(serial, "shell", "am", "force-stop", PACKAGE, check=False)
                    break
            elif not alive:
                # Process gone with no readable file: a crash with no partial.
                # Relaunch (skip set unchanged) unless nothing is progressing.
                if time.time() - last_progress > FIXTURE_STALL_S:
                    break

            if time.time() >= cell_deadline:
                break

    return {"meta": meta, "done": done, "hung": hung, "launches": launches, **front}

def device_header(serial):
    model = adb(serial, "shell", "getprop", "ro.product.model", check=False).stdout.strip()
    battery_dump = adb(serial, "shell", "dumpsys", "battery", check=False).stdout
    level = None
    for line in battery_dump.splitlines():
        line = line.strip()
        if line.startswith("level:"):
            level = line.split(":", 1)[1].strip()
            break
    return {
        "device": model or "unknown",
        "batteryLevel": level,
        "thermalStatus": thermal_status(serial),
        "timestamp": datetime.now(timezone.utc).isoformat(),
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--device", required=True, help="adb serial, e.g. 59021JEBF12282 (always -s, never implicit)")
    ap.add_argument("--models", default="", help="comma list of qwen35_0b8,qwen35_2b,gemma4_e2b (empty = leave the currently-selected tier)")
    ap.add_argument("--thinking", default="", help="comma list of off,on (empty = leave ThinkingPolicy's per-model default)")
    ap.add_argument("--variants", default="", help="comma list, e.g. armv8.6_1,armv9.0_1 (empty = native default order)")
    ap.add_argument("--fixtures", nargs="+", required=True, help="fixture files or globs, or `standing` (every set but the held-out and tuning ones), or `read-blind` (the Mac's read set, converted; score it with read_blind.py); a glob never takes a held-out file")
    ap.add_argument("--held", action="store_true", help="also run a held-out file (*-held.json) that was named: scored, never read")
    ap.add_argument("--out", required=True, help="local output directory for this run")
    ap.add_argument("--seed-memories", default="", help="a JSON list of one-line memories asked behind every fixture that names none (the with-memories arm)")
    ap.add_argument("--cell-timeout", type=int, default=DEFAULT_CELL_TIMEOUT_S, help=f"seconds per cell (default {DEFAULT_CELL_TIMEOUT_S})")
    ap.add_argument("--transport", default="auto", choices=["auto", "run-as", "outside"],
                    help="how to reach the app's files: run-as (a debuggable build), outside (the R8 optimized build), auto = ask the phone")
    args = ap.parse_args()

    fixtures = load_fixtures(args.fixtures, held=args.held)
    if args.seed_memories:
        try:
            seed = parse_seed_memories(Path(args.seed_memories).read_text())
        except (OSError, ValueError) as error:
            sys.exit(f"--seed-memories {args.seed_memories}: {error}")
        fixtures = with_seeded_memories(fixtures, seed)
        print(f"{len(seed)} memories seeded behind every fixture that names none of its own")
    print(f"{len(fixtures)} fixtures loaded from {args.fixtures}")
    all_ids = [f["id"] for f in fixtures]

    models = [m.strip() for m in args.models.split(",") if m.strip()] or [None]
    for model in models:
        if model and model not in MODEL_KEYS:
            sys.exit(f"unknown model key '{model}' — expected one of {sorted(MODEL_KEYS)}")

    thinking_labels = [t.strip() for t in args.thinking.split(",") if t.strip()] or [None]
    for label in thinking_labels:
        if label not in (None, "off", "on"):
            sys.exit(f"unknown --thinking value '{label}' — expected off/on")

    variants = [v.strip() for v in args.variants.split(",") if v.strip()] or [None]
    for variant in variants:
        if variant and variant not in VARIANT_FILENAMES:
            sys.exit(f"unknown variant '{variant}' — expected one of {sorted(VARIANT_FILENAMES)}")

    out_dir = Path(args.out)
    raw_dir = out_dir / "raw"
    raw_dir.mkdir(parents=True, exist_ok=True)

    header = device_header(args.device)
    header["fixtureCount"] = len(fixtures)
    # So a seeded run can be told from a plain one by its manifest (the count, never the lines).
    header["seededMemories"] = len(seed) if args.seed_memories else 0
    print(f"device={header['device']} battery={header['batteryLevel']}%")

    transport = detect_transport(args.device) if args.transport == "auto" else Transport(args.transport)
    header["transport"] = transport.kind
    device_fixtures_path = transport.fixtures_path

    manifest = {"header": header, "cells": []}

    # Keep the device awake for the whole run. A cell that outlives the screen
    # timeout leaves the activity cached; Android's freezer then kills it
    # ("Async binder space running out while frozen", Pixel 9a 2026-08-22) and
    # the cell reads as crashed. Restored in the finally below.
    # The phone owner's own stay-awake setting, put back exactly as it was when the run ends.
    stay_awake_was = adb(args.device, "shell", "settings", "get", "global", "stay_on_while_plugged_in", check=False).stdout.strip()
    total_cells = len(models) * len(thinking_labels) * len(variants)
    cell_num = 0
    # Everything from here on is undone in the finally, so an interrupt at any point is safe.
    try:
        print(f"fixtures go to {device_fixtures_path} before each launch ({transport.kind})")
        adb(args.device, "shell", "svc", "power", "stayon", "true", check=False)
        adb(args.device, "shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
        adb(args.device, "shell", "wm", "dismiss-keyguard", check=False)
        for model in models:
            for thinking_label in thinking_labels:
                thinking = None if thinking_label is None else thinking_label == "on"
                for variant in variants:
                    cell_num += 1
                    cell_id = "-".join(filter(None, [model or "default", thinking_label, variant])) or "default"
                    print(f"\n=== [{cell_num}/{total_cells}] cell: {cell_id} ===")
                    thermal_before = thermal_status(args.device)

                    outcome = run_cell(
                        args.device, transport, model, thinking, variant,
                        args.cell_timeout, all_ids,
                        push=lambda: push_fixtures(args.device, transport, fixtures),
                    )
                    results = list(outcome["done"].values()) + list(outcome["hung"].values())
                    n_hung = len(outcome["hung"])
                    status = (
                        "ok" if len(results) == len(all_ids) and n_hung == 0
                        else "partial" if results
                        else "crashed"
                    )
                    print(f"  status={status} ({len(outcome['done'])} ok, {n_hung} hung, "
                          f"{len(all_ids) - len(results)} missing, {outcome['launches']} launch(es))")

                    raw_path = raw_dir / f"{cell_id}.json"
                    raw_path.write_text(json.dumps(
                        {"run": outcome["meta"], "results": results}, indent=2,
                    ))

                    manifest["cells"].append(
                        {
                            "id": cell_id,
                            "model": model,
                            "thinking": thinking_label,
                            "variant": variant,
                            "status": status,
                            "memoryKb": outcome.get("memoryKb"),
                            "placeChecks": outcome.get("placeChecks"),
                            "behindChecks": outcome.get("behindChecks"),
                            "thermalBefore": thermal_before,
                            "thermalAfter": thermal_status(args.device),
                            "hung": answers.shown(sorted(outcome["hung"])),
                            "launches": outcome["launches"],
                            "raw": str(raw_path),
                        }
                    )

    finally:
        # What was measured is kept first: nothing in the sweep below may cost the partial results.
        (out_dir / "manifest.json").write_text(json.dumps(manifest, indent=2))
        print(f"\nwrote {out_dir / 'manifest.json'}")
        # Whatever happened, the phone gets its screen timeout back and keeps none of our files.
        # The app is stopped first: a run still going would write its next result after the sweep.
        stop_app(args.device)
        if device_process_alive(args.device):
            # A hung native call ignores the polite stop.
            adb(args.device, "shell", "am", "force-stop", PACKAGE, check=False)
        if stay_awake_was.isdigit():
            adb(args.device, "shell", "settings", "put", "global", "stay_on_while_plugged_in", stay_awake_was, check=False)
        else:
            adb(args.device, "shell", "svc", "power", "stayon", "false", check=False)
        remove_pushed(args.device, transport)
        if not device_reachable(args.device):
            # Seen 2026-12-07: the cable came out mid-run. The eval carries on by itself on the
            # phone, and nothing above reached it.
            print("\n! the phone is not reachable, so it was NOT cleaned up. When it is back, run:")
            for line in cleanup_lines(transport, stay_awake_was, args.device):
                print(f"    {line}")
    print(f"next: ./scorecard.py {out_dir}")


if __name__ == "__main__":
    main()
