#!/usr/bin/env python3
"""Cut a release: tag a green master commit so Xcode Cloud builds it for TestFlight.

  release_tag.py cut [--commit SHA] [--why REASON] [--confirm]   tag + push (dry run without --confirm)
  release_tag.py cut --hotfix hotfix/1.6.2 --why REASON [--confirm]   tag a hotfix branch's head
  release_tag.py list                                             the newest release tags

Why: since 2026-10-17 the Xcode Cloud `Release` workflow starts ONLY on tags beginning with
`release`. It used to start on every push to master, and with several merges a day archiving Mac
and iOS each time, the month's compute hours ran out by the 15th (every later run was cancelled
before a VM started). Master merges are now free; a TestFlight build is a deliberate act.

The tag names the version, the day and the commit: `release-1.1.0-20261017-07b1cabe`. It is cut
only on a commit that is on origin/master and whose GitHub `CI` run concluded success (`--why`
overrides a red or unfinished CI, never "not on master"; `--hotfix` is the one way off master, below). A commit already carrying a release tag
ON ORIGIN is not tagged again (a failed push deletes its local tag). The version is read from
project.yml at the tagged commit; the day is UTC. After a push, `./builds.py wait` (default: the
newest release tag) waits for the build. Cutting a release is Kev's call; the dry run shows
what would be pushed.

Signed: Kev + claude-opus-5-5, 2026-10-17, Confidence 0.85. Prior: none (new file).
Review: Kev + claude-opus-5-5, 2026-10-17 (#637 + review fold) — an unreadable origin is an error, not "no tag"; tests pin cut()'s failed-push cleanup and the dry run; docstring rewrapped.
Review: Kev + claude-opus-5-5, 2026-12-11 (Kev: the quiet Christmas "as a hot fix now", on 1.6.1 plus the fix, not
  master, whose 2.0 work has not had its QA run) — `cut --hotfix <branch>` tags a pushed `hotfix/*` head that is off
  master. "Only merged code ships" still holds: every commit between the nearest release tag and the head is a
  `cherry-pick -x` of a commit on origin/master, or a `chore(release):` bump touching only macos/project.yml, and the
  version must move past the base's. ci.yml runs on no hotfix branch, so a hotfix needs `--why` (Xcode Cloud's Test
  stage still gates the build). Confidence 0.8: the rule is pinned on a real git repo; the first hotfix tag is 1.6.2.
Review: Kev + claude-opus-5-5, 2026-12-11 (pre-push review fold) — the trailer is no longer trusted alone: a pick must
  reproduce master's commit exactly (`git merge-tree` redoes it in memory; a conflict resolved on the branch or a
  hand-added trailer is refused). Merges are refused; a bump may change only MARKETING_VERSION and comments (project.yml
  carries build scripts and package pins); the version must rise, compared as numbers, failing closed; the base is a
  `release-<digit>` tag that origin holds on that commit; a re-run on a tagged head is "already tagged"; an unpushed
  branch says push it. ci.yml runs on hotfix/** too, so `--why` is owed only when that CI is not green. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-12-11 (the first real run, hotfix/1.6.2) — two refusals of a good branch. The bump
  check read `-- macos/project.yml` from macos/tools/asc, an empty diff: pathspecs are `:(top)` now, and a test runs the
  tool from that folder. #979's pick dropped QA_2_0.md, a file 1.6.1 never had, so the redone pick conflicted: a pick
  may now differ from master's only by leaving out files absent from both the commit and its parent, and those are
  printed. Any other difference is still refused. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-12-11 (pre-push review of that fold) — the allowance was wider than it said: a
  left-out file let another conflict settled on the branch through, and a file master ADDED could be dropped. Only
  paths merge-tree itself reports as conflicted may be left out, each a plain delete the release's parent lacks, and
  nothing else may differ. Diffs are plumbing (diff-tree), the version line must be a number, and the tag note records
  what was left out. Confidence 0.85.
"""
from __future__ import annotations

import argparse
import datetime as dt
import functools
import json
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

PREFIX = "release"
# Only the release tags: `--tags` fails the whole fetch on any unrelated local tag that clashes
# with the remote's ("would clobber existing tag", seen on 2026.09.11).
RELEASE_TAGS = f"+refs/tags/{PREFIX}*:refs/tags/{PREFIX}*"
HERE = Path(__file__).resolve().parent
PROJECT_YML = "macos/project.yml"  # read AT the tagged commit, never from this checkout

