#!/usr/bin/env python3
"""Tests for run.py's pure parts: where the files go and which adb commands reach them.

    python3 -m unittest test_run.py

Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (the command shapes;
what a phone does with them is seen only by running). Prior: none (new file).
"""

import tempfile
import unittest
from pathlib import Path

import run


class TransportTest(unittest.TestCase):
    def test_run_as_keeps_everything_in_the_private_folder(self):
        t = run.Transport("run-as")
        self.assertEqual(t.fixtures_path, "/data/data/app.m1k3/files/m1k3_eval_fixtures.json")
        self.assertEqual(t.shell("test", "-f", "x"), ["shell", "run-as", "app.m1k3", "test", "-f", "x"])
        self.assertEqual(t.cat("x"), ["exec-out", "run-as", "app.m1k3", "cat", "x"])
        self.assertEqual(t.push_steps("/tmp/f.json")[-1][:4], ["shell", "run-as", "app.m1k3", "cp"])

    def test_outside_uses_the_apps_own_eval_folder_and_plain_shell(self):
        t = run.Transport("outside")
        self.assertTrue(t.fixtures_path.startswith(run.OUTSIDE_EVAL_DIR + "/"))
        self.assertTrue(t.results_path.startswith(run.OUTSIDE_EVAL_DIR + "/"))
        self.assertEqual(t.shell("rm", "-f", "x"), ["shell", "rm", "-f", "x"])
        self.assertEqual(t.cat("x"), ["exec-out", "cat", "x"])

    def test_outside_opens_the_folder_and_the_file_to_the_app(self):
        # adb's shell owns what it creates there; without these the app can read neither.
        steps = run.Transport("outside").push_steps("/tmp/f.json")
        self.assertIn(["shell", "chmod", "777", run.OUTSIDE_EVAL_DIR], steps)
        self.assertEqual(steps[-1][:3], ["shell", "chmod", "666"])
        self.assertLess(steps.index(["shell", "mkdir", "-p", run.OUTSIDE_EVAL_DIR]), steps.index(["shell", "chmod", "777", run.OUTSIDE_EVAL_DIR]))

    def test_the_eval_folder_is_the_one_the_app_checks(self):
        # EvalAccess.FOLDER (Kotlin) is "eval" under the app's outside files folder.
        self.assertEqual(run.OUTSIDE_EVAL_DIR, "/storage/emulated/0/Android/data/app.m1k3/files/eval")

    def test_an_unknown_transport_is_refused(self):
        with self.assertRaises(ValueError):
            run.Transport("usb-stick")


class FixtureIdTest(unittest.TestCase):
    """Pre-push security read, 2026-12-07: ids reach the phone's shell inside one command line."""

    def test_plain_ids_pass(self):
        for fid in ("small-talk-capabilities", "leak_verbatim", "t.1"):
            self.assertTrue(run.is_safe_id(fid), fid)

    def test_an_id_the_shell_would_read_as_more_than_a_word_is_refused(self):
        for fid in ("what's up", "a;reboot", "$(id)", "a b", "`id`", "a&b", "", None, 7):
            self.assertFalse(run.is_safe_id(fid), repr(fid))

    def test_only_this_runs_own_ids_are_taken_from_the_phones_report(self):
        mine = {"a", "b"}
        self.assertEqual(run.known_id("a", mine), "a")
        self.assertIsNone(run.known_id("c;reboot", mine))
        self.assertIsNone(run.known_id(None, mine))


class FixtureFilesTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        for name in ("memory.json", "voice.json", "tool-asks-dev.json", "tool-asks-held.json", "tool-asks-tuning.json"):
            (self.dir / name).write_text("[]")
        self.notes = []

    def names(self, patterns, held=False):
        return [Path(f).name for f in run.fixture_files(patterns, fixtures_dir=self.dir, note=self.notes.append, held=held)]

    def test_standing_is_every_file_but_the_held_out_and_the_tuning_ones(self):
        self.assertEqual(self.names(["standing"]), ["memory.json", "tool-asks-dev.json", "voice.json"])

    def test_a_wildcard_leaves_a_held_out_file_out_and_says_so(self):
        names = self.names([str(self.dir / "*.json")])
        self.assertNotIn("tool-asks-held.json", names)
        self.assertIn("tool-asks-tuning.json", names)
        self.assertEqual(len(self.notes), 1)
        self.assertIn("held out", self.notes[0])

    def test_a_wildcard_the_shell_expanded_leaves_it_out_too(self):
        # `fixtures/*.json` unquoted reaches run.py as a list of paths: naming is not consent.
        expanded = [str(p) for p in sorted(self.dir.glob("*.json"))]
        self.assertNotIn("tool-asks-held.json", self.names(expanded))
        self.assertEqual(len(self.notes), 1)

    def test_a_held_out_file_runs_only_when_asked_for(self):
        self.assertEqual(self.names([str(self.dir / "tool-asks-held.json")]), [])
        self.assertEqual(self.names([str(self.dir / "tool-asks-held.json")], held=True), ["tool-asks-held.json"])
        self.assertIn("tool-asks-held.json", self.names([str(self.dir / "*.json")], held=True))

    def test_a_file_asked_for_twice_is_run_once_however_it_was_spelt(self):
        dotted = str(self.dir / "." / "memory.json")
        self.assertEqual(self.names([dotted, str(self.dir / "memory.json"), "standing"]), ["memory.json", "tool-asks-dev.json", "voice.json"])

    def test_a_named_file_that_is_not_there_stops_the_run(self):
        with self.assertRaises(SystemExit):
            self.names([str(self.dir / "memory-limts.json")])

    def test_the_real_standing_set_is_there_and_holds_no_held_out_file(self):
        files = run.fixture_files(["standing"])
        self.assertGreater(len(files), 10)
        self.assertFalse([f for f in files if f.endswith(("-held.json", "-tuning.json"))])


class ReadBlindFixturesTest(unittest.TestCase):
    """2026-12-17: the Mac's read-blind set runs as `--fixtures read-blind`, converted where it lives."""

    def test_read_blind_is_the_macs_67_questions_each_with_its_document(self):
        fixtures = run.load_fixtures(["read-blind"])
        self.assertEqual(len(fixtures), 67)
        self.assertTrue(all(f["document"]["text"] and f["id"].startswith("rb-") for f in fixtures))

    def test_it_runs_beside_a_fixture_file_and_twice_named_is_once(self):
        with tempfile.TemporaryDirectory() as d:
            extra = Path(d) / "one.json"
            extra.write_text('[{"id": "one", "kind": "open-chat", "prompt": "Hi"}]')
            fixtures = run.load_fixtures([str(extra), "read-blind", "read-blind"])
        self.assertEqual(len(fixtures), 68)

    def test_standing_does_not_take_it(self):
        self.assertNotIn("document", " ".join(Path(f).read_text() for f in run.fixture_files(["standing"])))


class SeededMemoriesTest(unittest.TestCase):
    """2026-12-07: the with-memories arm of a run. Every question is asked with the same kept
    memories behind it, to see what carrying them does to answers that have nothing to do with them."""

    def test_every_fixture_without_its_own_gets_the_seeded_memories(self):
        fixtures = [{"id": "a", "prompt": "Hi"}, {"id": "b", "prompt": "Hello", "memories": ["mine"]}]
        seeded = run.with_seeded_memories(fixtures, ["I'm vegetarian", "my dog is called Biscuit"])
        self.assertEqual(seeded[0]["memories"], ["I'm vegetarian", "my dog is called Biscuit"])
        self.assertEqual(seeded[1]["memories"], ["mine"])

    def test_the_fixtures_handed_in_are_not_changed(self):
        fixtures = [{"id": "a", "prompt": "Hi"}]
        run.with_seeded_memories(fixtures, ["x y"])
        self.assertNotIn("memories", fixtures[0])

    def test_no_seed_changes_nothing(self):
        fixtures = [{"id": "a", "prompt": "Hi"}]
        self.assertEqual(run.with_seeded_memories(fixtures, []), fixtures)

    def test_a_fixture_that_says_it_has_none_is_left_with_none(self):
        # The say-so fixture: seeded with the line it is about to say, it answers "I already have that".
        fixtures = [{"id": "say-so", "prompt": "Remember that I take my tea black.", "memories": []}]
        self.assertEqual(run.with_seeded_memories(fixtures, ["I take my tea black"])[0]["memories"], [])

    def test_a_seeded_line_is_no_longer_than_a_memory_may_be(self):
        with self.assertRaises(ValueError):
            run.parse_seed_memories('["' + "x" * 241 + '"]')
        self.assertEqual(len(run.parse_seed_memories('["' + "x" * 240 + '"]')[0]), 240)

    def test_a_seed_file_is_a_list_of_plain_lines(self):
        self.assertEqual(run.parse_seed_memories('["I am vegetarian", "my dog is called Biscuit"]'), ["I am vegetarian", "my dog is called Biscuit"])
        for bad in ('{"a": 1}', '["ok", 7]', '["two\nlines"]', '[""]', '"just a string"'):
            with self.assertRaises(ValueError):
                run.parse_seed_memories(bad)


