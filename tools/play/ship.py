#!/usr/bin/env python3
"""One command from this tree to Play: cut the tag, push it, watch the run, read what Play holds.

    ship.py build                 say what would go: the next build of this tree's version, at HEAD
    ship.py build --yes           do it: tag, push, watch, and read the run's LANDED line
    ship.py build --dry-run --yes build and judge on GitHub; nothing is signed, nothing is sent
    ship.py listing --yes         send app/store/play/ (words and pictures); --dry-run has Play judge it only
    ship.py last                  the last few runs and the line each ended on (read-only)

Without `--yes` nothing is tagged or pushed. With it, the steps are the ones in app/docs/PLAY.md done
in order, each checked before the next:

  1. Nothing uncommitted (a tag carries only what is committed), no other run in flight (runs share
     one queue), and for a listing, `listing.py --check` passes.
  2. The next tag is named from origin's tags, made at HEAD, pushed, and then ASKED FOR on origin:
     GitHub has printed a refusal for a tag it went on to create.
  3. The tag's own run is found and watched to its end.
  4. The run's last word is read from its log, not from its colour: `LANDED completed` (testers have
     the build), `LANDED draft` (a roll-out tap is owed; exit 2), `COMMITTED` / `VALIDATED` for a
     listing. A green run with no such line is reported UNVERIFIED and exits 1.

It needs `git` and `gh`, signed in as someone who may push an `android-*` tag (an admin: the tag
ruleset). No Play credential is used here: the run holds the only one.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.6, Prior: none (new file).
  Context: Kev, 2026-12-11: "build the correct tooling to support easy / seemless deployments".
  The steps are the ones done by hand that day for build 3 and the first listing. The conversation
  with git and gh is pinned over a stand-in in test_ship.py; see the Review below for what has run.
"""
from __future__ import annotations

import argparse
import json
import pathlib
import re
import subprocess
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import listing
import play

ROOT = pathlib.Path(__file__).resolve().parents[2]
WORKFLOW = "android-play.yml"
LAST_WORD = re.compile(r"(LANDED \w+.*|COMMITTED.*|VALIDATED.*|Play already holds.*)$")
FIND_TRIES, FIND_EVERY = 24, 5  # two minutes for GitHub to start the tag's run


def shell(command: list[str], check: bool = True) -> tuple[int, str]:
    done = subprocess.run(command, cwd=ROOT, capture_output=True, text=True, check=False)
    if check and done.returncode:
        sys.exit("error: `%s` failed:\n%s" % (" ".join(command), (done.stderr or done.stdout).strip()))
    return done.returncode, done.stdout if not done.returncode else (done.stdout + done.stderr)


def repo_listing_problems() -> list[str]:
    return listing.problems(listing.read(ROOT))


def last_word(log: str) -> str:
    """The last result line a run printed (LANDED…, COMMITTED…, VALIDATED…, already holds…), or ""."""
    found = ""
    for line in log.splitlines():
        text = line.split("\t")[-1]
        text = re.sub(r"^\S*\d{4}-\d\d-\d\dT[\d:.]+Z ", "", text).lstrip("\ufeff")
        hit = LAST_WORD.match(text)
        if hit:
            found = hit.group(1)
    return found


def verdict(kind: str, dry_run: bool, word: str) -> tuple[int, str]:
    """(exit code, what to say) for a run that ended green and printed `word` last."""
    if kind == "build" and dry_run:
        return 0, "Built and judged on GitHub. Nothing was signed and nothing was sent."
    if kind == "build":
        if word.startswith("LANDED completed"):
            return 0, "Testers get it from the Play Store (auto-update, or Play Store ▸ M1K3 ▸ Update)."
        if word.startswith("LANDED draft"):
            return 2, "A draft reaches nobody: Play Console ▸ Testing ▸ Internal testing ▸ the draft ▸ Review and roll out."
        return 1, "UNVERIFIED: the run is green but printed no LANDED line. Read the run before believing it."
    if word.startswith("Play already holds"):
        return 0, "Nothing differed: the listing on Play is already this one."
    if dry_run:
        if word.startswith("VALIDATED"):
            return 0, "Play would take it. Nothing changed on the listing."
        return 1, "UNVERIFIED: the run is green but printed no VALIDATED line. Read the run before believing it."
    if word.startswith("COMMITTED"):
        return 0, "The listing on Play is this tree's."
    return 1, "UNVERIFIED: the run is green but did not say COMMITTED. Read the run before believing it."


def origin_tags(run) -> list[str]:
    _, listed = run(["git", "ls-remote", "--tags", "--refs", "origin", "android-*"])
    return [line.split("refs/tags/")[-1] for line in listed.splitlines() if "refs/tags/" in line]


def runs_in_flight(run) -> list[str]:
    busy = []
    for status in ("in_progress", "queued"):
        _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--status", status, "--json", "databaseId,headBranch,status"])
        busy += [row["headBranch"] for row in json.loads(out or "[]")]
    return busy


def find_run(run, tag: str, wait) -> int | None:
    for attempt in range(FIND_TRIES):
        _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--limit", "5", "--json", "databaseId,headBranch,headSha"])
        for row in json.loads(out or "[]"):
            if row["headBranch"] == tag:
                return int(row["databaseId"])
        if attempt + 1 < FIND_TRIES:
            wait(FIND_EVERY)
    return None


