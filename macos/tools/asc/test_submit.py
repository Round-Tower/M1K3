"""Pins for the pure half of submit.py (no key, no network) — the review-submission
state machine the launch day drove by hand and the 2026-09-16 resubmit needed again."""
from __future__ import annotations

import asc
import submit


def _sub(id_, platform, state, date="2026-09-15T17:37:27.106Z"):
    return {"id": id_, "attributes": {"platform": platform, "state": state, "submittedDate": date}}


def _item(version_id):
    return {"id": "i-" + version_id, "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}}}}


def _event_item(event_id="ev-1"):
    return {"id": "i-" + event_id, "relationships": {"appEvent": {"data": {"type": "appEvents", "id": event_id}}}}


def _items(by_id):
    return lambda sub_id: by_id.get(sub_id, [])


SUBS = [
    _sub("ios-queued", "IOS", "WAITING_FOR_REVIEW"),
    _sub("mac-open", "MAC_OS", "UNRESOLVED_ISSUES"),
    _sub("ios-done", "IOS", "COMPLETE", "2026-09-15T17:11:04.007Z"),
    _sub("mac-done", "MAC_OS", "COMPLETE", "2026-09-15T17:10:48.103Z"),
]


def test_submission_for_picks_the_live_one_per_platform() -> None:
    items = _items({"ios-queued": [_item("v")]})
    assert submit.submission_for(SUBS, "MAC_OS", "v", items)["id"] == "mac-open"
    assert submit.submission_for(SUBS, "IOS", "v", items)["id"] == "ios-queued"
    assert submit.submission_for(SUBS, "VISION_OS", "v", items) is None
    # terminal states never count, even when they are the newest (CANCELING is transitional — see below)
    done = [_sub("a", "MAC_OS", "COMPLETE"), _sub("b", "MAC_OS", "COMPLETE", "2026-09-16T00:00:00Z")]
    assert submit.submission_for(done, "MAC_OS", "v", items) is None


def test_next_steps_from_every_state() -> None:
    v = "ver-1"
    assert submit.next_steps(None, "MAC_OS", v, []) == ["create a MAC_OS submission", "add version ver-1", "submit"]
    open_ = _sub("s", "MAC_OS", "UNRESOLVED_ISSUES")
    assert submit.next_steps(open_, "MAC_OS", v, []) == ["add version ver-1", "submit"]
    assert submit.next_steps(open_, "MAC_OS", v, [_item(v)]) == ["submit"]
    ready = _sub("s", "MAC_OS", "READY_FOR_REVIEW")
    assert submit.next_steps(ready, "MAC_OS", v, [_item(v)]) == ["submit"]
    for state in ("WAITING_FOR_REVIEW", "IN_REVIEW"):
        assert submit.next_steps(_sub("s", "MAC_OS", state), "MAC_OS", v, [_item(v)]) == [f"already {state} — nothing to do"]


def test_canceling_waits_instead_of_spawning_a_second_submission() -> None:
    canceling = _sub("s", "MAC_OS", "CANCELING")
    assert submit.submission_for([canceling], "MAC_OS", "ver-1", _items({}))["id"] == "s"
    assert submit.next_steps(canceling, "MAC_OS", "ver-1", []) == ["CANCELING — wait for COMPLETE, then submit again"]
    assert not submit.cancel_allowed(canceling)


def test_has_item_survives_a_null_relationship() -> None:
    null_item = {"id": "i", "relationships": {"appStoreVersion": {"data": None}}}
    assert not submit.has_item([null_item], "ver-1")


def test_cancel_is_for_live_submissions_only() -> None:
    assert submit.cancel_allowed(_sub("s", "IOS", "WAITING_FOR_REVIEW"))
    assert submit.cancel_allowed(_sub("s", "IOS", "UNRESOLVED_ISSUES"))
    assert not submit.cancel_allowed(_sub("s", "IOS", "COMPLETE"))
    assert not submit.cancel_allowed(None)


def test_payload_shapes_match_the_launch_day_calls() -> None:
    create = submit.create_payload("MAC_OS")
    assert create == {"data": {"type": "reviewSubmissions", "attributes": {"platform": "MAC_OS"},
                               "relationships": {"app": {"data": {"type": "apps", "id": asc.APP_ID}}}}}
    item = submit.item_payload("sub-1", "ver-1")
    assert item["data"]["type"] == "reviewSubmissionItems"
    assert item["data"]["relationships"] == {
        "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": "sub-1"}},
        "appStoreVersion": {"data": {"type": "appStoreVersions", "id": "ver-1"}},
    }
    assert submit.submit_payload("sub-1") == {"data": {"type": "reviewSubmissions", "id": "sub-1", "attributes": {"submitted": True}}}
    assert submit.cancel_payload("sub-1") == {"data": {"type": "reviewSubmissions", "id": "sub-1", "attributes": {"canceled": True}}}


