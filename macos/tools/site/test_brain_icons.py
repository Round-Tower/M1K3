"""The brain icons: current, the app's own face, growing Mini to Lil to Big, and used where the site names the models.

Signed: Kev + claude-opus-5.6, 2026-12-24, Confidence 0.9. Prior: none (new file).
"""
import re

import brain_icons

SITE = brain_icons.OUT.parent


def test_the_committed_icons_are_current():
    assert brain_icons.main(["--check"]) == 0


def test_the_face_is_the_apps_own():
    swift = (SITE.parent / "macos/Sources/M1K3LiveActivity/TurnFace.swift").read_text(encoding="utf-8")
    assert f"cols = {brain_icons.COLS}\n" in swift and f"rows = {brain_icons.ROWS}\n" in swift
    assert f"mouthRow = {brain_icons.MOUTH_ROW}\n" in swift
    for side, (col, row) in zip(("left", "right"), brain_icons.EYES, strict=True):
        assert f"{side}Eye = Cell(col: {col}, row: {row})" in swift


def test_the_faces_grow_from_mini_to_big():
    assert list(brain_icons.SIZES) == ["mini", "lil", "big"]
    assert list(brain_icons.SIZES.values()) == sorted(set(brain_icons.SIZES.values()))


def test_the_home_page_and_the_guide_show_all_three_once_as_decoration():
    for page in ("index.html", "qwen-gemma-mac-iphone.html"):
        text = (SITE / page).read_text(encoding="utf-8")
        for name in brain_icons.SIZES:
            tags = re.findall(rf'<img[^>]*src="/icons/brain-{name}\.svg"[^>]*>', text)
            assert len(tags) == 1, (page, name)
            # The brain's name is right beside it, so a screen reader should not hear it twice.
            assert 'alt=""' in tags[0], (page, name)
