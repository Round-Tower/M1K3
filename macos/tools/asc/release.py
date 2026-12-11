#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt[crypto]", "requests"]
# ///
"""The release runbook as one command: where a release stands, and the next line to run.

  release.py status [--tag TAG]   the tag and its commit, the Xcode Cloud run and build, each
                                  shipping platform's App Store version (state + attached build),
                                  the verify stamp, and every PR merged on origin/master after the
                                  tag (NOT in this build), docs-only ones marked harmless
  release.py next                 the next runbook step for the newest release, as the exact
                                  lines Kev runs with `!`, every number filled in

Why: on 2026-11-05 build 542 was cut at 338c75df before #776 merged and nothing said what it
left out; the same day Xcode Cloud never saw the push for release-1.3.0-20261105-63446054 and a
second "-r2" tag on the same commit started run 544. A "-rN" tag on its base tag's commit is
read as that base tag. The runbook itself is README.md; this reads it off git and the API and
reuses release_tag / builds / precheck / submit for every read. Read-only on every remote: ASC GETs
and a git fetch. The fetch is release_tag's own refspec, so it force-updates the LOCAL release*
tags to origin's and moves origin/master; nothing else on disk changes.

Signed: Kev + claude-opus-5.5, 2026-11-05, Confidence 0.8, Prior: none
The pure half (parse_prs, classify_docs, next_steps, status_lines) is pinned in test_release.py;
the live reads are the neighbours' own, run against build 542 and 544 on 2026-11-05.
Review: Kev + claude-opus-5.5, 2026-11-05 — review fold: `next` compares each platform's newest
version with the tag's marketing version (ASC says "1.3" for 1.3.0) and never attaches to a newer
or uncomparable one; docs narrowed so .md / docs/ inside a shipping target is CODE (Companions/
ATTRIBUTION.md is bundled); CANCELING waits; diffs read with -z and a failed one is named; the
re-tag line says it skips the cut's checks; a tag off origin/master WARNs. Confidence 0.8.
Open: store copy (fastlane/metadata_*) counts as docs, a deliberate widening: it ships by deliver,
never in a binary. Kev to confirm.
Open: the run lookup sees builds.recent_runs' last 10 runs only; an older tag reads as "no run".
Open: precheck.latest_version takes limit=1 with no sort; a mis-ordered version now shows as a
mismatch (no attach), but submit/attach act on that same read, so the fix belongs in precheck.
Open: --sort=-creatordate mixes tagger and commit dates if a lightweight release tag ever appears.
Review: Kev + claude-opus-5-5, 2026-12-11 — a hotfix tag (off master, `release_tag.py cut --hotfix`, 1.6.2 first) no
longer reads master's work past it as "cut a new one": `next` would have sent the 2.0 work the hotfix exists to hold
back. A tag on master behaves as before. Confidence 0.85.
"""
from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import builds
from precheck import SUBMITTABLE_STATES, latest_version
from release_tag import PREFIX, RELEASE_TAGS, git
from submit import (
    QUEUED_STATES,
    SHIPPING_PLATFORMS,
    STAMP_DIR,
    WAITING_STATES,
    gate_problems,
)

CD = "cd ~/Development/m1k3/macos/tools/asc && "
# A version in one of these takes `submit` (READY_FOR_REVIEW on a VERSION: prepared, not sent).
SEND_STATES = SUBMITTABLE_STATES + ("READY_FOR_REVIEW",)
APPROVED_STATES = ("PENDING_DEVELOPER_RELEASE", "PENDING_APPLE_RELEASE", "ACCEPTED")
LIVE_STATES = ("READY_FOR_SALE",)
# Docs never ride a binary. Store copy goes live through `deliver`, never inside one (#777's
# promo text): a deliberate widening of "docs". A .md under a shipping target can be a bundled
# resource (`.copy("Companions")` ships Companions/ATTRIBUTION.md), so it is CODE there.
DOCS_DIRS = ("docs/", "macos/docs/", ".claude/")
SHIPPING_TARGETS = ("macos/Sources/", "macos/M1K3App/", "macos/M1K3iOSApp/")
STORE_COPY = re.compile(r"^macos/fastlane/metadata_[^/]+/")
PR_SUFFIX = re.compile(r"\(#(\d+)\)\s*$")
RETAG = re.compile(r"^(?P<base>.+)-r(?P<n>\d+)$")
# release_tag.tag_name: release-<MARKETING_VERSION>-<yyyymmdd>-<sha8>, plus a hand "-rN" re-trigger.
TAG_VERSION = re.compile(rf"^{PREFIX}-(?P<version>.+)-\d{{8}}-[0-9a-f]{{8}}(-r\d+)?$")

# --------------------------------------------------------------------------- #
# Pure (unit-pinned)
# --------------------------------------------------------------------------- #


