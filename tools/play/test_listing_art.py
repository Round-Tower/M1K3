"""listing_art.py's arithmetic: the mark, where a capture sits, the captions file. Nothing is drawn.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.8, Prior: none (new file).
"""
import pathlib
import re
import shutil

import listing_art
import pytest

ROOT = pathlib.Path(__file__).resolve().parents[2]


def test_the_mark_is_the_launchers_thirteen_cells():
    """The same cells as the app's own launcher foreground, so the store icon cannot drift from it."""
    drawable = (ROOT / "app/composeApp/src/androidMain/res/drawable/ic_launcher_foreground.xml").read_text(encoding="utf8")
    cells = {(int(x) // 100, int(y) // 100) for x, y in re.findall(r"M(\d+),(\d+)h92v92h-92z", drawable)}
    assert len(cells) == 13
    assert set(listing_art.ON) == cells


def test_the_icons_mark_is_half_its_width_and_centred():
    cells = listing_art.mark_cells(256, (128, 128))
    left = min(x for x, _, _ in cells)
    right = max(x + side for x, _, side in cells)
    top = min(y for _, y, _ in cells)
    bottom = max(y + side for _, y, side in cells)
    assert left - 128 == pytest.approx(384 - right) and top - 128 == pytest.approx(384 - bottom)
    assert 128 <= left and right <= 384 and right - left > 250
    assert listing_art.icon_svg().count("<rect") == 14  # the ground, and thirteen cells


def test_a_tall_capture_keeps_its_shape_under_the_caption():
    w, h, x, y = listing_art.shot_layout((1080, 2400))
    assert w / h == pytest.approx(1080 / 2400, abs=0.001)
    assert y == listing_art.CAPTION_BAND and y + h <= listing_art.SHOT[1]
    assert x == (listing_art.SHOT[0] - w) // 2 and x >= listing_art.SHOT_MARGIN


def test_the_screenshot_canvas_is_one_play_takes():
    short, long = sorted(listing_art.SHOT)
    assert 320 <= short and long <= 3840 and long <= 2 * short


def test_captions_are_read_in_order_and_a_bad_line_is_named(tmp_path):
    file = tmp_path / "captions.tsv"
    file.write_text("# the set\n01.png\tchat\tANSWERS WRITTEN|ON YOUR PHONE\n\n02.png\tvoice\tTALK TO IT\n", encoding="utf8")
    assert listing_art.read_captions(file) == [("01.png", "chat", "ANSWERS WRITTEN|ON YOUR PHONE"), ("02.png", "voice", "TALK TO IT")]
    file.write_text("01.png\tchat\n", encoding="utf8")
    with pytest.raises(ValueError, match="line 1"):
        listing_art.read_captions(file)


def test_a_set_that_fails_part_way_leaves_the_old_pictures_as_they_were(tmp_path, monkeypatch):
    captures = tmp_path / "captures"
    captures.mkdir()
    (captures / "captions.tsv").write_text("a.png\tone\tONE\nb.png\ttwo\tTWO\n", encoding="utf8")
    monkeypatch.setattr(listing_art, "PICTURES", tmp_path / "pictures")
    # This test is about the swap, and runs where there is no ImageMagick to measure type with (CI).
    monkeypatch.setattr(listing_art, "caption_problem", lambda caption: "")
    folder = tmp_path / "pictures/phone/en-US"
    folder.mkdir(parents=True)
    (folder / "01-old.png").write_bytes(b"the set that was looked at")
    drawn = []

    def draw(capture, caption, out):
        if capture.name == "b.png":
            raise RuntimeError("the second capture will not draw")
        out.write_bytes(b"new")
        drawn.append(out)

    monkeypatch.setattr(listing_art, "render_shot", draw)
    with pytest.raises(RuntimeError):
        listing_art.main(["shots", "--captures", str(captures)])
    assert [p.name for p in folder.iterdir()] == ["01-old.png"]

    monkeypatch.setattr(listing_art, "render_shot", lambda capture, caption, out: out.write_bytes(b"new"))
    assert listing_art.main(["shots", "--captures", str(captures)]) == 0
    assert sorted(p.name for p in folder.iterdir()) == ["01-one.png", "02-two.png"]


@pytest.mark.skipif(shutil.which("magick") is None, reason="measuring type needs ImageMagick")
def test_a_caption_wider_than_the_picture_is_refused_not_clipped():
    assert listing_art.caption_problem("ASK ANYTHING|ANSWERED ON YOUR PHONE") == ""
    problem = listing_art.caption_problem("SHORT|THIS LINE IS FAR TOO LONG TO FIT ACROSS ONE PHONE SCREENSHOT")
    assert "THIS LINE IS FAR TOO LONG" in problem and "px" in problem
    assert "3 lines" in listing_art.caption_problem("ONE|TWO|THREE")
    # ImageMagick reads `label:@name` as "the text is in the file `name`": a caption is never a path.
    assert "@" in listing_art.caption_problem("@/etc/hosts")
