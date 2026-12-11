"""setup.zsh's `cloud` step, run against stand-in `gcloud` and `gh` commands: what it would send.

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.7, Prior: none (new file).
  Written after the first real tag (android-1.2.1-3) built and was refused at Google's door:
  the step had never been run before Kev ran it, and it wrote two wrong strings. The stand-ins
  record arguments; they prove what the script asks for, not that Google accepts it. The proof
  of that is a deploy job that gets its token.

Review: Kev + claude-fable-5.2, 2026-12-11 (the pre-push review) — the stand-in gh now answers
  with a spelling that is not the script's own constant, so only asking GitHub passes; a subject
  of this repo for another environment must survive the clean-up; the scan sees `$1:e` too.
  The tests that run the script need zsh. CI's guards job is Linux and may have none: there
  they are skipped and only the scan runs. They run on the Mac, where the script itself runs.
Review: Kev + claude-fable-5.2, 2026-12-11 (the follow-ups to #973's review) — two members the
  clean-up must tell apart are in the fixture now: a sibling repo's subject, whose name only
  BEGINS with this repo's (removed: the trailing colon is what separates them), and a subject of
  another pool (kept). And with no zsh the script's tests are skipped only on a person's
  machine: under CI they fail, because the workflow installs zsh and a skip there would read
  as a pass. Still not covered: the stand-in get-iam-policy ignores --flatten, --filter and
  --format, so gcloud's real output shape is pinned only by the 12-11 run.
"""

from __future__ import annotations

import os
import re
import shutil
import subprocess
import textwrap
from pathlib import Path

import pytest

HERE = Path(__file__).resolve().parent
SETUP = HERE / "setup.zsh"
ZSH = shutil.which("zsh")
needs_zsh = pytest.mark.skipif(
    ZSH is None and not os.environ.get("CI"),
    reason="setup.zsh is a zsh script; this machine has no zsh",
)

# Not the spelling in setup.zsh (REPO): only asking GitHub can produce this one.
REPO_AS_GITHUB_SPELLS_IT = "Round-Tower/M1K3-as-GitHub-spells-it"
REPO_ID = "1287493384"
NUMBER = "424242"
POOL_SUBJECTS = f"principal://iam.googleapis.com/projects/{NUMBER}/locations/global/workloadIdentityPools/github-play/subject/"
WANTED_MEMBER = (
    POOL_SUBJECTS + f"repo:{REPO_AS_GITHUB_SPELLS_IT}:environment:play-internal"
)
WANTED_CONDITION = (
    f"assertion.repository == '{REPO_AS_GITHUB_SPELLS_IT}' && assertion.repository_id == '{REPO_ID}'"
    " && assertion.ref.startsWith('refs/tags/android-') && assertion.environment == 'play-internal'"
)

GH = """\
#!/bin/sh
# gh api repos/<repo> --jq .id | .full_name
case "$*" in
  *".full_name"*) echo "$FULL_NAME" ;;
  *".id"*) echo "1287493384" ;;
  *) echo "unexpected gh call: $*" >&2; exit 1 ;;
esac
"""

GCLOUD = """\
#!/bin/sh
# Every call is recorded, one line each, arguments joined by a tab. The provider's condition is
# kept in a file, so a provider that has just been made or corrected reads back as it was written.
( IFS="$(printf '\\t')"; printf '%s\\n' "$*" ) >> "$CALLS"
case "$*" in
  *"projects describe"*"projectNumber"*) echo "$NUMBER" ;;
  *"providers describe"*)
    [ -s "$CONDITION" ] || exit 1
    case "$*" in *attributeCondition*) cat "$CONDITION" ;; esac ;;
  *"create-oidc"*|*"update-oidc"*)
    while [ $# -gt 1 ]; do
      [ "$1" = "--attribute-condition" ] && printf '%s\\n' "$2" > "$CONDITION"
      shift
    done ;;
  *"get-iam-policy"*) printf '%s' "$MEMBERS" ;;
esac
exit 0
"""


def run_cloud(
    tmp_path: Path, provider_condition: str = "", members: tuple[str, ...] = ()
) -> tuple[list[list[str]], str]:
    """Runs `setup.zsh cloud` with the stand-ins first on PATH. Returns gcloud's calls and the script's output."""
    bin_dir = tmp_path / "bin"
    bin_dir.mkdir()
    for name, body in (("gh", GH), ("gcloud", GCLOUD)):
        path = bin_dir / name
        path.write_text(textwrap.dedent(body))
        path.chmod(0o755)
    calls = tmp_path / "calls"
    calls.touch()
    condition = tmp_path / "condition"
    condition.write_text(provider_condition + "\n" if provider_condition else "")
    env = dict(
        os.environ,
        PATH=f"{bin_dir}{os.pathsep}{os.environ['PATH']}",
        CALLS=str(calls),
        NUMBER=NUMBER,
        FULL_NAME=REPO_AS_GITHUB_SPELLS_IT,
        CONDITION=str(condition),
        MEMBERS="".join(m + "\n" for m in members),
    )
    assert ZSH is not None
    done = subprocess.run(
        [ZSH, str(SETUP), "cloud"],
        env=env,
        capture_output=True,
        text=True,
        timeout=60,
        check=False,
    )
    assert done.returncode == 0, done.stderr
    return [line.split("\t") for line in calls.read_text().splitlines()], done.stdout


