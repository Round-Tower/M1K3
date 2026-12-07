#!/usr/bin/env python3
"""Tests for look.py's pure parts: `python3 -m unittest test_look.py`.

Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (the command shapes and the table; what
a phone does with them is seen only by running). Prior: none (new file).
"""

import unittest

import look
import run


class PathsTest(unittest.TestCase):
    def test_the_picture_and_the_result_sit_where_the_apps_door_looks(self):
        outside = look.paths(run.Transport("outside"), "shapes.png")
        self.assertEqual(outside.picture, run.OUTSIDE_EVAL_DIR + "/m1k3_look.png")
        self.assertEqual(outside.result, run.OUTSIDE_EVAL_DIR + "/m1k3_look_result.json")
        private = look.paths(run.Transport("run-as"), "clip.wav")
        self.assertEqual(private.picture, "/data/data/app.m1k3/files/m1k3_look.wav")

    def test_a_file_that_is_not_a_picture_or_a_sound_is_refused(self):
        with self.assertRaises(ValueError):
            look.paths(run.Transport("outside"), "notes.txt")

    def test_outside_the_folder_and_the_picture_are_opened_to_the_app(self):
        t = run.Transport("outside")
        steps = look.push_steps(t, "/tmp/shapes.png", look.paths(t, "shapes.png").picture)
        self.assertEqual(steps[0], ["shell", "mkdir", "-p", run.OUTSIDE_EVAL_DIR])
        self.assertIn(["shell", "chmod", "777", run.OUTSIDE_EVAL_DIR], steps)
        self.assertEqual(steps[-1][:3], ["shell", "chmod", "666"])

    def test_run_as_copies_through_the_shells_folder(self):
        t = run.Transport("run-as")
        steps = look.push_steps(t, "/tmp/shapes.png", look.paths(t, "shapes.png").picture)
        self.assertEqual(steps[0][0], "push")
        self.assertEqual(steps[-1][:4], ["shell", "run-as", "app.m1k3", "cp"])


class LaunchTest(unittest.TestCase):
    def test_the_launch_names_the_picture_the_result_and_the_backend(self):
        p = look.paths(run.Transport("outside"), "shapes.png")
        args = look.launch_args(p, backend="gpu", media=True, ask=None)
        self.assertEqual(args[:5], ["shell", "am", "start", "-n", run.ACTIVITY])
        self.assertEqual(args[args.index("m1k3.eval.look") + 1], p.picture)
        self.assertEqual(args[args.index("m1k3.eval.out") + 1], p.result)
        self.assertEqual(args[args.index("m1k3.eval.look.backend") + 1], "gpu")
        self.assertNotIn("m1k3.eval.look.media", args)
        self.assertNotIn("m1k3.eval.look.ask", args)

    def test_text_only_is_said_as_a_boolean(self):
        p = look.paths(run.Transport("outside"), "shapes.png")
        args = look.launch_args(p, backend="cpu", media=False, ask=None)
        i = args.index("m1k3.eval.look.media")
        self.assertEqual(args[i - 1 : i + 2], ["--ez", "m1k3.eval.look.media", "false"])

    def test_a_question_reaches_the_phones_shell_as_one_word(self):
        # adb joins its arguments with spaces and the phone's shell parses the line again.
        p = look.paths(run.Transport("outside"), "shapes.png")
        args = look.launch_args(p, backend="cpu", media=True, ask="What's here; and $(id)?")
        said = args[args.index("m1k3.eval.look.ask") + 1]
        self.assertEqual(said, "'What'\"'\"'s here; and $(id)?'")

    def test_an_unknown_backend_is_refused(self):
        with self.assertRaises(ValueError):
            look.launch_args(look.paths(run.Transport("outside"), "shapes.png"), backend="npu", media=True, ask=None)


class TableTest(unittest.TestCase):
    GPU = {"probe": "look", "media": True, "backend": "gpu", "loadMs": 2900, "firstMs": 640, "totalMs": 4100,
           "pssLoadedKb": 2_900_000, "pssAfterKb": 3_050_000, "said": "A red circle, a blue square and a green triangle."}
    GPU_TEXT = {"probe": "look", "media": False, "backend": "gpu", "loadMs": 2500, "firstMs": 500, "totalMs": 2000,
                "pssLoadedKb": 2_600_000, "pssAfterKb": 2_650_000, "said": "I can't see a picture."}

    def test_a_row_reads_in_seconds_and_megabytes(self):
        row = look.table([{**self.GPU, "peakPssKb": 3_100_000, "inFront": "5 of 5"}])[2]
        self.assertEqual(row, "| gpu | picture | 2.9 s | 0.6 s | 4.1 s | 2,832 MB | 2,979 MB | 3,027 MB | 5 of 5 |")

    def test_a_cell_that_failed_or_never_reported_leaves_gaps_and_its_reason(self):
        rows = look.table([{"probe": "look", "media": True, "backend": "cpu", "error": "IllegalStateException: no file"}, {"backend": "gpu", "media": False, "missing": True}])
        self.assertEqual(rows[2], "| cpu | picture | — | — | — | — | — | — | — |")
        self.assertIn("cpu picture: IllegalStateException: no file", "\n".join(rows))
        self.assertIn("gpu text only: no result came back", "\n".join(rows))

    def test_the_encoders_cost_is_the_difference_between_the_two_loads(self):
        cost = look.encoders_cost([self.GPU, self.GPU_TEXT])
        self.assertEqual(cost, {"gpu": {"loadMs": 400, "pssLoadedKb": 300_000}})

    def test_no_pair_is_no_cost(self):
        self.assertEqual(look.encoders_cost([self.GPU]), {})
        self.assertEqual(look.encoders_cost([self.GPU, {"backend": "gpu", "media": False, "error": "x"}]), {})


class ChecksTest(unittest.TestCase):
    def test_the_stock_picture_is_seen_when_two_of_its_three_shapes_are_named(self):
        self.assertTrue(look.saw_the_shapes("A red circle and a blue square on a white background."))
        self.assertTrue(look.saw_the_shapes("There is a green TRIANGLE below a Circle."))
        self.assertFalse(look.saw_the_shapes("A photo of a dog on a beach."))
        self.assertFalse(look.saw_the_shapes(None))


if __name__ == "__main__":
    unittest.main()
