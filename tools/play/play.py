#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["google-auth", "requests"]
# ///
"""M1K3 for Android on Google Play's testing tracks: the tag, the bundle, the upload, the read-back.

    play.py next [--listing]                      the next tag for this tree's version (reads origin's tags)
    play.py guard  --tag android-1.2.1-7          the tag names this tree's version; prints the workflow's facts
    play.py check  --aab app.aab                  the bundle is signed, not with the debug key, arm64 only
    play.py upload --aab app.aab --code 10201007 --name "1.2.1 (7)" --notes-text "…" [--status draft]
    play.py status                                every track and what is on it (read-only)

A tag `android-<version>-<build>` IS a release to the internal track (`-dryrun` on the end builds and
judges, and uploads nothing): `.github/workflows/android-play.yml` runs the steps above in that order.
The version code is derived, never picked: (major×10000 + minor×100 + patch) × 1000 + build
(/VERSIONING.md), so every build of a version has its own code and Play never sees one twice.
A tag `android-listing-<n>` builds nothing: it sends the listing's words and pictures (listing.py).

`upload` asks for a COMPLETED release (testers get it with no further click). Play refuses that on an
app that is still a draft ("Only releases with status draft may be created on draft app"); the same
edit then carries a DRAFT and the run says a roll-out tap is owed. Either way the track is read back
in a fresh edit and what it holds is what is printed: `LANDED completed` or `LANDED draft`. Only the
testing tracks are ever written: production is refused before any credential exists.

Credentials are the caller's Application Default Credentials, scoped to androidpublisher (in CI,
Workload Identity as a service account Play knows with testing-track rights on this one app).

Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.6, Prior: none (new file).
  The Play calls are the shapes mariachi-rumble's play_upload.py has used on a live listing since
  2026-10 (edit, bundle upload, track PUT, commit), written here for a completed release with the
  draft fallback. The pure half and the conversation are pinned over a fake in test_play.py. NOT yet
  run against the real console: the app does not exist on Play at the time of writing, and the
  draft-app refusal's wording is from community reports, not Google's reference.
Review: Kev + claude-fable-5.2, 2026-12-11 — it has met Play: tag android-1.2.1-3 landed build 3 as a
  COMPLETED release (run 48774144530), so the draft fallback did not run on this app. Added the
  listing tag (`android-listing-<n>`): the guard names a tag's kind, and a listing tag carries no
  version and uses no build number. Confidence 0.75 for the upload; the listing lane is listing.py's.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import zipfile
from typing import NamedTuple

PACKAGE = "app.m1k3"
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + PACKAGE
UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/" + PACKAGE
NOTES_LIMIT = 500  # Play's limit per language
MAX_BUILD = 999
MAX_CODE = 2_100_000_000  # Play's ceiling for a version code
## The tracks this tool may write. Production is not here on purpose: a store release is Kev's, by hand.
TESTING_TRACKS = ("internal", "alpha", "beta")
TAG = re.compile(r"android-([0-9]+\.[0-9]+\.[0-9]+)-([1-9][0-9]{0,2})(-dryrun)?")
LISTING_TAG = re.compile(r"android-listing-([1-9][0-9]{0,3})(-dryrun)?")
GRADLE = "app/composeApp/build.gradle.kts"


class Tag(NamedTuple):
    version: str
    build: int
    dry_run: bool


def parse_tag(ref: str) -> Tag:
    """`android-<version>-<build>[-dryrun]`, as a bare name or a full tag ref. Anything else is refused."""
    name = ref.removeprefix("refs/tags/")
    found = TAG.fullmatch(name)
    if not found:
        raise ValueError("%r is not android-<major.minor.patch>-<build 1 to %d>[-dryrun]" % (name, MAX_BUILD))
    return Tag(found.group(1), int(found.group(2)), bool(found.group(3)))


def parse_listing_tag(ref: str) -> tuple[int, bool]:
    """`android-listing-<n>[-dryrun]`: (n, whether it only validates). Anything else is refused."""
    name = ref.removeprefix("refs/tags/")
    found = LISTING_TAG.fullmatch(name)
    if not found:
        raise ValueError("%r is not android-listing-<1 to 9999>[-dryrun]" % name)
    return int(found.group(1)), bool(found.group(2))


def next_listing_tag(tags: list[str], dry_run: bool) -> str:
    """One more than the highest listing tag there is. A dry run used its number too."""
    used = [0]
    for name in tags:
        try:
            used.append(parse_listing_tag(name)[0])
        except ValueError:
            continue
    return "android-listing-%d%s" % (max(used) + 1, "-dryrun" if dry_run else "")


def version_code(version: str, build: int) -> int:
    """(major×10000 + minor×100 + patch) × 1000 + build. A part that would spill into its neighbour is refused."""
    major, minor, patch = (int(part) for part in version.split("."))
    if not (0 <= minor <= 99 and 0 <= patch <= 99):
        raise ValueError("%s: minor and patch must be 0 to 99, or two versions share a code" % version)
    if not 0 <= build <= MAX_BUILD:
        raise ValueError("build %d: a version has builds 0 to %d; bump the version for more" % (build, MAX_BUILD))
    code = (major * 10000 + minor * 100 + patch) * 1000 + build
    if code > MAX_CODE:
        raise ValueError("%s build %d is code %d, over Play's ceiling of %d" % (version, build, code, MAX_CODE))
    return code


def next_build(version: str, tags: list[str]) -> int:
    """One more than the highest build any tag has used for this version. A dry run used its number too."""
    used = [0]
    for name in tags:
        try:
            tag = parse_tag(name)
        except ValueError:
            continue
        if tag.version == version:
            used.append(tag.build)
    return max(used) + 1


def next_tag(version: str, tags: list[str], dry_run: bool) -> str:
    """The tag to cut next for `version`: one the guard will take, or the reason there is none."""
    build = next_build(version, tags)
    version_code(version, build)  # past 999, this says to bump the version
    return "android-%s-%d%s" % (version, build, "-dryrun" if dry_run else "")


def gradle_version(text: str) -> str:
    """The version this tree builds: the one `val m1k3Version = "X.Y.Z"` line in the app's gradle file."""
    found = re.findall(r'^\s*val m1k3Version = "([0-9]+\.[0-9]+\.[0-9]+)"', text, re.MULTILINE)
    if len(found) != 1:
        raise ValueError('expected one `val m1k3Version = "X.Y.Z"` line in %s, found %d' % (GRADLE, len(found)))
    return found[0]