@dataclass(frozen=True)
class Excluded:
    """A first-parent commit on origin/master after the tag: in master, NOT in this build."""

    number: int | None
    subject: str
    docs: bool


@dataclass(frozen=True)
class Version:
    """A platform's newest App Store version: its string, appStoreState and attached build."""

    version: str
    state: str
    build: str | None


@dataclass
class State:
    tag: str = ""
    commit: str = ""
    aliases: tuple[str, ...] = ()
    head: str = ""
    head_tagged: bool = False
    excluded: tuple[Excluded, ...] = ()
    run: int | None = None
    outcome: str | None = None
    builds: dict[str, str] = field(default_factory=dict)
    stamped: bool = False
    versions: dict[str, Version | None] = field(default_factory=dict)
    retag: str = ""
    on_master: bool = True


def parse_prs(subjects: list[str]) -> list[tuple[int, str]]:
    """(PR number, subject) for each squash-merge subject; the trailing "(#NNN)" is the PR's."""
    out = []
    for subject in subjects:
        match = PR_SUFFIX.search(subject)
        if match:
            out.append((int(match.group(1)), subject))
    return out


def classify_docs(paths: list[str]) -> bool:
    """True when every path is docs: *.md outside the shipping targets, the root or macos/ docs/,
    the root .claude/, or store copy. An empty list (a diff that failed to read) is not docs:
    unknown must WARN, never read as harmless."""
    if not paths:
        return False

    def is_docs(path: str) -> bool:
        if path.startswith(SHIPPING_TARGETS):
            return False
        return path.endswith(".md") or path.startswith(DOCS_DIRS) or bool(STORE_COPY.match(path))

    return all(is_docs(p) for p in paths)


def tag_version(tag: str) -> str | None:
    """The marketing version a release tag was cut for, off its name; None for a hand-made name."""
    match = TAG_VERSION.match(tag)
    return match.group("version") if match else None


def version_order(a: str, b: str) -> int | None:
    """-1 / 0 / 1 as version `a` is older / the same / newer than `b`, trailing zeros ignored
    (App Store Connect holds "1.3" for MARKETING_VERSION 1.3.0). None when either isn't numeric."""
    try:
        ka, kb = ([int(x) for x in v.split(".")] for v in (a, b))
    except ValueError:
        return None
    for k in (ka, kb):
        while k and k[-1] == 0:
            k.pop()
    return (ka > kb) - (ka < kb)


def parse_tag_refs(out: str) -> list[tuple[str, str]]:
    """`for-each-ref --format=%(refname:short)%09%(objectname)%09%(*objectname)` → (tag, commit):
    an annotated tag's commit is its peeled id, a lightweight tag's is its own."""
    refs = []
    for line in out.splitlines():
        name, _, rest = line.partition("\t")
        oid, _, peeled = rest.partition("\t")
        if name and oid:
            refs.append((name, peeled.strip() or oid.strip()))
    return refs


def alias_base(tag: str, tags: dict[str, str]) -> str:
    """A "-rN" re-trigger tag on its base tag's commit IS that release; elsewhere it stands alone."""
    match = RETAG.match(tag)
    if match and tags.get(match.group("base")) == tags.get(tag):
        return match.group("base")
    return tag


def retag_name(tag: str, tags: dict[str, str]) -> str:
    """The next free "-rN" for re-triggering Xcode Cloud on the same commit (run 544's route)."""
    base = alias_base(tag, tags)
    n = 2
    while f"{base}-r{n}" in tags:
        n += 1
    return f"{base}-r{n}"


def _version_notes(versions: dict[str, Version | None], build: str,
                   want: str | None) -> tuple[list[str], list[str], bool]:
    """(cancel lines, notes, blocked) for the platforms not yet carrying `build` of version `want`.
    Blocked: no attach line may follow, because `submit attach` acts on the newest version, and
    here that is newer than this tag, uncomparable, or mid-cancel."""
    cancels, notes, blocked = [], [], False
    for platform in SHIPPING_PLATFORMS:
        v = versions.get(platform)
        order = version_order(v.version, want) if v is not None and want is not None else None
        if v is None:
            notes.append(f"{platform}: no version: create {want or 'the next version'} in App Store Connect first")
        elif want is None:
            notes.append(f"can't read a marketing version off the tag name: check {platform} {v.version} by hand")
            blocked = True
        elif order is None or order > 0:
            what = "newer than" if order else "not comparable with"
            notes.append(f"{platform} {v.version} ({v.state}) is {what} this tag's {want}: it waits on its own "
                         f"release tag, never build {build}")
            blocked = True
        elif order < 0:
            notes.append(f"{platform}'s newest version is {v.version} ({v.state}), older than this tag's {want}: "
                         f"create the new version {want} in App Store Connect first")
        elif v.build == build:
            continue
        elif v.state in WAITING_STATES:
            notes.append(f"{platform} {v.version} is {v.state}: wait for the cancel to finish, then run next again")
            blocked = True
        elif v.state in QUEUED_STATES:
            cancels.append(CD + f"./submit.py cancel --platform {platform} --confirm --wait")
        elif v.state not in SEND_STATES:
            notes.append(f"{platform} {v.version} is {v.state}: create the new version in App Store Connect first")
    return cancels, notes, blocked


