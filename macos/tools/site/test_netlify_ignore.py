"""The Netlify skip rule (`ignore` in netlify.toml), run for real in a scratch repo. Exit 0 skips the deploy, 1 builds.

Signed: Kev + claude-opus-5.6, 2026-12-24, Confidence 0.9 (runs the shipped command; Netlify's own runner is not
exercised). Prior: none (new file). Context: #1003's pages never reached m1k3.app. With no build cache Netlify sets
CACHED_COMMIT_REF to COMMIT_REF, so the diff was empty and every site change was skipped.
"""
import pathlib
import subprocess
import tomllib

import pytest

ROOT = pathlib.Path(__file__).resolve().parents[3]
IGNORE = tomllib.loads((ROOT / "netlify.toml").read_text(encoding="utf-8"))["build"]["ignore"]


@pytest.fixture
def repo(tmp_path):
    """Three commits: a start, one that changes only the app, one that changes the site."""
    def git(*args):
        identity = ["-c", "user.name=t", "-c", "user.email=t@t.invalid", "-c", "core.hooksPath=/dev/null",
                    "-c", "commit.gpgsign=false"]
        return subprocess.run(["git", *identity, *args], cwd=tmp_path, check=True, capture_output=True, text=True).stdout.strip()

    def commit(path):
        file = tmp_path / path
        file.parent.mkdir(exist_ok=True)
        file.write_text(path + str(len(list(tmp_path.rglob("*")))), encoding="utf-8")
        git("add", "-A")
        git("commit", "-q", "-m", path)
        return git("rev-parse", "HEAD")

    git("init", "-q")
    return tmp_path, commit("site/index.html"), commit("app/main.swift"), commit("site/new.html")


def skips(root, cached, current):
    env = {"PATH": "/usr/bin:/bin:/usr/local/bin:/opt/homebrew/bin", "CACHED_COMMIT_REF": cached, "COMMIT_REF": current}
    # Netlify runs the rule with Bash, from the base directory (site/).
    return subprocess.run(["bash", "-c", IGNORE], cwd=root / "site", env=env).returncode == 0


def test_a_site_change_deploys_and_an_app_change_does_not(repo):
    root, start, app, site = repo
    assert not skips(root, app, site)
    assert skips(root, start, app)


def test_no_build_cache_deploys(repo):
    root, _, _, site = repo
    assert not skips(root, site, site), "Netlify passes the same commit twice when it has no cache"