def guard(ref: str, gradle_text: str) -> dict[str, str]:
    """The workflow's facts from the tag, or the reason this tag builds nothing. `kind` is "build"
    or "listing": a listing tag is not tied to the tree's version and has no build number."""
    try:
        _, validate_only = parse_listing_tag(ref)
        return {"kind": "listing", "dry_run": "true" if validate_only else "false"}
    except ValueError:
        pass
    tag = parse_tag(ref)
    tree = gradle_version(gradle_text)
    if tag.version != tree:
        raise ValueError("the tag says %s but this tree builds %s (%s)" % (tag.version, tree, GRADLE))
    return {
        "kind": "build",
        "version": tag.version,
        "build": str(tag.build),
        "code": str(version_code(tag.version, tag.build)),
        "dry_run": "true" if tag.dry_run else "false",
    }


def bundle_problem(path: str) -> str:
    """Why `path` is not a bundle to send, or "" if it is. Read from the file alone: no key, no network."""
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            blocks = [z.read(n) for n in names if re.fullmatch(r"META-INF/[^/]+\.(RSA|EC|DSA)", n)]
    except (OSError, zipfile.BadZipFile) as e:
        return "%s is not a readable bundle (%s)" % (path, e)
    if "base/manifest/AndroidManifest.xml" not in names:
        return "%s has no base manifest: not an app bundle" % path
    if not blocks:
        return "%s is not signed (no signature block in META-INF)" % path
    if any(b"Android Debug" in block for block in blocks):
        return "%s is signed with the debug key; Play takes the upload key's signature" % path
    libs = sorted({n.split("/")[2] for n in names if n.startswith("base/lib/") and n.count("/") >= 3})
    if libs != ["arm64-v8a"]:
        return "%s carries native libraries for %s; a phone bundle is arm64-v8a alone (-Pm1k3.abis=arm64-v8a)" % (
            path,
            ", ".join(libs) or "no ABI",
        )
    return ""


def whats_new(text: str) -> str:
    """Play's "What's new", cut at a line end to fit its limit. Never empty: Play refuses an empty note."""
    text = text.strip()
    while len(text) > NOTES_LIMIT:
        text = text[: text.rfind("\n")].rstrip() if "\n" in text else text[:NOTES_LIMIT].rstrip()
    return text or "Internal build."