def test_has_item_reads_the_version_relationship() -> None:
    assert submit.has_item([_item("ver-1")], "ver-1")
    assert not submit.has_item([_item("ver-2")], "ver-1")
    assert not submit.has_item([], "ver-1")


# --- attach / ALL / the verify gate (2026-10-05 release: all three were scratchpad code) ---

def _build(state="VALID", expired=False, encryption=False, version="453"):
    return {"id": "b-" + version, "attributes": {"version": version, "processingState": state,
                                                 "expired": expired, "usesNonExemptEncryption": encryption}}


def test_all_means_the_platforms_that_ship():
    assert submit.expand_platforms("ALL") == ("MAC_OS", "IOS")
    assert submit.expand_platforms("IOS") == ("IOS",)


def test_attach_refuses_a_version_in_review():
    problems = submit.attach_problems("WAITING_FOR_REVIEW", _build(), current="446")
    assert any("cancel" in p for p in problems)


def test_attach_accepts_an_editable_version_and_a_valid_build():
    for state in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"):
        assert submit.attach_problems(state, _build(), current="446") == []


def test_attach_refuses_a_bad_build():
    assert submit.attach_problems("DEVELOPER_REJECTED", None, current="446")
    assert submit.attach_problems("DEVELOPER_REJECTED", _build(state="PROCESSING"), current="446")
    assert submit.attach_problems("DEVELOPER_REJECTED", _build(expired=True), current="446")
    assert submit.attach_problems("DEVELOPER_REJECTED", _build(encryption=None), current="446")


def test_attaching_the_build_already_there_is_nothing_to_do():
    assert submit.already_attached(_build(), current="453")
    assert not submit.already_attached(_build(), current="446")
    assert not submit.already_attached(None, current="453")


def test_attach_payload_names_the_build():
    assert submit.attach_payload("b-453") == {"data": {"type": "builds", "id": "b-453"}}


def test_editable_is_the_state_cancel_waits_for():
    assert submit.is_editable("DEVELOPER_REJECTED")
    assert not submit.is_editable("WAITING_FOR_REVIEW")


def test_submit_is_gated_on_a_verified_build(tmp_path):
    # The 2026-10-05 release: both cancels ran before the build was checked.
    assert submit.gate_problems("453", stamp_dir=tmp_path, why=None)
    (tmp_path / "verified-453.json").write_text('{"build": "453"}')
    assert submit.gate_problems("453", stamp_dir=tmp_path, why=None) == []
    assert submit.gate_problems("454", stamp_dir=tmp_path, why=None)  # a stamp is per build


def test_the_gate_takes_a_reason_not_a_token(tmp_path):
    assert submit.gate_problems("453", stamp_dir=tmp_path, why="x")
    assert submit.gate_problems("453", stamp_dir=tmp_path, why="        x         ")  # padding is not a reason
    assert submit.gate_problems("453", stamp_dir=tmp_path, why="metadata-only resubmit, no new build") == []


def test_no_build_attached_is_never_waved_through(tmp_path):
    problems = submit.gate_problems(None, stamp_dir=tmp_path, why="metadata-only resubmit, no new build")
    assert problems and "no build attached" in problems[0]


def test_submit_all_writes_nothing_unless_every_platform_passes():
    # Review on the release-tooling PR: Mac sent, iOS refused, is a split release.
    assert submit.blocked({"MAC_OS": [], "IOS": []}) == []
    assert submit.blocked({"MAC_OS": [], "IOS": ["build 452 has not been verified"]}) == ["IOS: build 452 has not been verified"]


