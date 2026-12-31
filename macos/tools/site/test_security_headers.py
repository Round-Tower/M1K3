"""The response headers netlify.toml sends for every page of m1k3.app.

Framing is refused outright. The full Content-Security-Policy ships as Report-Only: it is built
from the pages by csp.py, so a page edit that changes an inline script fails here until the policy
is regenerated, and nothing a visitor loads is blocked while browsers are still reporting on it.

Signed: claude-fable-5.2, 2026-12-31, Confidence 0.8 (the header values are pinned, and every page
loaded with no policy report in headless Chrome 159 and in Playwright's WebKit 27.2 against a local
server sending the same headers; Safari itself and Firefox were not run). Prior: none (new file).
Context: an outside read of the site's headers on 2026-12-30 found no Content-Security-Policy, no
frame protection and no Permissions-Policy.
Review: claude-fable-5.2, 2026-12-31 — review fold: tags and attributes are read with html.parser, not a
regex (code scanning: a regex misses an end tag written with a space), and the Permissions-Policy test
reads every script at the top of site/. Confidence 0.85.
"""
import pathlib
import re
from html.parser import HTMLParser

import csp
import pytest
import tomllib

ROOT = pathlib.Path(__file__).resolve().parents[3]
SITE = ROOT / "site"
NETLIFY = tomllib.loads((ROOT / "netlify.toml").read_text(encoding="utf-8"))
ALERT_1 = "'sha256-bhHHL3z2vDgxUt0W3dWQOrprscmda2Y5pLsLg4GF+pI='"  # printf 'alert(1)' | openssl dgst -sha256 -binary | base64


def every_page_headers() -> dict[str, str]:
    rules = [rule["values"] for rule in NETLIFY["headers"] if rule["for"] == "/*"]
    assert len(rules) == 1, "two rules for /* would send each header twice"
    return rules[0]


def directives(policy: str) -> dict[str, list[str]]:
    parts = [part.split() for part in policy.split(";") if part.strip()]
    assert len({part[0] for part in parts}) == len(parts), "a directive named twice: browsers ignore the second"
    return {part[0]: part[1:] for part in parts}


def pages() -> list[pathlib.Path]:
    found = sorted(SITE.rglob("*.html"))
    assert len(found) >= 15, f"the page scan stopped finding pages under {SITE}"
    return found


def test_no_page_can_be_framed():
    headers = every_page_headers()
    assert headers["X-Frame-Options"] == "DENY"
    # frame-ancestors only counts in an enforcing header; Report-Only would just log the framing.
    assert directives(headers["Content-Security-Policy"]) == {"frame-ancestors": ["'none'"]}


def test_the_headers_that_were_already_there_stay():
    headers = every_page_headers()
    assert headers["X-Content-Type-Options"] == "nosniff"
    assert headers["Referrer-Policy"] == "strict-origin-when-cross-origin"
    # Netlify adds Strict-Transport-Security itself on the custom domain; a second copy here would double it.
    assert "Strict-Transport-Security" not in headers


def test_the_reported_policy_is_the_one_built_from_the_pages():
    shipped = every_page_headers()["Content-Security-Policy-Report-Only"]
    assert shipped == csp.policy(SITE), "run: python3 macos/tools/site/csp.py"


def test_the_reported_policy_allows_only_what_the_pages_load():
    policy = directives(every_page_headers()["Content-Security-Policy-Report-Only"])
    assert policy["default-src"] == ["'self'"]
    scripts = policy["script-src"]
    assert "'unsafe-inline'" not in scripts and "'unsafe-eval'" not in scripts
    hashes = [source for source in scripts if source.startswith("'sha256-")]
    assert len(hashes) == len(set(hashes)) >= 5, "index.html alone carries four inline scripts"
    # The one third-party load the privacy page names (test_jsonld.py pins that list): /vr's three.js,
    # allowed as that exact file, not as the whole CDN.
    hosts = [source for source in scripts if source.startswith("http")]
    assert hosts == ["https://cdn.jsdelivr.net/npm/three@0.160.0/build/three.min.js"]
    assert policy["style-src"] == ["'self'", "'unsafe-inline'"]
    # blob: is the hero model's embedded texture (GLTFLoader). No page loads a data: URL.
    assert policy["img-src"] == policy["connect-src"] == ["'self'", "blob:"]
    assert policy["object-src"] == policy["frame-src"] == policy["frame-ancestors"] == ["'none'"]
    assert policy["base-uri"] == policy["form-action"] == ["'self'"]
    # Ignored in a Report-Only header, where it only adds a console warning.
    assert "upgrade-insecure-requests" not in policy


def test_inline_scripts_are_hashed_and_data_blocks_and_files_are_not(tmp_path):
    (tmp_path / "a.html").write_text(
        '<!-- a comment that says <script>not this</script> -->\n'
        '<script type="application/ld+json">{"@type": "Thing"}</script>\n'
        '<script src="/local.js" defer></script>\n'
        '<script src="https://cdn.example/lib.js"></script>\n'
        "<script>alert(1)</script>\n"
        '<script type="importmap">{ "imports": {} }</script>\n'
        '<SCRIPT TYPE="module">alert(1)</SCRIPT>\n',
        encoding="utf-8")
    hashes = csp.inline_script_hashes(tmp_path)
    assert ALERT_1 in hashes
    assert len(hashes) == 2, "the classic and module scripts share one body; the import map is the second"
    assert csp.external_scripts(tmp_path) == ["https://cdn.example/lib.js"]
    script_src = directives(csp.policy(tmp_path))["script-src"]
    assert script_src == ["'self'", *hashes, "https://cdn.example/lib.js"]