def session():
    # Imported here, not at the top: everything above is checked (and tested, hermetically) before
    # any credential or network exists.
    import google.auth
    from google.auth.transport.requests import AuthorizedSession

    credentials, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/androidpublisher"])
    return AuthorizedSession(credentials)


def refused(response) -> str:
    return "Play said %d:\n%s" % (response.status_code, response.text[:2000])


def call(s, method: str, url: str, **kwargs) -> dict:
    response = s.request(method, url, timeout=900, **kwargs)
    if response.status_code >= 400:
        sys.exit("error: %s %s: %s" % (method, url.split("/applications/")[-1], refused(response)))
    return response.json() if response.content else {}


def discard(s, edit: str) -> None:
    """Throw an uncommitted edit away. Best effort: it is called on the way out of a failure."""
    try:
        s.request("DELETE", "%s/edits/%s" % (API, edit), timeout=60)
    except Exception:  # noqa: BLE001 - the failure being reported is the one that matters
        pass


def on_track(s, track: str, code: int) -> str:
    """The status of the release holding `code` on `track`, read in a fresh edit; "" if none holds it."""
    edit = call(s, "POST", API + "/edits")["id"]
    try:
        held = call(s, "GET", "%s/edits/%s/tracks/%s" % (API, edit, track))
    finally:
        discard(s, edit)
    for release in held.get("releases", []):
        if str(code) in [str(c) for c in release.get("versionCodes", [])]:
            return release.get("status", "")
    return ""


def is_draft_app(response) -> bool:
    """Play's refusal of a non-draft release on an app that is itself still a draft, and no other 400."""
    return response.status_code == 400 and bool(re.search(r"draft app|only releases with status draft", response.text, re.I))


def upload(s, aab: str, track: str, name: str, notes: str, code: int, status: str = "completed", out=sys.stdout) -> str:
    """Send the bundle, put its release on the track, commit, read the track back. Returns what landed."""
    if track not in TESTING_TRACKS:
        sys.exit("error: %r is not a testing track (%s); production is Kev's, by hand" % (track, ", ".join(TESTING_TRACKS)))
    problem = bundle_problem(aab)
    if problem:
        sys.exit("error: " + problem)

    edit = call(s, "POST", API + "/edits")["id"]
    committed = False
    try:
        with open(aab, "rb") as bundle:
            uploaded = call(
                s,
                "POST",
                "%s/edits/%s/bundles" % (UPLOAD, edit),
                params={"uploadType": "media"},
                data=bundle,
                headers={"Content-Type": "application/octet-stream"},
            )
        if int(uploaded.get("versionCode", -1)) != code:
            sys.exit(
                "error: the bundle is versionCode %s, the tag says %d; nothing was committed"
                % (uploaded.get("versionCode"), code)
            )
        print("uploaded %s: versionCode %d (sha256 %s)" % (aab, code, uploaded.get("sha256")), file=out)

        track_url = "%s/edits/%s/tracks/%s" % (API, edit, track)
        release = {
            "name": name,
            "versionCodes": [str(code)],
            "releaseNotes": [{"language": "en-US", "text": whats_new(notes)}],
        }

        def put(wanted: str):
            # A completed release takes the track whole. A draft sits beside what is live and replaces an older draft.
            kept = []
            if wanted == "draft":
                kept = [r for r in call(s, "GET", track_url).get("releases", []) if r.get("status") != "draft"]
            body = {"track": track, "releases": kept + [dict(release, status=wanted)]}
            return s.request("PUT", track_url, timeout=900, data=json.dumps(body), headers={"Content-Type": "application/json"})

        def commit():
            url = "%s/edits/%s:commit" % (API, edit)
            response = s.request("POST", url, timeout=900)
            if response.status_code == 400 and "changesNotSentForReview" in response.text:
                response = s.request("POST", url, timeout=900, params={"changesNotSentForReview": "true"})
            return response

        def as_draft(refusal):
            print("::warning::Play takes only drafts on this app for now (%s)" % refusal.text[:300].replace("\n", " "), file=out)
            return put("draft")

        # Play may refuse a completed release on a draft app at the PUT or only at the commit: either
        # way the same edit then carries a draft. Any other refusal is an error, never a fallback.
        response = put(status)
        if status == "completed" and is_draft_app(response):
            status, response = "draft", as_draft(response)
        if response.status_code >= 400:
            sys.exit("error: PUT tracks/%s: %s" % (track, refused(response)))
        response = commit()
        if status == "completed" and is_draft_app(response):
            status, response = "draft", as_draft(response)
            if response.status_code >= 400:
                sys.exit("error: PUT tracks/%s: %s" % (track, refused(response)))
            response = commit()
        if response.status_code >= 400:
            sys.exit("error: commit: %s" % refused(response))
        committed = True
    finally:
        if not committed:
            discard(s, edit)

    landed = on_track(s, track, code)
    if not landed:
        sys.exit("error: Play took the commit, but versionCode %d is not on the %s track" % (code, track))
    print("LANDED %s: %s (versionCode %d) on the %s track." % (landed, name, code, track), file=out)
    if landed == "draft":
        print(
            "A draft reaches nobody. Owed: Play Console > Testing > Internal testing > the draft > Review and roll out.",
            file=out,
        )
    return landed


