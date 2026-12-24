#!/usr/bin/env python3
"""The three brain icons on m1k3.app: M1K3's face at three sizes, so the picture says "sized for your machine".

    python3 tools/site/brain_icons.py            # writes site/icons/brain-{mini,lil,big}.svg
    python3 tools/site/brain_icons.py --check    # exit 1 if a file is stale

The face is the app's own LED matrix and resting smile, cell for cell (TurnFace.swift, `restingSmile`; a test reads
the numbers back). It stands on one baseline at the left edge, and only its size changes. The makers' logos stay off
the site: Google's Gemma terms and Liquid AI's terms both withhold them (read 2026-12-24), so the models are named
in words.

Signed: Kev + claude-opus-5.6, 2026-12-24, Confidence 0.85 (rendered and looked at; the taste is Kev's to call).
Prior: none (new file).
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parents[3] / "site" / "icons"
COLS, ROWS = 13, 11
EYES = ((4, 3), (8, 3))
MOUTH_ROW = 7
SMILE = tuple((col, MOUTH_ROW - 1 if abs(col - 6) == 3 else MOUTH_ROW if abs(col - 6) == 2 else MOUTH_ROW + 1)
              for col in range(3, 10))
SIZES = {"mini": 0.45, "lil": 0.7, "big": 1.0}


def svg(scale: float) -> str:
    """Dim dots and lit dots, scaled about the bottom-left corner of the one 13 x 11 canvas."""
    lit = set(EYES + SMILE)

    def dots(cells) -> str:
        return "".join(f"M{x}.1 {y}.1h.8v.8h-.8z" for x, y in cells)

    every = [(x, y) for y in range(ROWS) for x in range(COLS)]
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {COLS} {ROWS}">'
            f'<g fill="#fff" transform="translate(0 {ROWS * (1 - scale):.2f}) scale({scale})">'
            f'<path opacity=".16" d="{dots(c for c in every if c not in lit)}"/>'
            f'<path d="{dots(c for c in every if c in lit)}"/></g></svg>\n')


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n\n")[0])
    parser.add_argument("--check", action="store_true", help="exit 1 if a committed icon is stale")
    check = parser.parse_args(argv).check
    stale = []
    for name, scale in SIZES.items():
        path = OUT / f"brain-{name}.svg"
        if check:
            if not path.exists() or path.read_text(encoding="utf-8") != svg(scale):
                stale.append(path.name)
        else:
            path.parent.mkdir(exist_ok=True)
            path.write_text(svg(scale), encoding="utf-8")
    print("stale: " + ", ".join(stale) if stale else "brain icons are current" if check else f"wrote {len(SIZES)} icons")
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main())