# --------------------------------------------------------------------------- #
# Pure (unit-pinned)
# --------------------------------------------------------------------------- #


def tag_name(version: str, day: dt.date, sha: str) -> str:
    return f"{PREFIX}-{version}-{day:%Y%m%d}-{sha[:8]}"


def marketing_version(project_yml: str) -> str | None:
    match = re.search(r'MARKETING_VERSION:\s*"?([0-9][0-9A-Za-z.\-]*)"?', project_yml)
    return match.group(1) if match else None


def release_tags_in(ls_remote: str, sha: str) -> list[str]:
    """The release tags in `git ls-remote --tags` output that point at `sha`. An annotated tag's
    own id is not the commit: its `^{}` line is. A lightweight tag has none: its id is the commit."""
    peeled: dict[str, str] = {}
    direct: dict[str, str] = {}
    for line in ls_remote.splitlines():
        oid, _, ref = line.partition("\t")
        name = ref.removeprefix("refs/tags/")
        if name.endswith("^{}"):
            peeled[name[:-3]] = oid
        elif name:
            direct[name] = oid
    return sorted(name for name, oid in direct.items() if peeled.get(name, oid) == sha)


HOTFIX_BRANCH = re.compile(r"hotfix/[0-9A-Za-z][0-9A-Za-z._\-]*")
BASE_MATCH = f"{PREFIX}-[0-9]*"
BUMP_LINE = re.compile(r'^\s*(#.*|MARKETING_VERSION:\s*"?[0-9]+(\.[0-9]+)*"?\s*)?$')
PICKED = re.compile(r"^\(cherry picked from commit ([0-9a-f]{40})\)$", re.MULTILINE)


@dataclass(frozen=True)
class HotfixCommit:
    sha: str
    message: str
    files: tuple[str, ...]
    picked_on_master: bool | None = None  # None: no `-x` trailer
    pick_clean: bool | None = None  # the pick redone in memory gives exactly this commit's tree
    parents: int = 1
    bump_only_version: bool | None = None  # every changed project.yml line is MARKETING_VERSION or a comment
    left_out: tuple[str, ...] = ()  # files master's commit touched that the release never had, left out of the pick


def valid_hotfix_branch(name: str) -> bool:
    return bool(HOTFIX_BRANCH.fullmatch(name)) and ".." not in name


def version_tuple(version: str | None) -> tuple[int, ...] | None:
    if not version or not re.fullmatch(r"[0-9]+(\.[0-9]+)*", version):
        return None
    return tuple(int(p) for p in version.split("."))


def picked_from(message: str) -> str | None:
    """The commit a `git cherry-pick -x` copied, from its trailer (the last one wins)."""
    found = PICKED.findall(message)
    return found[-1] if found else None


def hotfix_problems(base_tag: str | None, commits: list[HotfixCommit], base_version: str | None,
                    version: str | None) -> list[str]:
    """Why this hotfix may not ship; empty when it may. Every commit above the release tag is master's
    own (picked with -x) or a version bump that touches project.yml alone, and the version moves on."""
    if not base_tag:
        return ["no release tag below this commit: a hotfix starts from a shipped release"]
    problems = []
    if not commits:
        problems.append(f"nothing above {base_tag}")
    for c in commits:
        subject = c.message.splitlines()[0] if c.message else ""
        head = f"{c.sha[:8]} {subject}"
        if c.parents != 1:
            problems.append(f"{head}: a merge commit; a hotfix is a straight line of picks")
        elif c.picked_on_master:
            if not c.pick_clean:
                problems.append(f"{head}: its code is not master's (the pick, redone, conflicts or differs: "
                                "a resolution or an edit on the branch was never reviewed)")
        elif subject.startswith("chore(release):"):
            if c.files != (PROJECT_YML,):
                problems.append(f"{head}: a version bump touches {PROJECT_YML} and nothing else")
            elif not c.bump_only_version:
                problems.append(f"{head}: a version bump changes only MARKETING_VERSION (and comments) in {PROJECT_YML}")
        elif c.picked_on_master is False:
            problems.append(f"{head}: picked from a commit that is not on origin/master")
        else:
            problems.append(f"{head}: not a `cherry-pick -x` of a commit on origin/master")
    new, old = version_tuple(version), version_tuple(base_version)
    if new is None or old is None:
        problems.append(f"the version can't be compared ({base_version!r} at {base_tag} → {version!r})")
    elif new <= old:
        problems.append(f"the version {version} does not rise past {base_version} at {base_tag}: bump it (chore(release):)")
    return problems


