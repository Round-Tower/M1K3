#!/usr/bin/env python3
"""The look probe's stock picture: a red circle, a blue square and a green triangle on white.
Drawn here, not photographed, so it holds nothing of anyone's; drawn each run, so no image file
sits in the repo (which ignores them). The same bytes every time.

    python3 look_shapes.py out.png

Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.9. Prior: none (new file).
"""

import struct
import zlib
from pathlib import Path

W, H = 640, 480
WHITE, RED, BLUE, GREEN = (255, 255, 255), (220, 30, 30), (30, 60, 220), (30, 160, 60)


def colour(x, y):
    if (x - 150) ** 2 + (y - 160) ** 2 <= 100 ** 2:
        return RED
    if 380 <= x < 560 and 70 <= y < 250:
        return BLUE
    # A triangle with its point at (320, 290) and its base along y = 440.
    if 290 <= y < 440 and abs(x - 320) <= (y - 290) * 0.6:
        return GREEN
    return WHITE


def chunk(kind, data):
    body = kind + data
    return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)


def png():
    rows = b"".join(b"\x00" + bytes(c for x in range(W) for c in colour(x, y)) for y in range(H))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b"")


if __name__ == "__main__":
    import sys

    out = Path(sys.argv[1] if len(sys.argv) > 1 else "shapes.png")
    out.write_bytes(png())
    print(f"{out} ({out.stat().st_size} bytes)")
