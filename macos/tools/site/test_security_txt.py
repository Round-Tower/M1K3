"""m1k3.app/.well-known/security.txt says where to report a vulnerability (RFC 9116), and what it
says matches SECURITY.md and the pages.

The Expires test is tied to the calendar on purpose: an expired security.txt reads as "no contact"
to the tools that fetch it, and nothing else would notice. It fails 30 days before the date, with
the one line to change.

Signed: claude-fable-5.2, 2026-12-31, Confidence 0.85. Prior: none (new file).
Context: an outside read on 2026-12-30 found /.well-known/security.txt returning 404.
"""
import datetime
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[3]
SITE = ROOT / "site"
FILE = SITE / ".well-known" / "security.txt"
URL = "https://m1k3.app/.well-known/security.txt"
EMAIL = "hello@round-tower.ie"
ADVISORIES = "https://github.com/Round-Tower/M1K3/security/advisories/new"


def fields() -> list[tuple[str, str]]:
    lines = [line for line in FILE.read_text(encoding="utf-8").splitlines() if line.strip() and not line.startswith("#")]
    parsed = [re.fullmatch(r"([A-Za-z-]+): (\S.*)", line) for line in lines]
    assert all(parsed), f"not a 'Field: value' line: {[line for line, match in zip(lines, parsed) if not match]}"
    return [(match.group(1), match.group(2)) for match in parsed]


def values(name: str) -> list[str]:
    return [value for field, value in fields() if field == name]


def test_it_names_the_contacts_security_md_names_in_the_same_order():
    # RFC 9116: Contact is required, each one a URI, the preferred one first.
    assert values("Contact") == [ADVISORIES, f"mailto:{EMAIL}"]
    policy = (ROOT / "SECURITY.md").read_text(encoding="utf-8")
    assert policy.index(ADVISORIES) < policy.index(EMAIL), "SECURITY.md prefers a different channel now"
    assert values("Policy") == ["https://github.com/Round-Tower/M1K3/blob/master/SECURITY.md"]


def test_the_email_is_the_one_the_pages_publish():
    for page in ("privacy.html", "terms.html"):
        assert f"mailto:{EMAIL}" in (SITE / page).read_text(encoding="utf-8"), page


def test_it_says_where_it_lives_and_which_language_to_write_in():
    assert values("Canonical") == [URL]
    assert values("Preferred-Languages") == ["en"]
    assert FILE.relative_to(SITE).as_posix() == URL.removeprefix("https://m1k3.app/")


def test_it_has_not_expired_and_is_not_about_to():
    (stamp,) = values("Expires")  # required, exactly once
    assert re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ", stamp), "RFC 3339, in UTC"
    expires = datetime.datetime.fromisoformat(stamp.replace("Z", "+00:00"))
    left = expires - datetime.datetime.now(datetime.timezone.utc)
    assert left > datetime.timedelta(days=30), (
        f"security.txt expires on {stamp}: move its Expires line to a date up to a year from today")
    assert left <= datetime.timedelta(days=366), "RFC 9116 recommends an Expires less than a year away"
