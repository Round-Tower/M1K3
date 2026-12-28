"""Pins for cpp.py: the five pages' copy and search words hold Apple's rules, a page shows every approved
frame with its own first, nothing is written without --confirm or before the version the frames show is
live, and a run that stopped half way is finished by running it again."""
import re
from pathlib import Path

import pytest

import cpp
import screenshots as sh

FASTLANE = Path(__file__).resolve().parents[2] / "fastlane"
SPEC = cpp.load()
FRAMES = ["01_offline", "02_voice", "03_pdfs-photos", "04_web", "05_memories", "06_mac-brain", "07_private", "08_faces", "09_brains"]


# ── The spec ───────────────────────────────────────────────────────────────

def test_the_shipped_spec_has_no_problems():
    assert cpp.problems(SPEC) == []


def test_every_search_word_is_in_the_listings_keyword_field():
    """Apple only lets a page take words from the live version's own keyword field."""
    for locale in SPEC["locales"]:
        field = (FASTLANE / "metadata_ios" / locale / "keywords.txt").read_text().strip().split(",")
        for page in SPEC["pages"]:
            assert set(page["keywords"]) <= set(field), (locale, page["name"])


def test_the_frames_are_the_ones_the_render_draws():
    """FRAMES is typed by hand; a frame renamed in frames.js would otherwise only show at `create`."""
    source = (cpp.REPO / "marketing/app-store/frames.js").read_text()
    answers = source.split("const ANSWERS = [", 1)[1].split("\n];", 1)[0]
    assert re.findall(r'\bid: "(\d\d_[^"]+)"', answers) == FRAMES


def test_the_models_page_leads_with_the_brains_and_holds_the_model_words():
    """2026-12-28: "local llm model" (40) and "llm" (71) are our best US ranks among the pages' words."""
    page = next(p for p in SPEC["pages"] if p["name"] == "Models")
    assert page["lead"][0] == "09_brains"
    assert set(page["keywords"]) == {"LLM", "model"}


def test_no_page_names_another_companys_model():
    """Guideline 2.3.7, and the house rule for store art (BrainTier.shownModel)."""
    for page in SPEC["pages"]:
        text = f"{page['name']} {page['promotionalText']}"
        assert not re.search(r"qwen|gemma|llama|lfm|liquid|alibaba|google", text, re.IGNORECASE), page["name"]


def test_promo_lines_say_no_price_and_no_banned_word():
    for page in SPEC["pages"]:
        text = page["promotionalText"]
        assert not re.search(r"\b(free|companion|friend|pet)\b|[€$£]", text, re.IGNORECASE), page["name"]


@pytest.mark.parametrize("change, says", [
    ({"promotionalText": "x" * 171}, "171"),
    ({"name": "Voice"}, "same name"),
    ({"keywords": ["talking"]}, "talking"),
    ({"lead": ["99_nope"]}, "99_nope"),
])
def test_problems_names_each_breach(change, says):
    pages = [dict(p) for p in SPEC["pages"]]
    pages[0] = pages[0] | change
    assert any(says in p for p in cpp.problems(SPEC | {"pages": pages}, FRAMES)), says


def test_a_page_leads_with_its_own_frames_and_keeps_the_rest():
    shots = [sh.Shot(Path(f"{n}.png"), n, 1) for n in FRAMES]
    got = [s.path.stem for s in cpp.ordered(shots, ["07_private", "05_memories"])]
    assert got[:2] == ["07_private", "05_memories"]
    assert got[2:] == [f for f in FRAMES if f not in got[:2]]


# ── App Store Connect, as far as custom product pages go ───────────────────

