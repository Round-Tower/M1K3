#!/usr/bin/env python3
"""The dev emulator, by one name: build, install, run the sealed-page canary, run an eval.

    ./emu.py start                              boot m1k3_dev, headless (it blocks: run it in the
                                                background with the longest timeout you have)
    ./emu.py adb shell getprop sys.boot_completed
    ./emu.py install                            build the debug app and install it
    ./emu.py canary                             ArtifactSealCanaryTest, and its verdict
    ./emu.py eval <run-name> <models> <fixture files... | standing>
                                                build, install, run.py, then answers.py (and, for
                                                `read-blind`, read_blind.py's report and bar)
                                                (a held-out file needs --held after it)

Everything here goes to one emulator by serial (emulator-5560, or $M1K3_EMULATOR) and to nothing
else. `installDebug` and `connected*AndroidTest` go to every attached device, and the second
uninstalls the app with its downloaded brains: this is what to run in their place.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: none (new file). It gathers five scratch scripts (a, canary, evalrun, gt, answers) written
during #986 and #987 and run some dozens of times there.
Context: app/CLAUDE.md told a session to run the canary by hand-typed adb lines. A rule that is
typed is a rule that is mistyped; and a canary whose verdict is grepped out of a pipe can pass
by printing nothing.
Confidence: 0.75. The serial rule and the verdict reading are tested; the build and install path
is the scratch scripts' own, moved, and was run on the emulator the day this was signed.

Review: Kev + claude-opus-5.5, 2026-12-17 — a `read-blind` eval also prints read_blind.py's report and bar.
"""

import os
import re
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, "..", "..", "..", "app"))
SDK = os.path.expanduser(os.environ.get("ANDROID_HOME") or "~/Library/Android/sdk")
ADB = os.path.join(SDK, "platform-tools", "adb")
AVD = "m1k3_dev"
DEFAULT_SERIAL = "emulator-5560"
CANARY = "app.m1k3.ai.assistant.ui.ArtifactSealCanaryTest"
RUNNER = "app.m1k3.test/androidx.test.runner.AndroidJUnitRunner"
DEBUG_APK = "composeApp/build/outputs/apk/debug/composeApp-debug.apk"
TEST_APK = "composeApp/build/outputs/apk/androidTest/debug/composeApp-debug-androidTest.apk"
BUILD_LOG = "/tmp/m1k3-emu-build.log"


def serial(env=os.environ):
    """The one device this talks to. Never a phone: a serial that is not `emulator-<port>` stops here."""
    name = env.get("M1K3_EMULATOR", DEFAULT_SERIAL)
    if not re.fullmatch(r"emulator-\d{4,5}", name):
        sys.exit(f"emu.py only talks to an emulator (emulator-<port>), not {name!r}")
    return name


def port(name):
    return name.rsplit("-", 1)[1]


def instrument_verdict(output):
    """(passed, words) from `am instrument -w` output. No verdict line is a failure, not a pass."""
    failed = re.search(r"^Tests run: (\d+),\s+Failures: (\d+)", output, re.MULTILINE)
    if failed:
        ran, bad = int(failed.group(1)), int(failed.group(2))
        return (False, f"{ran - bad} of {ran} passed")
    # A failure anywhere outweighs an OK line: a crashed process can leave both in the output.
    if "FAILURES!!!" in output or "Process crashed" in output or "INSTRUMENTATION_FAILED" in output:
        return (False, "the run failed (see its output)")
    ok = re.search(r"^OK \((\d+) tests?\)", output, re.MULTILINE)
    if ok:
        n = int(ok.group(1))
        return (n > 0, f"{n} of {n} passed")
    return (False, "no verdict in the run's output (did the process crash?)")


def build_failure_lines(log):
    return [line for line in log.splitlines() if line.startswith(("e: ", "BUILD FAILED")) or line.endswith(" FAILED")]


def busy():
    """The eval that holds this emulator, if one is running: installing over it would kill its cell."""
    lock = f"/tmp/m1k3-emu-{serial()}.lock"
    try:
        with open(lock) as f:
            pid = int(f.read().strip())
        os.kill(pid, 0)
        return pid
    except (OSError, ValueError):
        return None


def picks_a_device(args):
    """Whether adb's own device options lead [args]. `logcat -d` is logcat's flag, not adb's: only what comes
    before the command counts, and adb takes the last -s it is given."""
    for arg in args:
        if arg in ("-s", "-d", "-e", "-t"):
            return True
        if not arg.startswith("-"):
            return False
    return False