def test_a_page_in_a_folder_is_read_and_a_schemeless_script_url_is_refused(tmp_path):
    (tmp_path / "docs").mkdir()
    (tmp_path / "docs" / "index.html").write_text("<script>alert(1)</script>", encoding="utf-8")
    assert csp.inline_script_hashes(tmp_path) == [ALERT_1], "the header covers every path, so every page is hashed"
    (tmp_path / "b.html").write_text('<script src="//cdn.example/lib.js"></script>', encoding="utf-8")
    with pytest.raises(ValueError, match="name the scheme"):
        csp.policy(tmp_path)


def test_an_unclosed_script_does_not_leak_into_the_next_page(tmp_path):
    (tmp_path / "a.html").write_text("<script>alert(1)", encoding="utf-8")
    (tmp_path / "b.html").write_text("<p>hello</p><script>alert(1)</script>", encoding="utf-8")
    assert csp.inline_script_hashes(tmp_path) == [ALERT_1]


REMOTE_IMPORT = re.compile(r"""(?:\bfrom|\bimport)\s*\(?\s*["']https?://|"[^"]*"\s*:\s*"https?://[^"]*\.m?js\b""")


def test_no_inline_script_imports_from_another_host():
    # script-src lists the script URLs the pages name in a src attribute. An import map entry or a
    # module import pointing at another host is a script load csp.py does not read, so the policy
    # would lack it. The vendored three.js is why there is none.
    bodies = csp.inline_scripts(SITE)
    assert len(bodies) >= 7, "the inline script scan stopped finding scripts"
    for body in bodies:
        assert not REMOTE_IMPORT.search(body), f"an inline script imports from another host: {body.strip()[:80]}"
    assert REMOTE_IMPORT.search('{ "imports": { "three": "https://cdn.example/three.module.js" } }')
    assert REMOTE_IMPORT.search("import * as THREE from 'https://cdn.example/three.module.js';")


def test_a_script_edit_changes_the_policy(tmp_path):
    page = tmp_path / "a.html"
    page.write_text("<script>alert(1)</script>", encoding="utf-8")
    before = csp.policy(tmp_path)
    page.write_text("<script>alert(1) </script>", encoding="utf-8")
    assert csp.policy(tmp_path) != before, "a browser hashes the script's exact text, spaces included"


class _Tags(HTMLParser):
    """Each start tag with its attributes, as a browser's parser sees them: comments and script text are not tags."""

    def __init__(self) -> None:
        super().__init__()
        self.tags: list[tuple[str, dict[str, str | None]]] = []

    def handle_starttag(self, tag, attrs):
        self.tags.append((tag, dict(attrs)))


def unhashable(html: str) -> list[str]:
    """What a page has that the policy cannot allow, or that its 'none' and 'self' directives would break."""
    parser = _Tags()
    parser.feed(html)
    parser.close()
    found = []
    for tag, attributes in parser.tags:
        if tag in {"base", "object", "embed", "iframe", "frame", "form"}:
            found.append(f"<{tag}>")
        found += [f"<{tag} {name}>" for name in attributes if name.startswith("on")]
        found += [f"<{tag} {name}=javascript:>" for name, value in attributes.items()
                  if (value or "").strip().lower().startswith("javascript:")]
    return found


def test_no_page_uses_what_the_policy_cannot_allow():
    # Inline handlers and javascript: links cannot be hashed (short of 'unsafe-hashes'), and there
    # is no frame, plugin, form or <base> for the 'none' and 'self' directives to break.
    for page in pages():
        assert unhashable(page.read_text(encoding="utf-8")) == [], page.name
    assert unhashable('<!-- <iframe> --><script>a.onclick = "<form>"</script><p onClick="x()"><a HREF=" JavaScript:x()">') == [
        "<p onclick>", "<a href=javascript:>"]
    assert unhashable('<iframe src="/x"></iframe><form></form>') == ["<iframe>", "<form>"]


# What the pages call, and the Permissions-Policy feature each call needs.
USED = {"navigator.share": "web-share", "navigator.clipboard.writeText": "clipboard-write", "navigator.xr": "xr-spatial-tracking"}
OFF = ("camera", "microphone", "geolocation", "payment", "usb", "bluetooth", "serial", "hid", "midi", "display-capture",
       "accelerometer", "gyroscope", "magnetometer")


def test_the_permissions_policy_switches_off_what_no_page_uses_and_keeps_what_one_does():
    header = every_page_headers()["Permissions-Policy"]
    features = dict(re.fullmatch(r"([a-z-]+)=(\(.*\))", item.strip()).groups() for item in header.split(","))
    for name in OFF:
        assert features[name] == "()", name
    # the pages and the site's own scripts; vendor/ is three.js, which asks for none of these
    files = [*pages(), *sorted(SITE.glob("*.js"))]
    assert SITE / "send-to-mac.js" in files
    source = "".join(file.read_text(encoding="utf-8") for file in files)
    for call, feature in USED.items():
        assert call in source, f"no page calls {call} any more: {feature} can be switched off"
        assert features[feature] == "(self)", f"{feature} is off, and a page calls {call}"


def test_the_other_domains_still_redirect_to_the_canonical_host():
    redirects = {rule["from"]: rule for rule in NETLIFY["redirects"]}
    for host in ("m1k3.ai", "www.m1k3.ai", "m1k3.bot", "www.m1k3.bot"):
        rule = redirects[f"https://{host}/*"]
        assert (rule["to"], rule["status"], rule["force"]) == ("https://m1k3.app/:splat", 301, True), host
