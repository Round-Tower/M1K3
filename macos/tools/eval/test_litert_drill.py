"""The drill's judgements, without a download: each must be able to fail. Signed: Kev + Claude Code, 2026-12-24."""
import subprocess
from pathlib import Path

import litert_drill as d
import pytest


def test_nettop_rows_are_summed_and_the_header_is_not_a_row():
    assert d.parse_nettop(",bytes_in,bytes_out,\nswift.1,100,20,\nhelper.2,5,1,\n") == (105, 21)
    assert d.parse_nettop(",bytes_in,bytes_out,\n") == (0, 0)


def test_a_meter_that_said_nothing_is_not_zero_bytes():
    for broken in ("", "nettop: illegal option\n"):
        with pytest.raises(RuntimeError):
            d.parse_nettop(broken)


def test_the_skip_is_read_from_the_downloaders_log_for_both_repos():
    skip = "useLatest=false and {} already verified locally (localMB=30) — skipping network\n"
    both = "".join(skip.format(repo) for repo in d.LOADED_REPOS)
    assert d.skipped_network(both)
    assert not d.skipped_network(skip.format(d.LOADED_REPOS[0])), "one repo of two"
    assert not d.skipped_network(both + "snapshot start: litert-community/x"), "it asked the Hub as well"


def test_the_scratch_folder_is_never_a_real_store(tmp_path):
    assert d.scratch(tmp_path) == tmp_path.resolve()
    for real in ("Library/Application Support", "Library/Containers/app.m1k3/Data", "Library/Caches/x"):
        with pytest.raises(SystemExit):
            d.scratch(Path.home() / real)
    (tmp_path / "something").write_text("not the drill's")
    with pytest.raises(SystemExit):
        d.scratch(tmp_path)


HALF = d.BYTES // 2


def test_the_first_real_resume_passes():
    assert d.resumed(1_457_717_248, 914_527_227, 1_458_765_824)


def test_a_restart_from_zero_is_not_a_resume():
    assert not d.resumed(0, d.BYTES, HALF)
    assert not d.resumed(HALF, d.BYTES, HALF), "it said it resumed, and fetched the whole file anyway"


def test_traffic_that_was_never_seen_is_not_a_resume():
    assert not d.resumed(HALF, 0, HALF)


def test_the_offset_is_read_from_the_downloaders_own_line():
    line = f"[app.m1k3:model-download] {d.FILE} resuming at offset=1457717248 of 2481831936 If-Range=strong ETag"
    assert d.resume_offset(line) == 1_457_717_248
    assert d.resume_offset(f"{d.FILE} starting at offset=0 of 2481831936") == 0


def test_a_filter_that_matched_nothing_did_not_pass():
    assert not d.passed("Test run with 0 tests in 0 suites passed after 0.001 seconds.")
    assert not d.passed("Test run with 1 test in 1 suite failed after 2 seconds with 1 issue.")
    assert d.passed("Test run with 1 test in 1 suite passed after 2 seconds.")


def test_only_the_offline_steps_are_sandboxed():
    assert d.step_command(True, "load")[:3] == ["sandbox-exec", "-p", d.NO_NETWORK]
    assert d.step_command(False, "load")[0] == "swift"


def test_a_kill_takes_a_grandchild_in_its_own_process_group_too():
    # As `swift test` starts its testing helper: a parent, and a child that left the group.
    nested = "import subprocess,sys;p=subprocess.Popen(['sleep','60'],start_new_session=True);print(p.pid,flush=True);p.wait()"
    child = subprocess.Popen(["python3", "-c", nested], stdout=subprocess.PIPE, text=True)
    grandchild = int(child.stdout.readline())
    assert d.alive(grandchild)
    d.kill_tree(child)
    assert not d.alive(grandchild)
