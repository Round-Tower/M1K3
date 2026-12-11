"""listing.py's rules and its Play conversation, over a faked session. No network, no credential.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.7, Prior: none (new file). The fake answers
with the shapes the Android Publisher v3 reference gives for listings and images; mariachi-rumble's
tool has had the same conversation with a live listing, this one had not when the tests were written.
"""
import hashlib
import json
import re
import struct

import listing
import pytest

# --- pictures made of nothing but their headers -------------------------------------------------


def png(width, height, colour_type=2, depth=8, pad=0):
    header = struct.pack(">IIBBBBB", width, height, depth, colour_type, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + header + b"\0\0\0\0" + b"\0" * pad


def jpeg(width, height):
    return b"\xff\xd8" + b"\xff\xe0" + struct.pack(">H", 4) + b"\0\0" + b"\xff\xc0" + struct.pack(">HBHH", 11, 8, height, width) + b"\0" * 6


def tree(tmp_path, words=None, languages="en-US\n", shots=2, icon=True, feature=True):
    """A store folder as the repo holds it: listing/<locale>.md, LANGUAGES, pictures/."""
    store = tmp_path / "app/store/play"
    (store / "listing").mkdir(parents=True)
    for locale, text in (words or {"en-US": WORDS}).items():
        (store / "listing" / (locale + ".md")).write_text(text, encoding="utf8")
    if languages is not None:
        (store / "listing/LANGUAGES").write_text(languages, encoding="utf8")
    pictures = store / "pictures"
    for locale in (words or {"en-US": WORDS}):
        (pictures / "phone" / locale).mkdir(parents=True, exist_ok=True)
        for n in range(shots):
            (pictures / "phone" / locale / ("%02d-shot.png" % (n + 1))).write_bytes(png(1080, 1920, pad=n))
    if icon:
        (pictures / "icon.png").write_bytes(png(512, 512, colour_type=6))
    if feature:
        (pictures / "feature_graphic.png").write_bytes(png(1024, 500))
    return tmp_path


WORDS = "## title\nM1K3: Private AI on your phone\n\n## short\nAn AI with a face that runs on your phone.\n\n## full\nIt runs on the phone.\n\nSecond paragraph.\n"


def problems(root):
    return listing.problems(listing.read(root))


# --- the words ----------------------------------------------------------------------------------


def test_a_listing_file_is_three_named_parts():
    parts = listing.sections(WORDS)
    assert parts["title"] == "M1K3: Private AI on your phone"
    assert parts["short"] == "An AI with a face that runs on your phone."
    assert parts["full"] == "It runs on the phone.\n\nSecond paragraph."


def test_a_good_tree_has_no_problems(tmp_path):
    assert problems(tree(tmp_path)) == []


@pytest.mark.parametrize("part,limit", [("title", 30), ("short", 80), ("full", 4000)])
def test_each_part_is_held_to_plays_limit(tmp_path, part, limit):
    words = {"title": "t", "short": "s", "full": "f"}
    words[part] = "x" * (limit + 1)
    text = "".join("## %s\n%s\n\n" % pair for pair in words.items())
    found = problems(tree(tmp_path, words={"en-US": text}))
    assert found == ["en-US %s: %d of %d" % (part, limit + 1, limit)]


def test_a_missing_part_is_a_problem_not_an_empty_listing(tmp_path):
    found = problems(tree(tmp_path, words={"en-US": "## title\nM1K3\n\n## full\nWords.\n"}))
    assert found == ["en-US short: 0 of 80"]


def test_a_heading_inside_the_description_is_refused_not_cut_silently(tmp_path):
    text = WORDS + "\n## privacy\nThis would have been dropped from the description.\n"
    found = problems(tree(tmp_path, words={"en-US": text}))
    assert found == ["en-US: `## privacy` is not a part of a listing (title, short, full); a line that starts `## ` ends the part before it"]


def test_a_file_that_names_no_language_is_refused(tmp_path):
    found = problems(tree(tmp_path, words={"en-US": WORDS, "README": WORDS}, languages="en-US\nREADME\n"))
    assert any(line.startswith("README.md: not a language's name") for line in found)


def test_the_folder_holds_exactly_the_languages_it_declares(tmp_path):
    found = problems(tree(tmp_path, words={"en-US": WORDS, "de-DE": WORDS}, languages="en-US\nfr-FR\n"))
    assert "de-DE.md: not in LANGUAGES" in found[0]
    assert found[1] == "fr-FR: in LANGUAGES, with no fr-FR.md"


def test_no_languages_file_is_a_problem(tmp_path):
    assert "no LANGUAGES file" in problems(tree(tmp_path, languages=None))[0]


# --- the pictures -------------------------------------------------------------------------------


def test_a_jpeg_with_tables_and_fill_bytes_before_its_frame_is_still_read():
    tables = b"\xff\xc4" + struct.pack(">H", 5) + b"\0\0\0"          # a Huffman table: a C-marker that is no frame
    fill = b"\xff\xff\xff"                                            # fill bytes are allowed before any marker
    frame = b"\xff\xc2" + struct.pack(">HBHH", 11, 8, 500, 1024) + b"\0" * 6
    assert listing.picture_size(b"\xff\xd8" + tables + fill + frame) == ("jpeg", 1024, 500)


def test_a_bad_icon_is_named_once_however_many_languages_share_it(tmp_path):
    root = tree(tmp_path, words={"en-US": WORDS, "de-DE": WORDS}, languages="en-US\nde-DE\n")
    (root / "app/store/play/pictures/icon.png").write_bytes(png(256, 256, colour_type=6))
    found = problems(root)
    assert len(found) == 1 and "256x256; the icon is 512x512" in found[0]


def test_a_picture_reads_as_its_kind_and_size():
    assert listing.picture_size(png(1080, 1920)) == ("png", 1080, 1920)
    assert listing.picture_size(jpeg(1024, 500)) == ("jpeg", 1024, 500)
    assert listing.picture_size(b"GIF89a") is None


@pytest.mark.parametrize("count", [1, 9])
def test_play_takes_two_to_eight_screenshots(tmp_path, count):
    found = problems(tree(tmp_path, shots=count))
    assert found == ["en-US phoneScreenshots: %d pictures; Play takes 2 to 8" % count]


def test_a_screenshot_taller_than_twice_its_width_is_refused(tmp_path):
    root = tree(tmp_path)
    shot = root / "app/store/play/pictures/phone/en-US/01-shot.png"
    shot.write_bytes(png(1080, 2400))  # a phone's own screen: Play will not take it as it is
    assert problems(root) == ["%s: 1080x2400; a side is 320 to 3840 px and the long one at most twice the short" % shot]


def test_a_screenshot_with_transparency_is_refused(tmp_path):
    root = tree(tmp_path)
    shot = root / "app/store/play/pictures/phone/en-US/02-shot.png"
    shot.write_bytes(png(1080, 1920, colour_type=6))
    assert "not a 24-bit PNG" in problems(root)[0]


def test_the_feature_graphic_has_one_size(tmp_path):
    root = tree(tmp_path)
    (root / "app/store/play/pictures/feature_graphic.png").write_bytes(png(1024, 512))
    assert "1024x512; the feature graphic is 1024x500" in problems(root)[0]


def test_the_icon_is_a_512_png_with_or_without_transparency(tmp_path):
    root = tree(tmp_path)
    icon = root / "app/store/play/pictures/icon.png"
    icon.write_bytes(png(512, 512, colour_type=2))
    assert problems(root) == []
    icon.write_bytes(png(1024, 1024, colour_type=6))
    assert "1024x1024; the icon is 512x512" in problems(root)[0]
    icon.write_bytes(jpeg(512, 512))
    assert "the icon is a PNG" in problems(root)[0]


def test_an_icon_over_plays_megabyte_is_refused(tmp_path):
    root = tree(tmp_path)
    (root / "app/store/play/pictures/icon.png").write_bytes(png(512, 512, colour_type=6, pad=1024 * 1024))
    assert "Play takes 1048576 for the icon" in problems(root)[0]


def test_a_symlinked_picture_is_refused(tmp_path):
    root = tree(tmp_path)
    shot = root / "app/store/play/pictures/phone/en-US/02-shot.png"
    shot.unlink()
    shot.symlink_to(root / "app/store/play/pictures/phone/en-US/01-shot.png")
    assert "a symlink" in problems(root)[0]


def test_a_symlinked_folder_of_pictures_is_refused_and_never_read(tmp_path):
    root = tree(tmp_path)
    elsewhere = tmp_path / "elsewhere"
    elsewhere.mkdir()
    for n in range(2):
        (elsewhere / ("%02d-other.png" % n)).write_bytes(png(1080, 1920, pad=n))
    folder = root / "app/store/play/pictures/phone/en-US"
    for shot in folder.glob("*"):
        shot.unlink()
    folder.rmdir()
    folder.symlink_to(elsewhere, target_is_directory=True)
    held = listing.read(root)
    assert listing.problems(held) == ["%s: a symlink; the folder itself goes in the repo" % folder]
    assert not any("other" in path.name for files in held.pictures.values() for path in files)


def test_symlinked_words_are_refused_and_never_read(tmp_path):
    root = tree(tmp_path)
    secret = tmp_path / "secret.md"
    secret.write_text("## title\nstolen\n\n## short\nstolen\n\n## full\nstolen\n", encoding="utf8")
    words = root / "app/store/play/listing/en-US.md"
    words.unlink()
    words.symlink_to(secret)
    held = listing.read(root)
    assert "%s: a symlink; the file itself goes in the repo" % words in listing.problems(held)
    assert "stolen" not in json.dumps(held.words)


def test_every_language_holds_the_same_pictures(tmp_path):
    root = tree(tmp_path, words={"en-US": WORDS, "de-DE": WORDS}, languages="en-US\nde-DE\n")
    (root / "app/store/play/pictures/phone/de-DE/02-shot.png").unlink()
    found = problems(root)
    assert any("not the same files as the first language's" in line for line in found)


def test_a_kind_with_no_folder_is_left_alone_and_said_so(tmp_path):
    held = listing.read(tree(tmp_path, icon=False, feature=False))
    assert listing.problems(held) == []
    assert held.absent == ["tablet7", "tablet10", "icon", "feature graphic"]
    assert {kind for _, kind in held.pictures} == {"phoneScreenshots"}


# --- the conversation with Play -----------------------------------------------------------------


class Response:
    def __init__(self, status, body):
        self.status_code = status
        self.content = json.dumps(body).encode() if body is not None else b""
        self.text = self.content.decode()

    def json(self):
        return json.loads(self.content)


class FakePlay:
    """Play's listings and images inside edits. `live` is {language: {title, shortDescription,
    fullDescription}}; `images` is {(language, imageType): [sha256, …]}."""

    def __init__(self, live=None, images=None, needs_no_review_flag=False, drops_uploads=False):
        self.drops_uploads = drops_uploads
        self.live = dict(live if live is not None else {"en-US": {"title": "old", "shortDescription": "old", "fullDescription": "old"}})
        self.images = {key: list(value) for key, value in (images or {}).items()}
        self.needs_no_review_flag = needs_no_review_flag
        self.calls = []
        self.open_edits = set()
        self.edits = 0
        self.committed = False
        self.validated = False

    def request(self, method, url, **kwargs):
        tail = url.split("/applications/app.m1k3/")[-1]
        self.calls.append((method, tail))
        if method == "POST" and tail == "edits":
            self.edits += 1
            self.open_edits.add("e%d" % self.edits)
            return Response(200, {"id": "e%d" % self.edits})
        edit, _, rest = tail.removeprefix("edits/").partition("/")
        if method == "DELETE" and not rest:
            self.open_edits.discard(edit)
            return Response(204, None)
        if method == "POST" and edit.endswith(":validate"):
            self.validated = True
            return Response(200, {"id": edit})
        if method == "POST" and edit.endswith(":commit"):
            if self.needs_no_review_flag and not (kwargs.get("params") or {}).get("changesNotSentForReview"):
                return Response(400, {"error": {"message": "Please set the query parameter changesNotSentForReview to true."}})
            self.committed = True
            self.open_edits.discard(edit.removesuffix(":commit"))
            return Response(200, {"id": edit})
        parts = rest.split("/")
        if method == "GET" and parts == ["listings"]:
            return Response(200, {"listings": [dict(body, language=language) for language, body in self.live.items()]})
        if method in ("PATCH", "PUT") and len(parts) == 2 and parts[0] == "listings":
            body = json.loads(kwargs["data"])
            if method == "PATCH" and parts[1] not in self.live:
                return Response(404, {"error": {"message": "no such listing"}})
            self.live[parts[1]] = {key: body[key] for key in ("title", "shortDescription", "fullDescription")}
            return Response(200, body)
        if len(parts) == 3 and parts[0] == "listings":
            key = (parts[1], parts[2])
            if method == "GET":
                return Response(200, {"images": [{"sha256": sha} for sha in self.images.get(key, [])]})
            if method == "DELETE":
                self.images[key] = []
                return Response(200, {"deleted": []})
            if method == "POST":
                assert "/upload/" in url and kwargs["params"] == {"uploadType": "media"}
                assert kwargs["headers"]["Content-Type"] in ("image/png", "image/jpeg")
                if not self.drops_uploads:
                    self.images.setdefault(key, []).append(hashlib.sha256(kwargs["data"]).hexdigest())
                return Response(200, {"image": {}})
        raise AssertionError("unexpected call %s %s" % (method, tail))


def shas(root, *relative):
    return [hashlib.sha256((root / "app/store/play/pictures" / name).read_bytes()).hexdigest() for name in relative]


def test_new_words_and_pictures_go_into_one_edit_and_are_committed(tmp_path):
    root, fake = tree(tmp_path), FakePlay()
    lines = listing.send(fake, listing.read(root), commit=True)
    assert fake.committed and not fake.open_edits and fake.edits == 1
    assert fake.live["en-US"]["title"] == "M1K3: Private AI on your phone"
    assert fake.live["en-US"]["fullDescription"] == "It runs on the phone.\n\nSecond paragraph."
    assert fake.images["en-US", "phoneScreenshots"] == shas(root, "phone/en-US/01-shot.png", "phone/en-US/02-shot.png")
    assert fake.images["en-US", "icon"] == shas(root, "icon.png")
    assert fake.images["en-US", "featureGraphic"] == shas(root, "feature_graphic.png")
    assert lines[0] == "en-US: words"
    assert lines[-1].startswith("COMMITTED")


def test_a_validation_changes_nothing_on_play(tmp_path):
    fake = FakePlay()
    lines = listing.send(fake, listing.read(tree(tmp_path)), commit=False)
    assert fake.validated and not fake.committed and not fake.open_edits
    assert lines[-1].startswith("VALIDATED")


def test_what_play_already_holds_is_not_sent_again(tmp_path):
    root, fake = tree(tmp_path), FakePlay()
    listing.send(fake, listing.read(root), commit=True)
    fake.calls.clear()
    fake.committed = False
    lines = listing.send(fake, listing.read(root), commit=True)
    assert lines == ["Play already holds these words and pictures: nothing sent."]
    assert not fake.committed and not fake.open_edits
    assert not [call for call in fake.calls if call[0] in ("PATCH", "PUT") or (call[0] in ("POST", "DELETE") and "/listings/" in call[1])]


def test_a_changed_set_of_pictures_is_replaced_whole(tmp_path):
    root, fake = tree(tmp_path, shots=3), FakePlay()
    listing.send(fake, listing.read(root), commit=True)
    (root / "app/store/play/pictures/phone/en-US/02-shot.png").write_bytes(png(1080, 1920, pad=77))
    fake.calls.clear()
    lines = listing.send(fake, listing.read(root), commit=True)
    assert lines[0] == "en-US: phoneScreenshots, 3 picture(s) in place of 3"
    assert ("DELETE", "edits/e2/listings/en-US/phoneScreenshots") in fake.calls
    assert fake.images["en-US", "phoneScreenshots"] == shas(root, "phone/en-US/01-shot.png", "phone/en-US/02-shot.png", "phone/en-US/03-shot.png")
    assert not [call for call in fake.calls if call[0] == "DELETE" and call[1].endswith("/icon")]


def test_a_declared_language_play_lacks_is_added_whole(tmp_path):
    root = tree(tmp_path, words={"en-US": WORDS, "de-DE": WORDS}, languages="en-US\nde-DE\n")
    fake = FakePlay()
    lines = listing.send(fake, listing.read(root), commit=True)
    assert ("PATCH", "edits/e1/listings/en-US") in fake.calls and ("PUT", "edits/e1/listings/de-DE") in fake.calls
    assert "de-DE: a NEW language on Play, words" in lines


def test_play_answering_with_no_listing_at_all_stops_the_run(tmp_path):
    fake = FakePlay(live={})
    with pytest.raises(SystemExit) as stopped:
        listing.send(fake, listing.read(tree(tmp_path)), commit=True)
    assert "no listing for this app at all" in str(stopped.value)
    assert not fake.committed and not fake.open_edits


def test_a_commit_play_will_not_send_for_review_is_sent_again_with_the_flag(tmp_path):
    fake = FakePlay(needs_no_review_flag=True)
    lines = listing.send(fake, listing.read(tree(tmp_path)), commit=True)
    assert fake.committed
    assert "NOT sent for review" in lines[-1]


def test_a_picture_play_took_and_did_not_keep_stops_the_commit(tmp_path):
    fake = FakePlay(drops_uploads=True)
    with pytest.raises(SystemExit) as stopped:
        listing.send(fake, listing.read(tree(tmp_path)), commit=True)
    assert "does not hold what was sent" in str(stopped.value)
    assert not fake.committed and not fake.open_edits


def test_an_empty_set_of_pictures_is_never_sent_as_a_deletion(tmp_path):
    root, fake = tree(tmp_path), FakePlay(images={("en-US", "phoneScreenshots"): ["old-1", "old-2"]})
    held = listing.read(root)
    held.pictures["en-US", "phoneScreenshots"] = []  # send() called without problems(): nothing to put in their place
    with pytest.raises(SystemExit) as stopped:
        listing.send(fake, held, commit=True)
    assert "no pictures" in str(stopped.value)
    assert fake.images["en-US", "phoneScreenshots"] == ["old-1", "old-2"]
    assert not fake.committed and not fake.open_edits


def test_a_dropped_connection_part_way_leaves_no_edit_open(tmp_path):
    fake = FakePlay()
    real = fake.request

    def dropping(method, url, **kwargs):
        if method == "POST" and "/upload/" in url:
            raise ConnectionError("the line went away")
        return real(method, url, **kwargs)

    fake.request = dropping
    with pytest.raises(ConnectionError):
        listing.send(fake, listing.read(tree(tmp_path)), commit=True)
    assert not fake.committed and not fake.open_edits


def test_a_refusal_part_way_leaves_no_edit_open(tmp_path):
    fake = FakePlay()
    real = fake.request

    def refusing(method, url, **kwargs):
        if method == "POST" and "/upload/" in url:
            fake.calls.append((method, "upload refused"))
            return Response(403, {"error": {"message": "The caller does not have permission"}})
        return real(method, url, **kwargs)

    fake.request = refusing
    with pytest.raises(SystemExit) as stopped:
        listing.send(fake, listing.read(tree(tmp_path)), commit=True)
    assert "403" in str(stopped.value)
    assert not fake.committed and not fake.open_edits


# --- the command --------------------------------------------------------------------------------


def test_check_passes_on_a_good_tree_and_asks_for_no_credential(tmp_path, capsys, monkeypatch):
    monkeypatch.setattr(listing.play, "session", lambda: pytest.fail("--check must not reach for a credential"))
    assert listing.main(["--check", "--root", str(tree(tmp_path))]) == 0
    out = capsys.readouterr().out
    assert "1 language (en-US)" in out and "phoneScreenshots ×2" in out
    assert "left on Play as they are (no folder here): tablet7, tablet10" in out


def test_a_tree_with_a_problem_never_reaches_play(tmp_path, capsys, monkeypatch):
    monkeypatch.setattr(listing.play, "session", lambda: pytest.fail("a bad tree must not reach Play"))
    assert listing.main(["--commit", "--root", str(tree(tmp_path, shots=1))]) == 1
    assert "FAIL  en-US phoneScreenshots: 1 pictures" in capsys.readouterr().out


def test_the_listing_this_repo_holds_passes_its_own_check():
    held = listing.read(listing.ROOT)
    assert listing.problems(held) == []


def test_the_listing_this_repo_holds_has_its_pictures_in_git():
    """An ignore rule kept every PNG out of the first commit, and the first dry-run tag sent words
    alone and stayed green (2026-12-11). What a tag sends is what git holds, so ask git."""
    import subprocess

    tracked = subprocess.run(["git", "ls-files", listing.STORE + "/pictures"], cwd=listing.ROOT, capture_output=True, text=True, check=False)
    if tracked.returncode != 0:
        pytest.skip("not a git checkout")
    names = tracked.stdout.split()
    assert listing.STORE + "/pictures/icon.png" in names
    assert listing.STORE + "/pictures/feature_graphic.png" in names
    assert 2 <= len([name for name in names if "/pictures/phone/en-US/" in name]) <= 8
    held = listing.read(listing.ROOT)
    assert held.absent == ["tablet7", "tablet10"]


# --- the workflow's own conditions (read as text: CI's guard job has no YAML parser) ------------


def job_block(name):
    text = (listing.ROOT / ".github/workflows/android-play.yml").read_text(encoding="utf8")
    start = text.index("\n  %s:\n" % name)
    following = re.search(r"\n  [a-z_]+:\n", text[start + 1:])
    return text[start:start + 1 + following.start()] if following else text[start:]


def test_each_job_runs_for_its_own_kind_of_tag_and_no_other():
    assert "\n    if: needs.guard.outputs.kind == 'build'\n" in job_block("build")
    assert "\n    if: needs.guard.outputs.kind == 'build' && needs.guard.outputs.dry_run == 'false'\n" in job_block("deploy")
    assert "\n    needs: [guard, build]\n" in job_block("deploy")
    assert "\n    if: needs.guard.outputs.kind == 'listing'\n" in job_block("listing")
    assert "PLAY_UPLOAD" not in job_block("listing"), "the listing job holds no key"


def test_the_commit_step_runs_only_on_a_real_tag_and_only_after_a_good_validation():
    block = job_block("listing")
    validate, commit = block.index("listing.py --validate"), block.index("listing.py --commit")
    assert validate < commit
    step = block[block.rindex("      - name:", 0, commit):commit]
    assert "        if: needs.guard.outputs.dry_run == 'false'\n" in step
    assert "always()" not in block and "continue-on-error" not in block and "failure()" not in block


def test_every_install_beside_the_identity_is_hash_locked_wheels():
    for name in ("deploy", "listing"):
        block = job_block(name)
        assert "pip install --quiet --require-hashes --only-binary=:all: -r tools/play/requirements.txt" in block, name
        assert block.count("pip install") == 1, "%s: one install, the locked one; a second would run beside the identity" % name
        assert block.index("pip install") < block.index("google-github-actions/auth"), name
        assert "always()" not in block and "continue-on-error" not in block, name
