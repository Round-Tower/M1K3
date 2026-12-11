#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["google-auth", "requests"]
# ///
"""M1K3's Play listing: its words and pictures, from this repo to Google Play.

    listing.py --check       Play's limits, every picture's size, every language holding the same set. No network.
    listing.py --validate    all of it put into an edit, judged by Play, and the edit thrown away
    listing.py --commit      …and committed
    [--root DIR]             another checkout (the tests)

The words are app/store/play/listing/<language>.md: `## title` (30 characters), `## short` (80) and
`## full` (4,000). The languages are app/store/play/listing/LANGUAGES, one a line: the folder must hold
exactly those files, checked before any network. A language named there that Play does not have is
ADDED, and said to be NEW; a stray file stops the run.

The pictures are app/store/play/pictures/: `icon.png` (512×512), `feature_graphic.png` (1024×500), and
`phone/`, `tablet7/`, `tablet10/`, each holding `<language>/*` in name order (2 to 8, a side 320 to
3,840 px, the long side at most twice the short). tools/play/listing_art.py draws them. A kind with no
file or folder is left on Play as it is, and said so.

Only what DIFFERS is sent: a language's words when they differ from Play's, a language's pictures of
one kind when their SHA-256s (in order) differ, and then that kind is replaced whole. Run twice, the
second run sends nothing.

A tag `android-listing-<n>` runs `--validate` then `--commit` (.github/workflows/android-play.yml);
`-dryrun` on the end stops after `--validate`. Credentials are play.py's: Application Default
Credentials, in CI the one identity Play knows. While the app has never been in production a commit
changes what internal testers see and nothing else; once it has, Play reviews a listing change.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.6, Prior: mariachi-rumble's
  tools/ci/play_listing.py (claude-fable-5.2 2026-11-20, Kev + claude-fable-5.2 2026-11-21; it has
  put eight languages and their pictures on a live listing), ported: one pictures folder instead of
  one a version, the icon added, an edit thrown away on every way out of a refusal.
  Context: Kev, 2026-12-11: "we also need to setup the listing, icons, screenshots etc". NOT yet run
  against M1K3's listing when written. Not known until it is: whether the service account may edit
  the listing, and whether Play takes this icon through the API.
Review: Kev + claude-fable-5.2, 2026-12-11 (later that day) — it has met Play. Two dry-run tags
  validated (words; then words, 7 screenshots, icon, feature graphic), `android-listing-3` committed
  them (run 48814908877), and a fourth run read Play back and sent nothing (48815181941), so both
  unknowns are answered and Play's SHA-256 is the uploaded file's. From the reviews of #974: each
  set is read back inside the edit before the commit, a JPEG's fill bytes are stepped over, and the
  workflow's job conditions are held by tests. Confidence 0.8.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import re
import struct
import sys
from typing import NamedTuple

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import play

ROOT = pathlib.Path(__file__).resolve().parents[2]
STORE = "app/store/play"
LIMITS = {"title": 30, "short": 80, "full": 4000}  # Play's, in characters
WORDS = {"title": "title", "short": "shortDescription", "full": "fullDescription"}  # ours → the API's
KINDS = {"phone": "phoneScreenshots", "tablet7": "sevenInchScreenshots", "tablet10": "tenInchScreenshots"}
ICON, FEATURE = "icon.png", "feature_graphic.png"
ICON_SIZE, FEATURE_SIZE = (512, 512), (1024, 500)
ICON_BYTES_MAX = 1024 * 1024
SHOTS_MIN, SHOTS_MAX = 2, 8          # per kind and language
SIDE_MIN, SIDE_MAX = 320, 3840       # pixels; and the long side at most twice the short one
BYTES_MAX = 8 * 1024 * 1024          # per picture
MIME = {"jpeg": "image/jpeg", "png": "image/png"}
# A file's name goes into the request's path as it is, so it has Play's one shape: en-US, es-419, fil.
LANGUAGE = re.compile(r"[a-z]{2,3}(-([A-Z]{2}|[0-9]{3}))?")


class Held(NamedTuple):
    """What the repo holds for the listing."""
    words: dict[str, dict[str, str]]                      # {language: {title, short, full}}
    declared: list[str] | None                            # LANGUAGES, or None with no file
    pictures: dict[tuple[str, str], list[pathlib.Path]]   # {(language, Play's imageType): files in order}
    absent: list[str]                                     # the kinds with nothing here
    folder: pathlib.Path
    links: list[str]                                      # a symlinked folder or words file, each a problem


def sections(text: str) -> dict[str, str]:
    return {k: v.strip() for k, v in re.findall(r"^## (\w+)\n(.*?)(?=^## |\Z)", text, re.DOTALL | re.MULTILINE)}


def picture_size(data: bytes) -> tuple[str, int, int] | None:
    """("png" | "jpeg", width, height) read from the file's own header, or None."""
    if data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR" and len(data) >= 26:
        width, height = struct.unpack(">II", data[16:24])
        return "png", width, height
    if data[:2] == b"\xff\xd8":
        at = 2
        while at + 9 <= len(data) and data[at] == 0xFF:
            if data[at + 1] == 0xFF:  # a fill byte: any number may come before a marker
                at += 1
                continue
            marker, length = data[at + 1], struct.unpack(">H", data[at + 2:at + 4])[0]
            if 0xC0 <= marker <= 0xCF and marker not in (0xC4, 0xC8, 0xCC):  # a start-of-frame segment
                height, width = struct.unpack(">HH", data[at + 5:at + 9])
                return "jpeg", width, height
            at += 2 + length
    return None


