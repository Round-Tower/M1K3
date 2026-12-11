"""ship.py over a stand-in for git and gh: what it refuses, what it pushes, how it reads a run.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.7, Prior: none (new file). The stand-in
answers with the shapes `git` and `gh` printed on 2026-12-11 (runs 48774144530 and 48814908877).
"""
import json

import pytest
import ship

HEAD = "07def0c49533b0cef21e57715a50ec1028a631b6"
GRADLE = 'defaultConfig {\n    val m1k3Version = "1.2.1"\n}\n'


class Shell:
    """Answers the commands ship.py runs, and remembers them. `runs` is what `gh run list` gives,
    one answer a call (the last repeats); `view` is what `gh run view --json` gives."""

    def __init__(self, dirty="", tags=("android-1.2.1-3", "android-listing-4-dryrun"), busy=(), runs=None, view=None,
                 log="", remote_tag=HEAD, push_fails=False, created_anyway=False, before=((5),), gh_breaks_after_push=False,
                 logs=None):
        self.created_anyway, self.before, self.gh_breaks_after_push = created_anyway, list(before), gh_breaks_after_push
        self.logs = list(logs) if logs is not None else None
        self.interrupt_watch = False
        self.ls_remote_fails = False
        self.calls = []
        self.dirty, self.tags, self.busy = dirty, list(tags), list(busy)
        self.runs = list(runs) if runs is not None else None
        self.view = view or {"status": "completed", "conclusion": "success", "jobs": [
            {"name": "Build the store bundle (no secrets)", "conclusion": "success", "steps": []}]}
        self.log, self.remote_tag, self.push_fails = log, remote_tag, push_fails
        self.pushed = []

    def __call__(self, command, check=True):
        self.calls.append(command)
        text = " ".join(command)
        if text == "git status --porcelain":
            return 0, self.dirty
        if text == "git rev-parse HEAD":
            return 0, HEAD + "\n"
        if text == "git log -1 --format=%s":
            return 0, "Android: the recorder keeps going with the screen off\n"
        if text.startswith("git ls-remote --tags --refs origin android-*"):
            return 0, "".join("%040d\trefs/tags/%s\n" % (n, tag) for n, tag in enumerate(self.tags + self.pushed))
        if text.startswith("git tag -a "):
            return 0, ""
        if text.startswith("git push origin "):
            if self.push_fails:
                if self.created_anyway:
                    self.pushed.append(command[-1])
                return 1, "remote: error: GH013: Repository rule violations found\n ! [remote rejected] (creations being restricted)\n"
            self.pushed.append(command[-1])
            return 0, " * [new tag]\n"
        if text.startswith("git ls-remote origin refs/tags/") and self.ls_remote_fails:
            return 128, "fatal: unable to access 'https://github.com/': Could not resolve host: github.com\n"
        if text.startswith("git ls-remote origin refs/tags/"):
            # As git answers for an ANNOTATED tag: the plain name is the tag object, and only the
            # peeled name (^{}) is the commit it points at.
            name = command[-1].removeprefix("refs/tags/")
            tag = name.removesuffix("^{}")
            if tag not in self.pushed:
                return 0, ""
            return 0, "%s\t%s\n" % (self.remote_tag if name.endswith("^{}") else "e" * 40, command[-1])
        if text.startswith("git tag -d "):
            return 0, ""
        if command[:3] == ["gh", "run", "list"] and "--status" in command:
            status = command[command.index("--status") + 1]
            return 0, json.dumps([{"databaseId": 7, "headBranch": tag, "status": status} for tag, s in self.busy if s == status])
        if command[:3] == ["gh", "run", "list"] and command[-1] == "databaseId":
            return 0, json.dumps([{"databaseId": n} for n in self.before])
        if self.gh_breaks_after_push and self.pushed and command[0] == "gh":
            if check:
                raise SystemExit("error: `gh` failed:\nHTTP 502")
            return 1, "HTTP 502"
        if command[:3] == ["gh", "run", "list"]:
            answer = self.runs[0] if len(self.runs) == 1 else self.runs.pop(0)
            return 0, json.dumps(answer)
        if command[:3] == ["gh", "run", "watch"]:
            if self.interrupt_watch:
                raise KeyboardInterrupt
            return 0, ""
        if command[:3] == ["gh", "run", "view"] and "--json" in command:
            return 0, json.dumps(self.view)
        if command[:3] == ["gh", "run", "view"] and "--log" in command:
            if self.logs is not None:
                return 0, self.logs[0] if len(self.logs) == 1 else self.logs.pop(0)
            return 0, self.log
        raise AssertionError("unexpected command: %s" % text)

    def ran(self, start):
        return [c for c in self.calls if " ".join(c).startswith(start)]


