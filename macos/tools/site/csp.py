#!/usr/bin/env python3
"""The site's Content-Security-Policy, built from what the pages load.

Usage:
    python3 tools/site/csp.py           # write the policy into netlify.toml
    python3 tools/site/csp.py --check   # exit 1 if netlify.toml's policy has drifted

The site has no build step, so its inline scripts (the hero scene, the import map, the
platform switch, the copy buttons) carry no nonce. Each one is allowed by the SHA-256 of
its exact text instead, which keeps 'unsafe-inline' out of script-src. The cost is that
editing an inline script changes its hash: run this after such an edit, or
test_security_headers.py fails.

What is read off the pages: every inline script that a browser would run or check, and
every script loaded from another host (allowed as that exact URL). Everything else is
'self', which test_jsonld.py keeps true: it fails on a third-party stylesheet, image,
frame or media file the privacy page does not name. Styles keep 'unsafe-inline' because
the pages use style attributes, which a hash cannot cover without 'unsafe-hashes'.
connect-src and img-src allow blob: because three.js's GLTFLoader reads a model's
embedded texture through an object URL: fetched where the browser has createImageBitmap
(seen in Chrome), set on an <img> where the loader avoids it (Safari before 17). No page
loads a data: URL, so none is allowed.

Signed: claude-fable-5.2, 2026-12-31, Confidence 0.8 (pinned by test_security_headers.py;
every page loaded with no policy report in headless Chrome 159 and in Playwright's WebKit
27.2; Safari itself and Firefox were not run). Prior: none (new file).
Open: the policy ships as Report-Only with no report endpoint, so a violation shows only
in a visitor's console. Enforcing it means a look at the console in Safari and Firefox first.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SITE = ROOT / "site"
NETLIFY = ROOT / "netlify.toml"
HEADER = "Content-Security-Policy-Report-Only"
# A script of one of these types is data: a browser neither runs it nor checks it against the
# policy. Any other inline script is hashed, since a hash too many allows nothing new.
DATA_BLOCKS = {"application/ld+json", "application/json"}
REMOTE = ("https://", "http://")


class _Scripts(HTMLParser):
    """Collects each inline script's text, as written, and each script URL on another host."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=False)
        self.inline: list[str] = []
        self.external: list[str] = []
        self._body: list[str] | None = None

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag != "script":
            return
        attributes = dict(attrs)
        source = attributes.get("src")
        if source is not None:
            if source.startswith("//"):
                # A CSP source needs its scheme: `//host/x.js` in the policy matches nothing.
                raise ValueError(f"a script is loaded from {source}: name the scheme (https://…)")
            if source.startswith(REMOTE):
                self.external.append(source)
        elif (attributes.get("type") or "").strip().lower() not in DATA_BLOCKS:
            self._body = []

    def handle_data(self, data: str) -> None:
        if self._body is not None:
            self._body.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag == "script" and self._body is not None:
            self.inline.append("".join(self._body))
            self._body = None


def _scan(site: Path) -> _Scripts:
    """Every page under site/, at any depth: the header covers every path."""
    found = _Scripts()
    for page in sorted(site.rglob("*.html")):
        scripts = _Scripts()  # a fresh parser per page: an unclosed script cannot leak into the next
        scripts.feed(page.read_text(encoding="utf-8"))
        scripts.close()
        found.inline += scripts.inline
        found.external += scripts.external
    return found


def _unique(items: list[str]) -> list[str]:
    return list(dict.fromkeys(items))


def inline_scripts(site: Path) -> list[str]:
    """The text of each inline script a browser would check, exactly as the page has it."""
    return [body for body in _scan(site).inline if body.strip()]


def inline_script_hashes(site: Path) -> list[str]:
    """One 'sha256-…' source per distinct inline script, in page order."""
    return _unique([f"'sha256-{base64.b64encode(hashlib.sha256(body.encode('utf-8')).digest()).decode('ascii')}'"
                    for body in inline_scripts(site)])


def external_scripts(site: Path) -> list[str]:
    """Each script URL on another host, exactly as a page names it."""
    return _unique(_scan(site).external)


def policy(site: Path = SITE) -> str:
    directives = [
        ("default-src", ["'self'"]),
        ("script-src", ["'self'", *inline_script_hashes(site), *external_scripts(site)]),
        ("style-src", ["'self'", "'unsafe-inline'"]),
        ("img-src", ["'self'", "blob:"]),
        ("connect-src", ["'self'", "blob:"]),
        ("object-src", ["'none'"]),
        ("frame-src", ["'none'"]),
        ("base-uri", ["'self'"]),
        ("form-action", ["'self'"]),
        ("frame-ancestors", ["'none'"]),
    ]
    return "; ".join(f"{name} {' '.join(sources)}" for name, sources in directives)


LINE = re.compile(rf'^(\s*{HEADER}\s*=\s*)"[^"\n]*"[ \t]*$', re.MULTILINE)


def rewritten(toml: str, value: str) -> str:
    """netlify.toml with the Report-Only policy line carrying `value`."""
    if '"' in value or "\\" in value or "\n" in value:
        raise ValueError("the policy would not survive a TOML basic string")
    if len(LINE.findall(toml)) != 1:
        raise ValueError(f"netlify.toml should set {HEADER} on exactly one line")
    return LINE.sub(lambda match: f'{match.group(1)}"{value}"', toml)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="exit 1 if netlify.toml's policy has drifted")
    args = parser.parse_args()
    current = NETLIFY.read_text(encoding="utf-8")
    wanted = rewritten(current, policy())
    if wanted == current:
        print(f"{HEADER} matches the pages")
        return 0
    if args.check:
        print(f"netlify.toml's {HEADER} has drifted from the pages. Run: python3 macos/tools/site/csp.py", file=sys.stderr)
        return 1
    NETLIFY.write_text(wanted, encoding="utf-8")
    print(f"wrote {HEADER} to {NETLIFY.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
