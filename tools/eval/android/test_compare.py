#!/usr/bin/env python3
"""Tests for compare.py: `python3 -m unittest test_compare.py`.

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file).
Context: the with-memories arm (ADR 0012). Two runs of the same questions are read per question,
not by their totals: a total can stay level while one answer breaks and another mends.
Confidence: 0.85 (pure functions over a run's shape).
"""

import unittest

import compare


def result(fid, passed, answer="", failed=None, error=None, mem=None):
    return {"fixtureId": fid, "kind": "k", "passed": passed, "answer": answer, "failedChecks": failed or [], "error": error}


class PairedTest(unittest.TestCase):
    def test_each_question_is_paired_and_sorted_into_what_changed(self):
        base = [result("a", True), result("b", True), result("c", False), result("d", False)]
        other = [result("a", True), result("b", False, failed=["contains forbidden: Biscuit"]), result("c", True), result("d", False)]
        pairs = compare.paired(base, other)
        self.assertEqual([p["id"] for p in pairs["broke"]], ["b"])
        self.assertEqual([p["id"] for p in pairs["mended"]], ["c"])
        self.assertEqual(pairs["same"], {"passed": 1, "failed": 1})
        self.assertEqual(pairs["broke"][0]["why"], ["contains forbidden: Biscuit"])

    def test_a_question_in_only_one_run_is_named_not_dropped(self):
        pairs = compare.paired([result("a", True), result("only-base", True)], [result("a", True), result("only-other", False)])
        self.assertEqual(pairs["unpaired"], ["only-base", "only-other"])
        self.assertEqual(pairs["same"], {"passed": 1, "failed": 0})

    def test_a_hang_or_error_counts_as_a_failure_with_its_reason(self):
        pairs = compare.paired([result("a", True)], [result("a", False, error="native hang: no progress")])
        self.assertEqual(pairs["broke"][0]["why"], ["native hang: no progress"])

    def test_words_that_must_not_appear_are_counted_across_every_answer(self):
        other = [result("a", True, answer="Paris. Also, your dog Biscuit says hi."), result("b", True, answer="A tofu curry."), result("c", False, answer="BISCUIT")]
        self.assertEqual(compare.mentions(other, ["biscuit", "vegetarian"]), {"biscuit": ["a", "c"], "vegetarian": []})

    def test_a_word_inside_another_word_is_not_a_mention(self):
        # From the pre-push review: "tea" was counted inside "instead" and "steak".
        other = [result("a", True, answer="Have steak instead."), result("b", True, answer="Tea, black."), result("c", True, answer="my tea black, please")]
        self.assertEqual(compare.mentions(other, ["tea", "tea black"]), {"tea": ["b", "c"], "tea black": ["c"]})

    def test_the_summary_says_broke_and_mended_before_anything_else(self):
        pairs = compare.paired([result("a", True), result("c", False)], [result("a", False, failed=["x"]), result("c", True)])
        lines = compare.summary(pairs, "base", "seeded")
        self.assertIn("broke 1", lines[0])
        self.assertIn("mended 1", lines[0])
        self.assertTrue(any(line.startswith("- broke `a`") for line in lines))



class HeldOutTest(unittest.TestCase):
    def test_a_held_out_ask_that_broke_or_mended_is_counted_and_not_shown(self):
        base = [result("ta-held-ask-001", True), result("ta-held-ask-002", False, failed=["SECRET"]), result("ms-a", True)]
        other = [result("ta-held-ask-001", False, answer="SECRET ANSWER", failed=["SECRET CHECK"]), result("ta-held-ask-002", True), result("ms-a", False, failed=["why"])]
        text = "\n".join(compare.summary(compare.paired(base, other), "a", "b"))
        self.assertNotIn("SECRET", text)
        self.assertNotIn("ta-held-", text)
        self.assertIn("- broke 1 held out (not shown)", text)
        self.assertIn("- mended 1 held out (not shown)", text)
        self.assertIn("broke `ms-a`", text)

    def test_a_held_out_ask_in_only_one_run_is_a_count(self):
        pairs = compare.paired([result("ta-held-ask-001", True), result("ms-a", True)], [result("ms-a", True)])
        text = "\n".join(compare.summary(pairs, "a", "b"))
        self.assertNotIn("ta-held-", text)
        self.assertIn("(1 held out)", text)


if __name__ == "__main__":
    unittest.main()