def last(run, say) -> int:
    _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--limit", "6", "--json", "databaseId,headBranch,status,conclusion,createdAt"])
    for row in json.loads(out or "[]"):
        word = ""
        if row["status"] == "completed" and row["conclusion"] == "success":
            _, log = run(["gh", "run", "view", str(row["databaseId"]), "--log"], check=False)
            word = last_word(log)
            if not word and row["headBranch"].endswith("-dryrun") and "listing" not in row["headBranch"]:
                word = "(a dry run: built and judged, nothing sent)"
        say("%s  %-28s %s  %s" % (row["createdAt"][:16].replace("T", " "), row["headBranch"],
                                   row["conclusion"] or row["status"], word or "(no result line)"))
    return 0


def main(argv: list[str] | None = None, run=shell, gradle_text=play.tree_gradle_text,
         listing_problems=repo_listing_problems, say=print, wait=time.sleep) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("what", choices=["build", "listing", "last"])
    parser.add_argument("--dry-run", action="store_true", help="a -dryrun tag: build and judge, or have Play judge the listing; nothing is sent")
    parser.add_argument("--yes", action="store_true", help="really tag and push; without it this only says what would happen")
    args = parser.parse_args(argv)
    if args.what == "last":
        return last(run, say)
    kind, dry_run = args.what, args.dry_run

    # 1. what must be true before a tag exists
    _, dirty = run(["git", "status", "--porcelain"])
    if dirty.strip():
        say("Stopped: uncommitted changes. A tag carries only what is committed, so these would not go:")
        say(dirty.rstrip())
        return 1
    busy = runs_in_flight(run)
    if busy:
        say("Stopped: %s is still running. Runs share one queue and GitHub drops one that waits behind two; "
            "wait for its last line (`tools/play/ship.py last`)." % ", ".join(busy))
        return 1
    if kind == "listing":
        found = listing_problems()
        if found:
            say("Stopped: the listing does not pass its own check (`tools/play/listing.py --check`):")
            for line in found:
                say("  " + line)
            return 1

    # 2. the tag
    try:
        tags = origin_tags(run)
        if kind == "build":
            version = play.gradle_version(gradle_text())
            tag = play.next_tag(version, tags, dry_run)
            build = play.parse_tag(tag).build
            going = "build %d of %s" % (build, version)
            where = "built and judged on GitHub only: nothing signed, nothing sent" if dry_run else "to Play's internal testing track"
        else:
            tag = play.next_listing_tag(tags, dry_run)
            going = "the listing in app/store/play/ (words and pictures)"
            where = "judged by Play in an edit that is thrown away" if dry_run else "committed to Play"
    except ValueError as problem:
        say("Stopped: %s" % problem)
        return 1
    head = run(["git", "rev-parse", "HEAD"])[1].strip()
    subject = run(["git", "log", "-1", "--format=%s"])[1].strip()
    say("%s, %s." % (going[0].upper() + going[1:], where))
    say("  tag     %s" % tag)
    say("  commit  %s  %s" % (head[:8], subject))
    if kind == "build" and not dry_run:
        say("  testers will read as What's new: %s" % subject)
    if not args.yes:
        say("Nothing was tagged or pushed. Run it again with --yes to do it.")
        return 0

    run(["git", "tag", "-a", tag, "-m", tag])
    code, out = run(["git", "push", "origin", tag], check=False)
    if code:
        say("Stopped: origin refused the tag (only an admin may push an android-* tag):")
        say(out.rstrip())
        run(["git", "tag", "-d", tag], check=False)
        return 1
    _, peeled = run(["git", "ls-remote", "origin", "refs/tags/%s^{}" % tag])
    if not peeled.startswith(head):
        say("Stopped: after the push, origin does not hold %s at %s. Look before pushing anything else: "
            "`git ls-remote --tags origin '%s*'`." % (tag, head[:8], tag))
        return 1
    say("Pushed. Waiting for its run to start…")

    # 3. the run
    number = find_run(run, tag, wait)
    if number is None:
        say("Stopped: no run started for %s in %d seconds. A dropped push event has happened here before: "
            "check `gh run list --workflow %s`, and if there is none, cut the next tag." % (tag, FIND_TRIES * FIND_EVERY, WORKFLOW))
        return 1
    say("Run %d. Watching (a build takes about 15 minutes, a listing under one)…" % number)
    run(["gh", "run", "watch", str(number), "--interval", "15"], check=False)
    _, viewed = run(["gh", "run", "view", str(number), "--json", "status,conclusion,jobs"])
    view = json.loads(viewed)
    if view.get("conclusion") != "success":
        say("FAILED: run %d ended %s." % (number, view.get("conclusion") or view.get("status")))
        for job in view.get("jobs", []):
            if job.get("conclusion") == "failure":
                steps = [step["name"] for step in job.get("steps", []) if step.get("conclusion") == "failure"]
                say("  %s: %s" % (job["name"], ", ".join(steps) or "(no step named)"))
        say("Read it: `gh run view %d --log-failed`. When the cause is fixed outside the tree (an identity, a "
            "permission), `gh run rerun %d --failed` runs only the failed job again: the bundle is kept 14 days "
            "and the build number is not used up. app/docs/PLAY.md, \"When a run is refused\"." % (number, number))
        return 1

    # 4. the run's last word
    _, log = run(["gh", "run", "view", str(number), "--log"], check=False)
    word = last_word(log)
    code, meaning = verdict(kind, dry_run, word)
    if word:
        say(word)
    say(meaning)
    return code


if __name__ == "__main__":
    sys.exit(main())