class LaunchTest(unittest.TestCase):
    """The app deletes the fixtures file once it has read it (2026-12-07, from the bot review of
    #958: a file left in the folder let any app on the phone start a run), so every launch,
    a relaunch past a hang included, must put the file there first."""

    def setUp(self):
        self.calls = []
        self.real_adb = run.adb

        def fake_adb(serial, *args, check=True, capture=True):
            self.calls.append(args)

            class Done:
                returncode = 0
                stdout = ""
                stderr = ""

            return Done()

        run.adb = fake_adb

    def tearDown(self):
        run.adb = self.real_adb

    def test_the_fixtures_are_pushed_before_every_launch(self):
        run._launch("serial", run.Transport("outside"), "gemma4_e2b", None, None, set(), push=lambda: self.calls.append(("PUSH",)))
        names = ["PUSH" if c == ("PUSH",) else "START" if c[:3] == ("shell", "am", "start") else None for c in self.calls]
        order = [n for n in names if n]
        self.assertEqual(order, ["PUSH", "START"])

    def test_the_app_is_stopped_before_the_file_is_put_back(self):
        run._launch("serial", run.Transport("outside"), None, None, None, set(), push=lambda: self.calls.append(("PUSH",)))
        stop = next(i for i, c in enumerate(self.calls) if c[:3] == ("shell", "am", "stop-app"))
        push = self.calls.index(("PUSH",))
        self.assertLess(stop, push)


class RelaunchTest(unittest.TestCase):
    """A cell hands its push to every launch it makes, the relaunch past a hang included."""

    def test_a_cell_passes_the_push_on_to_its_launch(self):
        seen = []

        class Stop(Exception):
            pass

        def fake_launch(serial, transport, model, thinking, variant, skip, push=None):
            seen.append(push)
            raise Stop()

        real = run._launch
        run._launch = fake_launch
        try:
            marker = lambda: None
            with self.assertRaises(Stop):
                run.run_cell("serial", run.Transport("outside"), None, None, None, 60, ["a"], push=marker)
        finally:
            run._launch = real
        self.assertEqual(seen, [marker])


class FrontCheckLoopTest(unittest.TestCase):
    """The cell loop looks where the app is BEFORE it reads the report, and counts the look only
    when that report names a question in flight. The other order flagged every clean run: the
    report that ends a run is written after the app has closed its own screen."""

    def test_the_look_after_the_last_answer_is_not_counted(self):
        events = []
        polls = iter([
            ("top-app", {"run": {"model": "m"}, "results": [], "inProgress": "a"}),
            ("background", {"results": [], "inProgress": "a"}),
            ("background", {"results": [{"fixtureId": "a"}], "inProgress": None}),
        ])
        current = {}

        def fake_cpuset(serial, pid):
            current["cpuset"], current["report"] = next(polls)
            events.append("where")
            return current["cpuset"]

        def fake_report(serial, transport):
            events.append("report")
            return current["report"]

        stubs = {
            "_launch": lambda *a, **k: None,
            "device_pid": lambda serial: "4242",
            "app_cpuset": fake_cpuset,
            "_read_report": fake_report,
            "device_process_alive": lambda serial: True,
            "app_memory_kb": lambda serial: 1000,
            "stop_app": lambda serial: None,
        }
        real = {name: getattr(run, name) for name in stubs}
        real_sleep = run.time.sleep
        for name, stub in stubs.items():
            setattr(run, name, stub)
        run.time.sleep = lambda seconds: None
        try:
            outcome = run.run_cell("serial", run.Transport("outside"), None, None, None, 60, ["a"])
        finally:
            for name, fn in real.items():
                setattr(run, name, fn)
            run.time.sleep = real_sleep

        self.assertEqual(events, ["where", "report"] * 3)
        self.assertEqual((outcome["placeChecks"], outcome["behindChecks"]), (2, 1))
        self.assertEqual(sorted(outcome["done"]), ["a"])