def status(s, out=sys.stdout) -> None:
    edit = call(s, "POST", API + "/edits")["id"]
    for track in call(s, "GET", "%s/edits/%s/tracks" % (API, edit)).get("tracks", []):
        releases = ["%s %s %s" % (r.get("name", "?"), r.get("status"), r.get("versionCodes")) for r in track.get("releases", [])]
        print("%-12s %s" % (track["track"], "; ".join(releases) or "(empty)"), file=out)
    call(s, "DELETE", "%s/edits/%s" % (API, edit))


def repo_root() -> str:
    return subprocess.run(["git", "rev-parse", "--show-toplevel"], check=True, capture_output=True, text=True).stdout.strip()


def tree_gradle_text() -> str:
    with open(os.path.join(repo_root(), GRADLE), encoding="utf-8") as f:
        return f.read()


def origin_tags() -> list[str]:
    """Origin's android-* tags. Origin, not the local list: another session may have cut one."""
    listed = subprocess.run(
        ["git", "ls-remote", "--tags", "--refs", "origin", "android-*"], check=True, capture_output=True, text=True
    ).stdout
    return [line.split("refs/tags/")[-1] for line in listed.splitlines() if "refs/tags/" in line]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    naming = commands.add_parser("next")
    naming.add_argument("--dry-run", action="store_true", help="name a -dryrun tag")
    naming.add_argument("--listing", action="store_true", help="name the next listing tag, not a build's")
    guarding = commands.add_parser("guard")
    guarding.add_argument("--tag", required=True)
    commands.add_parser("check").add_argument("--aab", required=True)
    sending = commands.add_parser("upload")
    sending.add_argument("--aab", required=True)
    sending.add_argument("--code", required=True, type=int)
    sending.add_argument("--name", required=True)
    sending.add_argument("--notes-text", default="")
    sending.add_argument("--track", default="internal")
    sending.add_argument("--status", default="completed", choices=["completed", "draft"])
    commands.add_parser("status")
    args = parser.parse_args()

    try:
        if args.command == "next" and args.listing:
            tag = next_listing_tag(origin_tags(), args.dry_run)
            print(tag)
            print("# to send the listing as HEAD holds it (a -dryrun tag only asks Play to judge it):", file=sys.stderr)
            print("#   git tag -a %s -m %s && git push origin %s" % (tag, tag, tag), file=sys.stderr)
        elif args.command == "next":
            version = gradle_version(tree_gradle_text())
            tag = next_tag(version, origin_tags(), args.dry_run)
            print(tag)
            print("# to build it at HEAD (a real tag sends that build to the internal track):", file=sys.stderr)
            print("#   git tag -a %s -m %s && git push origin %s" % (tag, tag, tag), file=sys.stderr)
        elif args.command == "guard":
            facts = guard(args.tag, tree_gradle_text())
            lines = "".join("%s=%s\n" % pair for pair in facts.items())
            sys.stdout.write(lines)
            if os.environ.get("GITHUB_OUTPUT"):
                with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
                    f.write(lines)
        elif args.command == "check":
            problem = bundle_problem(args.aab)
            if problem:
                sys.exit("error: " + problem)
            print("%s: signed, not the debug key, arm64-v8a alone" % args.aab)
        elif args.command == "upload":
            landed = upload(session(), args.aab, args.track, args.name, args.notes_text, args.code, args.status)
            if os.environ.get("GITHUB_OUTPUT"):
                with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
                    f.write("landed=%s\n" % landed)
        elif args.command == "status":
            status(session())
    except ValueError as e:
        sys.exit("error: %s" % e)


if __name__ == "__main__":
    main()
