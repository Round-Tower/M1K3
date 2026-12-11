#!/usr/bin/env python3
"""Tests for floor.py's arithmetic: `python3 -m unittest test_floor.py`.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.85. Prior: none (new file).
"""

import unittest

import floor

SET = {
    "passages": [{"id": "garden", "text": "Tomatoes go on the south wall."}, {"id": "bike", "text": "The bike is a Trek."}],
    "questions": [
        {"id": "q1", "kind": "on", "answer": "garden", "text": "Where do the tomatoes go?"},
        {"id": "q2", "kind": "on", "answer": "bike", "text": "bike?"},
        {"id": "q3", "kind": "off", "tag": "unrelated", "text": "How do I sleep better?"},
        {"id": "q4", "kind": "off", "tag": "same-topic", "text": "How do I grow potatoes?"},
    ],
}
RESULT = {
    "model": "stub", "dim": 3, "passages": ["garden", "bike"],
    "rows": [
        {"id": "q1", "kind": "on", "answer": "garden", "asQuery": [0.60, 0.10], "asPassage": [0.65, 0.30]},
        {"id": "q2", "kind": "on", "answer": "bike", "asQuery": [0.31, 0.29], "asPassage": [0.20, 0.40]},
        {"id": "q3", "kind": "off", "asQuery": [0.20, 0.15], "asPassage": [0.35, 0.33]},
        {"id": "q4", "kind": "off", "asQuery": [0.40, 0.05], "asPassage": [0.45, 0.20]},
    ],
}


class RowsTest(unittest.TestCase):
    def test_an_on_question_is_read_by_its_own_notes_cosine_not_the_best_one(self):
        table = floor.rows(SET, RESULT, "query")
        q2 = table[1]
        self.assertEqual((q2["answer_cos"], q2["best"], q2["best_note"], q2["rank"]), (0.29, 0.31, "garden", 2))

    def test_the_two_ways_of_embedding_the_question_are_read_from_their_own_columns(self):
        self.assertEqual(floor.rows(SET, RESULT, "query")[2]["best"], 0.20)
        self.assertEqual(floor.rows(SET, RESULT, "passage")[2]["best"], 0.35)


class ScoreTest(unittest.TestCase):
    def test_a_floor_keeps_what_is_at_or_over_it_and_leaks_the_same_way(self):
        s = floor.score(floor.rows(SET, RESULT, "query"), 0.29)
        self.assertEqual((s["kept"], s["on"], s["leaked"], s["off"]), (2, 2, 1, 2))
        self.assertEqual([r["id"] for r in s["leaks"]], ["q4"])

    def test_a_higher_floor_loses_the_weakly_matched_on_question(self):
        s = floor.score(floor.rows(SET, RESULT, "query"), 0.30)
        self.assertEqual([r["id"] for r in s["lost"]], ["q2"])

    def test_an_off_question_leaks_when_any_note_reaches_the_floor(self):
        s = floor.score(floor.rows(SET, RESULT, "passage"), 0.34)
        self.assertEqual(sorted(r["id"] for r in s["leaks"]), ["q3", "q4"])


if __name__ == "__main__":
    unittest.main()
