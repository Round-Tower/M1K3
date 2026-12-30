"""Pins for screenshots.py: it touches the iPhone and iPad sets of one editable version and nothing
else, refuses a bad local set before any write, and only writes with --confirm."""
import json
import struct

import pytest
import screenshots as sh

IPHONE, IPAD, MAC, DUO, INNER = (1320, 2868), (2064, 2752), (2880, 1800), (1398, 2034), (2853, 2007)
SIZES = {"ios": IPHONE, "ipad": IPAD, "mac": MAC, "duo": DUO}
FOLDERS = {"duo": "duo-outer"}       # the Duo set is rendered from its outer screen
TWO = {loc: {FOLDERS.get(t, t): ["01", "02"] for t in SIZES} for loc in ("en-US", "de-DE")}


def png(path, size=IPHONE, salt=b"", colour=2):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + struct.pack(">II", *size) + bytes([8, colour]) + salt)
    return path


def finish(folder, frames=None, look="ok"):
    """What render.js leaves when a whole locale rendered."""
    names = frames or [f.stem for f in folder.glob("*.png")]
    (folder / ".plates.json").write_text(json.dumps({n: {"ios/a.png": {"raw": "r", "look": look}} for n in names}))


@pytest.fixture(autouse=True)
def approved(tmp_path_factory, monkeypatch):
    lock = tmp_path_factory.mktemp("lock") / "plates.lock.json"
    lock.write_text(json.dumps({"ios/a.png": "ok"}))
    monkeypatch.setattr(sh, "LOCK", lock)
    monkeypatch.setattr(sh, "POLL_SECONDS", 0)


def live(md5, state="COMPLETE", ident="old"):
    return {"id": ident, "attributes": {"sourceFileChecksum": md5, "fileName": "x.png", "assetDeliveryState": {"state": state}}}


def test_shots_are_in_store_order(tmp_path):
    for name in ("02_b.png", "01_a.png"):
        png(tmp_path / name, salt=name.encode())
    finish(tmp_path)
    assert [s.path.name for s in sh.shots(tmp_path, IPHONE)] == ["01_a.png", "02_b.png"]


def test_a_bad_local_set_is_refused(tmp_path):
    with pytest.raises(SystemExit, match="render the set first"):
        sh.shots(tmp_path, IPHONE)
    png(tmp_path / "01.png", size=IPAD)
    finish(tmp_path)
    with pytest.raises(SystemExit, match="expected"):
        sh.shots(tmp_path, IPHONE)
    for i in range(11):
        png(tmp_path / "many" / f"{i:02}.png")
    with pytest.raises(SystemExit, match="Apple takes 10"):
        sh.shots(tmp_path / "many", IPHONE)


def test_only_a_finished_approved_render_goes_up(tmp_path):
    for name in ("01.png", "02.png"):
        png(tmp_path / name)
    with pytest.raises(SystemExit, match="did not finish"):
        sh.shots(tmp_path, IPHONE)
    finish(tmp_path, ["01"])             # a one-frame render writes a one-frame manifest
    with pytest.raises(SystemExit, match="lists 1 frames"):
        sh.shots(tmp_path, IPHONE)
    finish(tmp_path, look="changed")
    with pytest.raises(SystemExit, match="not approved"):
        sh.shots(tmp_path, IPHONE)
    finish(tmp_path)
    assert len(sh.shots(tmp_path, IPHONE)) == 2


def test_alpha_is_refused_before_anything_is_deleted(tmp_path):
    png(tmp_path / "01.png", colour=6)
    finish(tmp_path)
    with pytest.raises(SystemExit, match="RGB"):
        sh.shots(tmp_path, IPHONE)


def test_same_files_means_these_in_this_order(tmp_path):
    for name in ("01.png", "02.png"):
        png(tmp_path / name, salt=name.encode())
    finish(tmp_path)
    local = sh.shots(tmp_path, IPHONE)
    a, b = (s.md5 for s in local)
    assert sh.same_files([live(a), live(b, "UPLOAD_COMPLETE")], local)
    assert not sh.same_files([live(b), live(a)], local)
    assert not sh.same_files([live(a)], local)