# --- review on #490, round 2: a plan is checked whole before anything is sent ---

def test_a_canceling_platform_blocks_the_whole_release():
    # iOS CANCELING with Mac ready must send nothing for Mac (it used to send Mac, skip iOS, exit 0).
    assert submit.plan_problems(["CANCELING — wait for COMPLETE, then submit again"], "DEVELOPER_REJECTED", _build())


def test_an_already_queued_platform_is_a_no_op_not_a_blocker():
    assert submit.plan_problems(["already WAITING_FOR_REVIEW — nothing to do"], "WAITING_FOR_REVIEW", _build()) == []


def test_submit_checks_the_build_and_version_too():
    steps = ["create a MAC_OS submission", "add version v", "submit"]
    assert submit.plan_problems(steps, "PREPARE_FOR_SUBMISSION", _build()) == []
    assert submit.plan_problems(steps, "PREPARE_FOR_SUBMISSION", _build(expired=True))
    assert submit.plan_problems(steps, "PREPARE_FOR_SUBMISSION", _build(encryption=None))
    assert submit.plan_problems(steps, "PREPARE_FOR_SUBMISSION", None)


def test_a_stamp_must_name_its_build(tmp_path):
    (tmp_path / "verified-453.json").write_text("")  # a bare `touch` is not a check
    assert submit.gate_problems("453", stamp_dir=tmp_path)
    (tmp_path / "verified-453.json").write_text('{"build": "452"}')
    assert submit.gate_problems("453", stamp_dir=tmp_path)
    (tmp_path / "verified-453.json").write_text('{"build": "453"}')
    assert submit.gate_problems("453", stamp_dir=tmp_path) == []


# The 1.1 release (2026-10-14, #605): Add for Review on an in-app event made a live submission
# with platform null whose one item was the appEvent. `submit --platform IOS` must adopt it
# (Apple: the event rides the first iOS version's submission), not create a second.
def test_ios_adopts_the_platform_less_event_draft() -> None:
    draft = _sub("5da2339d", None, "READY_FOR_REVIEW")
    subs = [draft, _sub("mac-open", "MAC_OS", "UNRESOLVED_ISSUES")]
    items = _items({"5da2339d": [_event_item()]})
    assert submit.submission_for(subs, "IOS", "ver-1", items)["id"] == "5da2339d"
    # the Mac never adopts it: events are iPhone and iPad only
    assert submit.submission_for(subs, "MAC_OS", "ver-1", items)["id"] == "mac-open"
    # and the plan is: add the version to that draft, then send it
    assert submit.next_steps(draft, "IOS", "ver-1", [_event_item()]) == ["add version ver-1", "submit"]


def test_a_platform_less_draft_without_an_event_is_not_adopted() -> None:
    draft = _sub("x", None, "READY_FOR_REVIEW")
    assert submit.submission_for([draft], "IOS", "ver-1", _items({"x": [_item("ver-0")]})) is None


def test_an_event_draft_beside_an_ios_draft_refuses_naming_both() -> None:
    subs = [_sub("event-draft", None, "READY_FOR_REVIEW"), _sub("ios-open", "IOS", "UNRESOLVED_ISSUES")]
    try:
        submit.submission_for(subs, "IOS", "ver-1", _items({"event-draft": [_event_item()]}))
    except submit.DraftConflict as conflict:
        assert "event-dr" in str(conflict) and "ios-open" in str(conflict)
    else:
        raise AssertionError("two iOS drafts must refuse")


def test_has_event_survives_a_null_relationship() -> None:
    assert submit.has_event([_event_item()])
    assert not submit.has_event([{"id": "i", "relationships": {"appEvent": {"data": None}}}])
    assert not submit.has_event([_item("ver-1")])


def test_status_lists_platform_less_drafts() -> None:
    subs = [_sub("d", None, "READY_FOR_REVIEW"), _sub("old", None, "COMPLETE"), _sub("m", "MAC_OS", "COMPLETE")]
    assert [s["id"] for s in submit.platformless(subs)] == ["d"]


