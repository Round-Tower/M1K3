"""play.py's pure half and its Play conversation, over a faked session. No network, no credential.

Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.8, Prior: none (new file). The fake answers
with the shapes the Android Publisher v3 reference gives; no real console has answered this tool yet.
"""
import io
import json
import zipfile

import play
import pytest

# --- the tag is the release -------------------------------------------------------------------


def test_a_tag_names_the_version_and_the_build():
    tag = play.parse_tag("refs/tags/android-1.2.1-7")
    assert (tag.version, tag.build, tag.dry_run) == ("1.2.1", 7, False)


def test_a_dry_run_tag_is_still_a_build_number():
    tag = play.parse_tag("android-2.0.0-12-dryrun")
    assert (tag.version, tag.build, tag.dry_run) == ("2.0.0", 12, True)


@pytest.mark.parametrize(
    "bad",
    ["release-1.2.1-7", "android-1.2-7", "android-1.2.1", "android-1.2.1-0", "android-1.2.1-1000",
     "android-1.2.1-7-dry", "android-1.2.1-07", "android-v1.2.1-7"],
)
def test_a_tag_of_any_other_shape_is_refused(bad):
    with pytest.raises(ValueError):
        play.parse_tag(bad)


def test_the_version_code_is_the_version_then_the_build():
    assert play.version_code("1.2.1", 7) == 10201007
    assert play.version_code("2.0.0", 0) == 20000000
    assert play.version_code("1.12.3", 999) == 11203999


def test_a_later_build_or_version_is_always_a_higher_code():
    codes = [play.version_code(v, b) for v, b in [("1.2.1", 1), ("1.2.1", 999), ("1.2.2", 1), ("1.3.0", 1), ("2.0.0", 1)]]
    assert codes == sorted(codes) and len(set(codes)) == len(codes)


@pytest.mark.parametrize("version,build", [("1.100.0", 1), ("1.0.100", 1), ("1.2.1", 1000), ("1.2.1", -1), ("210.0.0", 1)])
def test_a_code_that_would_collide_or_pass_plays_ceiling_is_refused(version, build):
    with pytest.raises(ValueError):
        play.version_code(version, build)


def test_the_next_build_follows_the_highest_tag_of_that_version_dry_runs_included():
    tags = ["android-1.2.1-1", "android-1.2.1-3-dryrun", "android-1.2.0-9", "release-1.6.1-20261203-abc", "android-1.2.1-2"]
    assert play.next_build("1.2.1", tags) == 4
    assert play.next_build("2.0.0", tags) == 1


def test_the_next_tag_is_one_the_guard_will_take():
    assert play.next_tag("1.2.1", ["android-1.2.1-3"], dry_run=False) == "android-1.2.1-4"
    assert play.next_tag("1.2.1", [], dry_run=True) == "android-1.2.1-1-dryrun"
    with pytest.raises(ValueError, match="bump the version"):
        play.next_tag("1.2.1", ["android-1.2.1-999"], dry_run=False)


def test_only_plain_digits_make_a_tag():
    with pytest.raises(ValueError):
        play.parse_tag("android-1.2.1-\u0667")  # an Arabic-Indic seven


def test_the_gradle_file_says_which_version_this_tree_is():
    text = 'defaultConfig {\n    val m1k3Version = "1.2.1"\n    versionName = m1k3Version\n}\n'
    assert play.gradle_version(text) == "1.2.1"


def test_a_gradle_file_with_no_version_line_is_an_error_not_a_guess():
    with pytest.raises(ValueError):
        play.gradle_version("defaultConfig { }")


def test_the_guard_refuses_a_tag_for_another_version_than_the_trees():
    with pytest.raises(ValueError, match="1.2.1"):
        play.guard("android-1.3.0-1", 'val m1k3Version = "1.2.1"')


def test_the_guard_hands_the_workflow_a_builds_facts():
    facts = play.guard("android-1.2.1-7-dryrun", 'val m1k3Version = "1.2.1"')
    assert facts == {"kind": "build", "version": "1.2.1", "build": "7", "code": "10201007", "dry_run": "true"}