class Store:
    """App Store Connect, as far as the screenshots of one iOS and one Mac version go. A localization's id is
    "loc" for iOS en-US, else "<platform>-<locale>"."""

    def __init__(self, state="PREPARE_FOR_SUBMISSION"):
        self.state, self.mac_state, self.writes, self.lands = state, None, [], "COMPLETE"
        self.locales = {"IOS": ["en-US", "de-DE"], "MAC_OS": ["en-US", "de-DE"]}
        self.sets = {"duo": ("APP_IPHONE_DUO", [live("d", ident="duo-1")]), "phone": ("APP_IPHONE_67", [live("p", ident="phone-1")])}
        self.parents = {"duo": "loc", "phone": "loc"}

    @staticmethod
    def loc_id(platform, locale):
        return "loc" if (platform, locale) == ("IOS", "en-US") else f"{platform}-{locale}"

    def of(self, loc_id):
        return {d: held for k, (d, held) in self.sets.items() if self.parents[k] == loc_id}

    def paginate(self, path):
        if "/appStoreVersions?" in path:
            platform = path.split("filter[platform]=")[1].split("&")[0]
            state = (self.mac_state if platform == "MAC_OS" else None) or self.state
            yield {"id": platform, "attributes": {"versionString": "2.0", "appVersionState": state}}
        elif "appStoreVersionLocalizations?" in path:
            platform = path.split("/")[3]
            yield from ({"id": self.loc_id(platform, x), "attributes": {"locale": x}} for x in self.locales[platform])
        elif "appScreenshotSets?" in path:
            owner = path.split("/")[3]
            yield from ({"id": k, "attributes": {"screenshotDisplayType": d}} for k, (d, _) in self.sets.items() if self.parents[k] == owner)
        else:
            yield from list(self.sets[path.split("/")[3]][1])

    def call(self, method, path, json=None):
        self.writes.append((method, path))
        tail = path.split("/")[-1]
        if method == "POST" and tail == "appScreenshotSets":
            display = json["data"]["attributes"]["screenshotDisplayType"]
            owner = next(iter(json["data"]["relationships"].values()))["data"]["id"]
            new = "pad" if (owner, display) == ("loc", "APP_IPAD_PRO_3GEN_129") else f"{owner}:{display}"
            self.sets[new], self.parents[new] = (display, []), owner
            return {"data": {"id": new}}
        if method == "POST":
            owner = json["data"]["relationships"]["appScreenshotSet"]["data"]["id"]
            shot = live(None, "AWAITING_UPLOAD", f"{owner}-new-{len(self.writes)}")
            self.sets[owner][1].append(shot)
            size = json["data"]["attributes"]["fileSize"]
            return {"data": {"id": shot["id"], "attributes": {"uploadOperations": [{"offset": 0, "length": size, "method": "PUT", "url": "u"}]}}}
        if method == "DELETE":
            for _, held in self.sets.values():
                held[:] = [s for s in held if s["id"] != tail]
        elif "relationships" in path:
            held, order = self.sets[path.split("/")[3]][1], [d["id"] for d in json["data"]]
            held.sort(key=lambda s: order.index(s["id"]))
        else:
            shot = next(s for _, held in self.sets.values() for s in held if s["id"] == tail)
            shot["attributes"].update(sourceFileChecksum=json["data"]["attributes"]["sourceFileChecksum"], assetDeliveryState={"state": self.lands, "errors": ["too dark"]})
        return {"_status": 200}


@pytest.fixture
def store(tmp_path, monkeypatch):
    s = Store()
    monkeypatch.setattr(sh, "OUT", tmp_path)
    monkeypatch.setattr(sh, "paginate", s.paginate)
    monkeypatch.setattr(sh, "call", s.call)
    monkeypatch.setattr(sh, "put_part", lambda op, chunk: None)
    monkeypatch.setattr(sh, "answer_set", lambda: TWO)
    for locale in TWO:
        for target, size in SIZES.items():
            for i in (1, 2):
                png(tmp_path / FOLDERS.get(target, target) / locale / f"0{i}.png", size, f"{locale}{target}{i}".encode())
            finish(tmp_path / FOLDERS.get(target, target) / locale)
    return s


def run(confirm, targets=("ios", "ipad"), locales=("en-US",), **kw):
    return sh.run("2.0", list(locales) if locales else None, list(targets), confirm, **kw)


def test_a_dry_run_writes_nothing(store, capsys):
    assert run(False) == 0
    assert store.writes == []
    assert "left alone: APP_IPHONE_DUO" in capsys.readouterr().out


def test_confirm_replaces_the_two_sets_and_leaves_the_duo(store):
    run(True)
    assert [s["id"] for s in store.sets["duo"][1]] == ["duo-1"]
    assert not any("duo" in path for _, path in store.writes)
    assert len(store.sets["phone"][1]) == 2 and len(store.sets["pad"][1]) == 2
    before = len(store.writes)
    run(True)
    assert len(store.writes) == before, "a finished set is left alone"


