#!/usr/bin/env python3
"""litert_drill.py: the launch checks ADR 0013 owes for LiteRT's files, run and judged.

  swift build --build-tests && python3 tools/eval/litert_drill.py [--steps resume,tampered,network,offline,overlong]

  resume    fetch the 2.5 GB E2B bundle into a scratch folder, SIGKILL it half way, start again. Passes when the
            second process picks up at the partial, its traffic isn't the whole file, and the hash verifies.
  tampered  flip one byte of that copy, size unchanged, network off: refused, and the file is gone.
  network   a real load and one answer, network on: passes at 0 bytes in and out AND the downloader's own log
            saying it skipped the network for both repos. The first run after an update may
            hash the files once; that is disk, not network.
  offline   the same with the network denied to the process.
  overlong  a prompt past the window is refused by name; a crowded one still answers.

Each step is its own `swift test` process running one step of LiteRTDownloadDrillTests. Only processes started here
are ever killed (the step and its descendants). "Network off" is sandbox-exec's `(deny network*)` on the step, so the Mac
stays online. The steps `network`, `offline` and `overlong` read ~/Library/Application Support/models, the live
tests' store; the app's container is never touched. Quit M1K3 first for timings; these checks don't need it.

Signed: Kev + Claude Code, 2026-12-24, Confidence 0.8. Prior: none (new file).
"""
import argparse
import os
import re
import signal
import subprocess
import sys
import tempfile
import time
from pathlib import Path

MACOS = Path(__file__).resolve().parents[2]
REPO = "models/litert-community/gemma-4-E2B-it-litert-lm"
FILE = "gemma-4-E2B-it.litertlm"
BYTES = 2_481_831_936
# What a load reads: the bundle, and the tokenizer files beside it.
LOADED_REPOS = ("mlx-community/gemma-4-e2b-it-4bit", "litert-community/gemma-4-E2B-it-litert-lm")
NO_NETWORK = "(version 1)(allow default)(deny network*)"
# What a resumed fetch may cost past the missing bytes: headers, retransmits, the repo listing.
OVERHEAD = 0.10


def parse_nettop(text: str) -> tuple[int, int]:
    """(bytes_in, bytes_out) from `nettop -P -L 1 -x -J bytes_in,bytes_out`: summed rows, header skipped.
    No header means the meter didn't run, which must never read as no traffic."""
    if "bytes_in,bytes_out" not in text:
        raise RuntimeError(f"nettop said nothing it should have: {text[:200]!r}")
    total_in = total_out = 0
    for line in text.splitlines():
        cells = [c.strip() for c in line.split(",")]
        if len(cells) >= 3 and cells[1].isdigit() and cells[2].isdigit():
            total_in += int(cells[1])
            total_out += int(cells[2])
    return total_in, total_out


def resume_offset(log: str) -> int:
    """Where the downloader's own log says it picked the file up; 0 when it started again (or said nothing)."""
    offsets = re.findall(re.escape(FILE) + r" resuming at offset=(\d+) of", log)
    return int(offsets[-1]) if offsets else 0


def resumed(offset: int, received: int, partial: int, whole: int = BYTES) -> bool:
    """Whether a second fetch picked the partial up. The log says where it began (it may rewind the tail a little);
    the traffic says it didn't then fetch the whole file anyway. The meter is read twice a second and loses what
    arrives just before the connection closes, so its floor only shows that it was measuring (2026-12-24: 914 MB seen
    of 1,023 MB)."""
    missing = whole - partial
    return partial * 0.95 <= offset <= partial and missing * 0.5 <= received <= missing + whole * OVERHEAD


def download_log(since: float) -> str:
    start = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(since))
    predicate = 'subsystem == "app.m1k3" AND category == "model-download"'
    return subprocess.run(["/usr/bin/log", "show", "--start", start, "--predicate", predicate], capture_output=True, text=True).stdout


def skipped_network(log: str) -> bool:
    """The claim itself, in the downloader's words: every repo was skipped and the Hub was never asked. The meter samples
    and can miss a short connection; this can't."""
    skipped = all(f"{repo} already verified locally" in log for repo in LOADED_REPOS)
    return skipped and "skipping network" in log and "snapshot start" not in log


def scratch(folder: Path) -> Path:
    """`--dir`, absolute, empty and nowhere near a model store: `tampered` spoils and deletes what it finds there."""
    folder = folder.expanduser().resolve()
    library = (Path.home() / "Library").resolve()
    if folder == library or library in folder.parents or folder in library.parents:
        sys.exit(f"--dir {folder}: not in or above ~/Library, where the real models live")
    if folder.exists() and any(folder.iterdir()):
        sys.exit(f"--dir {folder}: must be empty")
    return folder


def passed(output: str) -> bool:
    """One test ran and passed: a filter that matches nothing also exits 0."""
    return "Test run with 1 test " in output and " passed after" in output.split("Test run with 1 test ")[-1]


def step_command(offline: bool, step: str) -> list[str]:
    test = ["swift", "test", "--skip-build", "--disable-xctest", "--filter", rf"LiteRTDownloadDrillTests/{step}\("]
    # SwiftPM sandboxes its manifest, and a sandbox can't start inside another.
    return ["sandbox-exec", "-p", NO_NETWORK, *test, "--disable-sandbox"] if offline else test


