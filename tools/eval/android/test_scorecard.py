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


if __name__ == "__main__":
    unittest.main()