def test_a_canceling_draft_is_no_conflict() -> None:
    # A CANCELING event draft is going away: the live IOS one serves, no refusal (review on #605).
    subs = [_sub("event-draft", None, "CANCELING"), _sub("ios-open", "IOS", "UNRESOLVED_ISSUES")]
    assert submit.submission_for(subs, "IOS", "ver-1", _items({"event-draft": [_event_item()]}))["id"] == "ios-open"
    # alone, it is the event's own cancel: the version gets its own submission and waits for nothing
    lone = [_sub("event-draft", None, "CANCELING")]
    assert submit.submission_for(lone, "IOS", "ver-1", _items({"event-draft": [_event_item()]})) is None


def test_only_a_refused_include_falls_back(monkeypatch, capsys) -> None:
    # A transient failure must not silently drop appEvent and hide the event draft (review on #609).
    calls = []

    def failing(error):
        def paginate(path):
            calls.append(path)
            if "appEvent" in path:
                raise RuntimeError(f"GET {path} -> {error}")
            return iter([_item("ver-1")])
        return paginate

    monkeypatch.setattr(submit, "paginate", failing("400: {\"errors\":[{\"detail\":\"'appEvent' is not a valid include\"}]}"))
    assert submit.items_of("s") == [_item("ver-1")]
    assert "appEvent check skipped" in capsys.readouterr().out
    for transient in ("503: upstream", "429: slow down", "transport: timed out", "401: expired token"):
        monkeypatch.setattr(submit, "paginate", failing(transient))
        try:
            submit.items_of("s")
        except RuntimeError:
            pass
        else:
            raise AssertionError(f"{transient} must not fall back")


# --- 2026-12-30: two event-only iOS submissions were WAITING_FOR_REVIEW, and `submit` read the newest as "already
# WAITING_FOR_REVIEW, nothing to do" for the version, while `cancel` would have withdrawn an event ---

EVENT_QUEUED = _sub("event-q1", "IOS", "WAITING_FOR_REVIEW", "2026-12-29T15:17:23Z")
EVENT_QUEUED_TOO = _sub("event-q2", "IOS", "IN_REVIEW", "2026-12-29T13:32:05Z")
VERSION_QUEUED = _sub("ver-queued", "IOS", "WAITING_FOR_REVIEW", "2026-12-28T00:00:00Z")  # older than the events
EVENT_DRAFT = _sub("event-draft", None, "READY_FOR_REVIEW", None)
QUEUE = _items({"event-q1": [_event_item("a")], "event-q2": [_event_item("b")], "ver-queued": [_item("ver-1")],
                "event-draft": [_event_item("c")]})


def test_a_queued_event_never_stands_for_the_version() -> None:
    subs = [EVENT_QUEUED, EVENT_QUEUED_TOO]
    assert submit.submission_for(subs, "IOS", "ver-1", QUEUE) is None
    # sent from App Store Connect it may carry no platform: the same answer
    bare = _sub("event-q1", None, "WAITING_FOR_REVIEW")
    assert submit.submission_for([bare], "IOS", "ver-1", QUEUE) is None


def test_a_queued_version_is_found_behind_a_newer_event() -> None:
    subs = [EVENT_QUEUED, VERSION_QUEUED, EVENT_QUEUED_TOO]
    assert submit.submission_for(subs, "IOS", "ver-1", QUEUE)["id"] == "ver-queued"
    # an unsent event draft beside it is no conflict: nothing is left to send for the version
    assert submit.submission_for([VERSION_QUEUED, EVENT_DRAFT], "IOS", "ver-1", QUEUE)["id"] == "ver-queued"


def test_an_unsent_event_draft_is_still_adopted_beside_queued_events() -> None:
    subs = [EVENT_QUEUED, EVENT_DRAFT]
    assert submit.submission_for(subs, "IOS", "ver-1", QUEUE)["id"] == "event-draft"


def test_the_draft_that_holds_the_version_wins() -> None:
    newer = _sub("other", "IOS", "UNRESOLVED_ISSUES", "2026-12-30T00:00:00Z")
    holder = _sub("holder", "IOS", "UNRESOLVED_ISSUES", "2026-12-01T00:00:00Z")
    items = _items({"holder": [_item("ver-1")], "other": [_event_item()]})
    assert submit.submission_for([newer, holder], "IOS", "ver-1", items)["id"] == "holder"


