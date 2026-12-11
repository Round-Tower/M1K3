#!/usr/bin/env python3
"""The Play listing's pictures, drawn from the brand's own sources. Nothing here talks to Play.

    listing_art.py icon                      app/store/play/pictures/icon.png (512×512)
    listing_art.py feature                   app/store/play/pictures/feature_graphic.png (1024×500)
    listing_art.py shots --captures DIR      DIR/captions.tsv → app/store/play/pictures/phone/en-US/

The icon is the launcher's: the 5×5, 13-cell pixel M (`ON`, the map in
macos/tools/icons/brand/build_m_mark.py and in the app's ic_launcher_foreground.xml), white on the
launcher's near-black. A launcher masks the adaptive icon to its middle two thirds, where the mark is
about half the width; Play masks nothing but the corners, so here the mark is drawn at half the width.

The feature graphic is the App Store creative's scene (macos/tools/site/store_creative.py: the Life
field and the Phosphor Fox) on Play's canvas, with no words, so it serves every language.

A phone screenshot is a REAL capture of the app (`adb exec-out screencap -p`), set under one line of
caption on a 1080×1920 canvas. Play refuses a picture whose long side is more than twice its short
one, and a modern phone's screen is taller than that, so a capture cannot go up as it is.
`captions.tsv` is one picture a line, in order: `<capture file>⇥<name>⇥<caption>` (a `|` in the
caption starts its second line).

Needs rsvg-convert (librsvg) and magick (ImageMagick); `feature` also needs numpy. tools/play/listing.py
--check judges what this writes.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.6, Prior: none (new file).
  Context: Kev, 2026-12-11: "we also need to setup the listing, icons, screenshots etc". The sizes
  are Play's published ones; how Play's own corner mask sits on the icon was not seen on a device
  when this was written.
"""
from __future__ import annotations

import argparse
import pathlib
import shutil
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
PICTURES = ROOT / "app/store/play/pictures"
FONT = ROOT / "app/composeApp/src/androidMain/res/font/silkscreen_regular.ttf"  # the app's pixel titles
BACKGROUND = "#0E0E10"  # res/values/ic_launcher_background.xml
INK = "#FFFFFF"

# Which cells of the 5×5 grid are on (column, row). The same map as the launcher's foreground.
ON = [
    (0, 0), (4, 0),
    (0, 1), (1, 1), (3, 1), (4, 1),
    (0, 2), (2, 2), (4, 2),
    (0, 3), (4, 3),
    (0, 4), (4, 4),
]
GRID = 5
ICON = 512
MARK_OF_ICON = 0.5
FEATURE = (1024, 500)
SHOT = (1080, 1920)
CAPTION_BAND = 300   # pixels at the top of a screenshot kept for its caption
SHOT_MARGIN = 60     # under the capture


def mark_cells(size: float, origin: tuple[float, float]) -> list[tuple[float, float, float]]:
    """(x, y, side) for each lit cell of a mark `size` wide whose top-left is `origin`. A cell fills
    92% of its pitch, as in the launcher's drawable."""
    pitch = size / GRID
    side, inset = pitch * 0.92, pitch * 0.04
    return [(origin[0] + c * pitch + inset, origin[1] + r * pitch + inset, side) for c, r in ON]


def icon_svg(size: int = ICON) -> str:
    mark = size * MARK_OF_ICON
    start = (size - mark) / 2
    cells = "".join('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f"/>' % (x, y, s, s)
                    for x, y, s in mark_cells(mark, (start, start)))
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">'
            '<rect width="%d" height="%d" fill="%s"/><g fill="%s">%s</g></svg>'
            % (size, size, size, size, size, size, BACKGROUND, INK, cells))