@pytest.mark.parametrize("state", ["WAITING_FOR_REVIEW", "IN_REVIEW", "READY_FOR_DISTRIBUTION"])
def test_a_version_that_is_not_editable_is_refused(store, state):
    store.state = state
    with pytest.raises(SystemExit, match=state):
        run(True, ["ios"])
    assert store.writes == []


def test_a_missing_ipad_set_stops_the_run_before_the_iphone_is_touched(store, tmp_path):
    for f in (tmp_path / "ipad" / "en-US").glob("*.png"):
        f.unlink()
    with pytest.raises(SystemExit):
        run(True)
    assert store.writes == []


def uploads(store):
    return [w for w in store.writes if w == ("POST", "/v1/appScreenshots")]


def test_a_set_still_processing_is_waited_for_never_uploaded_again(store, monkeypatch):
    monkeypatch.setattr(sh, "POLLS", 2)
    store.lands = "UPLOAD_COMPLETE"
    with pytest.raises(SystemExit, match="UNVERIFIED"):
        run(True, ["ios"])
    before = list(store.writes)
    with pytest.raises(SystemExit, match="UNVERIFIED"):
        run(True, ["ios"])
    assert store.writes == before


def test_a_refused_shot_stops_with_apples_reason_and_can_be_retried(store):
    store.lands = "FAILED"
    with pytest.raises(SystemExit, match="too dark"):
        run(True, ["ios"])
    store.lands = "COMPLETE"
    assert run(True, ["ios"]) == 0
    assert len(store.sets["phone"][1]) == 2


def test_a_read_error_while_waiting_does_not_lose_the_ipad(store, monkeypatch):
    real, errors = store.paginate, iter([RuntimeError("503")])

    def flaky(path):
        if "appScreenshots?" in path and uploads(store) and (exc := next(errors, None)):
            raise exc
        return real(path)

    monkeypatch.setattr(sh, "paginate", flaky)
    assert run(True) == 0
    assert len(store.sets["pad"][1]) == 2


def test_an_upload_that_died_half_way_is_finished_by_running_again(store, monkeypatch):
    calls = iter([None, SystemExit("network")])

    def dies(op, chunk):
        if exc := next(calls, None):
            raise exc

    monkeypatch.setattr(sh, "put_part", dies)
    with pytest.raises(SystemExit, match="network"):
        run(True, ["ios"])
    assert run(True, ["ios"]) == 0
    assert [s["attributes"]["sourceFileChecksum"] for s in store.sets["phone"][1]] == [s.md5 for s in sh.shots(sh.OUT / "ios" / "en-US", IPHONE)]


def test_fewer_shots_than_are_live_needs_saying_so(store):
    store.sets["phone"][1].extend(live(str(i), ident=f"phone-{i}") for i in range(2, 5))
    with pytest.raises(SystemExit, match="allow-fewer"):
        run(True, ["ipad", "ios"])
    assert store.writes == [], "neither set is touched"
    assert run(True, ["ios"], allow_fewer=True) == 0


@pytest.mark.parametrize("parent", ["appStoreVersionLocalization", "appCustomProductPageLocalization"])
def test_a_new_set_hangs_off_the_parent_it_is_given(store, monkeypatch, parent):
    sent = []
    call = store.call
    monkeypatch.setattr(sh, "call", lambda m, p, json=None: (sent.append((p, json)), call(m, p, json))[1])
    local = sh.shots(sh.OUT / "ipad" / "en-US", IPAD)
    sh.replace("loc", "APP_IPAD_PRO_3GEN_129", None, local, **({} if parent.startswith("appStore") else {"parent": parent}))
    made = next(j for p, j in sent if p == "/v1/appScreenshotSets")
    assert made["data"]["relationships"] == {parent: {"data": {"type": f"{parent}s", "id": "loc"}}}


def of(store, platform, locale):
    return store.of(store.loc_id(platform, locale))