def value_after(call: list[str], flag: str) -> str:
    return call[call.index(flag) + 1]


def calls_with(calls: list[list[str]], *words: str) -> list[list[str]]:
    return [c for c in calls if all(w in c for w in words)]


@needs_zsh
def test_the_account_is_lent_to_this_repos_environment_spelled_as_github_spells_it(
    tmp_path,
):
    # The first run wrote ".../subject/repo:nvironment:play-internal": zsh read `$REPO:e` as a
    # modifier (the extension of the repo's name, which is nothing) and kept "nvironment".
    calls, _ = run_cloud(tmp_path)
    (bound,) = calls_with(calls, "add-iam-policy-binding")
    assert value_after(bound, "--member") == WANTED_MEMBER
    assert value_after(bound, "--role") == "roles/iam.workloadIdentityUser"


@needs_zsh
def test_a_new_provider_is_made_with_the_repos_name_in_githubs_own_case(tmp_path):
    # The token carries "Round-Tower/M1K3" and Google compares case for case: a condition that
    # said 'Round-Tower/m1k3' refused every token.
    calls, _ = run_cloud(tmp_path)
    (made,) = calls_with(calls, "create-oidc")
    assert value_after(made, "--attribute-condition") == WANTED_CONDITION
    assert not calls_with(calls, "update-oidc")


@needs_zsh
def test_a_provider_with_another_condition_is_corrected_and_both_are_shown(tmp_path):
    wrong = WANTED_CONDITION.replace(
        REPO_AS_GITHUB_SPELLS_IT, REPO_AS_GITHUB_SPELLS_IT.lower()
    )
    assert wrong != WANTED_CONDITION
    calls, said = run_cloud(tmp_path, provider_condition=wrong)
    (fixed,) = calls_with(calls, "update-oidc")
    assert value_after(fixed, "--attribute-condition") == WANTED_CONDITION
    assert not calls_with(calls, "create-oidc")
    assert wrong in said and WANTED_CONDITION in said


@needs_zsh
def test_a_provider_that_is_already_right_is_left_alone(tmp_path):
    calls, _ = run_cloud(tmp_path, provider_condition=WANTED_CONDITION)
    assert not calls_with(calls, "update-oidc")
    assert not calls_with(calls, "create-oidc")


@needs_zsh
def test_a_wrong_subject_from_this_pool_is_taken_off_the_account_and_nothing_else_is(
    tmp_path,
):
    mangled = POOL_SUBJECTS + "repo:nvironment:play-internal"
    someone_elses = "serviceAccount:other@round-tower-m1k3.iam.gserviceaccount.com"
    # This repo's, for an environment that does not exist yet: not this step's to remove.
    another_track = (
        POOL_SUBJECTS + f"repo:{REPO_AS_GITHUB_SPELLS_IT}:environment:play-closed"
    )
    # A sibling repo whose name only begins with this one's: not this repo's, so it goes.
    a_sibling_repos = (
        POOL_SUBJECTS + f"repo:{REPO_AS_GITHUB_SPELLS_IT}-2:environment:play-internal"
    )
    # Another pool's subject, mangled or not, is not this step's to judge.
    another_pools = POOL_SUBJECTS.replace("/github-play/", "/some-other-pool/") + "repo:nvironment:play-internal"
    calls, said = run_cloud(
        tmp_path,
        provider_condition=WANTED_CONDITION,
        members=(mangled, WANTED_MEMBER, another_track, someone_elses, a_sibling_repos, another_pools),
    )
    removed = [
        value_after(c, "--member")
        for c in calls_with(calls, "remove-iam-policy-binding")
    ]
    assert removed == [mangled, a_sibling_repos]
    assert "repo:nvironment:play-internal" in said


def test_no_variable_is_followed_by_a_colon_and_a_letter():
    # zsh reads "$NAME:e", "$NAME:h", "$NAME:t" … as a modifier, inside double quotes too. This
    # one runs where zsh does not (CI's Linux guards job), so the trap cannot come back unseen.
    found = [
        f"{n}: {line.strip()}"
        for n, line in enumerate(SETUP.read_text().splitlines(), 1)
        if not line.lstrip().startswith("#")
        and re.search(r"\$[A-Za-z0-9_]+:[A-Za-z]", line)
    ]
    assert not found, "write ${NAME}: instead\n" + "\n".join(found)