def plan(on_master: bool, ci: str | None, existing: list[str], why: str | None,
         hotfix: list[str] | None = None) -> tuple[bool, int, str]:
    """(cut it?, exit code, the reason when not). `hotfix` is hotfix_problems' answer for a
    `--hotfix` cut, None otherwise."""
    if existing:
        return False, 0, f"already tagged {', '.join(existing)}: Xcode Cloud built (or is building) it"
    if hotfix:
        return False, 3, "not a clean hotfix: " + "; ".join(hotfix)
    if not on_master and hotfix is None:
        return False, 3, "not on origin/master: only merged code ships (land the PR first)"
    if ci != "success" and not why:
        return False, 4, f"GitHub CI on this commit is {ci or 'missing'}, not success (pass --why to override)"
    return True, 0, ""


# --------------------------------------------------------------------------- #
# git / gh
# --------------------------------------------------------------------------- #


@functools.cache
def _top(here: Path) -> Path:
    out = subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=here, capture_output=True, text=True, check=False)
    return Path(out.stdout.strip()) if out.returncode == 0 and out.stdout.strip() else here


def git(*args: str) -> subprocess.CompletedProcess[str]:
    # From the repository's top: every path here is root-relative, and some plumbing (merge-tree --name-only) prints
    # paths relative to the cwd, which from macos/tools/asc read ../../docs/… (2026-12-11).
    return subprocess.run(["git", *args], cwd=_top(HERE), capture_output=True, text=True, check=False)


def remote_release_tags_at(sha: str) -> list[str] | None:
    """What origin holds, not this clone: a tag whose push failed must not read as shipped.
    None when origin can't be read (an error is not "no tag": that would invite a duplicate cut)."""
    out = git("ls-remote", "--tags", "origin", f"refs/tags/{PREFIX}*")
    if out.returncode != 0:
        print(f"git ls-remote: {out.stderr.strip()}", flush=True)
        return None
    return release_tags_in(out.stdout, sha)


def pick_reproduces(commit: str, source: str) -> tuple[bool, tuple[str, ...]]:
    """Redo `git cherry-pick source` onto commit's parent in memory. Clean when the result is exactly
    commit's tree with no conflict, or when the ONLY conflicts are files master's commit edited that the
    release never had (a modify/delete: #979's QA_2_0.md onto 1.6.1) and the commit leaves exactly those
    out. A file master added, a conflict settled on the branch, an extra or a missing file: refused."""
    redone = git("merge-tree", "--write-tree", "--name-only", "--no-messages", "-z",
                 f"--merge-base={source}^", f"{commit}^", source)
    tree = git("rev-parse", f"{commit}^{{tree}}")
    if redone.returncode not in (0, 1) or tree.returncode != 0:
        return False, ()
    redone_tree, *conflicted = [f for f in redone.stdout.split("\0") if f]
    if redone.returncode == 0 and redone_tree == tree.stdout.strip():
        return True, ()
    if redone.returncode == 0 or not conflicted:
        return False, ()
    # Plumbing, not porcelain: no diff.relative, colour or rename config can change what is read.
    diff = git("diff-tree", "-r", "--no-renames", "--name-status", "-z", redone_tree, tree.stdout.strip())
    fields = [f for f in diff.stdout.split("\0") if f]
    if diff.returncode != 0 or len(fields) % 2:
        return False, ()
    deleted = {path for status, path in zip(fields[::2], fields[1::2]) if status == "D"}
    if len(deleted) * 2 != len(fields) or deleted != set(conflicted):
        return False, ()
    if any(git("cat-file", "-e", f"{commit}^:{path}").returncode == 0 for path in deleted):
        return False, ()
    return True, tuple(sorted(deleted))