def test_by_default_every_2_0_locale_and_all_four_sets_go_up(store):
    assert run(True, sh.ALL_SETS, None, allow_fewer=False) == 0
    for locale in TWO:
        ios, mac = of(store, "IOS", locale), of(store, "MAC_OS", locale)
        assert sorted(ios) == ["APP_IPAD_PRO_3GEN_129", "APP_IPHONE_67", "APP_IPHONE_DUO"]
        assert sorted(mac) == ["APP_DESKTOP"]
        for held, target in [(ios["APP_IPHONE_67"], "ios"), (ios["APP_IPHONE_DUO"], "duo"), (mac["APP_DESKTOP"], "mac")]:
            local = sh.shots(sh.OUT / FOLDERS.get(target, target) / locale, SIZES[target])
            assert [s["attributes"]["sourceFileChecksum"] for s in held] == [s.md5 for s in local]
    before = len(store.writes)
    run(True, sh.ALL_SETS, None)
    assert len(store.writes) == before


def test_a_locale_not_asked_for_is_left_alone(store):
    run(True, sh.ALL_SETS, ["de-DE"])
    assert [s["id"] for s in store.sets["phone"][1]] == ["phone-1"] and [s["id"] for s in store.sets["duo"][1]] == ["duo-1"]
    assert of(store, "MAC_OS", "en-US") == {}


def test_a_locale_without_2_0_copy_is_refused(store):
    with pytest.raises(SystemExit, match="fr-FR"):
        run(True, ["ios"], ["fr-FR"])
    assert store.writes == []


def test_a_render_of_the_older_set_never_goes_up(store, tmp_path):
    png(tmp_path / "duo-outer" / "de-DE" / "07_companion.png", DUO)
    finish(tmp_path / "duo-outer" / "de-DE")
    with pytest.raises(SystemExit, match="not the 2.0 set"):
        run(True, sh.ALL_SETS, None)
    assert store.writes == []


def test_one_missing_render_stops_every_locale(store, tmp_path):
    for f in (tmp_path / "mac" / "de-DE").glob("*.png"):
        f.unlink()
    with pytest.raises(SystemExit, match="render the set first"):
        run(True, sh.ALL_SETS, None)
    assert store.writes == []


def test_a_version_without_the_locale_stops_every_locale(store):
    store.locales["MAC_OS"] = ["en-US"]
    with pytest.raises(SystemExit, match="MAC_OS 2.0 has no de-DE"):
        run(True, sh.ALL_SETS, None)
    assert store.writes == []


def test_fewer_than_live_in_a_later_locale_stops_before_the_first(store):
    store.sets["de"] = ("APP_IPHONE_DUO", [live(str(i), ident=f"de-{i}") for i in range(3)])
    store.parents["de"] = store.loc_id("IOS", "de-DE")
    with pytest.raises(SystemExit, match="de-DE APP_IPHONE_DUO: 3 live, only 2"):
        run(True, sh.ALL_SETS, None)
    assert store.writes == []


def test_a_locked_mac_version_stops_the_ios_sets_too(store):
    store.mac_state = "IN_REVIEW"
    with pytest.raises(SystemExit, match="MAC_OS 2.0 is IN_REVIEW"):
        run(True, sh.ALL_SETS, None)
    assert store.writes == []


def test_the_mac_alone_asks_nothing_of_the_ios_version(store):
    store.state, store.mac_state = "IN_REVIEW", "PREPARE_FOR_SUBMISSION"
    assert run(True, ["mac"], None) == 0
    assert of(store, "MAC_OS", "de-DE")["APP_DESKTOP"]


def test_the_2_0_set_is_what_the_renderer_says_it_is():
    """Read from strings.js itself (needs node): the uploader keeps no list of its own."""
    found = sh.answer_set()
    assert len(found) == 12
    assert [len(found["ja"][t]) for t in ("ios", "ipad", "mac", "duo-outer")] == [9, 9, 10, 6]


def test_the_duo_set_is_the_outer_screens_and_replaces_the_inner_one(store, tmp_path):
    png(tmp_path / "duo" / "en-US" / "01.png", INNER)       # an inner render lying about is never read
    store.sets["duo"] = ("APP_IPHONE_DUO", [live(str(i), ident=f"inner-{i}") for i in range(10)])
    with pytest.raises(SystemExit, match="allow-fewer"):
        run(True, ["duo"])
    assert run(False, ["duo"], allow_fewer=True) == 0 and store.writes == []
    run(True, ["duo"], allow_fewer=True)
    local = sh.shots(sh.OUT / "duo-outer" / "en-US", DUO)
    assert [s["attributes"]["sourceFileChecksum"] for s in store.sets["duo"][1]] == [s.md5 for s in local]


def test_a_flag_given_twice_uploads_once(store):
    """#1057 review: the plan read each set before any write, so a repeat deleted and uploaded it all again."""
    run(True, ["ios", "ios"], ["en-US", "en-US"])
    assert len(uploads(store)) == 2