def log_line(job, step, text):
    return "%s\t%s\t2026-12-11T15:00:18.8031753Z %s\n" % (job, step, text)


def ship_it(shell, *args, gradle=GRADLE, problems=()):
    out = []
    code = ship.main(list(args), run=shell, gradle_text=lambda: gradle, listing_problems=lambda: list(problems),
                     say=out.append, wait=lambda seconds: None)
    return code, "\n".join(out)


# --- what it will not start ---------------------------------------------------------------------


@pytest.mark.parametrize("dirty", [" M app/store/play/listing/en-US.md\n", "?? app/store/play/pictures/phone/en-US/08-new.png\n"])
def test_uncommitted_or_untracked_work_stops_it_because_a_tag_carries_only_what_is_committed(dirty):
    shell = Shell(dirty=dirty)
    code, out = ship_it(shell, "listing", "--yes")
    assert code == 1 and "uncommitted or untracked" in out and dirty[3:].strip() in out
    assert not shell.ran("git tag") and not shell.ran("git push")


@pytest.mark.parametrize("status", ["in_progress", "queued", "waiting", "pending", "requested"])
def test_a_run_still_going_stops_it_because_runs_share_one_queue(status):
    shell = Shell(busy=[("android-1.2.1-3", status)])
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "android-1.2.1-3" in out and "still running" in out
    assert not shell.ran("git tag")


def test_a_listing_with_a_problem_is_never_tagged():
    shell = Shell()
    code, out = ship_it(shell, "listing", "--yes", problems=["en-US title: 31 of 30"])
    assert code == 1 and "en-US title: 31 of 30" in out
    assert not shell.ran("git tag")


def test_a_build_does_not_wait_on_the_listings_problems():
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  log=log_line("Sign and send to the internal track", "Send it", "LANDED completed: 1.2.1 (4) (versionCode 10201004) on the internal track."))
    code, _ = ship_it(shell, "build", "--yes", problems=["en-US title: 31 of 30"])
    assert code == 0


def test_without_yes_it_only_says_what_it_would_do():
    shell = Shell()
    code, out = ship_it(shell, "build")
    assert code == 0
    assert "android-1.2.1-4" in out and HEAD[:8] in out and "the recorder keeps going" in out
    assert "--yes" in out
    assert not shell.ran("git tag") and not shell.ran("git push")


# --- what it pushes -----------------------------------------------------------------------------


def test_a_build_is_the_next_tag_for_the_trees_version_at_head():
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  log=log_line("Sign and send to the internal track", "Send it", "LANDED completed: 1.2.1 (4) (versionCode 10201004) on the internal track."))
    code, out = ship_it(shell, "build", "--yes")
    assert code == 0
    assert shell.ran("git tag -a") == [["git", "tag", "-a", "android-1.2.1-4", "-m", "android-1.2.1-4"]]
    assert shell.pushed == ["android-1.2.1-4"]
    assert "LANDED completed: 1.2.1 (4)" in out


def test_a_dry_run_build_and_a_listing_take_their_own_tag_shapes():
    runs = [[{"databaseId": 9, "headBranch": "android-1.2.1-4-dryrun", "headSha": HEAD}]]
    shell = Shell(runs=runs)
    assert ship_it(shell, "build", "--dry-run", "--yes")[0] == 0
    assert shell.pushed == ["android-1.2.1-4-dryrun"]

    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-listing-5", "headSha": HEAD}]],
                  log=log_line("Send the listing's words and pictures", "Commit them (a real tag only)", "COMMITTED: Play holds these words and pictures now."))
    code, out = ship_it(shell, "listing", "--yes")
    assert code == 0 and shell.pushed == ["android-listing-5"] and "COMMITTED" in out


def test_a_refused_push_takes_the_local_tag_away_again():
    shell = Shell(push_fails=True)
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "GH013" in out
    assert shell.ran("git tag -d") == [["git", "tag", "-d", "android-1.2.1-4"]]