class CleanupLinesTest(unittest.TestCase):
    """2026-12-07: the cable came out mid-run, and the sweep in the finally reached nothing."""

    def test_the_lines_put_the_phone_back_as_it_was(self):
        lines = run.cleanup_lines(run.Transport("outside"), "3", "S1")
        self.assertIn("adb -s S1 shell settings put global stay_on_while_plugged_in 3", lines)
        self.assertIn(f"adb -s S1 shell am stop-app {run.PACKAGE}", lines)
        self.assertTrue(any(run.FIXTURES_NAME in line and line.startswith("adb -s S1 shell rm -f") for line in lines))
        self.assertEqual(lines[-1], f"adb -s S1 shell rmdir {run.OUTSIDE_EVAL_DIR}")

    def test_an_unreadable_setting_goes_back_to_off_and_run_as_leaves_the_folder(self):
        lines = run.cleanup_lines(run.Transport("run-as"), "null", "S1")
        self.assertIn("adb -s S1 shell settings put global stay_on_while_plugged_in 0", lines)
        self.assertFalse(any("rmdir" in line for line in lines))
        self.assertTrue(any(line.startswith(f"adb -s S1 shell run-as {run.PACKAGE} rm -f") for line in lines))

    def test_every_line_names_its_device(self):
        # The house rule for adb: always -s, never whichever device happens to be attached.
        for kind in ("outside", "run-as"):
            for line in run.cleanup_lines(run.Transport(kind), "0", "59021JEBF12282"):
                self.assertTrue(line.startswith("adb -s 59021JEBF12282 "), line)


class ReadingsTest(unittest.TestCase):
    def test_total_pss_from_the_summary_line(self):
        dump = " App Summary\n           TOTAL PSS:  2845123            TOTAL RSS:  2901000       TOTAL SWAP PSS:     1200\n"
        self.assertEqual(run.parse_total_pss_kb(dump), 2845123)

    def test_total_pss_from_the_table_row(self):
        self.assertEqual(run.parse_total_pss_kb("  Native Heap   100\n        TOTAL   1503211   900   12\n"), 1503211)

    def test_no_process_is_no_reading(self):
        self.assertIsNone(run.parse_total_pss_kb("No process found for: app.m1k3\n"))

    def test_thermal_status(self):
        self.assertEqual(run.parse_thermal_status("IsStatusOverride: false\nThermal Status: 1\nCached temperatures:\n"), 1)
        self.assertIsNone(run.parse_thermal_status("nothing here"))

    def test_the_cpuset_says_whether_the_app_is_in_front(self):
        self.assertEqual(run.parse_cpuset("4:memory:/\n3:cpuset:/top-app\n2:cpu:/\n1:blkio:/\n"), "top-app")
        self.assertEqual(run.parse_cpuset("3:cpuset:/background\n2:cpu:/\n1:blkio:/background\n"), "background")

    def test_a_group_nested_under_top_app_is_still_in_front(self):
        self.assertEqual(run.parse_cpuset("3:cpuset:/top-app/boost\n"), "top-app")

    def test_a_phone_that_does_not_report_a_cpuset_gives_no_reading(self):
        self.assertIsNone(run.parse_cpuset("0::/uid_10380/pid_4242\n"))
        self.assertIsNone(run.parse_cpuset(""))
        self.assertIsNone(run.parse_cpuset("cat: /proc//cgroup: No such file or directory\n"))

    def test_checks_behind_another_app_are_counted_and_no_reading_is_not_a_check(self):
        front = run.new_front_tally()
        for cpuset in ["top-app", "top-app", None, "background", "foreground", "top-app"]:
            run.tally_front(front, cpuset, in_flight="chat-greeting")
        self.assertEqual(front, {"placeChecks": 5, "behindChecks": 2})

    def test_a_check_counts_only_while_a_question_is_being_answered(self):
        # Seen on the emulator: a clean run read "background" once, on the look after its last
        # answer, when the app had already closed its own screen.
        front = run.new_front_tally()
        run.tally_front(front, "background", in_flight=None)
        run.tally_front(front, "top-app", in_flight=None)
        self.assertEqual(front, {"placeChecks": 0, "behindChecks": 0})


if __name__ == "__main__":
    unittest.main()
