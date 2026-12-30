#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt[crypto]", "requests"]
# ///
"""Review submissions — status / submit / cancel per platform, from the API.

Why: launch day (2026-09-15) drove this by hand from a scratchpad script that died with
its session; the 2026-09-16 network.server round needed the same PATCH again as a
one-liner. The state machine, once, with the shapes the launch day proved:

  status                          every submission per platform, newest first, with items
  submit --platform P [--confirm] create a submission if none is live → add the platform's
                                  newest version as its item if missing → submitted:true.
                                  One already with Apple (WAITING_FOR_REVIEW / IN_REVIEW)
                                  is nothing to do only when it holds this version.
                                  Dry-run prints the plan without --confirm.
  cancel --platform P [--confirm] canceled:true on the live submission that holds the
                                  version, never an event's own (CANCELING →
                                  COMPLETE; the version reads DEVELOPER_REJECTED, then
                                  editable). The queue position is the price.

A rejected version is re-added by ASC when it goes READY_FOR_REVIEW, or by `submit`
here; either way nothing moves until submitted:true — READY_FOR_REVIEW on the version
with UNRESOLVED_ISSUES on the submission is "prepared, not sent" (2026-09-16).

Signed: Kev + claude-fable-5.1, 2026-09-16, Confidence 0.8 (the pure state machine is
pytest-pinned; every payload shape is the one launch day and the 09-16 resubmit drove
live; `submit --confirm` / `cancel --confirm` are verify-by-run — ASC writes are Kev's
to run). Prior: Unknown.
Review: Kev + claude-opus-5-5, 2026-10-05 — `attach` (a build onto an editable version, read
back), `--platform ALL` (Mac + iOS), `cancel --wait`, and the submit gate: `--confirm` refuses
a build verify_build.py hasn't stamped (a stamp must parse and name its build), unless `--why`.
Submit is two-phase: every platform's whole plan is checked, then all staged, then all sent, so
a refusal never half-sends a release (review on #490 found the first cut could). All four were scratchpad code during the
2026-10-05 release, where both cancels and the submit ran before the build was checked. PEP 723
header so `./submit.py` brings its own deps. Confidence 0.85 (pure half pinned; attach and
cancel were driven live on 2026-10-05 through the scratchpad versions of this code).
Review: Kev + claude-opus-5-5, 2026-10-14 — #605: for IOS, a live platform-less draft holding an
appEvent (what Add for Review on an in-app event makes) is the iOS submission; beside an IOS draft
it refuses naming both; `status` lists it under IOS; items are read with their appEvent. Confidence
0.7 (pinned on the live 1.1 shape; UNVERIFIED that ASC takes the version item into that draft over
the API, or whether it first wants `platform: IOS` set — the UI did it on 2026-10-14).
Review: Kev + claude-opus-5-6, 2026-12-30 — a submission stands for a version only if it holds it. Two event-only iOS
submissions were WAITING_FOR_REVIEW, and the newest live one was taken without reading its items: `submit` said "already,
nothing to do" for iOS (so `--platform ALL` would have sent the Mac alone and exited 0) and `cancel` offered to withdraw
an event. Now a queued one without this version is named and left alone, `cancel` takes the holder or refuses, and a
queued one holding another version refuses the submit. An unsent event draft is still adopted (#605). Confidence 0.8
(pinned against a fake App Store Connect, and both dry runs read right against the live record).
Review: Kev + claude-opus-5-6, 2026-12-30 — the submission holding the version is always the one, so a half-sent
release resumes beside an event's unsent draft (review on #1052). Confidence 0.85.
Open: whether ASC takes a version submission beside a queued event-only one. If it refuses at create or at add item,
nothing is sent; if only at send, `--platform ALL` has already sent the Mac and says PARTIAL.
Review: Kev + claude-opus-5-6, 2026-12-30 (pre-push review fold) — a version reading READY_FOR_REVIEW is sent from the
submission that holds it, so "re-run to finish" after a PARTIAL works; an event's own rejected or CANCELING submission
is left alone and named, never joined or waited for. Confidence 0.8 (same fake; no half-sent release has been resumed live).
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from collections.abc import Callable
from functools import cache
from pathlib import Path
from typing import Any

from asc import APP_ID, PLATFORMS, bail, call, paginate
from precheck import (  # no cycle: precheck never imports submit
    SUBMITTABLE_STATES,
    latest_version,
)

# Submission states. (READY_FOR_REVIEW is ALSO a version state, the same string on two resources:
# here "an item is prepared, nothing sent", there "this version is that item". The version one is
# not in precheck.SUBMITTABLE_STATES: its build is locked. `plan_problems` says when it may be sent.)
LIVE_STATES = ("READY_FOR_REVIEW", "UNRESOLVED_ISSUES", "WAITING_FOR_REVIEW", "IN_REVIEW")
QUEUED_STATES = ("WAITING_FOR_REVIEW", "IN_REVIEW")
UNSENT_STATES = tuple(s for s in LIVE_STATES if s not in QUEUED_STATES)
# Transitional: a cancel in flight. Not live (nothing to cancel or submit), not gone either —
# creating a second submission beside the VERSION's own is the one thing `submit` must not do.
# An event's own cancel is nothing to wait for: ASC holds several live iOS submissions at once.
WAITING_STATES = ("CANCELING",)
# Version states where the build can change and a submit can start: precheck's own definition.
EDITABLE_STATES = SUBMITTABLE_STATES
# What `--platform ALL` means: the platforms that ship a build. visionOS has a version, never a build.
SHIPPING_PLATFORMS = ("MAC_OS", "IOS")
# verify_build.py stamps a build here once it has run on this Mac; `submit` reads it.
STAMP_DIR = Path("~/.cache/m1k3-release").expanduser()
MIN_WHY = 10  # a reason, not a token
ItemsOf = Callable[[str], list[dict[str, Any]]]


# --------------------------------------------------------------------------- #
# Pure (unit-pinned)
# --------------------------------------------------------------------------- #


class DraftConflict(Exception):
    """Two unsent iOS submissions: an event's platform-less draft and an IOS one."""


