#!/usr/bin/env python3
"""Tests for answers.py: `python3 -m unittest test_answers.py`.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: none (new file).
Context: a prompt change is read, not counted, so a run's answers have to be easy to read. The
reading aid lived in a gitignored scratch folder for two weeks and twice printed answers to the
held-out half of the tool asks. Here a held-out set is a count and nothing else.
Confidence: 0.85 (pure functions over a run's shape).
"""

import glob
import json
import os
import unittest

import answers


def result(fid, passed, answer="", failed=None, earlier=None, tokens=7):
    return {"fixtureId": fid, "passed": passed, "answer": answer, "failedChecks": failed or [], "earlier": earlier or [], "tokens": tokens}


class LinesTest(unittest.TestCase):
    def test_each_answer_is_printed_under_its_verdict(self):
        out = answers.lines([result("ms-lunch", True, "A lentil soup."), result("ms-snack", False, "Peanut butter.", failed=["contains forbidden: peanut"])])
        self.assertEqual(out[0], "PASS ms-lunch  [7 tok]")
        self.assertEqual(out[1], "     A lentil soup.")
        self.assertEqual(out[2], "FAIL ms-snack  [7 tok]")
        self.assertEqual(out[4], "     why: contains forbidden: peanut")

    def test_earlier_turns_are_printed_before_the_answer_they_led_to(self):
        out = answers.lines([result("mt-a", True, "Yes.", earlier=[{"asked": "I have a dog.", "answer": "Lovely."}])])
        self.assertEqual(out[:2], ["     > I have a dog.", "     < Lovely."])
        self.assertEqual(out[2], "PASS mt-a  [7 tok]")

    def test_a_long_answer_is_one_line_cut_to_the_width(self):
        out = answers.lines([result("a", True, "one\ntwo " + "x" * 900)], width=40)
        self.assertEqual(out[1], "     " + ("one / two " + "x" * 900)[:40])

    def test_only_keeps_the_ids_that_hold_the_word(self):
        out = answers.lines([result("ms-lunch", True, "soup"), result("ml-veg", True, "dal")], only="ml-")
        self.assertEqual([l for l in out if l.startswith("PASS")], ["PASS ml-veg  [7 tok]"])

    def test_failed_keeps_only_what_failed(self):
        out = answers.lines([result("a", True, "x"), result("b", False, "y")], failed_only=True)
        self.assertEqual([l.split()[1] for l in out if l[:4] in ("PASS", "FAIL")], ["b"])


class HeldOutTest(unittest.TestCase):
    def test_a_held_out_set_is_counted_and_never_printed(self):
        held = [result("ta-held-01", True, "SECRET ONE"), result("ta-held-02", False, "SECRET TWO", failed=["SECRET WHY"], earlier=[{"asked": "SECRET ASK", "answer": "SECRET REPLY"}])]
        out = answers.lines(held + [result("ta-dev-01", True, "fine")])
        text = "\n".join(out)
        self.assertNotIn("SECRET", text)
        self.assertNotIn("ta-held-0", text)
        self.assertIn("held out (ta-held): 1 of 2 passed; answers are not shown", out)

    def test_only_cannot_ask_a_held_out_answer_back(self):
        out = answers.lines([result("ta-held-01", False, "SECRET")], only="ta-held-01", failed_only=True)
        self.assertNotIn("SECRET", "\n".join(out))

    def test_every_id_in_a_held_fixture_file_is_one_this_hides(self):
        here = os.path.dirname(os.path.abspath(__file__))
        shown = read = 0
        for path in glob.glob(os.path.join(here, "fixtures", "*-held.json")):
            with open(path) as f:
                items = json.load(f)
            read += len(items)
            shown += sum(1 for item in items if not answers.held(item.get("id", "")))
        self.assertGreater(read, 0, "no held-out items were read: this test would pass on anything")
        # A count only: a failure here must not print an id from the held half.
        self.assertEqual(shown, 0, f"{shown} held-out ids would be printed")


class ShownTest(unittest.TestCase):
    def test_held_ids_become_one_count(self):
        self.assertEqual(answers.shown(["ms-a", "ta-held-ask-001", "ta-held-not-002"]), ["ms-a", "(2 held out)"])
        self.assertEqual(answers.shown(["ms-a"]), ["ms-a"])
        self.assertEqual(answers.shown([]), [])

    def test_a_result_with_no_id_is_not_a_crash(self):
        self.assertEqual(answers.lines([{"fixtureId": None, "passed": True, "answer": "x"}])[0], "PASS ?  [? tok]")


class SummaryTest(unittest.TestCase):
    def test_the_head_line_counts_the_whole_cell(self):
        self.assertEqual(answers.head("gemma.json", [result("a", True), result("b", False)]), "== gemma.json: 1/2")


if __name__ == "__main__":
    unittest.main()
