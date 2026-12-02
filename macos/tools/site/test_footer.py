"""The footer is one source (footer.py) and every page carries it unchanged.

Signed: Kev + claude-fable-5.2, 2026-11-16, Confidence 0.85. Prior: none (new file).

Review: Kev + claude-opus-5.5, 2026-12-02 — the three badge tests become one: the home footer names
its listings (iPip, MacPip, TAAFT) in one line of plain text links, no images (Kev: "Noisy - and not
our style"). MacPip's link books M1K3's free Mac launch day (2027-01-12). Confidence 0.85.
"""

from __future__ import annotations

import re
from pathlib import Path

import footer

SITE = Path(__file__).resolve().parents[3] / "site"


def test_no_page_footer_has_drifted_from_the_one_source():
    assert footer.main(["--check"]) == 0


def test_every_page_with_a_footer_is_found():
    # vr.html is a full-screen scene with no footer; everything else has one.
    assert {p.name for p in footer.pages()} == {p.name for p in SITE.glob("*.html")} - {"vr.html"}


def test_every_internal_footer_link_is_a_real_page():
    for href in re.findall(r'href="(/[^"#]*)"', footer.render("index")):
        if href.startswith("/featured"):
            continue
        assert (SITE / f"{href.strip('/') or 'index'}.html").exists(), f"the footer links {href}, which is not a page"


def test_the_footer_is_grouped_and_not_a_run_of_capitals():
    html = footer.render("agents")
    assert html.count('<p class="foot-h">') == 4
    labels = re.findall(r"<a [^>]*>([^<]+)</a>", html)
    assert labels and not any(label.isupper() and len(label) > 4 for label in labels)


def test_a_page_marks_itself_current_and_only_itself():
    assert footer.render("agents").count('aria-current="page"') == 1
    assert 'href="/agents" aria-current="page"' in footer.render("agents")
    assert footer.render("terms").count('aria-current="page"') == 1


def test_creature_credits_ride_only_the_pages_that_draw_them():
    assert "Quaternius" in footer.render("companions")
    assert "Quaternius" not in footer.render("index") and "PixelMannen" in footer.render("index")
    assert "PixelMannen" not in footer.render("privacy")
    assert "service marks of Apple Inc." in footer.render("privacy")


def test_stamping_a_page_twice_changes_nothing():
    page = SITE / "agents.html"
    once = footer.stamped(page)
    assert footer.FOOTER.sub(lambda _: footer.render("agents"), once, count=1) == once


def test_the_home_page_names_its_listings_in_one_quiet_line_not_badges():
    # Kev, 2026-12-02, on four stacked badges: "Noisy - and not our style". One line of text links
    # instead. iPip and MacPip each book a free launch day only on a plain link to the app's page
    # (nofollow/ugc/sponsored disqualify it): M1K3 for Mac launches on MacPip Tue 2027-01-12.
    html = footer.render("index")
    lines = re.findall(r'<p class="foot-line foot-listed">(.*?)</p>', html, re.DOTALL)
    assert len(lines) == 1, "the home footer should name its listings in exactly one line"
    line = lines[0]
    for href in ("https://ipip.fyi/apps/m1k3?ref=badge", "https://macpip.com/apps/m1k3?ref=badge"):
        link = re.search(r'<a href="' + re.escape(href) + r'"([^>]*)>', line)
        assert link, f"the listings line has no plain link to {href}"
        rel = re.search(r'rel="([^"]*)"', link.group(1))
        assert not rel or not {"nofollow", "ugc", "sponsored"} & set(rel.group(1).split()), href
    assert "theresanaiforthat.com/ai/m1k3/" in line
    assert "<img" not in html, "the footer carries no badge images"
    privacy = footer.render("privacy")
    assert not any(host in privacy for host in ("ipip.fyi", "macpip.com", "theresanaiforthat.com"))


def test_no_page_has_two_footers():
    # stamped() replaces the first only; a second would be left stale without a word.
    for page in footer.pages():
        assert page.read_text(encoding="utf-8").count("<footer>") == 1, page.name