def test_a_printed_refusal_for_a_tag_origin_went_on_to_create_is_not_a_refusal():
    """Seen on 2026-12-11: "Cannot create ref due to creations being restricted", and the tag was
    there. Calling that a refusal invites a second tag, and so a second delivery of one commit."""
    shell = Shell(push_fails=True, created_anyway=True,
                  runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  log=log_line("Sign and send to the internal track", "Send it", "LANDED completed: 1.2.1 (4) (versionCode 10201004) on the internal track."))
    code, out = ship_it(shell, "build", "--yes")
    assert code == 0 and "LANDED completed" in out
    assert not shell.ran("git tag -d")


def test_once_the_tag_is_out_every_way_of_stopping_says_so():
    shell = Shell(gh_breaks_after_push=True)
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3
    assert "android-1.2.1-4 IS on origin" in out and "do not cut another tag" in out and "ship.py last" in out


def test_a_tag_that_is_not_on_origin_at_head_afterwards_is_an_error():
    """GitHub printed "Cannot create ref" on 2026-12-11 and created it all the same: ask origin."""
    shell = Shell(remote_tag="1" * 40)
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "origin" in out and "android-1.2.1-4" in out


# --- how it reads the run -----------------------------------------------------------------------


def test_it_waits_for_the_tags_own_run_to_appear():
    shell = Shell(runs=[[], [{"databaseId": 3, "headBranch": "android-1.2.1-3", "headSha": HEAD}],
                        [{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  log=log_line("Sign and send to the internal track", "Send it", "LANDED completed: 1.2.1 (4) (versionCode 10201004) on the internal track."))
    code, _ = ship_it(shell, "build", "--yes")
    assert code == 0
    assert shell.ran("gh run watch") and shell.ran("gh run watch")[0][3] == "9"


def test_an_older_run_of_the_same_tag_name_or_another_commit_is_never_taken_for_this_one():
    stale = {"databaseId": 4, "headBranch": "android-1.2.1-4", "headSha": HEAD}            # before the push: a reused name
    elsewhere = {"databaseId": 8, "headBranch": "android-1.2.1-4", "headSha": "1" * 40}    # another commit
    shell = Shell(runs=[[stale, elsewhere]])
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3 and "no run" in out
    assert not shell.ran("gh run watch")


def test_no_run_for_the_tag_is_said_without_inviting_a_second_tag():
    shell = Shell(runs=[[]])
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3 and "no run" in out and "android-1.2.1-4 IS on origin" in out
    assert "ship.py last" in out


def test_a_watch_that_came_back_early_is_not_called_a_failed_run():
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  view={"status": "in_progress", "conclusion": None, "jobs": []})
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3 and "still running" in out and "gh run watch 9" in out and "FAILED" not in out


def test_a_log_that_is_not_ready_yet_is_asked_for_again():
    landed = log_line("Sign and send to the internal track", "Send it", "LANDED completed: 1.2.1 (4) (versionCode 10201004) on the internal track.")
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]], logs=["", "", landed])
    code, out = ship_it(shell, "build", "--yes")
    assert code == 0 and "LANDED completed" in out


def test_a_dry_run_whose_bundle_job_did_not_succeed_is_not_called_built():
    view = {"status": "completed", "conclusion": "success", "jobs": [{"name": "Build the store bundle (no secrets)", "conclusion": "skipped", "steps": []}]}
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4-dryrun", "headSha": HEAD}]], view=view)
    code, out = ship_it(shell, "build", "--dry-run", "--yes")
    assert code == 1 and "UNVERIFIED" in out


def test_a_draft_is_not_a_delivery():
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]],
                  log=log_line("Sign and send to the internal track", "Send it", "LANDED draft: 1.2.1 (4) (versionCode 10201004) on the internal track."))
    code, out = ship_it(shell, "build", "--yes")
    assert code == 2 and "roll" in out and "LANDED draft" in out


def test_a_green_run_with_no_landed_line_is_not_called_a_delivery():
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]], log="")
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "UNVERIFIED" in out


def test_a_failed_run_names_the_step_and_how_to_run_only_that_job_again():
    view = {"status": "completed", "conclusion": "failure", "jobs": [
        {"name": "Build the store bundle (no secrets)", "conclusion": "success", "steps": []},
        {"name": "Sign and send to the internal track", "conclusion": "failure",
         "steps": [{"name": "Run google-github-actions/auth", "conclusion": "failure"}]}]}
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]], view=view)
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1
    assert "Sign and send to the internal track" in out and "google-github-actions/auth" in out
    assert "gh run rerun 9 --failed" in out