def next_steps(state: State) -> list[str]:
    """The next runbook step. Lines starting with CD are for Kev to run with `!`; others are notes."""
    code = [e for e in state.excluded if not e.docs]
    # A hotfix tag (off master) never asks for a master cut: master's work past it waits for its own release.
    if not state.tag or (state.on_master and not state.head_tagged and code):
        steps = [CD + "./release_tag.py cut --confirm"]
        queued = {p: v for p, v in state.versions.items() if v is not None and v.state in QUEUED_STATES}
        if queued:
            on = ", ".join(f"{p} {v.version} on build {v.build}" for p, v in queued.items())
            steps.append(f"note: {on} is in review: the new build means a cancel later (the queue spot is the price)")
        return steps
    n = str(state.run) if state.run is not None else ""
    if state.run is None:
        steps = [CD + "./builds.py wait"]
        if state.retag:
            steps.append(f"if builds.py wait never finds a run for {state.commit[:8]}, Xcode Cloud missed the "
                         f"push (2026-11-05); this re-trigger skips release_tag.py's CI and project.yml checks "
                         f"(the commit passed them at the cut): {CD}git tag -a {state.retag} {state.commit} "
                         f"-m 're-trigger Xcode Cloud' && git push origin {state.retag}")
        return steps
    if state.outcome == "running":
        return [CD + "./builds.py wait"]
    if state.outcome == "canceled":
        return [f"run {n} was CANCELED: if it died seconds after creation, Xcode Cloud is out of hours; build it here",
                CD + f"../release/release-local.sh {n}",
                f"then the upload-local.zsh line it prints, then {CD}./testflight.py notes --build {n} --confirm"]
    if state.outcome != "succeeded":
        return [f"run {n} {state.outcome}: read it in Xcode Cloud before anything else"]
    if not builds.ready(state.builds, SHIPPING_PLATFORMS):
        return [CD + "./builds.py wait"]
    if not state.stamped:
        return [f"install build {n} from TestFlight on this Mac, then quit and relaunch M1K3",
                CD + f"./verify_build.py --build {n}"]
    cancels, notes, blocked = _version_notes(state.versions, n, tag_version(state.tag))
    if blocked:
        return notes
    if any(v is None or v.build != n for v in (state.versions.get(p) for p in SHIPPING_PLATFORMS)):
        return notes + cancels + [CD + f"./submit.py attach --platform ALL --build {n} --confirm && ./precheck.py"]
    shipped = {p: state.versions[p] for p in SHIPPING_PLATFORMS}
    states = [v.state for v in shipped.values() if v is not None]
    # One platform queued, one to send: `submit --platform ALL` reads the queued one as
    # "already … nothing to do" and skips it (submit.run_submit_all), so no second submission.
    if any(s in SEND_STATES for s in states):
        return [CD + "./submit.py submit --platform ALL --confirm"]
    odd = [f"{p} {v.version} is {v.state}: read it in App Store Connect" for p, v in shipped.items()
           if v is not None and v.state not in QUEUED_STATES + APPROVED_STATES + LIVE_STATES]
    if odd:
        return odd
    if any(s in QUEUED_STATES for s in states):
        return ["in review: nothing to do"]
    if any(s in APPROVED_STATES for s in states):
        return ["approved: release it in App Store Connect when you choose (Kev's call)"]
    return ["live: nothing to do"]