# --- a listing tag sends words and pictures, and builds nothing --------------------------------


def test_a_listing_tag_is_its_number_and_whether_it_only_validates():
    assert play.parse_listing_tag("refs/tags/android-listing-3") == (3, False)
    assert play.parse_listing_tag("android-listing-12-dryrun") == (12, True)


@pytest.mark.parametrize("bad", ["android-listing", "android-listing-0", "android-listing-01", "android-listing-1-dry",
                                 "android-listing-1.2.1-3", "android-1.2.1-7", "listing-1"])
def test_a_listing_tag_of_any_other_shape_is_refused(bad):
    with pytest.raises(ValueError):
        play.parse_listing_tag(bad)


def test_the_guard_hands_the_workflow_a_listings_facts_whatever_the_trees_version():
    assert play.guard("refs/tags/android-listing-3", 'val m1k3Version = "9.9.9"') == {"kind": "listing", "dry_run": "false"}
    assert play.guard("android-listing-4-dryrun", "no version line at all") == {"kind": "listing", "dry_run": "true"}


def test_the_guard_still_refuses_a_tag_that_is_neither():
    with pytest.raises(ValueError, match="android-<major.minor.patch>-<build"):
        play.guard("android-listings-3", 'val m1k3Version = "1.2.1"')


def test_a_listing_tag_uses_up_no_build_number():
    tags = ["android-1.2.1-3", "android-listing-9", "android-listing-10-dryrun"]
    assert play.next_build("1.2.1", tags) == 4


def test_the_next_listing_tag_follows_the_highest_one_dry_runs_included():
    tags = ["android-1.2.1-3", "android-listing-1-dryrun", "android-listing-2"]
    assert play.next_listing_tag(tags, dry_run=False) == "android-listing-3"
    assert play.next_listing_tag([], dry_run=True) == "android-listing-1-dryrun"


# --- the bundle, judged before any credential exists ------------------------------------------


def bundle(tmp_path, names, cert=b"CN=Round Tower Software Ltd"):
    path = tmp_path / "app.aab"
    with zipfile.ZipFile(path, "w") as z:
        for name in names:
            z.writestr(name, cert if name.endswith((".RSA", ".EC")) else b"x")
    return str(path)


SIGNED = ["base/manifest/AndroidManifest.xml", "base/dex/classes.dex", "base/lib/arm64-v8a/libma.so",
          "META-INF/MANIFEST.MF", "META-INF/UPLOAD.SF", "META-INF/UPLOAD.RSA"]


def test_a_signed_arm64_bundle_has_no_problem(tmp_path):
    assert play.bundle_problem(bundle(tmp_path, SIGNED)) == ""


def test_an_unsigned_bundle_is_named(tmp_path):
    unsigned = [n for n in SIGNED if not n.startswith("META-INF/UPLOAD")]
    assert "not signed" in play.bundle_problem(bundle(tmp_path, unsigned))


def test_a_bundle_signed_with_the_debug_key_is_named(tmp_path):
    assert "debug" in play.bundle_problem(bundle(tmp_path, SIGNED, cert=b"...CN=Android Debug, O=Android..."))


def test_a_bundle_carrying_emulator_libraries_is_named(tmp_path):
    assert "x86_64" in play.bundle_problem(bundle(tmp_path, SIGNED + ["base/lib/x86_64/libma.so"]))


def test_a_file_that_is_no_bundle_is_named(tmp_path):
    path = tmp_path / "app.aab"
    path.write_bytes(b"not a zip")
    assert "not a readable bundle" in play.bundle_problem(str(path))
    assert "no base manifest" in play.bundle_problem(bundle(tmp_path, ["META-INF/UPLOAD.RSA"]))


def test_whats_new_is_cut_to_plays_limit_on_a_whole_line():
    text = "\n".join("line %02d %s" % (i, "x" * 40) for i in range(20))
    cut = play.whats_new(text)
    assert len(cut) <= play.NOTES_LIMIT and cut.endswith("x") and text.startswith(cut)
    assert play.whats_new("  short  ") == "short"
    assert play.whats_new("") == "Internal build."