def read(root: pathlib.Path) -> Held:
    """What the repo holds. A symlink is never followed: what is sent is what is in the repo, so a
    linked folder or words file is named in `links` and read as if it held nothing."""
    store = pathlib.Path(root) / STORE
    listing, folder = store / "listing", store / "pictures"
    links: list[str] = []

    def linked(path: pathlib.Path, what: str) -> bool:
        if path.is_symlink():
            links.append("%s: a symlink; the %s itself goes in the repo" % (path, what))
            return True
        return False

    words = {}
    if not (linked(store, "folder") or linked(listing, "folder")):
        words = {path.stem: ({} if linked(path, "file") else sections(path.read_text(encoding="utf8")))
                 for path in sorted(listing.glob("*.md"))}
    try:
        if linked(listing / "LANGUAGES", "file"):
            raise OSError
        lines = (listing / "LANGUAGES").read_text(encoding="utf8").splitlines()
        declared = [name for name in (line.split("#")[0].strip() for line in lines) if name]
    except OSError:
        declared = None
    languages = [name for name in words if LANGUAGE.fullmatch(name)]  # a stray file is never looked up as a folder
    pictures: dict[tuple[str, str], list[pathlib.Path]] = {}
    absent = []
    if linked(folder, "folder"):
        return Held(words, declared, pictures, absent, folder, links)
    for kind, image_type in KINDS.items():
        if linked(folder / kind, "folder"):
            continue
        if not (folder / kind).is_dir():
            absent.append(kind)
            continue
        for language in languages:
            if linked(folder / kind / language, "folder"):
                continue
            pictures[language, image_type] = sorted(
                p for p in (folder / kind / language).glob("*") if (p.is_file() or p.is_symlink()) and not p.name.startswith("."))
    for name, image_type, label in ((ICON, "icon", "icon"), (FEATURE, "featureGraphic", "feature graphic")):
        if (folder / name).is_file() or (folder / name).is_symlink():
            for language in languages:
                pictures[language, image_type] = [folder / name]
        else:
            absent.append(label)
    return Held(words, declared, pictures, absent, folder, links)


def word_problems(held: Held) -> list[str]:
    found = []
    if not held.words:
        found.append("no listing files in %s/listing" % STORE)
    for language, parts in held.words.items():
        if not LANGUAGE.fullmatch(language):
            found.append("%s.md: not a language's name (en-US, es-419, …); only listings live in that folder" % language)
            continue
        for stray in sorted(set(parts) - set(LIMITS)):
            found.append("%s: `## %s` is not a part of a listing (title, short, full); a line that starts `## ` ends "
                         "the part before it" % (language, stray))
        for key, limit in LIMITS.items():
            size = len(parts.get(key, ""))
            if not 0 < size <= limit:
                found.append("%s %s: %d of %d" % (language, key, size, limit))
    if held.declared is None:
        return found + ["no LANGUAGES file beside the listings (the languages this listing holds, one a line)"]
    found += ["%s.md: not in LANGUAGES (the languages this listing holds, one a line): add it there to ADD the "
              "language, or take the file out" % name for name in sorted(set(held.words) - set(held.declared))]
    return found + ["%s: in LANGUAGES, with no %s.md" % (name, name) for name in sorted(set(held.declared) - set(held.words))]