class Store:
    def __init__(self, live="2.0", words=("wifi", "internet", "talking", "personal")):
        self.live, self.words, self.writes = live, set(words), []
        self.pages, self.versions, self.locs, self.sets, self.linked = {}, {}, {}, {}, {}
        self.state, self.settled = "COMPLETE", []

    def paginate(self, path):
        if "/appStoreVersions" in path:
            return [{"id": "v", "attributes": {"versionString": self.live, "appStoreState": "READY_FOR_SALE"}}]
        if path.startswith("/v1/apps/") and "/appCustomProductPages" in path:
            return [{"id": i, "attributes": {"name": n}} for i, n in self.pages.items()]
        if "/appCustomProductPageVersions?" in path:
            return [{"id": i, "attributes": {"state": s}} for i, (p, s) in self.versions.items() if p == path.split("/")[3]]
        if "/appCustomProductPageLocalizations?" in path:
            return [{"id": i, "attributes": {"locale": loc, "promotionalText": t}}
                    for i, (v, loc, t) in self.locs.items() if v == path.split("/")[3]]
        if "/appScreenshotSets?" in path:
            return [{"id": f"{path.split('/')[3]}|{d}", "attributes": {"screenshotDisplayType": d}}
                    for (loc, d) in self.sets if loc == path.split("/")[3]]
        if "/searchKeywords" in path and "/apps/" in path:
            return [{"type": "appKeywords", "id": w} for w in sorted(self.words)]
        if "/searchKeywords" in path:
            return [{"type": "appKeywords", "id": w} for w in self.linked.get(path.split("/")[3], [])]
        raise AssertionError(path)

    def call(self, method, path, json=None):
        assert method != "GET", path
        self.writes.append((method, path, json))
        if path == "/v1/appCustomProductPages":
            n = len(self.pages)
            self.pages[f"p{n}"] = json["data"]["attributes"]["name"]
            self.versions[f"pv{n}"] = (f"p{n}", "PREPARE_FOR_SUBMISSION")
            for k, inc in enumerate(x for x in json["included"] if x["type"] == "appCustomProductPageLocalizations"):
                self.locs[f"pl{n}-{k}"] = (f"pv{n}", inc["attributes"]["locale"], inc["attributes"]["promotionalText"])
        elif path == "/v1/appCustomProductPageLocalizations":
            v = json["data"]["relationships"]["appCustomProductPageVersion"]["data"]["id"]
            a = json["data"]["attributes"]
            self.locs[f"pl{len(self.locs)}x"] = (v, a["locale"], a["promotionalText"])
        elif method == "PATCH" and path.startswith("/v1/appCustomProductPageLocalizations/"):
            i = path.split("/")[3]
            v, loc, _ = self.locs[i]
            self.locs[i] = (v, loc, json["data"]["attributes"]["promotionalText"])
        elif path.endswith("/relationships/searchKeywords"):
            self.linked.setdefault(path.split("/")[3], []).extend(d["id"] for d in json["data"])
        else:
            raise AssertionError((method, path))
        return {"data": {}}

    def replace(self, loc_id, display, existing, local, parent):
        assert parent == "appCustomProductPageLocalization"
        self.writes.append(("UPLOAD", loc_id, display))
        self.sets[(loc_id, display)] = [s.md5 for s in local]

    def live_shots(self, set_id):
        loc, display = set_id.split("|")
        return [{"attributes": {"sourceFileChecksum": m, "fileName": m, "assetDeliveryState": {"state": self.state, "errors": ["too dark"]}}}
                for m in self.sets[(loc, display)]]


    def settle(self, display, set_id, local):
        self.settled.append(set_id)


@pytest.fixture
def store(monkeypatch):
    s = Store()
    wire(monkeypatch, s)
    return s


def wire(monkeypatch, s):
    monkeypatch.setattr(cpp, "paginate", s.paginate)
    monkeypatch.setattr(cpp, "call", s.call)
    monkeypatch.setattr(cpp, "replace", s.replace)
    monkeypatch.setattr(cpp, "live_shots", s.live_shots)
    monkeypatch.setattr(cpp, "settle", s.settle)
    monkeypatch.setattr(cpp, "shots", lambda folder, size: [
        sh.Shot(Path(f"{n}.png"), f"{folder.parent.name}/{folder.name}/{n}", 1) for n in FRAMES])


def test_create_is_a_dry_run_unless_confirmed(store, capsys):
    assert cpp.create(SPEC, ["Voice"], confirm=False) == 0
    assert store.writes == [] and "dry run" in capsys.readouterr().out


def test_create_makes_one_page_with_every_locale_and_both_devices(store):
    assert cpp.create(SPEC, ["Voice"], confirm=True) == 0
    assert list(store.pages.values()) == ["Voice"]
    assert sorted(loc for _, loc, _ in store.locs.values()) == ["en-GB", "en-US"]
    assert len(store.sets) == 4                                        # 2 locales × iPhone and iPad
    for files in store.sets.values():
        assert [f.rsplit("/", 1)[1] for f in files][:2] == ["02_voice", "08_faces"] and len(files) == len(FRAMES)


def test_running_create_again_writes_nothing(store):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.writes.clear()
    assert cpp.create(SPEC, ["Voice"], confirm=True) == 0
    assert store.writes == []


def test_a_run_that_stopped_half_way_is_finished(store):
    cpp.create(SPEC, ["Voice"], confirm=True)
    gone = next(iter(store.sets))
    del store.sets[gone]
    store.locs["pl0-0"] = (*store.locs["pl0-0"][:2], "old words")
    store.writes.clear()
    cpp.create(SPEC, ["Voice"], confirm=True)
    assert [w[0] for w in store.writes] == ["PATCH", "UPLOAD"] and len(store.pages) == 1


def test_a_page_in_review_is_left_alone(store):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.versions["pv0"] = ("p0", "IN_REVIEW")
    store.sets.clear()
    store.writes.clear()
    with pytest.raises(SystemExit, match="IN_REVIEW"):
        cpp.create(SPEC, ["Voice"], confirm=True)
    assert store.writes == []