def bump_only_version(commit: str) -> bool:
    # Plumbing with a top-level path: the tool runs from macos/tools/asc (a bare path there named nothing,
    # 2026-12-11), and diff-tree reads no diff.relative or colour config.
    diff = git("diff-tree", "-p", "-U0", "--no-color", f"{commit}^", commit, "--", f":(top){PROJECT_YML}")
    if diff.returncode != 0:
        return False
    lines = diff.stdout.splitlines()
    first_hunk = next((i for i, line in enumerate(lines) if line.startswith("@@")), len(lines))
    changed = [line[1:] for line in lines[first_hunk:] if line[:1] in "+-"]
    return bool(changed) and all(BUMP_LINE.match(line) for line in changed)


def left_out_note(commits: list[HotfixCommit]) -> str:
    """The tag note's record of files a hotfix's picks left out, so the provenance stays with the tag."""
    lines = [f"{c.sha[:8]} left out {', '.join(c.left_out)}" for c in commits if c.left_out]
    return ("\n\nLeft out (not in this release):\n" + "\n".join(lines)) if lines else ""


def hotfix_commits(sha: str) -> tuple[str | None, list[HotfixCommit]]:
    """The nearest numbered release tag below `sha` that origin holds on that commit, and every
    commit from it up to `sha`, oldest first. (None, []) when there is no such base."""
    described = git("describe", "--tags", "--abbrev=0", "--match", BASE_MATCH, sha)
    if described.returncode != 0:
        return None, []
    base = described.stdout.strip()
    base_commit = git("rev-parse", f"{base}^{{commit}}").stdout.strip()
    if base not in (remote_release_tags_at(base_commit) or []):
        print(f"base {base} is not on origin at {base_commit[:8]}: a local tag never anchors a hotfix", flush=True)
        return None, []
    listed = git("rev-list", "--reverse", "--parents", f"{base}..{sha}")
    commits = []
    for line in listed.stdout.splitlines():
        c, *parents = line.split()
        message = git("log", "-1", "--format=%B", c).stdout
        files = tuple(f for f in git("diff-tree", "-z", "--no-commit-id", "--name-only", "-r", c).stdout.split("\0") if f)
        source = picked_from(message)
        on_master = None if source is None else git("merge-base", "--is-ancestor", source, "origin/master").returncode == 0
        clean, left_out = pick_reproduces(c, source) if on_master and len(parents) == 1 else (None, ())
        bump = bump_only_version(c) if files == (PROJECT_YML,) and len(parents) == 1 else None
        commits.append(HotfixCommit(sha=c, message=message, files=files, picked_on_master=on_master,
                                    pick_clean=clean, parents=len(parents), bump_only_version=bump,
                                    left_out=left_out))
    return base, commits


def ci_conclusion(sha: str, branch: str = "master") -> str | None:
    # The branch's push run: a ff/rebase merge's PR run shares the sha. A superseded older master
    # commit reads `cancelled` (ci.yml cancels in progress), so cutting one needs --why.
    try:
        out = subprocess.run(
            ["gh", "run", "list", "--commit", sha, "--workflow", "ci.yml", "--event", "push",
             "--branch", branch, "--json", "status,conclusion", "--limit", "1"],
            cwd=HERE, capture_output=True, text=True, check=False,
        )
    except FileNotFoundError:
        print("gh is not installed: CI can't be read", flush=True)
        return None
    if out.returncode != 0:
        print(f"gh: {out.stderr.strip()}", flush=True)
        return None
    try:
        runs = json.loads(out.stdout or "[]")
    except json.JSONDecodeError:
        return None
    if not runs:
        return None
    run = runs[0]
    return run.get("conclusion") or run.get("status")