# --- the conversation with Play ---------------------------------------------------------------


class Response:
    def __init__(self, status, body):
        self.status_code = status
        self.content = json.dumps(body).encode() if body is not None else b""
        self.text = self.content.decode()

    def json(self):
        return json.loads(self.content)


class FakePlay:
    """Answers like Android Publisher v3. `refuse` maps a (method, url-part) to a canned refusal, once."""

    def __init__(self, track_releases=(), bundle_code=10201007, draft_app=False, needs_no_review_flag=False,
                 draft_app_at_commit=False, put_refusal=""):
        self.calls = []
        self.track = {"track": "internal", "releases": list(track_releases)}
        self.bundle_code = bundle_code
        self.draft_app = draft_app
        self.draft_app_at_commit = draft_app_at_commit
        self.put_refusal = put_refusal
        self.needs_no_review_flag = needs_no_review_flag
        self.committed = False
        self.pending = None
        self.edits = 0

    def request(self, method, url, **kwargs):
        tail = url.split("/applications/")[-1]
        self.calls.append((method, tail, kwargs.get("params")))
        if method == "POST" and tail.endswith("/edits"):
            self.edits += 1
            self.pending = None
            return Response(200, {"id": "e%d" % self.edits})
        if method == "POST" and tail.endswith("/bundles"):
            return Response(200, {"versionCode": self.bundle_code, "sha256": "abc"})
        if method == "GET" and "/tracks/" in tail:
            return Response(200, self.track)
        if method == "GET" and tail.endswith("/tracks"):
            return Response(200, {"tracks": [self.track]})
        if method == "PUT" and "/tracks/" in tail:
            body = json.loads(kwargs["data"])
            if self.put_refusal:
                return Response(400, {"error": {"message": self.put_refusal}})
            if self.draft_app and any(r["status"] != "draft" for r in body["releases"]):
                return Response(400, {"error": {"message": "Only releases with status draft may be created on draft app."}})
            self.pending = body
            return Response(200, body)
        if method == "POST" and tail.endswith(":commit"):
            if self.draft_app_at_commit and any(r["status"] != "draft" for r in self.pending["releases"]):
                return Response(400, {"error": {"message": "Only releases with status draft may be created on draft app."}})
            if self.needs_no_review_flag and not (kwargs.get("params") or {}).get("changesNotSentForReview"):
                return Response(400, {"error": {"message": "Changes cannot be sent for review automatically. Please set the query parameter changesNotSentForReview to true."}})
            self.track, self.committed = self.pending, True
            return Response(200, {"id": "e"})
        if method == "DELETE":
            self.pending = None
            return Response(204, None)
        raise AssertionError("unexpected call %s %s" % (method, tail))


def upload(fake, tmp_path, **kwargs):
    out = io.StringIO()
    args = dict(aab=kwargs.get("aab") or bundle(tmp_path, SIGNED), track="internal", name="1.2.1 (7)", notes="Recorder fixes.", code=10201007, status="completed", out=out)
    args.update(kwargs)
    return play.upload(fake, **args), out.getvalue()


def test_an_upload_puts_one_completed_release_on_the_track_and_reads_it_back(tmp_path):
    old = {"name": "1.2.1 (6)", "versionCodes": ["10201006"], "status": "completed"}
    fake = FakePlay(track_releases=[old])
    landed, said = upload(fake, tmp_path)
    assert landed == "completed" and fake.committed
    assert fake.track["releases"] == [{"name": "1.2.1 (7)", "versionCodes": ["10201007"], "status": "completed",
                                       "releaseNotes": [{"language": "en-US", "text": "Recorder fixes."}]}]
    assert fake.edits == 2, "the read-back is a fresh edit, not the one that wrote"
    assert "LANDED completed" in said and "10201007" in said


