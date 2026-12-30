"""Pins for screenshots.py: it touches the iPhone and iPad sets of one editable version and nothing
else, refuses a bad local set before any write, and only writes with --confirm."""
import json
import struct

import pytest
import screenshots as sh

IPHONE, IPAD = (1320, 2868), (2064, 2752)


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
    """App Store Connect, as far as one version's screenshots go."""

    def __init__(self, state="PREPARE_FOR_SUBMISSION"):
        self.state, self.writes, self.lands = state, [], "COMPLETE"
        self.sets = {"duo": ("APP_IPHONE_DUO", [live("d", ident="duo-1")]), "phone": ("APP_IPHONE_67", [live("p", ident="phone-1")])}

    def paginate(self, path):
        if "/appStoreVersions?" in path:
            yield {"id": "v", "attributes": {"versionString": "2.0", "appVersionState": self.state}}
        elif "appStoreVersionLocalizations?" in path:
            yield {"id": "loc", "attributes": {"locale": "en-US"}}
        elif "appScreenshotSets?" in path:
            yield from ({"id": k, "attributes": {"screenshotDisplayType": d}} for k, (d, _) in self.sets.items())
        else:
            yield from list(self.sets[path.split("/")[3]][1])

    def call(self, method, path, json=None):
        self.writes.append((method, path))
        tail = path.split("/")[-1]
        if method == "POST" and tail == "appScreenshotSets":
            self.sets["pad"] = (json["data"]["attributes"]["screenshotDisplayType"], [])
            return {"data": {"id": "pad"}}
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
    for target, size in (("ios", IPHONE), ("ipad", IPAD)):
        for i in (1, 2):
            png(tmp_path / target / "en-US" / f"0{i}.png", size, f"{target}{i}".encode())
        finish(tmp_path / target / "en-US")
    return s


def test_a_dry_run_writes_nothing(store, capsys):
    assert sh.run("2.0", "en-US", ["ios", "ipad"], confirm=False) == 0
    assert store.writes == []
    assert "left alone: APP_IPHONE_DUO" in capsys.readouterr().out


def test_confirm_replaces_the_two_sets_and_leaves_the_duo(store):
    sh.run("2.0", "en-US", ["ios", "ipad"], confirm=True)
    assert [s["id"] for s in store.sets["duo"][1]] == ["duo-1"]
    assert not any("duo" in path for _, path in store.writes)
    assert len(store.sets["phone"][1]) == 2 and len(store.sets["pad"][1]) == 2
    before = len(store.writes)
    sh.run("2.0", "en-US", ["ios", "ipad"], confirm=True)
    assert len(store.writes) == before, "a finished set is left alone"


@pytest.mark.parametrize("state", ["WAITING_FOR_REVIEW", "IN_REVIEW", "READY_FOR_DISTRIBUTION"])
def test_a_version_that_is_not_editable_is_refused(store, state):
    store.state = state
    with pytest.raises(SystemExit, match=state):
        sh.run("2.0", "en-US", ["ios"], confirm=True)
    assert store.writes == []


def test_a_missing_ipad_set_stops_the_run_before_the_iphone_is_touched(store, tmp_path):
    for f in (tmp_path / "ipad" / "en-US").glob("*.png"):
        f.unlink()
    with pytest.raises(SystemExit):
        sh.run("2.0", "en-US", ["ios", "ipad"], confirm=True)
    assert store.writes == []


def uploads(store):
    return [w for w in store.writes if w == ("POST", "/v1/appScreenshots")]


def test_a_set_still_processing_is_waited_for_never_uploaded_again(store, monkeypatch):
    monkeypatch.setattr(sh, "POLLS", 2)
    store.lands = "UPLOAD_COMPLETE"
    with pytest.raises(SystemExit, match="UNVERIFIED"):
        sh.run("2.0", "en-US", ["ios"], confirm=True)
    before = list(store.writes)
    with pytest.raises(SystemExit, match="UNVERIFIED"):
        sh.run("2.0", "en-US", ["ios"], confirm=True)
    assert store.writes == before


def test_a_refused_shot_stops_with_apples_reason_and_can_be_retried(store):
    store.lands = "FAILED"
    with pytest.raises(SystemExit, match="too dark"):
        sh.run("2.0", "en-US", ["ios"], confirm=True)
    store.lands = "COMPLETE"
    assert sh.run("2.0", "en-US", ["ios"], confirm=True) == 0
    assert len(store.sets["phone"][1]) == 2


def test_a_read_error_while_waiting_does_not_lose_the_ipad(store, monkeypatch):
    real, errors = store.paginate, iter([RuntimeError("503")])

    def flaky(path):
        if "appScreenshots?" in path and uploads(store) and (exc := next(errors, None)):
            raise exc
        return real(path)

    monkeypatch.setattr(sh, "paginate", flaky)
    assert sh.run("2.0", "en-US", ["ios", "ipad"], confirm=True) == 0
    assert len(store.sets["pad"][1]) == 2


def test_an_upload_that_died_half_way_is_finished_by_running_again(store, monkeypatch):
    calls = iter([None, SystemExit("network")])

    def dies(op, chunk):
        if exc := next(calls, None):
            raise exc

    monkeypatch.setattr(sh, "put_part", dies)
    with pytest.raises(SystemExit, match="network"):
        sh.run("2.0", "en-US", ["ios"], confirm=True)
    assert sh.run("2.0", "en-US", ["ios"], confirm=True) == 0
    assert [s["attributes"]["sourceFileChecksum"] for s in store.sets["phone"][1]] == [s.md5 for s in sh.shots(sh.OUT / "ios" / "en-US", IPHONE)]


def test_fewer_shots_than_are_live_needs_saying_so(store):
    store.sets["phone"][1].extend(live(str(i), ident=f"phone-{i}") for i in range(2, 5))
    with pytest.raises(SystemExit, match="allow-fewer"):
        sh.run("2.0", "en-US", ["ipad", "ios"], confirm=True)
    assert store.writes == [], "neither set is touched"
    assert sh.run("2.0", "en-US", ["ios"], confirm=True, allow_fewer=True) == 0


@pytest.mark.parametrize("parent", ["appStoreVersionLocalization", "appCustomProductPageLocalization"])
def test_a_new_set_hangs_off_the_parent_it_is_given(store, monkeypatch, parent):
    sent = []
    call = store.call
    monkeypatch.setattr(sh, "call", lambda m, p, json=None: (sent.append((p, json)), call(m, p, json))[1])
    local = sh.shots(sh.OUT / "ipad" / "en-US", IPAD)
    sh.replace("loc", "APP_IPAD_PRO_3GEN_129", None, local, **({} if parent.startswith("appStore") else {"parent": parent}))
    made = next(j for p, j in sent if p == "/v1/appScreenshotSets")
    assert made["data"]["relationships"] == {parent: {"data": {"type": f"{parent}s", "id": "loc"}}}
