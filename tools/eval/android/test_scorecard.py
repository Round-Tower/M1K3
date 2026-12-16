#!/usr/bin/env python3
"""Tests for scorecard.py's speed and memory rows: `python3 -m unittest test_scorecard.py`.

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file).
Context: Kev, 2026-12-07: LiteRT must be "well supported, testable". The scorecard printed a pass
count and one latency; choosing an engine needs load, first word, pace and memory side by side.
Confidence: 0.8 (pure functions over a report's shape).
"""

import unittest

import scorecard


def result(tokens, generate_ms, first_ms, error=None):
    return {"fixtureId": f"f{tokens}-{generate_ms}", "tokens": tokens, "generateMs": generate_ms, "firstTokenMs": first_ms, "error": error}


class SpeedRowsTest(unittest.TestCase):
    def test_pace_is_counted_after_the_first_word_and_only_on_answers_long_enough_to_time(self):
        cell = {
            "id": "big",
            "run": {"loadMs": 4200},
            "memoryKb": 2048 * 1024,
            "thermalBefore": 0,
            "thermalAfter": 1,
            "results": [result(20, 3000, 1000), result(40, 5000, 1000), result(2, 500, 400)],
        }
        row = scorecard.speed_rows([cell])[0]
        self.assertEqual(row["loadMs"], 4200)
        self.assertEqual(row["firstWordMs"], 1000)
        self.assertEqual(row["tokensPerSecond"], 10.0)
        self.assertEqual(row["memoryMb"], 2048)
        self.assertEqual(row["thermal"], (0, 1))

    def test_a_hung_question_and_a_cell_with_no_readings_leave_gaps_not_zeros(self):
        cell = {"id": "old", "results": [result(0, 0, None, error="native hang: no progress")]}
        row = scorecard.speed_rows([cell])[0]
        self.assertIsNone(row["loadMs"])
        self.assertIsNone(row["firstWordMs"])
        self.assertIsNone(row["tokensPerSecond"])
        self.assertIsNone(row["memoryMb"])
        table = "\n".join(scorecard.speed_table([row]))
        self.assertIn("| old | — | — | — | — | — |", table)

    def test_the_table_reads_in_seconds_and_megabytes(self):
        row = {"id": "big", "loadMs": 4200, "firstWordMs": 582, "tokensPerSecond": 16.04, "memoryMb": 3021, "thermal": (1, 1)}
        self.assertIn("| big | 4.2 s | 0.6 s | 16.0 | 3,021 MB | 1 → 1 |", "\n".join(scorecard.speed_table([row])))


class BehindAnotherAppTest(unittest.TestCase):
    """Added 2026-12-07: a run on the Pixel sat behind another app and answered five times
    slower (first word 6.1 s where it had been 1.1 s); the scorecard printed it as a result."""

    def cell(self, **readings):
        return {"id": "big", "status": "ok", "results": [result(40, 3000, 600)], **readings}

    def test_a_cell_that_ran_behind_another_app_is_flagged(self):
        flags = scorecard.tripwires([self.cell(placeChecks=40, behindChecks=31)], {}, {})
        self.assertEqual(len(flags["big"]), 1)
        self.assertIn("BEHIND ANOTHER APP", flags["big"][0])
        self.assertIn("31 of 40", flags["big"][0])

    def test_a_cell_that_stayed_in_front_or_has_no_reading_is_not(self):
        self.assertEqual(scorecard.tripwires([self.cell(placeChecks=40, behindChecks=0)], {}, {}), {})
        self.assertEqual(scorecard.tripwires([self.cell()], {}, {}), {})

    def test_the_speed_row_carries_the_count_so_a_run_never_looked_at_does_not_read_as_in_front(self):
        rows = scorecard.speed_rows([self.cell(placeChecks=40, behindChecks=31), self.cell(placeChecks=12, behindChecks=0), self.cell()])
        self.assertEqual([r["inFront"] for r in rows], ["9 of 40", "12 of 12", None])
        table = "\n".join(scorecard.speed_table(rows))
        self.assertIn("| 9 of 40 |", table)
        self.assertIn("| 12 of 12 |", table)
        self.assertIn("| — |", table)



class FailureLinesTest(unittest.TestCase):
    def test_a_failure_is_listed_with_why(self):
        lines = scorecard.failure_lines([{"fixtureId": "ms-snack", "kind": "memory", "failedChecks": ["contains forbidden: peanut"]}])
        self.assertEqual(len(lines), 1)
        self.assertIn("`ms-snack`", lines[0])
        self.assertIn("contains forbidden: peanut", lines[0])

    def test_a_held_out_failure_is_counted_and_says_nothing_else(self):
        # The scorecard of the 2026-12-16 regression run printed what the held tool asks expected.
        fails = [
            {"fixtureId": "ta-held-ask-003", "kind": "tool", "failedChecks": ["SECRET: expected tool set_timer"]},
            {"fixtureId": "ta-held-not-010", "kind": "tool", "failedChecks": ["SECRET"]},
            {"fixtureId": "ta-dev-ask-001", "kind": "tool", "failedChecks": ["expected tool set_alarm"]},
        ]
        text = "\n".join(scorecard.failure_lines(fails))
        self.assertNotIn("SECRET", text)
        self.assertNotIn("ta-held-", text)
        self.assertIn("held out (ta-held): 2 failed", text)
        self.assertIn("`ta-dev-ask-001`", text)


    def test_a_crash_in_a_run_that_held_a_held_out_set_names_its_exception_only(self):
        cell = [
            {"fixtureId": "ta-held-ask-003", "passed": True},
            {"fixtureId": "(run crashed before any fixture completed)", "error": "SerializationException: Unexpected JSON token at offset 4: SECRET PROMPT\n at Foo.kt:1"},
        ]
        text = "\n".join(scorecard.failure_lines([cell[1]], cell))
        self.assertNotIn("SECRET", text)
        self.assertIn("SerializationException", text)

    def test_a_crash_in_any_other_run_is_shown_whole(self):
        fail = {"fixtureId": "ms-a", "error": "IllegalStateException: brain not loaded"}
        self.assertIn("brain not loaded", "\n".join(scorecard.failure_lines([fail], [fail])))


if __name__ == "__main__":
    unittest.main()