def test_nothing_is_made_before_the_version_the_frames_show_is_live(monkeypatch, capsys):
    s = Store(live="1.6.2")
    wire(monkeypatch, s)
    with pytest.raises(SystemExit, match="2.0"):
        cpp.create(SPEC, ["Voice"], confirm=True)
    assert s.writes == []
    assert cpp.create(SPEC, ["Voice"], confirm=False) == 0             # the dry run still shows the plan
    assert "2.0 is not live" in capsys.readouterr().out


def test_an_unknown_page_is_refused(store):
    with pytest.raises(SystemExit, match="Nope"):
        cpp.create(SPEC, ["Nope"], confirm=False)


def test_keywords_links_only_what_is_missing(store):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.writes.clear()
    assert cpp.keywords(SPEC, ["Voice"], confirm=False) == 0 and store.writes == []
    cpp.keywords(SPEC, ["Voice"], confirm=True)
    assert all(sorted(w) == ["personal", "talking"] for w in store.linked.values()) and len(store.linked) == 2
    store.writes.clear()
    cpp.keywords(SPEC, ["Voice"], confirm=True)
    assert store.writes == []


def test_a_word_the_live_listing_lacks_stops_before_any_write(monkeypatch):
    s = Store(words=("personal",))
    wire(monkeypatch, s)
    cpp.create(SPEC, ["Voice"], confirm=True)
    s.writes.clear()
    with pytest.raises(SystemExit, match="talking"):
        cpp.keywords(SPEC, ["Voice"], confirm=True)
    assert s.writes == []


def test_keywords_needs_the_page_first(store):
    with pytest.raises(SystemExit, match="create"):
        cpp.keywords(SPEC, ["Voice"], confirm=True)


# ── From the pre-push review ───────────────────────────────────────────────

def test_a_refused_screenshot_goes_up_again(store):
    """The files match, but Apple refused them: that set is not done."""
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.state = "FAILED"
    store.writes.clear()
    cpp.create(SPEC, ["Voice"], confirm=True)
    assert [w[0] for w in store.writes] == ["UPLOAD"] * 4


def test_a_set_still_processing_is_waited_for_not_called_done(store):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.state = "UPLOAD_COMPLETE"
    store.writes.clear()
    cpp.create(SPEC, ["Voice"], confirm=True)
    assert store.writes == [] and len(store.settled) == 4


@pytest.mark.parametrize("states, wins", [
    (("REPLACED_WITH_NEW_VERSION", "APPROVED"), "b"),
    (("APPROVED", "PREPARE_FOR_SUBMISSION"), "b"),
    (("APPROVED", "IN_REVIEW"), "b"),
    (("REJECTED", "APPROVED"), "a"),
])
def test_the_version_is_chosen_by_state_never_a_replaced_one(states, wins):
    assert cpp.current(list(zip("ab", states)))[0] == wins
    assert cpp.current([("a", "REPLACED_WITH_NEW_VERSION")]) is None


def test_one_locked_page_stops_the_run_before_any_page_is_written(store, capsys):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.versions["pv0"] = ("p0", "IN_REVIEW")
    store.sets.clear()
    store.writes.clear()
    with pytest.raises(SystemExit, match="Voice is IN_REVIEW"):
        cpp.create(SPEC, ["Offline", "Voice"], confirm=True)
    assert store.writes == []
    capsys.readouterr()
    assert cpp.create(SPEC, ["Offline", "Voice"], confirm=False) == 0
    assert "Voice is IN_REVIEW" in capsys.readouterr().out                # the dry run says what --confirm would


def test_keywords_waits_for_the_live_version_too(monkeypatch):
    s = Store()
    wire(monkeypatch, s)
    cpp.create(SPEC, ["Voice"], confirm=True)
    s.live = "1.6.2"
    s.writes.clear()
    with pytest.raises(SystemExit, match="2.0"):
        cpp.keywords(SPEC, ["Voice"], confirm=True)
    assert s.writes == []


def test_a_word_another_page_still_holds_is_refused(store):
    cpp.create(SPEC, ["Voice", "Offline"], confirm=True)
    offline = next(i for i, (v, loc, _) in store.locs.items() if v == "pv1" and loc == "en-US")
    store.linked[offline] = ["talking"]
    store.writes.clear()
    with pytest.raises(SystemExit, match="talking.*Offline"):
        cpp.keywords(SPEC, ["Voice"], confirm=True)
    assert store.writes == []


def test_a_word_the_spec_dropped_is_reported(store, capsys):
    cpp.create(SPEC, ["Voice"], confirm=True)
    store.linked["pl0-0"] = ["wifi"]
    cpp.keywords(SPEC, ["Voice"], confirm=False)
    assert "wifi is not in the spec" in capsys.readouterr().out
