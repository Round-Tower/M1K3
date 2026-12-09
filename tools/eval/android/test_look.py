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

    def test_a_folder_the_app_already_owns_is_not_a_failure(self):
        # Seen on the emulator: the second cell's chmod on the folder was refused (the app owned
        # it by then), though the app can read its own folder whatever its mode.
        self.assertTrue(look.may_fail(["shell", "chmod", "777", run.OUTSIDE_EVAL_DIR]))
        self.assertFalse(look.may_fail(["push", "/tmp/shapes.png", "/x"]))
        self.assertFalse(look.may_fail(["shell", "chmod", "666", "/x"]))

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
        args = look.launch_args(p, backend="cpu", media=False, ask=None, show=False)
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


class CellsTest(unittest.TestCase):
    def test_three_cells_a_backend_tell_the_costs_apart(self):
        self.assertEqual([c.name for c in look.CELLS], ["a look", "encoders, no picture", "no encoders"])
        self.assertEqual([(c.media, c.show) for c in look.CELLS], [(True, True), (True, False), (False, False)])

    def test_the_launch_says_which_cell_it_is(self):
        p = look.paths(run.Transport("outside"), "shapes.png")
        unused = look.launch_args(p, backend="cpu", media=True, ask=None, show=False)
        i = unused.index("m1k3.eval.look.show")
        self.assertEqual(unused[i - 1 : i + 2], ["--ez", "m1k3.eval.look.show", "false"])
        self.assertNotIn("m1k3.eval.look.media", unused)
        self.assertNotIn("m1k3.eval.look.show", look.launch_args(p, backend="cpu", media=True, ask=None, show=True))


class FrontTest(unittest.TestCase):
    """The same lesson as run.py's: a look after the answer finds the app behind, because the probe
    has closed its own screen. Seen on the emulator: a five-second cell read "0 of 1"."""

    def test_a_look_counts_only_while_the_result_has_not_been_written(self):
        front = run.new_front_tally()
        look.tally(front, "top-app", result_written=False)
        look.tally(front, "background", result_written=True)
        look.tally(front, None, result_written=False)
        self.assertEqual(front, {"placeChecks": 1, "behindChecks": 0})


class TableTest(unittest.TestCase):
    LOOK = {"probe": "look", "media": True, "show": True, "backend": "gpu", "loadMs": 2900, "firstMs": 640, "totalMs": 4100,
            "pssLoadedKb": 900_000, "pssAfterKb": 3_050_000, "said": "A red circle, a blue square and a green triangle."}
    UNUSED = {"probe": "look", "media": True, "show": False, "backend": "gpu", "loadMs": 2800, "firstMs": 500, "totalMs": 2000,
              "pssLoadedKb": 880_000, "pssAfterKb": 2_750_000, "said": "I can't see a picture."}
    BARE = {"probe": "look", "media": False, "show": False, "backend": "gpu", "loadMs": 2500, "firstMs": 500, "totalMs": 2000,
            "pssLoadedKb": 850_000, "pssAfterKb": 2_650_000, "said": "I can't see a picture."}

    def test_a_row_reads_in_seconds_and_megabytes_and_names_its_cell(self):
        rows = look.table([{**self.LOOK, "inFront": "5 of 5"}, self.UNUSED, self.BARE])
        self.assertEqual(rows[2], "| gpu | a look | 2.9 s | 0.6 s | 4.1 s | — | 2,979 MB | 5 of 5 |")
        self.assertEqual(rows[3], "| gpu | encoders, no picture | 2.8 s | 0.5 s | 2.0 s | — | 2,686 MB | — |")
        self.assertEqual(rows[4], "| gpu | no encoders | 2.5 s | 0.5 s | 2.0 s | — | 2,588 MB | — |")

    def test_the_second_ask_sits_beside_the_first_as_first_word_then_whole_answer(self):
        rows = look.table([{**self.BARE, "againFirstMs": 450, "againTotalMs": 1900}])
        self.assertEqual(rows[2], "| gpu | no encoders | 2.5 s | 0.5 s | 2.0 s | 0.5 s, 1.9 s | 2,588 MB | — |")

    def test_a_first_look_that_loaded_the_encoders_says_what_that_load_took(self):
        # The app loads for text alone; the first look frees the model and loads it again with
        # the encoders, and that load is inside the look's first word.
        first = {**self.LOOK, "firstMs": 7400, "totalMs": 9700, "reloadMs": 3300, "againFirstMs": 4100, "againTotalMs": 6400}
        self.assertEqual(look.first_looks([first, self.UNUSED, self.BARE]),
                         ["gpu: the first look loaded the model again with its encoders (3.3 s of its 7.4 s to a first word); "
                          "the look after it began at 4.1 s."])
        self.assertEqual(look.first_looks([self.LOOK]), [])

    def test_a_cell_that_failed_or_never_reported_leaves_gaps_and_its_reason(self):
        rows = look.table([{"probe": "look", "media": True, "show": True, "backend": "cpu", "error": "IllegalStateException: no file"},
                           {"backend": "gpu", "media": False, "show": False, "missing": True}])
        self.assertEqual(rows[2], "| cpu | a look | — | — | — | — | — | — |")
        self.assertIn("cpu a look: IllegalStateException: no file", "\n".join(rows))
        self.assertIn("gpu no encoders: no result came back", "\n".join(rows))

    def test_the_costs_are_read_after_an_answer_not_after_the_load(self):
        # Straight after a load the weights are not paged in: the emulator read 505 MB for a load
        # WITH the encoders and 858 MB for one without.
        costs = look.costs([self.LOOK, self.UNUSED, self.BARE])
        self.assertEqual(costs, {"gpu": {"encodersKb": 100_000, "lookKb": 300_000, "loadMs": 300}})

    def test_a_cost_needs_both_its_cells(self):
        self.assertEqual(look.costs([self.LOOK]), {})
        self.assertEqual(look.costs([self.LOOK, self.UNUSED]), {"gpu": {"lookKb": 300_000}})
        self.assertEqual(look.costs([self.LOOK, {**self.UNUSED, "error": "x", "pssAfterKb": None}, self.BARE]), {})


class ChecksTest(unittest.TestCase):
    def test_the_stock_picture_is_seen_when_two_of_its_three_shapes_are_named(self):
        self.assertTrue(look.saw_the_shapes("A red circle and a blue square on a white background."))
        self.assertTrue(look.saw_the_shapes("There is a green TRIANGLE below a Circle."))
        self.assertFalse(look.saw_the_shapes("A photo of a dog on a beach."))
        self.assertFalse(look.saw_the_shapes(None))


if __name__ == "__main__":
    unittest.main()
