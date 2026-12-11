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

Exit codes: 0 delivered (or, without --yes, nothing done); 1 nothing was delivered (stopped before
any tag, or the tag's run failed, or a green run could not be believed); 2 Play holds it but a tap in
the Console is owed; 3 THE TAG IS OUT, or may be, and this tool lost sight of it (it says so, and
says not to cut another: a second tag for the same commit is a second delivery). Ctrl-C during the
watch is an exit 3.

It needs `git` and `gh`, signed in as someone who may push an `android-*` tag (an admin: the tag
ruleset). No Play credential is used here: the run holds the only one.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.6, Prior: none (new file).
  Context: Kev, 2026-12-11: "build the correct tooling to support easy / seemless deployments".
  The steps are the ones done by hand that day for build 3 and the first listing. The conversation
  with git and gh is pinned over a stand-in in test_ship.py; see the Review below for what has run.
Review: Kev + claude-fable-5.2, 2026-12-11 (the pre-push review) — one blocker and five should-fix
  items, each red first. A push that printed a refusal is now checked against origin before it is
  called one (GitHub created `android-1.2.1-3` under exactly such a message); from the moment the tag
  is out every exit says so and exits 3; a run is this tag's only if it is at this commit and newer
  than any run seen before the push; a watch that came back early is "still running", not "failed";
  a listing held back from review exits 2 like a draft; five run states count as in flight, not two.
Review: Kev + claude-fable-5.2, 2026-12-11 (the bot's pass on e885e6c6) — Ctrl-C during the watch left
  a traceback and no word that the tag was out: it is caught now and exits 3. When origin cannot be
  asked after the push (the network), the tag is no longer called absent or refused: nobody knows, so
  the local tag stays and the exit is 3. A failed run says its tag is spent.
Review: Kev + claude-fable-5.2, 2026-12-11 (after its first real runs) — it has run for real three
  times. `listing --dry-run --yes` cut android-listing-5-dryrun and reported the run FAILED, rightly
  (a test of ours needed ImageMagick on the runner); again as android-listing-6-dryrun it ended on
  "Play already holds these words and pictures"; and `build --yes` cut android-1.2.1-4 and ended on
  `LANDED completed: 1.2.1 (4)` (run 48820534830). Exits 0 and 1 are seen; 2 and 3 have run only
  against the stand-in. Confidence 0.75.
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
FIND_TRIES, FIND_EVERY = 60, 10  # ten minutes for GitHub to start the tag's run: it has been slow before
IN_FLIGHT = ("in_progress", "queued", "waiting", "pending", "requested")
LOG_TRIES = 3  # a run's log can lag its end by a few seconds
BUNDLE_JOB = "Build the store bundle"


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


def verdict(kind: str, dry_run: bool, word: str, built: bool = True) -> tuple[int, str]:
    """(exit code, what to say) for a run that ended green and printed `word` last. `built` is
    whether the bundle job itself succeeded (a dry-run build prints no result line to go by)."""
    if kind == "build" and dry_run:
        if built:
            return 0, "Built and judged on GitHub. Nothing was signed and nothing was sent."
        return 1, "UNVERIFIED: the run is green but its bundle job did not succeed. Read the run before believing it."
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
    if word.startswith("COMMITTED") and "NOT sent for review" in word:
        return 2, "Play holds it but has not been asked to review it. Owed: Play Console ▸ Publishing overview ▸ Send for review."
    if word.startswith("COMMITTED"):
        return 0, "The listing on Play is this tree's."
    return 1, "UNVERIFIED: the run is green but did not say COMMITTED. Read the run before believing it."


def origin_tags(run) -> list[str]:
    _, listed = run(["git", "ls-remote", "--tags", "--refs", "origin", "android-*"])
    return [line.split("refs/tags/")[-1] for line in listed.splitlines() if "refs/tags/" in line]


def runs_in_flight(run) -> list[str]:
    busy = []
    for status in IN_FLIGHT:
        _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--status", status, "--json", "databaseId,headBranch,status"])
        busy += [row["headBranch"] for row in json.loads(out or "[]")]
    return busy


def newest_run(run) -> int:
    """The highest run number the workflow has, asked BEFORE the tag exists: this tag's run is newer."""
    _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--limit", "5", "--json", "databaseId"])
    return max([int(row["databaseId"]) for row in json.loads(out or "[]")] or [0])


def find_run(run, tag: str, head: str, after: int, wait) -> int | None:
    """This tag's own run: named for the tag, at this commit, and started after the push. A reused
    tag name, or the same name on another commit, has runs of its own that must not be read as this one."""
    for attempt in range(FIND_TRIES):
        _, out = run(["gh", "run", "list", "--workflow", WORKFLOW, "--limit", "5", "--json", "databaseId,headBranch,headSha"])
        for row in json.loads(out or "[]"):
            if row["headBranch"] == tag and row.get("headSha") == head and int(row["databaseId"]) > after:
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


def follow(run, say, wait, kind: str, dry_run: bool, tag: str, head: str, after: int) -> int:
    """From a tag that is on origin to the run's last word. Anything raised in here is caught by
    main(), which says the tag is out: nothing in here may leave that unsaid."""
    number = find_run(run, tag, head, after, wait)
    if number is None:
        say("Lost sight of it: no run for %s at %s appeared in %d minutes." % (tag, head[:8], FIND_TRIES * FIND_EVERY // 60))
        return 3
    say("Run %d. Watching (a build takes about 15 minutes, a listing under one)…" % number)
    run(["gh", "run", "watch", str(number), "--interval", "15"], check=False)
    _, viewed = run(["gh", "run", "view", str(number), "--json", "status,conclusion,jobs"])
    view = json.loads(viewed)
    if view.get("status") != "completed":
        say("Run %d is still running (the watch came back early). Watch it again: `gh run watch %d`." % (number, number))
        return 3
    if view.get("conclusion") != "success":
        say("FAILED: run %d ended %s." % (number, view.get("conclusion")))
        for job in view.get("jobs", []):
            if job.get("conclusion") == "failure":
                steps = [step["name"] for step in job.get("steps", []) if step.get("conclusion") == "failure"]
                say("  %s: %s" % (job["name"], ", ".join(steps) or "(no step named)"))
        say("Read it: `gh run view %d --log-failed`. When the cause is fixed outside the tree (an identity, a "
            "permission), `gh run rerun %d --failed` runs only the failed job again: the bundle is kept 14 days "
            "and the build number is not used up. app/docs/PLAY.md, \"When a run is refused\"." % (number, number))
        say("%s is spent: never push it again. When the cause is in the tree, commit the fix and run this "
            "command again, which cuts the next number." % tag)
        return 1
    word = ""
    for attempt in range(LOG_TRIES):
        _, log = run(["gh", "run", "view", str(number), "--log"], check=False)
        word = last_word(log)
        if word or (kind == "build" and dry_run):
            break
        if attempt + 1 < LOG_TRIES:
            wait(10)
    built = any(job.get("name", "").startswith(BUNDLE_JOB) and job.get("conclusion") == "success" for job in view.get("jobs", []))
    code, meaning = verdict(kind, dry_run, word, built)
    if word:
        say(word)
    say(meaning)
    return code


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
        say("Stopped: uncommitted or untracked files. A tag carries only what is committed, so these would not go "
            "(a file git ignores is not listed here, and would not go either):")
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

    after = newest_run(run)
    run(["git", "tag", "-a", tag, "-m", tag])
    push_failed, out = run(["git", "push", "origin", tag], check=False)
    # Ask origin whatever the push said: GitHub has printed a refusal for a tag it went on to create,
    # and a tag wrongly called refused is cut again, which delivers the same commit twice.
    asked, peeled = 1, ""
    for attempt in range(3):
        asked, peeled = run(["git", "ls-remote", "origin", "refs/tags/%s^{}" % tag], check=False)
        if not asked:
            break
        wait(5)
    if asked:  # origin could not be asked at all: the tag may be out, and nobody here knows
        say("Lost sight of it: could not ask origin whether it holds %s (%s)." % (tag, peeled.strip().splitlines()[-1] if peeled.strip() else "no answer"))
        say("%s MAY be on origin, and if it is its run delivers by itself: do not cut another tag for this commit "
            "until `git ls-remote origin 'refs/tags/%s^{}'` answers. Empty means it is not there; then "
            "`git tag -d %s` and run this again." % (tag, tag, tag))
        return 3
    if not peeled.startswith(head):
        if push_failed:
            say("Stopped: origin refused the tag, and does not hold it (only an admin may push an android-* tag):")
            say(out.rstrip())
            run(["git", "tag", "-d", tag], check=False)
        else:
            say("Stopped: after the push, origin does not hold %s at %s. Look before pushing anything else: "
                "`git ls-remote --tags origin '%s*'`." % (tag, head[:8], tag))
        return 1
    if push_failed:
        say("The push printed a refusal, but origin holds %s at %s: carrying on." % (tag, head[:8]))
    say("Pushed. Waiting for its run to start…")

    # 3 and 4. the run, and its last word. The tag is out: whatever happens now, say so.
    try:
        code = follow(run, say, wait, kind, dry_run, tag, head, after)
    except BaseException as problem:  # noqa: BLE001 - gh failing, the network, or Ctrl-C must not hide that the tag is out
        say("Lost sight of it: %s" % (problem if str(problem) else type(problem).__name__))
        code = 3
    if code == 3:
        say("%s IS on origin, and its run delivers by itself: do not cut another tag for this commit. "
            "See how it ended with `tools/play/ship.py last`." % tag)
    return code


if __name__ == "__main__":
    sys.exit(main())
