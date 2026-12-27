# M1K3 CI/CD

Lean pipeline that tests **what M1K3 actually ships**. Overhauled 2026-06-06:
the old Node/Playwright "unified test suite" (unified-tests, quick-tests,
release-testing, security-scanning) tested a web dashboard, was perpetually red,
and never covered the Swift Mac MVP — the active surface. It was removed.

## Workflows

| File | Purpose | Triggers |
|------|---------|----------|
| **`ci.yml`** | Tests. `swift-mac` runs `swift test` on the macOS MVP; `app-build` compiles the app shell; `scheme-drift` guards the test scheme; `doc-drift` pins the module map to `Package.swift`; `claims` fails a PR whose added lines name a path, log marker or argv flag the tree doesn't have (`macos/tools/ci/check_claims.py`). | push to `master`/`develop`, all PRs |
| **`android-ci.yml`** | Kotlin/Android unit tests (`:shared:jvmTest` and `:composeApp:testDebugUnitTest`). Kept separate from `ci.yml` so `macos/tools/ci/pr_watch.py`'s six-check ruleset expectation stays unchanged. | PRs and pushes to `master`/`develop` touching `app/` (excluding `*.md`) |
| **`security.yml`** | TruffleHog (verified secrets, repo-wide). | push to `master`/`develop`, all PRs |
| **`nightly-dmg.yml`** | Signed/notarized DMG → GitHub Release (skips until signing secrets are set). | nightly cron, manual |
| **`dep-freshness.yml`** | `macos/tools/ci/dep_freshness.py`: Swift deps behind, who caps each, missed perf/security notes → the rolling "📦 Dependency freshness" issue. | Mondays 06:00 UTC, manual |
| **`claude.yml`** | `@claude` assistant on issues/PRs. | `@claude` mentions |
| **`claude-code-review.yml`** | Auto Claude review of **Android/Kotlin** changes. | PRs touching `app/**/*.kt` |
| **`claude-code-review-mac.yml`** | Auto Claude review of **Swift/Mac** changes and the CI tooling. | PRs touching `macos/**/*.swift`, the package manifest, `project.yml`, `macos/tools/**`, `.github/workflows/**` — docs-only PRs get no auto pass; summon one. A push after an approval gets a delta re-review: only what changed since the approved head (`macos/tools/ci/review_delta.py`) |
| **`indexnow.yml`** | After a `site/` change lands, waits until a changed page serves the committed bytes, then submits the changed sitemap pages to IndexNow (`macos/tools/site/indexnow.py`): Bing, and through it ChatGPT search, Copilot and DuckDuckGo. No secrets. | push to `master` touching `site/**`; manual (every sitemap URL) |
| **`mcp-registry.yml`** | Releases the M1K3 MCP Bundle (`integrations/mcpb`): a GitHub Release carrying `m1k3.mcpb`. The registry listing (`app.m1k3/m1k3`) is published afterwards from Kev's Mac with `integrations/mcpb/publish-listing.sh`. Never takes `latest` from the nightly DMG. | By hand only. The default is a dry run (test, build, print the listing); a real run is Kev's call |

## Landing tooling

`macos/tools/ci/pr_watch.py <PR>` watches a PR by HEAD SHA: every check master's
ruleset requires green, read live (ci.yml's six jobs, TruffleHog, CodeQL; #558). On a PR
the App-shell and mobile xcodebuild jobs run only when their paths change, and a skipped
job reads green; every push to master/develop builds all three. The watch also needs
enough review passes that name that head, inferred from the diff: 2 for a
risk surface (`RISK_SURFACE_PATTERNS`, plus GRDB migrations read off the tree
and patch), else 1. `--passes N` overrides; going below the inference needs
`--why`. A docs-only head gets no auto pass, so one pass there means a summon. `land.sh <PR> [--passes N]`
gates on it, squash-merges by sha, verifies the merge landed, deletes the
branch. Rules are tests in `test_pr_watch.py`.

## Notes & gotchas

- **`swift-mac` needs a runner with Xcode 26+** (the package targets
  `.macOS(.v26)` / swift-tools 6.2). `latest-stable` picks the newest Xcode on
  the image; pin a `macos-26` runner if the hosted image lags. MLX/Metal +
  WhisperKit integration tests are env-gated **off** (they only run from a
  bundled `.app`, never the CLI — see `macos/` project memory).
- **`attic.yml` left with the attic** (2026-08-13): the archived Python surface
  and its curated smoke subset + Bandit gate were cleared from the working
  tree. Git history before `7545b4a4` keeps the whole thing, workflow included.
- **Dropped the CodeQL workflow** (needed repo "Code Security" enabled + noisy here) and
  **npm-audit** (no real Node app; the root `package.json` is a licence marker for
  directories that read SPDX, with no dependencies). CodeQL
  came back as GitHub's default code-scanning setup, with no workflow file here, and is a
  required check on master's ruleset; the landing gate reads it off the head (#558).
