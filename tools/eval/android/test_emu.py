#!/usr/bin/env python3
"""Tests for emu.py: `python3 -m unittest test_emu.py`.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: none (new file).
Context: the parts of emu.py that can be wrong without a device: which serial it will talk to,
and how it reads an instrumentation run. The rest drives adb and Gradle and is checked by use.
Confidence: 0.8.
"""

import unittest

import emu


class AfterAnEvalTest(unittest.TestCase):
    def test_a_read_blind_run_is_scored_by_its_own_report(self):
        self.assertTrue(emu.scores_read_blind(["standing", "read-blind"]))
        self.assertFalse(emu.scores_read_blind(["standing"]))


class SerialTest(unittest.TestCase):
    def test_it_is_the_dev_emulator_unless_told(self):
        self.assertEqual(emu.serial({}), "emulator-5560")

    def test_another_emulator_can_be_named(self):
        self.assertEqual(emu.serial({"M1K3_EMULATOR": "emulator-5554"}), "emulator-5554")

    def test_a_phone_is_refused(self):
        # A build installed over Kev's Pixel, or a test APK there, costs him his downloaded brains.
        for phone in ("59021JEBF12282", "192.168.1.20:5555", "emulator", ""):
            with self.assertRaises(SystemExit, msg=phone):
                emu.serial({"M1K3_EMULATOR": phone})

    def test_the_port_is_the_serials(self):
        self.assertEqual(emu.port("emulator-5560"), "5560")


class AdbPassThroughTest(unittest.TestCase):
    def test_adbs_own_device_options_are_refused(self):
        for args in (["-s", "59021JEBF12282", "install", "x.apk"], ["-d", "shell", "ls"], ["-e", "shell"], ["-t", "3", "shell"]):
            self.assertTrue(emu.picks_a_device(args), args)

    def test_a_commands_own_flags_are_its_own(self):
        # `emu.py adb logcat -d` was refused for a day: -d there is logcat's "dump and stop".
        for args in (["logcat", "-d"], ["shell", "ls", "-d", "/sdcard"], ["install", "-r", "-d", "x.apk"], ["logcat", "-s", "M1K3Turn"], []):
            self.assertFalse(emu.picks_a_device(args), args)


class InstrumentVerdictTest(unittest.TestCase):
    def test_ok_is_a_pass_with_its_count(self):
        self.assertEqual(emu.instrument_verdict("\nTime: 41.2\n\nOK (7 tests)\n"), (True, "7 of 7 passed"))

    def test_one_test_reads_as_one(self):
        self.assertEqual(emu.instrument_verdict("OK (1 test)"), (True, "1 of 1 passed"))

    def test_failures_are_counted(self):
        out = "FAILURES!!!\nTests run: 7,  Failures: 2\n"
        self.assertEqual(emu.instrument_verdict(out), (False, "5 of 7 passed"))

    def test_a_run_that_says_nothing_did_not_pass(self):
        # Silence is not a pass, and neither is a crash.
        ok, line = emu.instrument_verdict("INSTRUMENTATION_STATUS_CODE: 1\n")
        self.assertFalse(ok)
        self.assertIn("no verdict", line)
        self.assertFalse(emu.instrument_verdict("")[0])
        self.assertFalse(emu.instrument_verdict("INSTRUMENTATION_RESULT: shortMsg=Process crashed.\n")[0])

    def test_a_failure_outweighs_an_ok_line(self):
        # A crashed process can leave an OK from an earlier class and a failure after it.
        self.assertFalse(emu.instrument_verdict("OK (3 tests)\n\nFAILURES!!!\n")[0])
        self.assertFalse(emu.instrument_verdict("OK (7 tests)\nINSTRUMENTATION_RESULT: shortMsg=Process crashed.\n")[0])
        self.assertEqual(emu.instrument_verdict("OK (3 tests)\nTests run: 7,  Failures: 1\n"), (False, "6 of 7 passed"))

    def test_no_tests_run_is_not_a_pass(self):
        self.assertFalse(emu.instrument_verdict("OK (0 tests)")[0])


class CompileErrorsTest(unittest.TestCase):
    def test_only_the_compilers_lines_are_kept(self):
        log = "> Task :shared:compileKotlinJvm\ne: file:///a/B.kt:3:1 Unresolved reference 'x'.\nw: a warning\nBUILD FAILED in 4s\n"
        self.assertEqual(emu.build_failure_lines(log), ["e: file:///a/B.kt:3:1 Unresolved reference 'x'.", "BUILD FAILED in 4s"])


if __name__ == "__main__":
    unittest.main()
