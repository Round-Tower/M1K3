#!/usr/bin/env python3
"""Tests for run.py's pure parts: where the files go and which adb commands reach them.

    python3 -m unittest test_run.py

Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (the command shapes;
what a phone does with them is seen only by running). Prior: none (new file).
"""

import unittest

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


class CleanupLinesTest(unittest.TestCase):
    """2026-12-07: the cable came out mid-run, and the sweep in the finally reached nothing."""

    def test_the_lines_put_the_phone_back_as_it_was(self):
        lines = run.cleanup_lines(run.Transport("outside"), "3")
        self.assertIn("adb shell settings put global stay_on_while_plugged_in 3", lines)
        self.assertIn(f"adb shell am stop-app {run.PACKAGE}", lines)
        self.assertTrue(any(run.FIXTURES_NAME in line and line.startswith("adb shell rm -f") for line in lines))
        self.assertEqual(lines[-1], f"adb shell rmdir {run.OUTSIDE_EVAL_DIR}")

    def test_an_unreadable_setting_goes_back_to_off_and_run_as_leaves_the_folder(self):
        lines = run.cleanup_lines(run.Transport("run-as"), "null")
        self.assertIn("adb shell settings put global stay_on_while_plugged_in 0", lines)
        self.assertFalse(any("rmdir" in line for line in lines))
        self.assertTrue(any(line.startswith(f"adb shell run-as {run.PACKAGE} rm -f") for line in lines))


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


if __name__ == "__main__":
    unittest.main()