def test_holder_of_is_what_cancel_may_touch() -> None:
    assert submit.holder_of([EVENT_QUEUED, VERSION_QUEUED], "IOS", "ver-1", QUEUE)["id"] == "ver-queued"
    assert submit.holder_of([EVENT_QUEUED, EVENT_DRAFT], "IOS", "ver-1", QUEUE) is None
    assert submit.holder_of([], "IOS", "ver-1", QUEUE) is None
    # a finished submission still lists its version: it is not live, so there is nothing to cancel
    assert submit.holder_of([_sub("ver-queued", "IOS", "COMPLETE")], "IOS", "ver-1", QUEUE) is None


def _fake_asc(monkeypatch, subs, items, state="PREPARE_FOR_SUBMISSION", create_error=None, refuse=None):
    """App Store Connect in memory: returns the list of writes made. `state` is every platform's version
    state, or one per platform; `refuse` is a (method, path) that answers 409."""
    writes = []

    def latest(platform):
        return {"id": "ver-1" if platform == "IOS" else "ver-mac", "_build": _build(version="600"),
                "attributes": {"versionString": "2.0.0", "appStoreState": state[platform] if isinstance(state, dict) else state}}

    def call(method, path, **kwargs):
        writes.append((method, path, kwargs.get("json")))
        if (method, path) == refuse:
            return {"_error": 409, "_body": "refused by the fake"}
        if method == "POST" and path == "/v1/reviewSubmissions":
            platform = kwargs["json"]["data"]["attributes"]["platform"]
            if create_error and platform == "IOS":
                return {"_error": 409, "_body": create_error}
            return {"data": {"id": "new-" + platform}}
        if method == "POST":
            return {"data": {"id": "new-item"}}
        sent = "submitted" in kwargs["json"]["data"]["attributes"]
        return {"data": {"attributes": {"state": "WAITING_FOR_REVIEW" if sent else "CANCELING"}}}

    monkeypatch.setattr(submit, "latest_version", latest)
    monkeypatch.setattr(submit, "submissions", lambda: subs)
    monkeypatch.setattr(submit, "items_of", items)
    monkeypatch.setattr(submit, "call", call)
    return writes


WHY = "a test run, no build to verify"


def test_submit_all_sends_both_platforms_past_a_queued_event(monkeypatch, capsys) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED, EVENT_QUEUED_TOO], QUEUE)
    assert submit.run_submit_all(("MAC_OS", "IOS"), confirm=True, why=WHY) == 0
    sent = [path for method, path, _ in writes if method == "PATCH"]
    assert sent == ["/v1/reviewSubmissions/new-MAC_OS", "/v1/reviewSubmissions/new-IOS"]
    out = capsys.readouterr().out
    assert "event-q1" in out and "event-q2" in out  # named, not hidden
    assert "unproven" in out


def test_a_refused_second_submission_sends_nothing_and_says_why(monkeypatch, capsys) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED], QUEUE, create_error="another submission is in progress")
    assert submit.run_submit_all(("MAC_OS", "IOS"), confirm=True, why=WHY) == 1
    assert not [w for w in writes if w[0] == "PATCH"]
    out = capsys.readouterr().out
    assert "another submission is in progress" in out and "event-q1" in out.split("create failed")[1]


def test_submit_is_a_no_op_only_when_the_version_is_queued(monkeypatch, capsys) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED, VERSION_QUEUED], QUEUE, state="WAITING_FOR_REVIEW")
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 0
    assert writes == [] and "already WAITING_FOR_REVIEW" in capsys.readouterr().out


def test_submit_refuses_while_another_version_is_in_review(monkeypatch, capsys) -> None:
    writes = _fake_asc(monkeypatch, [VERSION_QUEUED], _items({"ver-queued": [_item("ver-old")]}))
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 5
    assert writes == [] and "another version" in capsys.readouterr().out


def test_submit_adopts_the_unsent_event_draft(monkeypatch) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED, EVENT_DRAFT], QUEUE)
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 0
    assert writes == [("POST", "/v1/reviewSubmissionItems", submit.item_payload("event-draft", "ver-1")),
                      ("PATCH", "/v1/reviewSubmissions/event-draft", submit.submit_payload("event-draft"))]