def picture_problems(held: Held) -> list[str]:
    """Play's rules for every picture, and every language holding what the first language holds."""
    found: list[str] = []
    first: dict[str, list[str]] = {}
    judged: set[pathlib.Path] = set()
    for (language, image_type), files in held.pictures.items():
        names = [p.name for p in files]
        if first.setdefault(image_type, names) != names:
            found.append("%s %s: not the same files as the first language's (a picture short, or one too many)" % (language, image_type))
        shots = image_type not in ("icon", "featureGraphic")
        if shots and not SHOTS_MIN <= len(files) <= SHOTS_MAX:
            found.append("%s %s: %d pictures; Play takes %d to %d" % (language, image_type, len(files), SHOTS_MIN, SHOTS_MAX))
        for path in files:
            if path in judged:  # the icon and the feature graphic are one file for every language
                continue
            judged.add(path)
            if path.is_symlink():  # what is sent is what is in the repo, never what a link points at
                found.append("%s: a symlink; the picture itself goes in the folder" % path)
                continue
            limit = ICON_BYTES_MAX if image_type == "icon" else BYTES_MAX
            if path.stat().st_size > limit:
                found.append("%s: %d bytes; Play takes %d %s" % (path, path.stat().st_size, limit, "for the icon" if image_type == "icon" else "a picture"))
                continue
            data = path.read_bytes()
            size = picture_size(data)
            if not size:
                found.append("%s: not a JPEG or PNG this can read" % path)
                continue
            kind, width, height = size
            if image_type == "icon":
                # Play's icon is a 32-bit PNG; one with no transparency is taken too (8-bit RGB or RGBA).
                if kind != "png" or data[24] != 8 or data[25] not in (2, 6):
                    found.append("%s: the icon is a PNG, 8 bits a channel, RGB or RGBA" % path)
                elif (width, height) != ICON_SIZE:
                    found.append("%s: %dx%d; the icon is %dx%d" % ((path, width, height) + ICON_SIZE))
                continue
            if kind == "png" and tuple(data[24:26]) != (8, 2):  # the IHDR's bit depth and colour type
                found.append("%s: not a 24-bit PNG (transparency, a palette or 16 bits); Play takes JPEG or 24-bit PNG" % path)
            if image_type == "featureGraphic":
                if (width, height) != FEATURE_SIZE:
                    found.append("%s: %dx%d; the feature graphic is %dx%d" % ((path, width, height) + FEATURE_SIZE))
            elif not (SIDE_MIN <= min(width, height) and max(width, height) <= SIDE_MAX and max(width, height) <= 2 * min(width, height)):
                found.append("%s: %dx%d; a side is %d to %d px and the long one at most twice the short" % (path, width, height, SIDE_MIN, SIDE_MAX))
    return found


def problems(held: Held) -> list[str]:
    """Everything wrong with what the repo holds. The pictures are judged only once the words are right."""
    return (held.links + word_problems(held)) or picture_problems(held)


def same_text(ours: str, theirs: str | None) -> bool:
    return ours.replace("\r\n", "\n").strip() == (theirs or "").replace("\r\n", "\n").strip()


def words_to_send(words: dict[str, dict[str, str]], live: dict[str, dict]) -> list[tuple[str, dict[str, str]]]:
    """[(language, body)] for each language whose title, short or full differs from what Play holds for it."""
    out = []
    for language, parts in words.items():
        body = {api: parts[ours] for ours, api in WORDS.items()}
        if any(not same_text(body[key], live.get(language, {}).get(key)) for key in body):
            out.append((language, dict(body, language=language)))
    return out


def send(s, held: Held, commit: bool) -> list[str]:
    """Put what differs into one edit; validate it, or commit it. Returns the lines to print."""
    edit = play.call(s, "POST", play.API + "/edits")["id"]
    try:
        return _send(s, held, commit, edit)
    except BaseException:
        # A refusal or a dropped line part-way must not leave a half-filled edit on Play. After a commit
        # that went through there is nothing left to throw away, and this asks for nothing that matters.
        play.discard(s, edit)
        raise