def descendants(pid: int) -> list[int]:
    rows = subprocess.run(["ps", "-axo", "pid=,ppid="], capture_output=True, text=True).stdout.split("\n")
    parent = {int(a): int(b) for a, b in (r.split() for r in rows if r.strip())}
    found, frontier = [], [pid]
    while frontier:
        frontier = [p for p, q in parent.items() if q in frontier]
        found += frontier
    return found


def kill_tree(child: subprocess.Popen) -> None:
    """SIGKILL the step and everything it started, and wait until all of it is gone. `swift test` puts the process
    that runs the tests in a group of its own: killing the group left it downloading (the first run, 2026-12-24)."""
    doomed = [*reversed(descendants(child.pid)), child.pid]
    for pid in doomed:
        try:
            os.kill(pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
    child.wait()
    deadline = time.time() + 10
    while any(alive(pid) for pid in doomed):
        if time.time() > deadline:
            raise RuntimeError(f"still running after SIGKILL: {[p for p in doomed if alive(p)]}")
        time.sleep(0.05)


def alive(pid: int) -> bool:
    try:
        os.kill(pid, 0)
        return True
    except ProcessLookupError:
        return False


def traffic(pid: int) -> tuple[int, int]:
    pids = [pid, *descendants(pid)]
    flags = [x for p in pids for x in ("-p", str(p))]
    out = subprocess.run(["nettop", "-P", "-L", "1", "-x", "-J", "bytes_in,bytes_out", *flags], capture_output=True, text=True)
    return parse_nettop(out.stdout)


def run(step: str, folder: Path, offline: bool = False, kill_at=None) -> tuple[str, tuple[int, int], bool]:
    """Runs one step. Returns its output, the most traffic seen, and whether it was killed."""
    env = {**os.environ, "M1K3_LITERT_DRILL": step, "M1K3_LITERT_DRILL_DIR": str(folder)}
    most, killed = (0, 0), False
    with tempfile.TemporaryFile("w+") as log:
        child = subprocess.Popen(step_command(offline, step), cwd=MACOS, env=env, stdout=log, stderr=log)
        try:
            while child.poll() is None:
                seen = traffic(child.pid)
                most = (max(most[0], seen[0]), max(most[1], seen[1]))
                if kill_at and kill_at():
                    kill_tree(child)
                    killed = True
                    break
                time.sleep(0.5)
        finally:
            # Ctrl-C or a broken meter: never leave the step downloading into a folder about to go.
            if child.poll() is None:
                kill_tree(child)
        log.seek(0)
        return log.read(), most, killed


def partial_size(folder: Path) -> int:
    part = folder / REPO / ".cache/m1k3/download" / f"{FILE}.incomplete"
    return part.stat().st_size if part.exists() else 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--steps", default="resume,tampered,network,offline,overlong")
    ap.add_argument("--dir", type=Path, help="scratch folder (default: a temporary one, removed at the end)")
    args = ap.parse_args()
    results: dict[str, bool] = {}
    with tempfile.TemporaryDirectory(prefix="litert-drill-") as made:
        folder = scratch(args.dir) if args.dir else Path(made)
        (folder / "tmp").mkdir(parents=True, exist_ok=True)

        def report(name: str, ok: bool, detail: str, output: str = "") -> None:
            results[name] = ok
            print(f"{'PASS' if ok else 'FAIL'} {name}: {detail}", flush=True)
            for line in output.splitlines():
                if line.startswith("DRILL") or "recorded an issue" in line or (not ok and "error" in line.lower()):
                    print(f"     {line[:300]}", flush=True)

        for step in args.steps.split(","):
            if step == "resume":
                output, _, killed = run("fetch", folder, kill_at=lambda: partial_size(folder) > BYTES // 2)
                partial = partial_size(folder)
                if not killed:
                    report(step, False, "the first fetch ended before it could be killed", output)
                    continue
                print(f"     killed at {partial:,} of {BYTES:,} bytes", flush=True)
                # Past the first process's own lines: `log show --start` is to the second.
                time.sleep(2)
                again = time.time()
                output, (got, _), _ = run("fetch", folder)
                offset = resume_offset(download_log(again))
                detail = f"picked up at {offset:,}; saw {got:,} bytes arrive, {BYTES - partial:,} were missing"
                report(step, passed(output) and resumed(offset, got, partial), detail, output)
            elif step == "tampered":
                file = folder / REPO / FILE
                if not file.exists():
                    report(step, False, "needs the bundle `resume` fetches")
                    continue
                with file.open("r+b") as f:
                    f.seek(BYTES // 2)
                    byte = f.read(1)
                    f.seek(BYTES // 2)
                    f.write(bytes([byte[0] ^ 0xFF]))
                output, _, _ = run("tampered", folder, offline=True)
                report(step, passed(output) and not file.exists(), f"file on disk after: {file.exists()}", output)
            elif step in ("network", "offline"):
                time.sleep(2)
                began = time.time()
                output, (got, sent), _ = run("load", folder, offline=step == "offline")
                skipped = skipped_network(download_log(began))
                detail = f"{got:,} bytes in, {sent:,} out; the downloader skipped the network: {skipped}"
                report(step, passed(output) and skipped and (got, sent) == (0, 0), detail, output)
            elif step == "overlong":
                output, _, _ = run("overlong", folder)
                report(step, passed(output), "past the window", output)
            else:
                sys.exit(f"unknown step: {step}")
    return 0 if results and all(results.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