def _live(s: dict[str, Any]) -> bool:
    return s["attributes"].get("state") in LIVE_STATES + WAITING_STATES


def platformless(subs: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Live submissions with no platform: what Add for Review on an in-app event makes."""
    return [s for s in subs if s["attributes"].get("platform") is None and _live(s)]


def has_event(items: list[dict[str, Any]]) -> bool:
    return any((((i.get("relationships") or {}).get("appEvent") or {}).get("data") or {}).get("id") for i in items)


def _on_platform(
    subs: list[dict[str, Any]], platform: str, items_of: ItemsOf
) -> list[dict[str, Any]]:
    """The platform's live submissions, newest first. iOS also owns the platform-less ones that hold
    an appEvent (#605): events are iPhone and iPad only."""
    live = [s for s in subs if s["attributes"].get("platform") == platform and _live(s)]
    if platform == "IOS":
        live += [s for s in platformless(subs) if has_event(items_of(s["id"]))]
    return sorted(live, key=lambda s: s["attributes"].get("submittedDate") or "", reverse=True)


def holder_of(
    subs: list[dict[str, Any]], platform: str, version_id: str, items_of: ItemsOf
) -> dict[str, Any] | None:
    """The live submission that holds this version: the only one `cancel` may touch."""
    return next((s for s in _on_platform(subs, platform, items_of) if has_item(items_of(s["id"]), version_id)), None)


def _own_event(items: list[dict[str, Any]]) -> bool:
    """An event sent on its own: nothing of the version's is in it."""
    return has_event(items) and not any(version_in(i) for i in items)


def left_alone(
    subs: list[dict[str, Any]], platform: str, version_id: str, items_of: ItemsOf
) -> list[dict[str, Any]]:
    """The platform's live submissions this version is not in and must not join: any already with
    Apple, and an event's own once it was ever sent (rejected, or being canceled). Only an event's
    never-sent draft is adopted (#605)."""
    return [s for s in _on_platform(subs, platform, items_of)
            if not has_item(items_of(s["id"]), version_id)
            and (s["attributes"]["state"] in QUEUED_STATES
                 or (s["attributes"]["state"] != "READY_FOR_REVIEW" and _own_event(items_of(s["id"]))))]


def submission_for(
    subs: list[dict[str, Any]], platform: str, version_id: str, items_of: ItemsOf
) -> dict[str, Any] | None:
    """The live submission this version is in, or can still join; None means create one. Terminal
    states (COMPLETE, …) never count, however new.

    The one holding the version comes first, then an unsent one, then a CANCELING one to wait for;
    never one of `left_alone`. On iOS an unsent one includes the platform-less draft Add for Review
    makes for an event (#605), which the first iOS version must ride. Such a draft beside an unsent
    iOS one, neither holding the version, raises DraftConflict naming both."""
    holder = holder_of(subs, platform, version_id, items_of)
    if holder is not None:
        return holder
    apart = left_alone(subs, platform, version_id, items_of)
    joinable = [s for s in _on_platform(subs, platform, items_of) if s not in apart]
    # A CANCELING one is going away: two unsent ones are the conflict.
    unsent = [s for s in joinable if s["attributes"]["state"] in UNSENT_STATES]
    if len({s["attributes"].get("platform") for s in unsent}) > 1:
        names = ", ".join(f"{s['id'][:8]} ({s['attributes'].get('platform') or 'no platform'})" for s in unsent)
        raise DraftConflict(f"two unsent {platform} submissions: {names}; resolve one in App Store Connect")
    return next(iter(unsent + joinable), None)


def not_sent_with(
    subs: list[dict[str, Any]], platform: str, sub: dict[str, Any], items_of: ItemsOf
) -> list[dict[str, Any]]:
    """The platform's other unsent drafts: they stay unsent when `sub` goes."""
    return [s for s in _on_platform(subs, platform, items_of)
            if s["id"] != sub["id"] and s["attributes"]["state"] == "READY_FOR_REVIEW"]


def contents(items: list[dict[str, Any]]) -> str:
    """What a submission holds, in words: `status` and every message that names one."""
    versions = [v[:8] for v in map(version_in, items) if v]
    held = "version " + ", ".join(versions) if versions else ""
    if has_event(items):
        return f"{held}, an event" if held else "an event, no version"
    return held or "no version"


def named(subs: list[dict[str, Any]], items_of: ItemsOf) -> str:
    return ", ".join(f"{s['id'][:8]} {s['attributes']['state']} ({contents(items_of(s['id']))})" for s in subs)


def version_in(item: dict[str, Any]) -> str | None:
    return (((item.get("relationships") or {}).get("appStoreVersion") or {}).get("data") or {}).get("id")


def has_item(items: list[dict[str, Any]], version_id: str) -> bool:
    return any(version_in(i) == version_id for i in items)


def next_steps(
    submission: dict[str, Any] | None, platform: str, version_id: str, items: list[dict[str, Any]]
) -> list[str]:
    """What `submit` would do, as words — the dry-run output and the plan it executes."""
    if submission is not None and submission["attributes"]["state"] in QUEUED_STATES:
        return [f"already {submission['attributes']['state']} — nothing to do"]
    if submission is not None and submission["attributes"]["state"] in WAITING_STATES:
        return [f"{submission['attributes']['state']} — wait for COMPLETE, then submit again"]
    steps = []
    if submission is None:
        steps.append(f"create a {platform} submission")
    if submission is None or not has_item(items, version_id):
        steps.append(f"add version {version_id}")
    steps.append("submit")
    return steps


def cancel_allowed(submission: dict[str, Any] | None) -> bool:
    return submission is not None and submission["attributes"].get("state") in LIVE_STATES


def expand_platforms(arg: str) -> tuple[str, ...]:
    return SHIPPING_PLATFORMS if arg == "ALL" else (arg,)


def is_editable(version_state: str | None) -> bool:
    return version_state in EDITABLE_STATES


def already_attached(build: dict[str, Any] | None, current: str | None) -> bool:
    return build is not None and current == build["attributes"]["version"]


def attach_problems(version_state: str | None, build: dict[str, Any] | None, current: str | None) -> list[str]:
    """Why `attach` must not run; empty means go. The 2026-10-05 scratchpad script's checks."""
    if build is None:
        return ["no such build for this platform"]
    problems = [] if is_editable(version_state) else [
        f"version is {version_state}, not editable (cancel the submission first)"]
    return problems + build_problems(build)


def build_problems(build: dict[str, Any] | None) -> list[str]:
    if build is None:
        return ["no build attached to the version"]
    a = build["attributes"]
    found = []
    if a.get("processingState") != "VALID" or a.get("expired"):
        found.append(f"build is {a.get('processingState')}, expired={a.get('expired')}")
    if a.get("usesNonExemptEncryption") is None:
        found.append("export compliance not answered on the build")
    return found


def plan_problems(steps: list[str], version_state: str | None, build: dict[str, Any] | None) -> list[str]:
    """Why this platform's submit plan must not run; empty means it may (or is a no-op).
    Checked for EVERY platform before anything is sent (review on #490)."""
    if steps[0].startswith("already"):
        return []  # queued already: nothing will be sent, nothing to block
    if steps[0].startswith("CANCELING"):
        return [steps[0]]
    # Prepared, not sent: what a failed send leaves. Only the submission holding it can send it, and
    # the plan is a bare "submit" only for that one.
    prepared = version_state == "READY_FOR_REVIEW" and steps == ["submit"]
    found = [] if prepared or is_editable(version_state) else [f"version is {version_state}, not submittable"]
    return found + build_problems(build)


def blocked(gates: dict[str, list[str]]) -> list[str]:
    """Every platform's refusal, prefixed; empty means all may go. `submit --platform ALL`
    writes nothing unless this is empty, so a release is never half-sent."""
    return [f"{platform}: {problem}" for platform, problems in gates.items() for problem in problems]


def attach_payload(build_id: str) -> dict[str, Any]:
    return {"data": {"type": "builds", "id": build_id}}


def gate_problems(build: str | None, stamp_dir: Path = STAMP_DIR, why: str | None = None) -> list[str]:
    """`submit` sends a build to Apple only once it ran on this Mac (verify_build.py stamps it),
    or with a stated reason. On 2026-10-05 both cancels and the submit ran before any check."""
    if not build:
        return ["no build attached to the version: run `attach --build N` first"]
    if why and len(why.strip()) >= MIN_WHY:
        return []
    try:
        stamped = json.loads((stamp_dir / f"verified-{build}.json").read_text()).get("build")
    except (OSError, ValueError):
        stamped = None
    if stamped == build:  # a bare `touch` or a copied stamp is not a check
        return []
    return [(f"build {build} has not been verified on this Mac: run verify_build.py --build {build}, "
             f"or pass --why \"<reason, {MIN_WHY}+ chars>\"")]


def create_payload(platform: str) -> dict[str, Any]:
    return {
        "data": {
            "type": "reviewSubmissions",
            "attributes": {"platform": platform},
            "relationships": {"app": {"data": {"type": "apps", "id": APP_ID}}},
        }
    }


def item_payload(submission_id: str, version_id: str) -> dict[str, Any]:
    return {
        "data": {
            "type": "reviewSubmissionItems",
            "relationships": {
                "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission_id}},
                "appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}},
            },
        }
    }


def submit_payload(submission_id: str) -> dict[str, Any]:
    return {"data": {"type": "reviewSubmissions", "id": submission_id, "attributes": {"submitted": True}}}


def cancel_payload(submission_id: str) -> dict[str, Any]:
    return {"data": {"type": "reviewSubmissions", "id": submission_id, "attributes": {"canceled": True}}}


# --------------------------------------------------------------------------- #
# Effectful
# --------------------------------------------------------------------------- #


def submissions() -> list[dict[str, Any]]:
    return list(paginate(f"/v1/reviewSubmissions?filter[app]={APP_ID}&limit=50"))


def items_of(submission_id: str) -> list[dict[str, Any]]:
    """`include=appStoreVersion` is what makes the item carry its version relationship —
    the bare list returns items with no relationships at all (probed 2026-09-16), and
    `has_item` would read every version as missing. `appEvent` likewise for `has_event`."""
    base = f"/v1/reviewSubmissions/{submission_id}/items?limit=50&include="
    try:
        return list(paginate(base + "appStoreVersion,appEvent"))
    except RuntimeError as error:
        # appEvent as an include is unproven here (#605). Only ASC refusing THAT falls back, and
        # loudly: a transient failure falling back would hide the event's draft (review on #609).
        if not include_refused(str(error)):
            raise
        print(f"   {submission_id[:8]}: ASC refused include=appEvent; appEvent check skipped "
              "(an event's draft will not be adopted: check status in App Store Connect)")
        return list(paginate(base + "appStoreVersion"))


def include_refused(message: str) -> bool:
    """A 400 that names the include: ASC rejecting the parameter, not a transient failure."""
    return "-> 400" in message and ("include" in message or "appEvent" in message)


def run_status(platforms: tuple[str, ...]) -> int:
    subs = submissions()
    for platform in platforms:
        rows = [s for s in subs if s["attributes"].get("platform") == platform]
        if platform == "IOS":  # an event's draft has no platform until the version joins it (#605)
            rows += platformless(subs)
        rows.sort(key=lambda s: s["attributes"].get("submittedDate") or "", reverse=True)
        print(f"== {platform}: {len(rows)} submission(s)")
        for s in rows[:6]:
            a = s["attributes"]
            held = contents(items_of(s["id"])) if a.get("state") in LIVE_STATES else "…"
            tag = "" if a.get("platform") else "  (no platform)"
            print(f"   {s['id'][:8]} {a.get('state'):<20} {a.get('submittedDate') or '-':<26} items: {held}{tag}")
    return 0


def submitted_build(version: dict[str, Any]) -> str | None:
    return ((version.get("_build") or {}).get("attributes") or {}).get("version")


def prepare(platform: str, why: str | None) -> dict[str, Any]:
    """Read everything one platform's submit needs, print the plan, write nothing."""
    version = latest_version(platform)
    if version is None:
        print(f"{platform}: no version to submit")
        return {"platform": platform, "problems": ["no version to submit"], "steps": ["already"]}
    subs, read = submissions(), cache(items_of)
    try:
        sub = submission_for(subs, platform, version["id"], read)
    except DraftConflict as conflict:
        print(f"{platform}: {conflict}")
        return {"platform": platform, "problems": [str(conflict)], "steps": ["refused"]}
    items = read(sub["id"]) if sub else []
    steps = next_steps(sub, platform, version["id"], items)
    if sub is not None and sub["attributes"].get("platform") is None:
        print(f"   {platform}: adopting the event's platform-less draft {sub['id'][:8]} (#605)")
    a = version["attributes"]
    print(f"{platform} {a['versionString']} ({a.get('appVersionState') or a.get('appStoreState')}) · "
          f"submission {sub['id'][:8] + ' ' + sub['attributes']['state'] if sub else 'none'}")
    build = submitted_build(version)
    problems = plan_problems(steps, a.get("appStoreState"), version.get("_build"))
    if not steps[0].startswith("already"):
        gate = gate_problems(build, why=why)
        problems += gate
        if not gate and why and gate_problems(build):
            print(f"   gate bypassed: {why}")
        elif not gate and platform != "MAC_OS":
            print(f"   gate: build {build} verified by its Mac run (same build, same source); "
                  f"the {platform} app itself is checked by hand on a device")
    beside = left_alone(subs, platform, version["id"], read)
    if not steps[0].startswith("already"):
        problems += [f"{named([s], read)}: another version is in review; it must finish or be canceled first"
                     for s in beside if any(version_in(i) for i in read(s["id"]))]
    for step in steps:
        print(f"   {step}")
    note = ""
    if beside and not steps[0].startswith("already"):
        note = (f"left alone, without this version: {named(beside, read)}. App Store Connect "
                f"has taken an event beside a queued version (2026-12-11); a version beside a queued event is "
                f"unproven, and it may refuse")
        print(f"   note: {note}")
    if sub is not None and not steps[0].startswith("already") and (drafts := not_sent_with(subs, platform, sub, read)):
        print(f"   note: still a draft, not sent with it: {named(drafts, read)}")
    return {"platform": platform, "version": version, "sub": sub, "steps": steps, "problems": problems, "note": note}


def because(plan: dict[str, Any]) -> str:
    """The likely cause to print after a refusal, when other submissions were already with Apple."""
    return f"\n      {plan['note']}" if plan.get("note") else ""


def stage(plan: dict[str, Any]) -> str | None:
    """Create the submission and add the version: nothing reaches Apple yet. Returns its id."""
    sub_id = plan["sub"]["id"] if plan["sub"] else None
    for step in plan["steps"]:
        if step.startswith("create"):
            resp = call("POST", "/v1/reviewSubmissions", json=create_payload(plan["platform"]))
            if "_error" in resp:
                print(f"   {plan['platform']}: create failed: {resp['_error']} {str(resp.get('_body', ''))[:200]}{because(plan)}")
                return None
            sub_id = resp["data"]["id"]
            print(f"   {plan['platform']}: created {sub_id[:8]}")
        elif step.startswith("add version"):
            resp = call("POST", "/v1/reviewSubmissionItems", json=item_payload(sub_id, plan["version"]["id"]))
            if "_error" in resp:
                print(f"   {plan['platform']}: add item failed: {resp['_error']} {str(resp.get('_body', ''))[:200]}{because(plan)}")
                return None
            print(f"   {plan['platform']}: item {resp['data']['id'][:8]} added")
    return sub_id


def send(plan: dict[str, Any], sub_id: str) -> bool:
    resp = call("PATCH", f"/v1/reviewSubmissions/{sub_id}", json=submit_payload(sub_id))
    state = None if "_error" in resp else resp.get("data", {}).get("attributes", {}).get("state")
    print(f"   {plan['platform']}: submitted → " + (state or f"{resp.get('_error')} {str(resp.get('_body', ''))[:200]}{because(plan)}"))
    return state in QUEUED_STATES


def run_submit_all(platforms: tuple[str, ...], confirm: bool, why: str | None) -> int:
    """Two-phase: check every platform's whole plan, stage all, then send all back to back.
    A release is never half-sent by a refusal; if a send itself fails, say exactly what went."""
    plans = [prepare(p, why) for p in platforms]
    refusals = blocked({p["platform"]: p["problems"] for p in plans})
    todo = [p for p in plans if not p["steps"][0].startswith("already")]
    if refusals:
        print(("refusing — nothing sent to Apple:" if confirm else "dry-run: submit --confirm would refuse:")
              + "\n   " + "\n   ".join(refusals))
        return 5 if confirm else 0
    if not todo:
        return 0
    if not confirm:
        print("dry-run — add --confirm to execute")
        return 0
    staged = [(p, stage(p)) for p in todo]
    if any(sub_id is None for _, sub_id in staged):
        print("refusing — staging failed; nothing sent to Apple (re-run to resume)")
        return 1
    sent = [p["platform"] for p, sub_id in staged if send(p, sub_id)]
    missed = [p["platform"] for p in todo if p["platform"] not in sent]
    if missed:
        print(f"PARTIAL: sent {', '.join(sent) or 'nothing'}; NOT sent {', '.join(missed)} — re-run to finish")
        return 1
    return 0


def run_cancel(platform: str, confirm: bool) -> int:
    """Cancel the submission holding this platform's version, and no other: an event sent on its own
    keeps its place in the queue."""
    version = latest_version(platform)
    if version is None:
        print(f"{platform}: no version, nothing canceled")
        return 1
    subs, read = submissions(), cache(items_of)
    sub = holder_of(subs, platform, version["id"], read)
    if not cancel_allowed(sub):
        state = f"is {sub['attributes']['state']} already" if sub else "is in no live submission"
        print(f"{platform}: version {version['attributes']['versionString']} {state}; nothing canceled")
        others = [s for s in _on_platform(subs, platform, read) if s is not sub]
        if others:
            print(f"   left alone: {named(others, read)}. Withdraw an event in App Store Connect")
        return 1
    tag = " (the event leaves review too)" if has_event(read(sub["id"])) else ""
    print(f"{platform}: submission {sub['id'][:8]} {sub['attributes']['state']}{tag} → canceled")
    if not confirm:
        print("dry-run — add --confirm to execute (the queue position is the price)")
        return 0
    resp = call("PATCH", f"/v1/reviewSubmissions/{sub['id']}", json=cancel_payload(sub["id"]))
    if "_error" in resp:
        bail("cancel", resp)
    print(f"   → {resp.get('data', {}).get('attributes', {}).get('state')}")
    return 0


def build_for(platform: str, number: str) -> dict[str, Any] | None:
    resp = call("GET", "/v1/builds", params={
        "filter[app]": APP_ID, "filter[version]": number,
        "filter[preReleaseVersion.platform]": platform, "limit": 1})
    data = [] if "_error" in resp else resp.get("data", [])
    return data[0] if data else None


def run_attach(platform: str, number: str, confirm: bool) -> int:
    version = latest_version(platform)
    if version is None:
        print(f"{platform}: no version")
        return 1
    state = version["attributes"].get("appStoreState")
    current = ((version.get("_build") or {}).get("attributes") or {}).get("version")
    build = build_for(platform, number)
    print(f"{platform} {version['attributes']['versionString']} [{state}]: build {current} -> {number}")
    if already_attached(build, current):
        print(f"   already on build {number} — nothing to do")
        return 0
    problems = attach_problems(state, build, current)
    if problems:
        print("   refusing:\n     " + "\n     ".join(problems))
        return 1
    if not confirm:
        print("   dry-run — add --confirm to attach")
        return 0
    resp = call("PATCH", f"/v1/appStoreVersions/{version['id']}/relationships/build", json=attach_payload(build["id"]))
    if "_error" in resp:
        bail("attach build", resp)
    after = ((latest_version(platform) or {}).get("_build") or {}).get("attributes", {}).get("version")
    if after != number:
        print(f"   read-back says build {after}, not {number}")
        return 1
    print(f"   attached: now carries build {after} (read back from the API)")
    return 0


def canceling(platform: str) -> bool:
    """Is this platform's VERSION mid-cancel? An event's own cancel is nothing to wait for."""
    version = latest_version(platform)
    sub = holder_of(submissions(), platform, version["id"], cache(items_of)) if version else None
    return sub is not None and sub["attributes"].get("state") in WAITING_STATES


def wait_editable(platform: str, timeout: int = 900) -> int:
    """A cancel is CANCELING for a while; the version only takes a new build once editable."""
    deadline = time.monotonic() + timeout
    while True:
        state = ((latest_version(platform) or {}).get("attributes") or {}).get("appStoreState")
        if is_editable(state):
            print(f"   {platform} version is {state}: editable")
            return 0
        if time.monotonic() >= deadline:
            print(f"   {platform} still {state} after {timeout}s")
            return 2
        time.sleep(20)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    st = sub.add_parser("status")
    st.add_argument("--platform", choices=PLATFORMS)
    for name in ("submit", "cancel", "attach"):
        p = sub.add_parser(name)
        p.add_argument("--platform", choices=PLATFORMS + ("ALL",), required=True,
                       help="ALL = " + " + ".join(SHIPPING_PLATFORMS))
        p.add_argument("--confirm", action="store_true")
    sub.choices["attach"].add_argument("--build", required=True, help="the build number, e.g. 453")
    sub.choices["cancel"].add_argument("--wait", action="store_true", help="wait until the version is editable")
    sub.choices["submit"].add_argument("--why", default=None,
                                       help="the reason to submit a build verify_build.py hasn't stamped")
    args = ap.parse_args()
    if args.cmd == "status":
        return run_status((args.platform,) if args.platform else PLATFORMS)
    platforms = expand_platforms(args.platform)
    if args.cmd == "submit":
        return run_submit_all(platforms, args.confirm, args.why)
    worst = 0
    cancelled = []
    for platform in platforms:
        if args.cmd == "attach":
            rc = run_attach(platform, args.build, args.confirm)
        else:
            rc = run_cancel(platform, args.confirm)
            if rc == 0 or canceling(platform):  # an earlier cancel still in flight counts too
                cancelled.append(platform)
                rc = 0
        worst = max(worst, rc)
    if args.cmd == "cancel" and args.confirm and args.wait:
        for platform in cancelled:  # cancel every platform first, then wait on each
            worst = max(worst, wait_editable(platform))
    return worst


if __name__ == "__main__":
    sys.exit(main())