def test_cancel_never_withdraws_an_event(monkeypatch, capsys) -> None:
    for subs in ([EVENT_QUEUED, EVENT_QUEUED_TOO], [EVENT_DRAFT], []):
        writes = _fake_asc(monkeypatch, subs, QUEUE)
        assert submit.run_cancel("IOS", confirm=True) == 1
        assert writes == []
        out = capsys.readouterr().out
        assert "2.0.0" in out and "nothing canceled" in out
        assert all(s["id"][:8] in out for s in subs)
        assert not submit.canceling("IOS")


def test_cancel_takes_the_version_not_the_newer_event(monkeypatch) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED, VERSION_QUEUED], QUEUE)
    assert submit.run_cancel("IOS", confirm=True) == 0
    assert [path for _, path, _ in writes] == ["/v1/reviewSubmissions/ver-queued"]


def test_cancel_says_when_an_event_rides_with_the_version(monkeypatch, capsys) -> None:
    _fake_asc(monkeypatch, [VERSION_QUEUED], _items({"ver-queued": [_item("ver-1"), _event_item()]}))
    assert submit.run_cancel("IOS", confirm=False) == 0
    assert "the event leaves review too" in capsys.readouterr().out


def test_a_canceling_event_is_not_the_versions_cancel(monkeypatch) -> None:
    _fake_asc(monkeypatch, [_sub("event-q1", "IOS", "CANCELING")], QUEUE)
    assert not submit.canceling("IOS")
    _fake_asc(monkeypatch, [_sub("ver-queued", "IOS", "CANCELING")], QUEUE)
    assert submit.canceling("IOS")


def test_a_submission_is_labelled_by_what_it_holds() -> None:
    assert submit.contents([_item("ver-12345678")]) == "version ver-1234"
    assert submit.contents([_event_item()]) == "an event, no version"
    assert submit.contents([_item("ver-1"), _event_item()]) == "version ver-1, an event"
    assert submit.contents([]) == "no version"


# --- pre-push review, 2026-12-30: resuming a half-sent release, a rejected event, an event's own cancel ---

EMPTY_DRAFT = _sub("ios-draft", "IOS", "READY_FOR_REVIEW", None)
EVENT_REJECTED = _sub("event-no", "IOS", "UNRESOLVED_ISSUES", "2026-12-29T00:00:00Z")
EVENT_CANCELING = _sub("event-bye", "IOS", "CANCELING", "2026-12-29T00:00:00Z")
MORE = _items({"event-no": [_event_item("n")], "event-bye": [_event_item("b")], "event-draft": [_event_item("c")]})


def test_a_failed_ios_send_is_finished_by_running_it_again(monkeypatch, capsys) -> None:
    _fake_asc(monkeypatch, [], _items({}), refuse=("PATCH", "/v1/reviewSubmissions/new-IOS"))
    assert submit.run_submit_all(("MAC_OS", "IOS"), confirm=True, why=WHY) == 1
    assert "PARTIAL: sent MAC_OS; NOT sent IOS" in capsys.readouterr().out
    # what that leaves: the Mac queued, the iOS version prepared in an unsent submission
    left = [_sub("new-MAC_OS", "MAC_OS", "WAITING_FOR_REVIEW"), _sub("new-IOS", "IOS", "READY_FOR_REVIEW", None)]
    writes = _fake_asc(monkeypatch, left, _items({"new-MAC_OS": [_item("ver-mac")], "new-IOS": [_item("ver-1")]}),
                       state={"MAC_OS": "WAITING_FOR_REVIEW", "IOS": "READY_FOR_REVIEW"})
    assert submit.run_submit_all(("MAC_OS", "IOS"), confirm=True, why=WHY) == 0
    assert writes == [("PATCH", "/v1/reviewSubmissions/new-IOS", submit.submit_payload("new-IOS"))]