def _send(s, held: Held, commit: bool, edit: str) -> list[str]:
    base, upload = "%s/edits/%s" % (play.API, edit), "%s/edits/%s" % (play.UPLOAD, edit)
    live = {row["language"]: row for row in play.call(s, "GET", base + "/listings").get("listings", [])}
    if not live:  # every app has its default language: none at all is a broken answer, and to treat it as
        # "every language is new" would PUT them all, dropping what PATCH leaves alone
        sys.exit("error: Play returned no listing for this app at all. Nothing was sent.")
    changed = []
    for language, body in words_to_send(held.words, live):
        # PATCH leaves what we don't hold (the listing's video) as it is. A language Play doesn't have has
        # nothing to leave: it is PUT whole, which ADDS it (problems() has held the words to LANGUAGES by now).
        play.call(s, "PATCH" if language in live else "PUT", "%s/listings/%s" % (base, language), data=json.dumps(body),
                  headers={"Content-Type": "application/json"})
        changed.append("%s: words" % language if language in live else "%s: a NEW language on Play, words" % language)
    for (language, image_type), files in held.pictures.items():
        url = "%s/listings/%s/%s" % (base, language, image_type)
        if not files:  # problems() refuses this first; here it would be a deletion with nothing put back
            sys.exit("error: %s %s: no pictures to send. Nothing was changed." % (language, image_type))
        blobs = [path.read_bytes() for path in files]
        ours = [hashlib.sha256(blob).hexdigest() for blob in blobs]
        theirs = [image.get("sha256") for image in play.call(s, "GET", url).get("images", [])]
        if ours == theirs:
            continue
        play.call(s, "DELETE", url)  # the set is replaced whole: Play has no "move this one up"
        for blob in blobs:
            play.call(s, "POST", "%s/listings/%s/%s" % (upload, language, image_type), params={"uploadType": "media"},
                      data=blob, headers={"Content-Type": MIME[picture_size(blob)[0]]})
        # Asked for again inside the same edit: a picture Play answered 200 to and did not keep would
        # otherwise be committed as a shorter set. (Play's SHA-256 is the file's own: run 48815181941.)
        kept = [image.get("sha256") for image in play.call(s, "GET", url).get("images", [])]
        if kept != ours:
            sys.exit("error: %s %s: Play does not hold what was sent (%d of %d pictures match). Nothing was committed."
                     % (language, image_type, sum(1 for a, b in zip(kept, ours) if a == b), len(ours)))
        changed.append("%s: %s, %d picture(s) in place of %d" % (language, image_type, len(ours), len(theirs)))
    if not changed:
        play.call(s, "DELETE", base)
        return ["Play already holds these words and pictures: nothing sent."]
    if not commit:
        play.call(s, "POST", base + ":validate")
        play.call(s, "DELETE", base)
        return changed + ["VALIDATED by Play and thrown away: nothing changed on the listing."]
    # Play sends a committed change to review by itself, unless the app is set to hold changes: then it
    # refuses the commit and names the parameter. Holding back is the smaller act, so that is the retry.
    response = s.request("POST", base + ":commit", timeout=600)
    held_back = False
    if response.status_code >= 400 and "changesNotSentForReview" in response.text:
        response = s.request("POST", base + ":commit", params={"changesNotSentForReview": "true"}, timeout=600)
        held_back = True
    if response.status_code >= 400:
        sys.exit("error: the commit: " + play.refused(response))
    return changed + ["COMMITTED, and NOT sent for review: press 'Send for review' in the Play Console's Publishing overview."
                      if held_back else "COMMITTED: Play holds these words and pictures now."]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true")
    mode.add_argument("--validate", action="store_true")
    mode.add_argument("--commit", action="store_true")
    parser.add_argument("--root", default=str(ROOT))
    args = parser.parse_args(argv)

    held = read(pathlib.Path(args.root))
    found = problems(held)
    for line in found:
        print("FAIL  " + line)
    if found:
        return 1
    counts: dict[str, int] = {}
    for (_, image_type), files in held.pictures.items():
        counts[image_type] = len(files)
    print("the Play listing: %d language%s (%s); pictures: %s" % (
        len(held.words), "" if len(held.words) == 1 else "s", ", ".join(held.words),
        ", ".join("%s ×%d" % pair for pair in counts.items()) or "none"))
    if held.absent:
        print("left on Play as they are (no folder here): " + ", ".join(held.absent))
    if args.check:
        return 0
    try:
        s = play.session()
    except Exception as problem:  # noqa: BLE001 - no google-auth here, or no Application Default Credentials
        sys.exit("error: no Play credentials here (%s). This runs in android-play.yml's listing job, on an "
                 "android-listing-<n> tag." % type(problem).__name__)
    for line in send(s, held, commit=args.commit):
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