def cut(commit: str | None, why: str | None, confirm: bool, hotfix: str | None = None) -> int:
    if hotfix is not None:
        if not valid_hotfix_branch(hotfix):
            print(f"not a hotfix branch name: {hotfix} (hotfix/<version>)", flush=True)
            return 2
        heads = git("ls-remote", "--heads", "origin", f"refs/heads/{hotfix}")
        if heads.returncode != 0:
            print(f"git ls-remote: {heads.stderr.strip()}", flush=True)
            return 2
        if not heads.stdout.strip():
            print(f"origin has no {hotfix}: push the branch first", flush=True)
            return 3
    refs = ["master", RELEASE_TAGS] + ([f"+refs/heads/{hotfix}:refs/remotes/origin/{hotfix}"] if hotfix else [])
    if git("fetch", "-q", "origin", *refs).returncode != 0:
        print("could not fetch origin", flush=True)
        return 2
    default = f"origin/{hotfix}" if hotfix else "origin/master"
    resolved = git("rev-parse", "--verify", "--end-of-options", f"{commit or default}^{{commit}}")
    sha = resolved.stdout.strip()
    if resolved.returncode != 0 or not sha:
        print(f"no such commit: {commit}", flush=True)
        return 2
    on_master = git("merge-base", "--is-ancestor", sha, "origin/master").returncode == 0
    existing = remote_release_tags_at(sha)
    if existing is None:
        print("could not read release tags from origin", flush=True)
        return 2
    version = marketing_version(git("show", f"{sha}:{PROJECT_YML}").stdout)
    problems = None
    commits: list[HotfixCommit] = []
    if hotfix is not None:
        if git("merge-base", "--is-ancestor", sha, f"origin/{hotfix}").returncode != 0:
            print(f"{sha[:8]} is not on origin/{hotfix}: push the branch first", flush=True)
            return 3
        base, commits = hotfix_commits(sha)
        base_version = marketing_version(git("show", f"{base}:{PROJECT_YML}").stdout) if base else None
        problems = hotfix_problems(base, commits, base_version, version)
        print(f"  base: {base or '(none)'} ({base_version or '?'}) → {version or '?'}", flush=True)
        for c in commits:
            print(f"  {c.sha[:8]} {c.message.splitlines()[0] if c.message else ''}", flush=True)
            if c.left_out:
                print(f"    left out (not in this release): {', '.join(c.left_out)}", flush=True)
    ci = ci_conclusion(sha, hotfix) if hotfix else ci_conclusion(sha)
    ok, code, reason = plan(on_master, ci, existing, why, problems)
    if not ok:
        print(f"{sha[:8]}: {reason}", flush=True)
        return code
    if not version:
        print(f"no MARKETING_VERSION in {PROJECT_YML} at {sha[:8]}", flush=True)
        return 2
    # The UTC day (near midnight in Ireland it can be the next or previous one).
    tag = tag_name(version, dt.datetime.now(dt.timezone.utc).date(), sha)
    subject = git("log", "-1", "--format=%s", sha).stdout.strip()
    note = (f"M1K3 {version} for TestFlight (Xcode Cloud Release)\n\n{subject}"
            + (f"\n\nCI override: {why}" if ci != "success" else "") + left_out_note(commits))
    print(f"{tag} → {sha[:8]} {subject}", flush=True)
    print(f"  CI: {ci}" + (f" (override: {why})" if ci != "success" else ""), flush=True)
    if not confirm:
        print("dry run: pass --confirm to tag and push (this starts an Xcode Cloud build)", flush=True)
        return 0
    made = git("tag", "-a", tag, sha, "-m", note)
    if made.returncode != 0:
        print(f"could not create {tag}: {made.stderr.strip()}", flush=True)
        return 2
    pushed = git("push", "origin", tag)
    if pushed.returncode != 0:
        git("tag", "-d", tag)  # no local-only tag left behind to read as shipped next time
        print(f"push failed, local tag removed: {pushed.stderr.strip()}", flush=True)
        return 2
    print(f"pushed {tag}; next: ./builds.py wait --commit {sha}", flush=True)
    return 0


def list_tags() -> int:
    git("fetch", "-q", "origin", RELEASE_TAGS)
    out = git("tag", "--list", f"{PREFIX}*", "--sort=-creatordate", "--format=%(refname:short)  %(creatordate:short)")
    print("\n".join(out.stdout.splitlines()[:10]) or "no release tags yet", flush=True)
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("cut")
    c.add_argument("--commit", default=None, help="default: origin/master")
    c.add_argument("--why", default=None, help="ship despite CI that is not green, and say why")
    c.add_argument("--confirm", action="store_true", help="tag and push (default: dry run)")
    c.add_argument("--hotfix", default=None, metavar="hotfix/X.Y.Z",
                   help="tag this pushed branch's head: a release tag plus master's commits picked with -x")
    sub.add_parser("list")
    args = ap.parse_args()
    if args.cmd == "list":
        return list_tags()
    return cut(args.commit, args.why, args.confirm, args.hotfix)


if __name__ == "__main__":
    sys.exit(main())
