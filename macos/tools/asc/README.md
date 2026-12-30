# `tools/asc` — App Store Connect scripts for the app.m1k3 record

The durable home for the listing scripts. The launch-day ones (keywords,
pricing, submit) lived in a session scratchpad and died with it; that is
the failure this directory exists to end (`.claude/project-memory.md`,
2026-09-15 reflection).

Auth: `asc.py` signs an ES256 JWT from `~/.appstoreconnect/private_keys/asc_api_key.json`
(the fastlane JSON the Fastfile reads), or from `ASC_KEY_ID` +
`ASC_KEY_ISSUER_ID` with `AuthKey_<id>.p8` beside it. Needs `PyJWT` and
`requests` at run time; pytest needs neither. Every script that calls the API carries a PEP 723
header (`test_asc.py` fails on one without), so `./submit.py status` runs through `uv` with its
own deps. No `--with` incantation, no Intel-Python trap.

## Release runbook (Mac + iOS on one build)

Verify before you cancel: once a submission is cancelled, its place in the queue is gone.

Xcode Cloud starts **only on `release*` tags** (2026-10-17: building every master push spent the
month's compute hours by the 15th). Merging to master builds nothing; cutting a release does:

```
./release.py status; ./release.py next                # where the newest release stands, and the next line below to run
./release_tag.py cut                                  # dry run: the tag it would push, and CI on that commit
./release_tag.py cut --confirm                        # Kev's call: tags origin/master (green CI) and pushes → a build starts
# A hotfix that must not carry master's unreleased work: branch hotfix/X.Y.Z off the last release tag,
# `git cherry-pick -x` the merged fix(es) from master, bump MARKETING_VERSION (chore(release):, project.yml only),
# push the branch (ci.yml runs on hotfix/**, once the branch carries that ci.yml: pick it with -x too), then
# ./release_tag.py cut --hotfix hotfix/X.Y.Z [--confirm]. It refuses a pick whose code is not master's (redone with
# git merge-tree), a merge, a bump that changes more than MARKETING_VERSION, and a version that does not rise.
# `release.py next` then carries on from `builds.py wait`; master is not cut. 1.6.2 was the first, 2026-12-11.
                                                      # (the tag's day is UTC; an older, superseded master commit
                                                      #  reads CI `cancelled` and needs --why)
./builds.py wait                                      # the newest release tag's build is VALID on Mac + iOS → N
# Xcode Cloud out of compute (the run CANCELED seconds after creation, no reason)? Build it here
# with N = the cancelled run's number: ../release/release-local.sh N, Kev runs the
# upload-local.zsh line it prints, then ./testflight.py notes --build N --confirm (a local
# upload has no What to Test). Then carry on below.
# install build N from TestFlight on this Mac, launch M1K3
./verify_build.py --build N                           # running app is N and answers MCP → stamps N
./submit.py cancel --platform ALL --confirm --wait    # only if this version is in review; never touches an event's own submission
./submit.py attach --platform ALL --build N --confirm
./precheck.py --platform MAC_OS; ./precheck.py --platform IOS
# an in-app event riding the release: ./events.py create --spec … --art-dir …, then App Store Connect ▸
# In-App Events ▸ the event ▸ Add for Review (a draft with NO platform); `status` lists it under IOS and
# submit adopts it, adds the version and sends both (#605; the API path is unproven: dry-run first)
# an event on its own, with a version already in review: the API takes it as its own submission (2026-12-11,
# christmas-2026-b): POST /v1/reviewSubmissions {platform: IOS, app}, POST /v1/reviewSubmissionItems {that
# submission, appEvent}, PATCH the submission submitted=true; the event then reads WAITING_FOR_REVIEW. Kev's write.
# the other way round, a version while an event is queued on its own: `submit` makes the version its own submission,
# names the event's, and says App Store Connect may refuse (unproven as of 2026-12-30)
./submit.py submit --platform ALL --confirm           # refuses an unstamped build (exit 5) unless --why
```

`submit --platform ALL --confirm` is two-phase: it checks every platform's whole plan first
(gate, CANCELING, version state, build VALID + export compliance) and sends nothing unless all
pass; then it stages all, then sends all, and names any platform a failed send left behind.
`attach --platform ALL` is different on purpose: one PATCH per platform, so it carries on after a
failure and returns the worst exit code. A stamp is a JSON file naming its build; it never
expires, because build numbers never repeat. The stamp comes from the Mac run; iOS ships the same build number from the
same source, but the iPhone app itself is checked by hand on a device.
The stamp proves only that build N runs and serves MCP. Feature checks (a fix's repro, the
voice on a headset) are still yours to run, and the PR that made the change names them.

**The helplines** (2026-12-29): before each release, open the pages in `docs/evals/2026-12-29-crisis-reply.md` and check the
numbers in `CrisisReply.lines` against them. A wrong one is worse than none.

**The hands-on list** (moved here 2026-12-03 from the retired September release gate, which no script
replaced). The gate ran all of it on every candidate, for 1.0 and 1.1.0; how much a later release owes is
Kev's call, and nothing here narrows it. On the TestFlight build itself:

- **Mac:** first run on Mini, an ordinary question and a grounded document question. One listen and speak
  round trip, then revoke and restore the microphone permission and read the recovery copy. Index and delete a
  throwaway document; create then correct a memory; restart and confirm both. Web search off offers no web route.
- **Direct DMG:** install on a clean account, open it through Gatekeeper, run `m1k3 status`, and check that the
  app and the CLI both report the candidate's version.
- **iPhone or iPad** (a real device: the Simulator proves compile and link only): `tools/screengrab/capture.sh`
  with `ios` and the device id, then read the plates yourself (chat, voice, documents, memories, Brain at Home,
  companion, privacy): the plate verifier is advisory. First-run Mini chat and one grounded answer; voice with a
  background and foreground recovery; Mini to Lil only on a device at the memory floor, or Brain at Home with a
  paired Mac on a smaller one; a fresh install and an upgrade install over existing chats and memories.
- **Mini on the live path:** the app's own Mini chat eval on the candidate build, not only the fixture probe
  (the env recipe with `M1K3_SELFTEST_CHATEVAL_LIVE_PATH` is in `docs/BENCHMARKS.md`). Keep the log and its JSON
  with the release issue. A failure blocks unless it is triaged with a scoped waiver.
- **Evidence:** the commit, tester, device and OS build and start time per candidate, in the release issue; the
  brain in use and a video or screenshot for every failure or waiver.
- **Promotion and rollback:** start with TestFlight Internal. If a defect escapes, expire the build, disable
  external promotion and ship a new candidate (`docs/XCODE_CLOUD_RELEASE.md`, Rollback). Never replace a
  distributed build in place.
- `ci_scripts/ci_post_xcodebuild.sh` lets `M1K3_RELEASE_MLX_SMOKE=0` skip the archive's MLX smoke with a
  warning. The retired gate did not permit that for its release (1.0); whether it ever is, is Kev's call.

**A brain re-pinned with `pin_weights.py --snapshot-root` owes one more check.** Those bytes came
from a fresh HF download, so HF's oid check only proves the download matches HF, not that it is
the copy that was run and evaluated; the second opinion is build N verifying that evaluated copy. Before submitting, load that brain once
in build N and read `/usr/bin/log show --predicate 'subsystem == "app.m1k3" AND category == "weight-integrity"'`
for `verified <repo> against pinned revision …` (a refusal there means the pin and the evaluated
bytes disagree: stop). Lil's 2026-10-08 pin (#517) took this route and passed on a local build.

| Script | What it does | Writes? |
|---|---|---|
| `precheck.py` | The pre-submit checklist: build attached + VALID, screenshots per display type, availability (V2), price schedule, keyword trademarks, promo cap, support URL. | no |
| `keywords.py scan` / `apply` | Trademark + cap scan of name, subtitle and keywords on every platform's newest version; `apply` PATCHes one localization. Keywords LOCK while in review. | apply only |
| `submit.py status` / `submit` / `cancel` / `attach` | Review submissions per platform, or `--platform ALL` (Mac + iOS): create → add the newest version → `submitted:true`; one with Apple already is nothing to do only when it holds this version (an event sent on its own, queued, rejected or being canceled, is named and left alone); `cancel` is `canceled:true` on the submission holding the version, or a refusal when none does (the queue position is the price), and `--wait` holds until the version is editable; `attach --build N` puts a VALID build with export compliance answered on an editable version and reads it back. `submit --confirm` refuses a build `verify_build.py` hasn't stamped, unless `--why`. | submit / cancel / attach + `--confirm` |
| `release.py status [--tag T]` / `next` | The runbook as one command. `status`: the tag (a `-rN` re-trigger on the same commit reads as its base) and commit, the Xcode Cloud run and build, each shipping platform's version state and attached build, the verify stamp, and every PR merged on origin/master after the tag (NOT in this build): docs-only ones (`*.md` outside `Sources/`, `M1K3App/` and `M1K3iOSApp/`, where a `.md` can be a bundled resource; the root or `macos/` `docs/`; the root `.claude/`; and store copy, a deliberate widening because `deliver` ships it, never a binary) marked harmless, a WARN for any other. `next`: the next step for the newest release as the `!` lines to run, numbers filled in; it never attaches the build to a platform version that isn't the tag's marketing version (ASC's "1.3" is 1.3.0). | no |
| `release_tag.py cut` / `list` | Tags a commit on origin/master whose GitHub CI passed as `release-<version>-<yyyymmdd>-<sha8>` and pushes it: the only thing that starts an Xcode Cloud build. Dry run unless `--confirm`; refuses off-master commits (exit 3) and a red or unfinished CI (exit 4) unless `--why`; a commit already tagged is left alone. `cut --hotfix hotfix/X.Y.Z` tags a pushed hotfix branch instead: a release tag plus master's own commits picked with -x and a version bump, each checked (see the runbook). | `--confirm` only (a git tag) |
| `builds.py wait` / `status` / `diagnose` | Which Xcode Cloud run built a commit (default: the newest release tag's), then wait for its Mac + iOS builds to process VALID. A commit no release tag points at stops at once (exit 4) with the `cut` command. A CANCELED run means a later run carries the commit. After `--diagnose-after` seconds (300) of "no run yet", `wait` runs `diagnose` once and keeps waiting: it compares the Release workflow's own repository's refs (not the product's stale `primaryRepositories`) with the release tags on origin at the commit, and for a tag Xcode Cloud never received prints the counts and the exact `-r2` re-trigger command (2026-11-05: 100 refs against origin's 101). | no |
| `verify_build.py --build N` | The installed `/Applications/M1K3.app` is build N, it is running, its MCP server answers `initialize` with instructions, and the running process says it is build N (#491; builds 546 and earlier cannot say, so they are judged by launch time and the tool prints a NOTE: relaunch M1K3 yourself first); stamps N for `submit`. Reads the MCP token in-process, never prints it. | a local stamp only |
| `feedback.py list --build N` | TestFlight screenshot feedback and crash submissions for Mac + iOS build N, newest first. The terminal never shows an email and shows a comment only with `--text`; `--logs` fetches each crash log. The full record goes to `~/.cache/m1k3-release/feedback/` (0600), outside the checkout: paste none of it into an issue or a PR. | nothing (GET only) |
| `review_notes.py show` / `set` | App Review Information notes on every platform's newest version, checked against `fastlane/review_notes.txt`'s rule: both inbound listeners (MCP server, Brain at Home) must be named — the 2026-09-16 `network.server` rejection. `precheck.py` runs the same check. | set + `--confirm` |
| `promo.py show` / `set` | Promotional text (170 chars) — the one field that goes live without a build. | set + `--confirm` |
| `events.py list` / `create` / `update` | In-app events (iPhone/iPad only): a DRAFT from a spec file (copy + art), or an in-place rewrite of an existing DRAFT's attributes and per-locale copy keeping its art. Never submits. | create / update (`--dry-run` to see payloads) |
| `events.py refresh --event <id> --spec … [--art-dir …]` | An APPROVED / ACCEPTED / REJECTED event (Apple refuses edits to a PUBLISHED one: 409, measured 2026-12-11; make a new event): PATCHes only the locales whose copy changed and, with `--art-dir`, uploads each slot's new video or still before deleting the media it replaces. Never touches the event's dates or territories, never adds a locale, never submits (Submit for Review is a click in App Store Connect). First used on christmas-2026, 2026-12-11. | refresh (`--dry-run` sends only GETs) |
| `events.py next <dir…\|--all> [--year N] [--write]` / `check [dir…]` | Yearly events: `next` re-dates each spec with `looks` to the app's next window, read off `SeasonalLook.swift` itself (compiled beside `season_days.swift`, so Umm al-Qura and Persian dates are the app's), prints the diff, and with `--write` saves it to the event.json files; it flags copy that names the old day. `check` holds every spec to Apple's limits, the yearly 10:00Z times and the app's windows from UTC−10 to UTC+14. Then `update --event <id> --spec …` (or `create`) is how App Store Connect hears. | local files only (`--write`) |
| `screenshots.py --version 2.0.0` | Replaces the 2.0 pictures of one editable version, in every language rendered: iPhone 6.9", iPad 13" and iPhone Duo on iOS, the Mac's on MAC_OS, from `marketing/app-store/out/`, and reads them back. `--only` and `--locale` narrow it. Leaves every other set alone: `fastlane ios screenshots` deletes them all first, the iPhone Duo's included, and can't put the Duo's back. | `--confirm` |
| `cpp.py check` / `status` / `create` / `keywords` | Custom product pages (iPhone and iPad only) from `fastlane/custom_product_pages.json`: the approved screenshots with the page's own first, its promo line, and the search words that open it. Refuses to write until the version its frames show is live, and takes only words in that version's keyword field, one page per word. A half-finished run is finished by running it again. Never submits. No write has been run yet. | create / keywords + `--confirm` |
| `creative.py status` / `targets` / `upload` / `place` | Product page header + search results assets (iOS 27, App Asset Library): upload once (reserve → PUT → `{uploaded:true}` → poll), place per localization on a version, custom product page or PPO treatment. Checks ASC's chosen spec against the live catalogue and refuses a parent that isn't editable. Renders come from `tools/site/store_creative.py`. | upload / place + `--confirm` |
| `testflight.py show` / `set` / `notes` | The beta app description — one text every platform's testers read (betaAppLocalizations), from `TestFlight/beta_description.en-US.txt`; refuses text that doesn't name iPhone, iPad and Mac. `notes --build N` writes build N's "What to Test" on Mac + iOS from `TestFlight/notes/` and reads it back: Xcode Cloud copies those itself, a local upload arrives without them. | set / notes + `--confirm` |
| `accessibility.py show` / `set` | The App Store accessibility labels (Accessibility Nutrition Labels) per device family, from `accessibility_labels.json`: each claim is `declare`, `pending` or `no` with its evidence. `set` prints the plan and payloads; `--confirm` refuses while a chosen family has a `pending` claim (#834: declare only what the TestFlight walk confirms) unless `--allow-pending "<why>"`, writes a DRAFT, and `--publish` publishes it, then reads back. The write path is unproven until its first `--confirm`. | set + `--confirm` |
| `metrics.py store` / `analytics request` / `analytics list` / `analytics fetch` / `retention` / `repo` | Reach without telemetry. `store`: App Store units per day from the daily sales reports, filtered to this app (the report is vendor-wide), split downloads / updates by platform and country; needs `ASC_VENDOR_NUMBER`. `analytics`: the standing ONGOING report request Apple needs, then list and fetch its daily CSVs (impressions, product page views, conversion, sources). `retention [--by X]` (X: device, os, version, territory or source): first-time install cohorts from the Installation and Deletion + Sessions reports: installs by source, device and territory, deletions by install age, day 0/1/3/7/14 retention over cohorts old enough for day k, and a top-8 segment table; each Date is read from the newest daily instance, because every instance restates the trailing ~6 days. `--dir` reads CSVs `analytics fetch` already wrote. Opted-in users only: read the ratios. `--by os` / `--by version` segment a cohort by its install row and its return by the session row, so a device that updated in between moves segment. `repo`: GitHub stars, forks, DMG downloads per release, 14-day traffic and referrers, appended to `marketing/metrics/repo.jsonl` because GitHub forgets traffic after 14 days. | `analytics request` (one standing request) |
| `ranks.py [terms…] [--country …] [--platform ios,mac] [--vs DATE]` | Search rank per term × storefront × platform from the public iTunes Search API (no key, top 200), with movement against the previous run, or the newest run on or before `--vs` for a keyword change's before/after. Terms live in `rank_terms.txt`; the default storefronts are the ad countries plus KZ/UZ/IN, where organic iOS search comes from. The API's order is a proxy for the store's: trust the trend, not the slot. | appends to `marketing/metrics/ranks.jsonl` (`--no-log` to just look) |

```
python3 tools/asc/precheck.py
python3 tools/asc/keywords.py scan
python3 tools/asc/events.py create --spec fastlane/events/waking-up/event.json \
    --art-dir ../marketing/events/waking-up --dry-run
python3 -m pytest -q tools/asc
```

Not readable by API, so never claimed: the App Privacy label (confirm
"Data Not Collected" is PUBLISHED in ASC). Featuring nominations have an API since 3.8 (`/v1/nominations`,
`submitted: false` saves a draft) and no tool here yet; the text is `fastlane/FEATURING_NOMINATION.md`.

<!--
Signed: Kev + claude-fable-5.1, 2026-09-15, Confidence 0.85
Format: MurphySig v0.4 (https://murphysig.dev/spec)
Prior: none (new directory). The Lexy tools this ports are credited per file.
Review: Kev + claude-opus-5-5, 2026-10-17 — `release_tag.py` and the runbook's first step: Xcode Cloud builds only
`release*` tags now, and `builds.py wait` defaults to the newest one. Confidence 0.85.
Review: Kev + claude-fable-5.1, 2026-10-20 — `metrics.py`: reach read from the counters that already exist (sales
reports, the Analytics Reports API, GitHub) instead of telemetry the app will never send. The first live run
counted every Round Tower app: the sales report is vendor-wide, so rows are filtered to the Apple Identifier.
Confidence 0.8.
Review: Kev + claude-opus-5.5, 2026-10-23 — `ranks.py`: rank tracking across storefronts in our own tooling instead of
a paid ASO app (Sextant was weighed and covers iOS only). Confidence 0.75: the Search API's order approximates the store's.
Review: Kev + claude-opus-5.5, 2026-11-05 — `builds.py diagnose`, and `wait` running it once: a release tag Xcode Cloud
never received is named with the ref counts and the -r2 re-trigger command. Confidence 0.8.
Review: Kev + claude-opus-5.5, 2026-11-05 — `release.py` row: the runbook as one command (status + next), after build 542
shipped without #776 and nothing said so. Confidence 0.8.
Review: Kev + claude-opus-5.5, 2026-11-05 — `release.py` row after its review fold: the narrowed docs rule, store copy
called out as a deliberate widening, and `next`'s version-string check. Confidence 0.8.
Review: Kev + claude-fable-5.2, 2026-12-03 — "The hands-on list" under the runbook: the Mac, DMG, device, Mini
live-path and evidence checks from the retired Golden Gate release gate, which the runbook's "still yours to run"
line did not spell out. Moved and condensed, nothing added; the gate's exact commands were replaced by pointers to
the docs that hold them. The first draft narrowed the list to some releases and added a drill rule from outside the
gate; a review pass on #940 caught both and they are out. Confidence 0.8: the list is as it stood on 2026-10-13 and
was not walked on a build this day.
Review: Kev + claude-fable-5.2, 2026-11-11 — `feedback.py` (#748): the row above. Its first run found a crash on build
544 that became a fix the same night. Confidence 0.75: live on builds with crash feedback; no build has had screenshot
feedback yet, so that half has only run on fixtures.
Review: Kev + claude-opus-5.5, 2026-12-11 — the runbook's event lines gain the standalone event submission, three API
calls that sent christmas-2026-b to review while 1.6.2 was already waiting (read back WAITING_FOR_REVIEW). It ran from a
scratch script once; it is not a tool yet. Confidence 0.8: one run, one event.
Review: Kev + claude-opus-5-6, 2026-12-30 — the `submit.py` row and two runbook lines: a queued event is not the
version's submission. Confidence 0.8: the reads ran live; no version has been sent beside a queued event yet.
Review: Kev + claude-opus-5.6, 2026-12-28 — the `cpp.py` row. Confidence 0.65: its reads ran live, no write has.
-->

Tests: one `test_<tool>.py` per tool with pure logic to pin (`promo.py` has none — every function is a request; the global pre-commit hook's rule for new source files; the shared `test_asc_tools.py` was split on 2026-09-16). CI runs `pytest tools/asc`.

Review: Kev + claude-sonnet-5-6, 2026-12-30 — the `screenshots.py` row: every 2.0 locale, plus the Mac and Duo sets.
Confidence 0.7: unit-pinned and dry-run; no upload has been run by this version.