def test_a_draft_app_gets_a_draft_and_says_a_tap_is_owed(tmp_path):
    fake = FakePlay(draft_app=True)
    landed, said = upload(fake, tmp_path)
    assert landed == "draft" and fake.committed
    assert fake.track["releases"][-1]["status"] == "draft"
    assert "LANDED draft" in said and "roll" in said.lower()


def test_a_draft_app_that_refuses_only_at_the_commit_still_gets_its_draft(tmp_path):
    fake = FakePlay(draft_app_at_commit=True)
    landed, said = upload(fake, tmp_path)
    assert landed == "draft" and fake.committed
    assert fake.track["releases"][-1]["status"] == "draft" and "LANDED draft" in said


def test_a_refusal_that_only_mentions_a_draft_is_an_error_not_a_fallback(tmp_path):
    fake = FakePlay(put_refusal="Version code 10201007 is already used by a draft release.")
    with pytest.raises(SystemExit, match="already used"):
        upload(fake, tmp_path)
    assert not fake.committed and fake.calls[-1][0] == "DELETE"


def test_a_refused_commit_leaves_no_edit_open(tmp_path):
    class NoCommit(FakePlay):
        def request(self, method, url, **kwargs):
            if method == "POST" and url.endswith(":commit"):
                self.calls.append((method, "commit", None))
                return Response(403, {"error": {"message": "The caller does not have permission"}})
            return super().request(method, url, **kwargs)

    fake = NoCommit()
    with pytest.raises(SystemExit, match="permission"):
        upload(fake, tmp_path)
    assert fake.calls[-1][0] == "DELETE"


def test_a_draft_goes_beside_what_is_live_and_replaces_an_older_draft(tmp_path):
    live = {"name": "1.2.1 (5)", "versionCodes": ["10201005"], "status": "completed"}
    stale = {"name": "1.2.1 (6)", "versionCodes": ["10201006"], "status": "draft"}
    fake = FakePlay(track_releases=[live, stale])
    landed, _ = upload(fake, tmp_path, status="draft")
    assert landed == "draft"
    assert [r["versionCodes"] for r in fake.track["releases"]] == [["10201005"], ["10201007"]]


def test_a_bundle_whose_code_is_not_the_tags_is_thrown_away_uncommitted(tmp_path):
    fake = FakePlay(bundle_code=10201000)
    with pytest.raises(SystemExit) as stop:
        upload(fake, tmp_path)
    assert "10201000" in str(stop.value) and not fake.committed
    assert fake.calls[-1][0] == "DELETE"


def test_a_commit_play_will_not_send_for_review_is_sent_again_with_the_flag(tmp_path):
    fake = FakePlay(needs_no_review_flag=True)
    landed, _ = upload(fake, tmp_path)
    assert landed == "completed" and fake.committed


def test_a_bad_bundle_never_reaches_play(tmp_path):
    fake = FakePlay()
    unsigned = bundle(tmp_path, [n for n in SIGNED if not n.startswith("META-INF/UPLOAD")])
    with pytest.raises(SystemExit):
        upload(fake, tmp_path, aab=unsigned)
    assert fake.calls == []


def test_only_a_testing_track_is_ever_written(tmp_path):
    fake = FakePlay()
    with pytest.raises(SystemExit, match="production"):
        upload(fake, tmp_path, track="production")
    assert fake.calls == []


def test_a_release_that_is_not_on_the_track_after_the_commit_is_an_error(tmp_path):
    class Forgetful(FakePlay):
        def request(self, method, url, **kwargs):
            response = super().request(method, url, **kwargs)
            if method == "POST" and url.endswith(":commit"):
                self.track = {"track": "internal", "releases": []}
            return response

    with pytest.raises(SystemExit, match="not on the internal track"):
        upload(Forgetful(), tmp_path)


def test_status_prints_every_track_and_leaves_no_edit_open():
    fake = FakePlay(track_releases=[{"name": "1.2.1 (7)", "versionCodes": ["10201007"], "status": "completed"}])
    out = io.StringIO()
    play.status(fake, out=out)
    assert "internal" in out.getvalue() and "10201007" in out.getvalue()
    assert fake.calls[-1][0] == "DELETE"
