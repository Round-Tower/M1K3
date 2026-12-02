#!/usr/bin/env python3
"""One footer for every page of the site, in grouped columns.

Usage:
    python3 tools/site/footer.py           # write the footer into every page
    python3 tools/site/footer.py --check   # exit 1 if a page's footer has drifted

The footer used to be hand-copied into fourteen pages and had drifted: twelve
pages never linked /agents, three had lost the Apple service-mark line, and no
footer linked /install. This is the one source. `site/brains.html` is generated,
so `tools/eval/brains_page.py` calls `render("brains")` and stays in step.

A page keeps a bare `<footer>` tag (test_jsonld.py scans for it). Pages without
a footer (vr.html, a full-screen scene) are left alone.

Signed: Kev + claude-fable-5.2, 2026-11-16, Confidence 0.8. Prior: none (new file).
Context: Kev, 2026-11-16: "the footer needs some love" and "Grouped collumes please
for the footer amigo".

Review: Kev + claude-opus-5.5, 2026-11-26 — the home page footer carries the iPip badge
under TAAFT's (Kev: "Please add the badge"). A plain followed link, which is what iPip
requires for a free launch day; the SVG is self-hosted. Confidence 0.9.

Review: Kev + claude-opus-5.5, 2026-12-01 — the home footer carries MacPip's nominee badge (M1K3 is up
for Best AI App in MacPip Awards 2026, voting to 2026-12-20), linking the vote page. Self-hosted like
the others; the SVG is MacPip's dark style, verbatim, read in full first (shapes and text, no script or
links). Take it down after 2026-12-21, or swap it for a winner's badge. Confidence 0.85.

Review: Kev + claude-opus-5.5, 2026-12-02 — adds MacPip's "listed" badge, a plain link to
macpip.com/apps/m1k3, because MacPip's free launch booking looks for exactly that link and refused
the Awards one (Kev: "let's book the MacPip launch for January"). Launch day Tue 2027-01-12; keep it
past then. SVG read in full first (shapes and text only). Confidence 0.85.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

SITE = Path(__file__).resolve().parents[3] / "site"

# (heading, [(href, label)]). Sentence case on purpose: a long run of capitals is
# the hardest thing on the page to read.
COLUMNS: list[tuple[str, list[tuple[str, str]]]] = [
    (
        "M1K3",
        [
            ("/install", "Install"),
            ("/brains", "The brains"),
            ("/companions", "Companions"),
            ("/vr", "Memory Sky for Vision Pro"),
            ("/teams", "For teams"),
        ],
    ),
    (
        "Build with it",
        [
            ("/agents", "For coding agents"),
            ("/local-api", "Local API"),
            ("/weights", "Model weights"),
            ("https://github.com/Round-Tower/M1K3", "GitHub"),
            ("https://github.com/sponsors/Round-Tower", "Sponsor"),
        ],
    ),
    (
        "Guides",
        [
            ("/local-llm-mac-guide", "Local LLMs on a Mac"),
            ("/vs-ollama", "M1K3 vs Ollama"),
            ("/private-chatgpt-alternative-mac", "Private ChatGPT alternative"),
            ("/mcp-knowledge-server", "A local memory for Claude"),
            ("/golden-gate-on-device-ai", "On-device AI in macOS 27"),
        ],
    ),
    (
        "Small print",
        [
            ("/privacy", "Privacy policy"),
            ("/terms", "Terms"),
            ("https://round-tower.ie", "Round Tower Software"),
        ],
    ),
]

FOX_CREDIT = (
    'Fox model: <a href="https://github.com/KhronosGroup/glTF-Sample-Assets/tree/main/Models/Fox" '
    'rel="license">PixelMannen and tomkranis, CC-BY 4.0</a>.'
)
CREATURES_CREDIT = 'Creatures: <a href="https://quaternius.com" rel="license">Quaternius, CC0</a>.'

# What only some pages carry. The fox is drawn on the home page; the whole cast
# on /companions.
CREDITS = {"index": [FOX_CREDIT], "companions": [FOX_CREDIT, CREATURES_CREDIT]}

SHARE = (
    '  <p class="foot-extra"><button class="share-link" id="shareBtn" type="button" '
    'aria-label="Share M1K3">Share M1K3</button></p>\n'
)
FEATURED = (
    '  <p class="foot-extra featured"><a href="https://theresanaiforthat.com/ai/m1k3/?ref=featured&amp;v=13348798" '
    'target="_blank" rel="nofollow noopener"><img width="300" height="63" src="/featured-on-taaft.png" '
    'alt="Featured on There\'s An AI For That"></a></p>\n'
)
# iPip counts only a plain link (no nofollow/ugc/sponsored) and checks the home page
# daily; the badge unlocks M1K3's free launch day. Self-hosted like TAAFT's, so the
# page still makes zero external requests. Their dark SVG, verbatim (2026-11-26).
IPIP = (
    '  <p class="foot-extra featured"><a href="https://ipip.fyi/apps/m1k3?ref=badge" '
    'target="_blank" rel="noopener"><img width="220" height="56" src="/on-ipip.svg" '
    'alt="M1K3 on iPip"></a></p>\n'
)

# MacPip Awards 2026: M1K3 is a nominee for Best AI App; voting closes 2026-12-20, winners 12-21.
# MacPip's own dark badge, verbatim and self-hosted (2026-12-01). Remove or swap after the 21st.
MACPIP_AWARDS = (
    '  <p class="foot-extra featured"><a href="https://macpip.com/awards/2026/ai/m1k3" '
    'target="_blank" rel="noopener"><img width="352" height="56" src="/macpip-awards-2026.svg" '
    'alt="Nominated: Best AI App, MacPip Awards 2026"></a></p>\n'
)

# MacPip (the Mac sister site to iPip) books a free launch day only when the site links
# macpip.com/apps/m1k3; it refused the Awards link above (2026-12-02). M1K3 for Mac launches
# there Tue 2027-01-12, so this stays after the Awards badge goes (#931). Their dark SVG, verbatim.
MACPIP_LISTED = (
    '  <p class="foot-extra featured"><a href="https://macpip.com/apps/m1k3?ref=badge" '
    'target="_blank" rel="noopener"><img width="200" height="58" src="/on-macpip.svg" '
    'alt="M1K3 is listed on MacPip"></a></p>\n'
)

FOOTER = re.compile(r"<footer>.*?</footer>", re.DOTALL)


def render(slug: str) -> str:
    """The footer for the page at /<slug> ("index" for the home page)."""
    here = "/" if slug == "index" else f"/{slug}"
    out = ["<footer>", '  <div class="foot-cols">']
    for heading, links in COLUMNS:
        out.append("    <div>")
        out.append(f'      <p class="foot-h">{heading}</p>')
        out.append("      <ul>")
        for href, label in links:
            current = ' aria-current="page"' if href == here else ""
            out.append(f'        <li><a href="{href}"{current}>{label}</a></li>')
        out.append("      </ul>")
        out.append("    </div>")
    out.append("  </div>")
    body = "\n".join(out) + "\n"
    if slug == "index":
        body += SHARE + FEATURED + IPIP + MACPIP_AWARDS + MACPIP_LISTED
    body += (
        '  <p class="foot-line">© 2026 Round Tower Software Ltd. Made in Ireland. '
        "No tracking on this page, obviously.</p>\n"
    )
    small = ["Mac App Store and App Store are service marks of Apple Inc.", *CREDITS.get(slug, [])]
    body += f'  <p class="foot-line foot-faint">{" ".join(small)}</p>\n'
    return body + "</footer>"


def pages() -> list[Path]:
    return [p for p in sorted(SITE.glob("*.html")) if "<footer>" in p.read_text(encoding="utf-8")]


def stamped(page: Path) -> str:
    html = page.read_text(encoding="utf-8")
    footer = render(page.stem)
    return FOOTER.sub(lambda _: footer, html, count=1)


def main(argv: list[str]) -> int:
    check = "--check" in argv
    drifted = []
    for page in pages():
        want = stamped(page)
        if want != page.read_text(encoding="utf-8"):
            drifted.append(page.name)
            if not check:
                page.write_text(want, encoding="utf-8")
    if check and drifted:
        print("footer drifted on: " + ", ".join(drifted) + ". Run tools/site/footer.py.")
        return 1
    print(("checked" if check else "wrote") + f" {len(pages())} footers" + ("" if check else f", {len(drifted)} changed"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
