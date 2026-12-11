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
                 log="", remote_tag=HEAD, push_fails=False):
        self.calls = []
        self.dirty, self.tags, self.busy = dirty, list(tags), list(busy)
        self.runs = list(runs) if runs is not None else None
        self.view = view or {"status": "completed", "conclusion": "success", "jobs": []}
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
                return 1, "remote: error: GH013: Repository rule violations found\n"
            self.pushed.append(command[-1])
            return 0, " * [new tag]\n"
        if text.startswith("git ls-remote origin refs/tags/"):
            tag = command[-1].removeprefix("refs/tags/").removesuffix("^{}")
            return 0, ("%s\trefs/tags/%s^{}\n" % (self.remote_tag, tag)) if tag in self.pushed else ""
        if text.startswith("git tag -d "):
            return 0, ""
        if command[:3] == ["gh", "run", "list"] and "--status" in command:
            status = command[command.index("--status") + 1]
            return 0, json.dumps([{"databaseId": 7, "headBranch": tag, "status": status} for tag, s in self.busy if s == status])
        if command[:3] == ["gh", "run", "list"]:
            answer = self.runs[0] if len(self.runs) == 1 else self.runs.pop(0)
            return 0, json.dumps(answer)
        if command[:3] == ["gh", "run", "watch"]:
            return 0, ""
        if command[:3] == ["gh", "run", "view"] and "--json" in command:
            return 0, json.dumps(self.view)
        if command[:3] == ["gh", "run", "view"] and "--log" in command:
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


def test_uncommitted_work_stops_it_because_a_tag_carries_only_what_is_committed():
    shell = Shell(dirty=" M app/store/play/listing/en-US.md\n")
    code, out = ship_it(shell, "listing", "--yes")
    assert code == 1 and "uncommitted" in out and "en-US.md" in out
    assert not shell.ran("git tag") and not shell.ran("git push")


def test_a_run_still_going_stops_it_because_runs_share_one_queue():
    shell = Shell(busy=[("android-1.2.1-3", "in_progress")])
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


def test_no_run_for_the_tag_is_said_with_what_to_look_at():
    shell = Shell(runs=[[]])
    code, out = ship_it(shell, "build", "--yes")
    assert code == 1 and "no run started" in out and "android-1.2.1-4" in out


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
    ("COMMITTED, and NOT sent for review: press 'Send for review' in the Play Console's Publishing overview.", False, True),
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
