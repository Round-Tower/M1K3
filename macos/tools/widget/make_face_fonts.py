#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["fonttools==4.69.1"]
# ///
"""Draw the Home Screen face's fonts from face_frames.json.

  make_face_fonts.py            write the fonts into M1K3LiveActivityExtension/Fonts/
  make_face_fonts.py --check    exit 1 if the committed fonts differ from what the source draws

Why fonts: a widget is a picture WidgetKit archives, and the one thing in it that changes every second is
a timer `Text`. Set that timer in a font whose digit glyphs are whole drawn rows of a face, show one digit
of it through a clipped window, and the row changes once a second with public API only (seconds' last
digit, tens of seconds, minutes' last digit). Tried on an iPhone 17 Pro, iOS 27.2, 2026-12-28.

Every glyph is drawn here from the pixel maps in face_frames.json; nothing is taken from another font.
In each font: the digits 0-9 are a whole row (7 cells), the map's own characters are one cell each, and
every separator a timer can print (the colon, a full stop, bidi marks) is empty with no width, so only
the digits take room. Other scripts' digits (Arabic-Indic, Persian, Devanagari, Bengali) map to the same
rows, so a phone that counts in them still draws the face.

Output is byte-stable (fixed timestamps), so --check can compare files.

Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.8 (the trick is proven on one phone; FaceWidgetFontTests
reads every built glyph back against the source), Prior: none (new file; a scratch version of the idea
built its rows from Silkscreen's outlines, this one draws its own).
"""

from __future__ import annotations

import argparse
import json
import sys
import tempfile
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "face_frames.json"
OUT = HERE.parent.parent / "M1K3LiveActivityExtension" / "Fonts"

# Empty and zero-width: everything a timer prints that is not a digit.
SEPARATORS = [0x3A, 0x2E, 0x2C, 0x2236, 0x066B, 0x200E, 0x200F, 0x061C, 0x2012, 0x2013, 0x2026, 0x00A0, 0x202F]
# Other scripts' zeroes: each run of ten maps to this font's rows.
DIGIT_ZEROES = [0x30, 0x0660, 0x06F0, 0x0966, 0x09E6]
# 2026-12-28 00:00 UTC in the font epoch (seconds since 1904): fixed, so the files are byte-stable.
STAMP = 3_881_260_800


def runs(row: str) -> list[tuple[int, int]]:
    """The lit runs in one pixel row: (first column, one past the last)."""
    found, start = [], None
    for col, mark in enumerate(row + "."):
        if mark == "#" and start is None:
            start = col
        elif mark != "#" and start is not None:
            found.append((start, col))
            start = None
    return found


def rects(bitmap: list[str], pixel: int, cell_height: int, x_offset: int = 0) -> list[tuple[int, int, int, int]]:
    """Rectangles (x0, y0, x1, y1) in font units. The baseline is the bottom of the last row but one."""
    out = []
    for row_index, row in enumerate(bitmap):
        top = (cell_height - 1 - row_index) * pixel
        for first, past in runs(row):
            out.append((x_offset + first * pixel, top - pixel, x_offset + past * pixel, top))
    return out


def glyph_from(shapes: list[tuple[int, int, int, int]]):
    pen = TTGlyphPen(None)
    for x0, y0, x1, y1 in shapes:
        pen.moveTo((x0, y0))
        pen.lineTo((x0, y1))
        pen.lineTo((x1, y1))
        pen.lineTo((x1, y0))
        pen.closePath()
    return pen.glyph()


def validate(source: dict) -> None:
    width, height, cells = source["cellWidth"], source["cellHeight"], source["rowCells"]
    for char, bitmap in source["glyphs"].items():
        if len(bitmap) != height or any(len(row) != width or set(row) - set("#.") for row in bitmap):
            raise SystemExit(f"glyph {char!r} is not {width}x{height} of '#' and '.'")
    for name, frames in source["fonts"].items():
        if len(frames) != 10:
            raise SystemExit(f"{name} needs ten frames, one a digit; it has {len(frames)}")
        for frame in frames:
            if len(frame) != cells or any(char not in source["glyphs"] for char in frame):
                raise SystemExit(f"{name}: frame {frame!r} is not {cells} drawn characters")


def build(name: str, frames: list[str], source: dict) -> bytes:
    pixel, width, height = source["pixel"], source["cellWidth"], source["cellHeight"]
    advance = width * pixel
    glyphs, metrics, cmap = {}, {}, {}

    def add(glyph_name: str, shapes, glyph_advance: int) -> None:
        glyphs[glyph_name] = glyph_from(shapes)
        metrics[glyph_name] = (glyph_advance, min((shape[0] for shape in shapes), default=0))

    add(".notdef", [], advance)
    add("blank", [], 0)
    for code in SEPARATORS:
        cmap[code] = "blank"
    for char, bitmap in source["glyphs"].items():
        glyph_name = f"cell{ord(char):04X}"
        add(glyph_name, rects(bitmap, pixel, height), advance)
        cmap[ord(char)] = glyph_name
    for digit, frame in enumerate(frames):
        shapes = []
        for index, char in enumerate(frame):
            shapes += rects(source["glyphs"][char], pixel, height, x_offset=index * advance)
        glyph_name = f"row{digit}"
        add(glyph_name, shapes, advance * len(frame))
        for zero in DIGIT_ZEROES:
            cmap[zero + digit] = glyph_name

    ascent, descent = (height - 1) * pixel, pixel
    builder = FontBuilder(height * pixel, isTTF=True)
    builder.setupGlyphOrder(list(glyphs))
    builder.setupCharacterMap(cmap)
    builder.setupGlyf(glyphs)
    builder.setupHorizontalMetrics(metrics)
    builder.setupHorizontalHeader(ascent=ascent, descent=-descent, lineGap=0)
    builder.setupNameTable({"familyName": name, "styleName": "Regular", "psName": name, "fullName": name})
    builder.setupOS2(
        version=4, sTypoAscender=ascent, sTypoDescender=-descent, sTypoLineGap=0,
        usWinAscent=ascent, usWinDescent=descent, fsSelection=0x40 | 0x80,  # regular, use the typo metrics
    )
    builder.setupPost()
    builder.setupHead(created=STAMP, modified=STAMP)
    font = builder.font
    font.recalcTimestamp = False
    with tempfile.TemporaryDirectory() as scratch:
        path = Path(scratch) / f"{name}.ttf"
        font.save(path)
        return path.read_bytes()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="compare with the committed fonts; write nothing")
    args = parser.parse_args()

    source = json.loads(SOURCE.read_text())
    validate(source)
    stale = []
    for name, frames in source["fonts"].items():
        data = build(name, frames, source)
        target = OUT / f"{name}.ttf"
        if args.check:
            if not target.exists() or target.read_bytes() != data:
                stale.append(target.name)
        else:
            OUT.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            print(f"wrote {target.relative_to(HERE.parent.parent)} ({len(data)} bytes)")
    if stale:
        print(f"out of date: {', '.join(stale)}. Run make_face_fonts.py and commit the fonts.", file=sys.stderr)
        return 1
    if args.check:
        print(f"{len(source['fonts'])} fonts match face_frames.json")
    return 0


if __name__ == "__main__":
    sys.exit(main())