def shot_layout(capture: tuple[int, int]) -> tuple[int, int, int, int]:
    """Where a capture sits on the screenshot canvas: (width, height, x, y). It keeps its shape, fills
    the height under the caption band, and is centred."""
    width, height = capture
    room = SHOT[1] - CAPTION_BAND - SHOT_MARGIN
    scale = min(room / height, (SHOT[0] - 2 * SHOT_MARGIN) / width)
    w, h = round(width * scale), round(height * scale)
    return w, h, (SHOT[0] - w) // 2, CAPTION_BAND


def read_captions(path: pathlib.Path) -> list[tuple[str, str, str]]:
    """[(capture file, name, caption)] from captions.tsv; blank lines and # lines are skipped."""
    rows = []
    for number, line in enumerate(path.read_text(encoding="utf8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 3 or not all(part.strip() for part in parts):
            raise ValueError("%s line %d: expected <capture file>, <name>, <caption>, tab-separated" % (path, number))
        rows.append((parts[0].strip(), parts[1].strip(), parts[2].strip()))
    return rows


CAPTION_POINTS = 58
CAPTION_LINES_MAX = 2


def caption_problem(caption: str) -> str:
    """Why this caption will not fit its band, or "". ImageMagick clips what does not fit and says
    nothing, so each line is measured first, in the face and size it will be drawn in."""
    lines = caption.split("|")
    if len(lines) > CAPTION_LINES_MAX:
        return "%r: %d lines; the band holds %d" % (caption, len(lines), CAPTION_LINES_MAX)
    room = SHOT[0] - 2 * SHOT_MARGIN
    for line in lines:
        if line.startswith("@"):  # ImageMagick reads `label:@name` and `caption:@name` as "the text is in that file"
            return "%r starts with @, which ImageMagick reads as a file to take the words from" % line
        measured = subprocess.run([tool("magick", "brew install imagemagick"), "-font", str(FONT), "-pointsize", str(CAPTION_POINTS),
                                   "label:" + line, "-format", "%w", "info:"], check=True, capture_output=True, text=True).stdout
        if int(measured) > room:
            return "%r is %s px wide in the caption's type; the picture has %d px for it" % (line, measured.strip(), room)
    return ""


def tool(name: str, hint: str) -> str:
    found = shutil.which(name)
    if not found:
        sys.exit("error: %s is not installed (%s)" % (name, hint))
    return found


def flat_png(source: pathlib.Path, out: pathlib.Path, size: tuple[int, int], alpha: bool = False) -> None:
    """Resize to `size` and write a PNG with nothing see-through in it. 24-bit is the only PNG Play
    takes for a screenshot or the feature graphic; its icon is 32-bit (`alpha`), every pixel opaque."""
    kind = ["-alpha", "on", "-define", "png:color-type=6"] if alpha else ["-define", "png:color-type=2"]
    subprocess.run([tool("magick", "brew install imagemagick"), str(source), "-background", BACKGROUND, "-alpha", "remove",
                    "-alpha", "off", "-resize", "%dx%d!" % size, "-strip", "-depth", "8", *kind, str(out)], check=True)


def render_icon(out: pathlib.Path) -> None:
    with tempfile.TemporaryDirectory() as tmp:
        raw = pathlib.Path(tmp) / "icon.png"
        subprocess.run([tool("rsvg-convert", "brew install librsvg"), "-f", "png", "-o", str(raw)],
                       input=icon_svg(ICON * 2).encode(), check=True)
        flat_png(raw, out, (ICON, ICON), alpha=True)


def render_feature(out: pathlib.Path) -> None:
    sys.path.insert(0, str(ROOT / "macos/tools/site"))
    import store_creative as creative  # the scene's one home; needs numpy

    scale = 4  # drawn large and reduced: the field's cells are a few pixels wide at Play's size
    width, height = FEATURE[0] * scale, FEATURE[1] * scale
    # The fox stands in the middle 40% of the width: Play crops the sides on narrow screens.
    canvas = creative.Canvas("play-feature", width, height,
                             (round(width * 0.3), round(height * 0.15), round(width * 0.4), round(height * 0.7)), ())
    with tempfile.TemporaryDirectory() as tmp:
        raw = pathlib.Path(tmp) / "feature.png"
        creative.rasterize(creative.Scene(canvas).frame_svg(creative.POSTER), raw)
        flat_png(raw, out, FEATURE)


def render_shot(capture: pathlib.Path, caption: str, out: pathlib.Path) -> None:
    magick = tool("magick", "brew install imagemagick")
    size = subprocess.run([magick, "identify", "-format", "%w %h", str(capture)], check=True, capture_output=True, text=True).stdout.split()
    w, h, x, y = shot_layout((int(size[0]), int(size[1])))
    radius = round(w * 0.05)
    lines = caption.replace("|", "\n")
    subprocess.run([
        magick, "-size", "%dx%d" % SHOT, "xc:" + BACKGROUND,
        # the caption, in the app's pixel face, centred in its band
        "(", "-background", "none", "-fill", INK, "-font", str(FONT), "-pointsize", str(CAPTION_POINTS), "-interline-spacing", "14",
        "-gravity", "center", "-size", "%dx%d" % (SHOT[0] - 2 * SHOT_MARGIN, CAPTION_BAND), "caption:" + lines, ")",
        "-gravity", "north", "-geometry", "+0+0", "-composite",
        # the capture, its corners rounded like a phone's, with a hairline so a dark screen has an edge
        "(", str(capture), "-resize", "%dx%d!" % (w, h),
        "(", "+clone", "-alpha", "extract", "-fill", "black", "-colorize", "100",
        "-fill", "white", "-draw", "roundrectangle 0,0 %d,%d %d,%d" % (w - 1, h - 1, radius, radius), ")",
        "-alpha", "off", "-compose", "CopyOpacity", "-composite", ")",
        "-compose", "over", "-gravity", "northwest", "-geometry", "+%d+%d" % (x, y), "-composite",
        "-fill", "none", "-stroke", "#3A3A40", "-strokewidth", "2",
        "-draw", "roundrectangle %d,%d %d,%d %d,%d" % (x, y, x + w - 1, y + h - 1, radius, radius),
        # -background is a setting, and brackets do not scope it: the caption's `none` is still in force here
        "-background", BACKGROUND, "-alpha", "remove", "-alpha", "off", "-strip", "-depth", "8", "-define", "png:color-type=2", str(out),
    ], check=True)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("icon")
    commands.add_parser("feature")
    shots = commands.add_parser("shots")
    shots.add_argument("--captures", required=True, type=pathlib.Path, help="the folder holding the captures and captions.tsv")
    shots.add_argument("--locale", default="en-US")
    args = parser.parse_args(argv)

    PICTURES.mkdir(parents=True, exist_ok=True)
    if args.command == "icon":
        render_icon(PICTURES / "icon.png")
        print(PICTURES / "icon.png")
    elif args.command == "feature":
        render_feature(PICTURES / "feature_graphic.png")
        print(PICTURES / "feature_graphic.png")
    else:
        folder = PICTURES / "phone" / args.locale
        rows = read_captions(args.captures / "captions.tsv")
        too_long = [problem for problem in (caption_problem(caption) for _, _, caption in rows) if problem]
        if too_long:
            sys.exit("error: " + "\nerror: ".join(too_long))
        # Drawn beside the old set and swapped in whole: a capture that will not draw leaves the
        # pictures somebody looked at as they were, not a short set that still passes the check.
        folder.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=folder.parent) as tmp:
            drawn = []
            for number, (capture, name, caption) in enumerate(rows, 1):
                out = pathlib.Path(tmp) / ("%02d-%s.png" % (number, name))
                render_shot(args.captures / capture, caption, out)
                drawn.append(out)
            folder.mkdir(exist_ok=True)
            for old in folder.glob("*.png"):
                old.unlink()
            for out in drawn:
                print(out.replace(folder / out.name))
    return 0


if __name__ == "__main__":
    sys.exit(main())