def test_a_prepared_version_is_sendable_only_from_the_submission_that_holds_it() -> None:
    assert submit.plan_problems(["submit"], "READY_FOR_REVIEW", _build()) == []
    assert submit.plan_problems(["add version v", "submit"], "READY_FOR_REVIEW", _build())
    assert submit.plan_problems(["create a IOS submission", "add version v", "submit"], "READY_FOR_REVIEW", _build())
    assert submit.plan_problems(["submit"], "READY_FOR_SALE", _build())
    assert not submit.is_editable("READY_FOR_REVIEW")  # its build is locked: attach and cancel --wait read this


def test_a_rejected_event_is_not_joined(monkeypatch, capsys) -> None:
    assert submit.submission_for([EVENT_REJECTED], "IOS", "ver-1", MORE) is None
    assert submit.submission_for([EVENT_REJECTED, EVENT_DRAFT], "IOS", "ver-1", MORE)["id"] == "event-draft"
    assert submit.submission_for([EVENT_REJECTED, EMPTY_DRAFT], "IOS", "ver-1", MORE)["id"] == "ios-draft"
    _fake_asc(monkeypatch, [EVENT_REJECTED], MORE)
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 0
    assert "event-no UNRESOLVED_ISSUES (an event, no version)" in capsys.readouterr().out


def test_a_rejected_version_is_still_resumed() -> None:
    # The version's own rejection, with or without an event riding along, is where it is sent again from.
    rejected = _sub("ver-no", "IOS", "UNRESOLVED_ISSUES")
    items = _items({"ver-no": [_item("ver-1"), _event_item()]})
    assert submit.submission_for([rejected], "IOS", "ver-1", items)["id"] == "ver-no"


def test_an_events_own_cancel_never_blocks_the_version(monkeypatch, capsys) -> None:
    assert submit.submission_for([EVENT_CANCELING], "IOS", "ver-1", MORE) is None
    assert submit.submission_for([EVENT_CANCELING, EVENT_DRAFT], "IOS", "ver-1", MORE)["id"] == "event-draft"
    assert submit.submission_for([EVENT_CANCELING, EMPTY_DRAFT], "IOS", "ver-1", MORE)["id"] == "ios-draft"
    _fake_asc(monkeypatch, [EVENT_CANCELING], MORE)
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 0
    assert "event-by CANCELING" in capsys.readouterr().out


def test_the_versions_own_cancel_still_blocks_beside_a_draft() -> None:
    leaving = _sub("ver-queued", "IOS", "CANCELING", "2026-12-28T00:00:00Z")
    assert submit.submission_for([leaving, EMPTY_DRAFT], "IOS", "ver-1", QUEUE)["id"] == "ver-queued"
    # one that holds nothing we can name is waited for, but never ahead of a draft that can be used
    blank = _sub("blank", "IOS", "CANCELING")
    assert submit.submission_for([blank], "IOS", "ver-1", QUEUE)["id"] == "blank"
    assert submit.submission_for([blank, EMPTY_DRAFT], "IOS", "ver-1", QUEUE)["id"] == "ios-draft"


def test_a_refused_item_names_the_other_submissions(monkeypatch, capsys) -> None:
    writes = _fake_asc(monkeypatch, [EVENT_QUEUED], QUEUE, refuse=("POST", "/v1/reviewSubmissionItems"))
    assert submit.run_submit_all(("IOS",), confirm=True, why=WHY) == 1
    assert not [w for w in writes if w[0] == "PATCH"]
    assert "event-q1" in capsys.readouterr().out.split("add item failed")[1]


def test_a_half_sent_version_resumes_beside_an_events_unsent_draft():
    # The iOS version is staged but its send failed, and an event's draft was added since: finish the one
    # holding the version (review on #1052). Two unsent ones conflict only when neither holds it.
    subs = [_sub("ev-draft", None, "READY_FOR_REVIEW", None), _sub("ios-staged", "IOS", "READY_FOR_REVIEW", None)]
    items = _items({"ev-draft": [_event_item()], "ios-staged": [_item("v2")]})
    assert submit.submission_for(subs, "IOS", "v2", items)["id"] == "ios-staged"
    # …and the draft it leaves behind is named, so nobody thinks the event went too.
    assert [s["id"] for s in submit.not_sent_with(subs, "IOS", subs[1], items)] == ["ev-draft"]
    assert submit.not_sent_with(subs[:1], "IOS", subs[0], items) == []