def status_lines(state: State) -> list[str]:
    if not state.tag:
        return ["no release tag on origin: cut one with ./release_tag.py cut --confirm"]
    alias = f" (alias: {', '.join(state.aliases)})" if state.aliases else ""
    lines = [f"tag      {state.tag}{alias} → {state.commit[:8]}"]
    if not state.on_master:
        lines.append(f"WARN {state.commit[:8]} is not an ancestor of origin/master: the list below is everything "
                     f"on master it lacks, not what merged after it")
    want = tag_version(state.tag)
    if state.run is None:
        lines.append(f"run      no Xcode Cloud run for {state.commit[:8]} in the last 10")
    else:
        lines.append(f"run      Xcode Cloud run {state.run} {state.outcome} · build {state.run}")
        if state.builds:
            lines.append("builds   " + ", ".join(f"{p} {s}" for p, s in state.builds.items()))
    for platform in SHIPPING_PLATFORMS:
        v = state.versions.get(platform)
        other = v is not None and (want is None or version_order(v.version, want) != 0)
        lines.append(f"{platform:<8} " + ("no version (or the read failed)" if v is None
                                          else f"{v.version} {v.state} · build {v.build or 'none attached'}")
                     + (f"  (not this tag's {want or 'version'})" if other else ""))
    if state.run is not None:
        stamp = STAMP_DIR / f"verified-{state.run}.json"
        lines.append(f"stamp    {stamp}: " + ("verified" if state.stamped else "not verified on this Mac"))
    lines.append("Merged on origin/master after this tag (NOT in this build):")
    if not state.excluded:
        lines.append("  none")
    for e in state.excluded:
        number = f"#{e.number}" if e.number is not None else "(no PR)"
        lines.append(f"  {number:<7} {'docs-only (harmless)' if e.docs else 'CODE':<20} {e.subject}")
    code = [e for e in state.excluded if not e.docs]
    if code:
        names = ", ".join(f"#{e.number}" if e.number is not None else e.subject for e in code)
        lines.append(f"WARN {len(code)} non-docs change(s) on master are not in build {state.run or '?'}: {names}")
    return lines


# --------------------------------------------------------------------------- #
# git + ASC reads (thin)
# --------------------------------------------------------------------------- #


def release_tags() -> list[tuple[str, str]]:
    """(tag, commit), newest first, after fetching origin's release tags and master."""
    if git("fetch", "-q", "origin", "master", RELEASE_TAGS).returncode != 0:
        raise SystemExit("could not fetch origin (master + release tags)")
    out = git("for-each-ref", "--sort=-creatordate", f"refs/tags/{PREFIX}*",
              "--format=%(refname:short)%09%(objectname)%09%(*objectname)")
    return parse_tag_refs(out.stdout)


def excluded_since(commit: str) -> tuple[Excluded, ...]:
    out = git("log", "--first-parent", "--reverse", "--format=%H%x09%s", f"{commit}..origin/master")
    if out.returncode != 0:
        raise SystemExit(f"git log {commit[:8]}..origin/master failed: {out.stderr.strip()}")
    rows = []
    for line in out.stdout.splitlines():
        sha, _, subject = line.partition("\t")
        prs = parse_prs([subject])
        # -z: NUL-separated and never quoted, so a spaced or non-ASCII name stays one path.
        diff = git("diff", "--name-only", "-z", f"{sha}^1", sha)
        if diff.returncode != 0:
            rows.append(Excluded(prs[0][0] if prs else None, f"{subject} [diff failed: read it by hand]", False))
            continue
        paths = [p for p in diff.stdout.split("\0") if p]
        rows.append(Excluded(prs[0][0] if prs else None, subject, classify_docs(paths)))
    return tuple(rows)


def read_state(tag_arg: str | None) -> State:
    refs = release_tags()
    tags = dict(refs)
    head = git("rev-parse", "origin/master").stdout.strip()
    if tag_arg is None and not refs:
        return State(head=head)
    tag = tag_arg if tag_arg is not None else refs[0][0]
    if tag not in tags:
        raise SystemExit(f"no release tag {tag} on origin")
    tag = alias_base(tag, tags)
    commit = tags[tag]
    aliases = tuple(sorted(t for t in tags if t != tag and alias_base(t, tags) == tag))
    state = State(tag=tag, commit=commit, aliases=aliases, head=head, head_tagged=head in tags.values(),
                  excluded=excluded_since(commit), retag=retag_name(tag, tags),
                  on_master=git("merge-base", "--is-ancestor", commit, "origin/master").returncode == 0)
    run = builds.run_for_commit(builds.recent_runs(builds.product_id()), commit)
    if run is not None:
        state.run = int(run["attributes"]["number"])
        state.outcome = builds.run_outcome(run)
        if state.outcome == "succeeded":
            state.builds = builds.build_states(str(state.run), SHIPPING_PLATFORMS)
        state.stamped = not gate_problems(str(state.run))
    for platform in SHIPPING_PLATFORMS:
        v = latest_version(platform)
        if v is None:
            state.versions[platform] = None
            continue
        a = v["attributes"]
        build = ((v.get("_build") or {}).get("attributes") or {}).get("version")
        state.versions[platform] = Version(a["versionString"], a.get("appStoreState") or "?", build)
    return state


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("status")
    s.add_argument("--tag", default=None, help="default: the newest release tag on origin")
    sub.add_parser("next")
    args = ap.parse_args()
    state = read_state(getattr(args, "tag", None))
    if args.cmd == "status":
        print("\n".join(status_lines(state)))
        return 0
    print(f"{state.tag or 'no release tag'}" + (f" · build {state.run}" if state.run is not None else ""))
    print("\n".join(next_steps(state)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