@pytest.mark.parametrize("line,dry,ok", [
    ("VALIDATED by Play and thrown away: nothing changed on the listing.", True, True),
    ("Play already holds these words and pictures: nothing sent.", True, True),
    ("Play already holds these words and pictures: nothing sent.", False, True),
    ("COMMITTED: Play holds these words and pictures now.", False, True),
    ("VALIDATED by Play and thrown away: nothing changed on the listing.", False, False),
])
def test_a_listing_run_is_read_by_its_last_word(line, dry, ok):
    tag = "android-listing-5" + ("-dryrun" if dry else "")
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": tag, "headSha": HEAD}]],
                  log=log_line("Send the listing's words and pictures", "Play judges them", line))
    args = ["listing", "--yes"] + (["--dry-run"] if dry else [])
    code, out = ship_it(shell, *args)
    assert (code == 0) is ok
    assert line in out


def test_last_lists_recent_runs_with_the_line_each_ended_on():
    class Recent(Shell):
        def __call__(self, command, check=True):
            if command[:3] == ["gh", "run", "list"]:
                return 0, json.dumps([
                    {"databaseId": 2, "headBranch": "android-listing-3", "status": "completed", "conclusion": "success", "createdAt": "2026-12-11T15:33:00Z"},
                    {"databaseId": 1, "headBranch": "android-1.2.1-1-dryrun", "status": "completed", "conclusion": "success", "createdAt": "2026-12-09T23:35:00Z"},
                    {"databaseId": 0, "headBranch": "android-1.2.1-2", "status": "completed", "conclusion": "failure", "createdAt": "2026-12-09T20:00:00Z"}])
            if command[:3] == ["gh", "run", "view"] and command[3] == "2":
                return 0, log_line("Send the listing's words and pictures", "Commit them", "\ufeffCOMMITTED: Play holds these words and pictures now.")
            if command[:3] == ["gh", "run", "view"]:
                return 0, ""
            raise AssertionError(command)

    code, out = ship_it(Recent(), "last")
    lines = out.splitlines()
    assert code == 0 and len(lines) == 3
    assert "android-listing-3" in lines[0] and "COMMITTED" in lines[0]
    assert "built and judged, nothing sent" in lines[1]
    assert "failure" in lines[2]


def test_a_listing_committed_but_held_back_from_review_owes_a_tap_like_a_draft_does():
    line = "COMMITTED, and NOT sent for review: press 'Send for review' in the Play Console's Publishing overview."
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-listing-5", "headSha": HEAD}]],
                  log=log_line("Send the listing's words and pictures", "Commit them", line))
    code, out = ship_it(shell, "listing", "--yes")
    assert code == 2 and "Send for review" in out


def test_only_a_line_that_starts_with_the_word_counts():
    quoted = log_line("Sign and send", "Send it", "\x1b[36;1mgrep '^LANDED' upload.log >> \"$GITHUB_STEP_SUMMARY\"\x1b[0m")
    warned = log_line("Sign and send", "A draft", "##[warning]Build 4 is a DRAFT: LANDED draft is not a delivery")
    assert ship.last_word(quoted + warned) == ""


def test_ctrl_c_during_the_watch_still_says_the_tag_is_out():
    """The watch is fifteen minutes long: Ctrl-C is the likeliest way anyone leaves it."""
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]])
    shell.interrupt_watch = True
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3
    assert "android-1.2.1-4 IS on origin" in out and "do not cut another tag" in out


@pytest.mark.parametrize("push_fails", [False, True])
def test_when_origin_cannot_be_asked_the_tag_is_not_called_absent(push_fails):
    """A push that went through (or printed a refusal and went through) followed by a network
    failure: nobody knows whether the tag is out, so the local tag stays and nothing says "refused"."""
    shell = Shell(push_fails=push_fails, created_anyway=push_fails)
    shell.ls_remote_fails = True
    code, out = ship_it(shell, "build", "--yes")
    assert code == 3
    assert "could not ask origin" in out and "git ls-remote origin" in out and "do not cut another tag" in out
    assert not shell.ran("git tag -d")
    assert "refused the tag" not in out


def test_a_failed_run_says_the_tag_is_spent_not_to_be_pushed_again():
    view = {"status": "completed", "conclusion": "failure", "jobs": [
        {"name": "The tool's tests and the tag", "conclusion": "failure", "steps": [{"name": "The Play tool's own tests", "conclusion": "failure"}]}]}
    shell = Shell(runs=[[{"databaseId": 9, "headBranch": "android-1.2.1-4", "headSha": HEAD}]], view=view)
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "android-1.2.1-4 is spent" in out