def adb(*args, capture=False):
    return subprocess.run([ADB, "-s", serial(), *args], capture_output=capture, text=True, check=False)


def gradle(*tasks):
    """Run Gradle quietly. On failure print the compiler's lines and stop: the exit code alone is not read."""
    with open(BUILD_LOG, "w") as log:
        done = subprocess.run(["./gradlew", "--console=plain", *tasks, "-Pm1k3.abis=arm64-v8a"], cwd=APP, stdout=log, stderr=subprocess.STDOUT, check=False)
    with open(BUILD_LOG) as log:
        text = log.read()
    if done.returncode != 0 or "BUILD SUCCESSFUL" not in text:
        print("\n".join(build_failure_lines(text)[:40]) or f"the build failed; see {BUILD_LOG}")
        sys.exit(1)


def wait_for_boot(seconds=180):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if adb("shell", "getprop", "sys.boot_completed", capture=True).stdout.strip() == "1":
            return
        time.sleep(3)
    sys.exit(f"{serial()} did not boot in {seconds}s. Is it running? (./emu.py start)")


def install(*apks):
    holder = busy()
    if holder and holder != os.getpid():
        sys.exit(f"an eval is running on {serial()} (pid {holder}): installing now would end it")
    wait_for_boot()
    for apk in apks:
        done = adb("install", "-r", os.path.join(APP, apk), capture=True)
        if "Success" not in done.stdout:
            sys.exit(f"install failed for {apk}: {(done.stdout + done.stderr).strip()[-300:]}")


def cmd_start():
    os.execv(os.path.join(SDK, "emulator", "emulator"), ["emulator", "-avd", AVD, "-port", port(serial()), "-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot-save"])


def cmd_install():
    gradle(":composeApp:assembleDebug")
    install(DEBUG_APK)
    print(f"installed the debug app on {serial()}")


def cmd_canary():
    gradle(":composeApp:assembleDebug", ":composeApp:assembleDebugAndroidTest")
    install(DEBUG_APK, TEST_APK)
    out = adb("shell", "am", "instrument", "-w", "-e", "class", CANARY, RUNNER, capture=True).stdout
    ok, words = instrument_verdict(out)
    if not ok:
        print(out[-3000:])
    print(f"canary: {words}")
    sys.exit(0 if ok else 1)


def scores_read_blind(fixtures):
    """Whether a run asked for the Mac's read set, which has its own report (read_blind.py)."""
    return "read-blind" in fixtures


def cmd_eval(name, models, fixtures):
    run = os.path.join("runs", name)
    if os.path.exists(os.path.join(HERE, run)):
        sys.exit(f"{run} is there already: a run is not written over, so its answers are never an older run's")
    gradle(":composeApp:assembleDebug")
    install(DEBUG_APK)
    lock = f"/tmp/m1k3-emu-{serial()}.lock"
    with open(lock, "w") as f:
        f.write(str(os.getpid()))
    try:
        env = dict(os.environ, PATH=os.path.join(SDK, "platform-tools") + os.pathsep + os.environ.get("PATH", ""))
        # run.py prints as it goes (each cell's status, a hang, a phone that dropped off): let it be seen.
        done = subprocess.run(["./run.py", "--device", serial(), "--models", models, "--fixtures", *fixtures, "--out", run, "--cell-timeout", "2400"],
                              cwd=HERE, env=env, check=False)
    finally:
        os.remove(lock)
    if done.returncode != 0:
        sys.exit(f"run.py stopped with {done.returncode}: nothing to read")
    subprocess.run([sys.executable, "answers.py", run], cwd=HERE, check=False)
    if scores_read_blind(fixtures):
        # The answers above are what is read; the bar's verdict is also the exit code, so a script sees a FAIL.
        bar = subprocess.run([sys.executable, "read_blind.py", run], cwd=HERE, check=False)
        if bar.returncode != 0:
            sys.exit(bar.returncode)


def main(argv):
    if len(argv) < 2 or argv[1] in ("-h", "--help"):
        print(__doc__)
        return
    what, rest = argv[1], argv[2:]
    if what == "start":
        cmd_start()
    elif what == "adb":
        if picks_a_device(rest):
            sys.exit("emu.py picks the device (the emulator, by serial): leave -s, -d and -e out")
        sys.exit(adb(*rest).returncode)
    elif what == "install":
        cmd_install()
    elif what == "canary":
        cmd_canary()
    elif what == "eval" and len(rest) >= 3:
        cmd_eval(rest[0], rest[1], rest[2:])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
