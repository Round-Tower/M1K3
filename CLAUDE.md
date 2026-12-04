# M1K3 — the local AI assistant for Mac (and iPhone / iPad / Vision Pro)

Privacy-focused, on-device AI: MLX inference, live voice, knowledge graph + RAG,
and an MCP server. **The live product is the Mac-native SwiftUI app under
`macos/`** (`M1K3App/`): live on the Mac App Store and the iOS App Store (one purchase), plus
TestFlight and the Developer ID DMG (read the store lookup, `itunes.apple.com/lookup?id=`, before saying which version users have). The same portable
`macos/Sources/` package graph drives the iOS + visionOS shell under
`macos/M1K3iOSApp/`. The legacy Python surface lives only in git history before
`7545b4a4` (`git checkout 7545b4a4 -- attic` resurrects it).

## Start here
- **`macos/CLAUDE.md`** — build, test, architecture, conventions. Read it first.
- **`macos/docs/IOS_VISIONOS_PORT.md`** — the iOS / visionOS shell.
- **`app/CLAUDE.md`** — M1K3 for Android (KMP, slow burn).
- **`CONTRIBUTING.md` / `SECURITY.md`** — the public-repo contributor surface.
- **`.claude/skills/m1k3/README.md`** — the M1K3 mod for Claude Code (loads by itself in
  this checkout): the CLAUDE.md nevers enforced on `tool.call`, M1K3's voice for the moments a
  session needs you, and the avatar band (`/face`, `/companion`).
- M1K3's in-app MCP server (`127.0.0.1:4242/mcp`) needs its access token (#270): connect
  with `m1k3 login && m1k3 connect claude` (user scope). No repo `.mcp.json` — a project
  entry would shadow the authed user one. On Kev's Mac the bare `m1k3` is
  `~/.agent-context/scripts/m1k3` (no `login`), so call the app's CLI by path:
  `/Applications/M1K3.app/Contents/Helpers/m1k3`. After the app restarts, this session's
  MCP needs `/mcp` → Reconnect; it doesn't retry by itself.

## Session memory
`.claude/project-memory.md` is the private session chronicle: gitignored, never
`git add -f`, append-only (a `Write` lost 700 lines on 2026-09-15). It is **not
imported** — read its last block when a task continues prior work, not before.
Anything a cold session needs on turn one belongs below, not there.

## Standing carry-forwards
- **Where M1K3 stands is `macos/ROADMAP.md`** (re-swept 2026-12-03; 1.6.1 live on both stores since 12-03;
  the open board by theme, and the unbuilt ideas with no issue). The code freeze after 1.3.0 (Kev, 2026-10-28:
  "ratings are the lever") ran 10-28 → 11-09; ratings stay the measure. Realtime vision on the phone (#768) still
  ships nothing before its go/no-go measurements (the threshold is in #768). Kev posts the launch posts.
  Ideas still go on #752; Kev decides when one earns an issue. A real store review still jumps the queue (#772
  precedent).
- **Act fast with the house tooling (Kev, 2026-10-13, measured).** Inner loop: `macos/tools/dev/tdd.sh
  <TestTarget> [name]` builds one test bundle and runs only its tests (about 13 s; `swift test --filter`
  takes about 20 s). Run the full `swift test --parallel --disable-xctest` once before a push, never
  between edits (the flag is local only: CI's toolchain exits 1 with it, #596); the suite is all Swift Testing. Debug `xcodebuild` shares Xcode's compilation cache
  (a fresh worktree builds in 112 s, 171 s without it), so never wipe DerivedData or the cache to
  "fix" a build without evidence. Run independent reviews, builds and CI watches
  in parallel (background tasks plus Monitor), not one after another.
- **Auditions are open again (Kev, 2026-10-18; lifts the 10-13 hold):** "I'm open to new auditions, always
  looking for the next shiny new things." A challenger runs the same chateval arms as the brain it would
  replace, wired like the app, and wins on paired per-question results, not an aggregate. **Every Lil and Big candidate must see** (Kev, 10-19 and 10-24): a text-only
  brain is a record, not a swap. **MoE Big is closed on M1** (Kev, 10-25: both sparse models lost to dense
  gemma-4-12B, `macos/docs/evals/2026-10-24-moe-big/`); reopen on M4+/M5 or for a dense mid-size model that sees.
- **The PR loop** (the rulings and mechanics, verbatim, live in `macos/tools/ci/LANDING.md`; `pr_watch.py`
  enforces them): one PR per stream of work per day, same-day small fixes ride together. Spend the review
  effort BEFORE the first push (`code-quality-reviewer` on the diff; `challenger` before a PR that sets a
  threshold or heuristic, scored on a blind set it wasn't tuned on, #713), fold every finding in one push, two
  push-wait-fold rounds at most, nits to the PR body's follow-up list. `macos/tools/ci/land.sh <PR>` run
  bare: the gate infers the passes (one by default; a docs-only PR gets no auto pass, so summon one; CLAUDE.md,
  SECURITY.md and `.claude/` prose is a risk surface, so two, summoned AT ONCE on the same head); pass
  `--passes 2` yourself when a fold changed logic. Land in a batch at the end of a stretch, after one "land"
  from Kev per batch, and report only when something is landable, blocked or interesting. Never merge master
  into a PR branch unless git reports a conflict or the PR needs a fix from master to go green (a one-file,
  test-only fix rides in the PR, named in the body); never push to master; `land.sh` deletes the merged
  branch, so retarget a stack's dependants first (`gh pr edit <N> --base master`, #473) and never
  `--delete-branch` a stack base. A shell break on master lands, then is fixed forward. UI, voice or device
  work is tried on the device BEFORE the PR loop (Kev, #655) and any device check a PR still owes goes into
  the next build's TestFlight notes (Kev, 2026-10-28). **While 2.0 is being built** (Kev, 2026-12-04: "a QA
  run list of what I need to test on Mac & iOS. That'll allow us to get code merged, and continue working"),
  a change may land ahead of its device try when the same PR writes its check into `macos/docs/QA_2_0.md`;
  Kev runs that list on the 2.0 build before it is tagged, and its lines seed the TestFlight notes.
- `xcodegen` after every checkout; `M1K3.xcodeproj` is a gitignored artifact.
- A worktree `xcodebuild` needs `-skipPackagePluginValidation -skipMacroValidation`.
- `swift package clean` before protocol/struct-shape changes (segfault, 3+ hits).
- swiftformat's unused-parameter rename runs BETWEEN batched edits: change a
  signature and its call sites in ONE edit, re-read before the next.
- Appending a test at a file's END can land it inside a trailing private helper class (the suite's
  `}` is not the file's last): anchor on the suite's closing brace and check which type the new `func`
  sits in. `tdd.sh` still runs it as an implicit suite, so only the bot pass sees it (#691, 2026-10-26).
- App Store previews may only be screen captures of the app (guideline 2.3.4) —
  narration + overlays allowed; Mac previews are 1920×1080 only. Pipeline:
  `marketing/motion/PREVIEW-CAPTURE.md`.
- Two MLX processes crawl — quit the live app before an eval run.
- iOS/visionOS MLX has ONE gate, `AppCore.mlxAvailable` (`MLXRuntimeSupport`):
  never on the Simulator or Apple GPU family 5 (A12/A12X/A12Z) — mlx-swift
  traps there, it never throws. Route any new MLX path through it.
- Bundle ID, log subsystem, Keychain and container are all `app.m1k3`.
- `.info` / `.debug` do not persist in OSLogStore; breadcrumbs are `.notice`+.
- **Releasing (Mac + iOS on one build):** follow the runbook in `macos/tools/asc/README.md`:
  `release_tag.py cut --confirm` (Kev's call) → `builds.py wait` → install N from TestFlight and **relaunch** M1K3 → `verify_build.py --build N`
  → `submit.py cancel/attach` → `precheck.py` (both platforms) → `submit.py submit --platform ALL --confirm`. **Verify before any cancel**: a
  cancel loses the queue spot (2026-10-05: both were cancelled before the build was checked).
  `submit` refuses an unstamped build unless `--why`. Relaunching matters until #491, because the
  stale-process check reads the binary's mtime, which installers preserve. ASC writes are Kev's, via `!`.
  The `tools/asc` scripts are `uv run --script` shebangs: run `./builds.py`, never `python3 builds.py`
  (the system python3 lacks PyJWT). Xcode Cloud's post-action can leave the MAC build in no TestFlight group while iOS is in
  both (545, 2026-11-05: the Mac's TestFlight reinstalled 544): read the build's `betaGroups` before
  "install N", and POST it into Testers (Kev's write) when empty.
  An in-app event joins the iOS submission (Apple's rule for a first iOS version). ASC won't Add it
  for Review without a deep link (`m1k3://event/<name>`, the scheme M1K3iOS registers), and its UI
  draft submission has no platform; since #609 (for #605, 2026-10-14) `submit` adopts it as the iOS submission, but the API
  path is unproven: dry-run first, and if it balks, add the iOS version to the draft in the ASC UI.
- **A phone symptom is read off the phone, not replayed on the Mac (2026-11-05, #780).** Mini on the Mac
  never showed the iPhone's recited opener (0/24 turns); the phone's `chat-history.sqlite`, copied with
  `devicectl device copy from --domain-type appDataContainer` (payload = messages JSON with `toolsUsed`),
  settled the route in one read. The store build's OSLog never reaches `devicectl … --console`.
- Store copy: name/subtitle are record-wide, so edit `macos/fastlane/metadata_mac`
  AND `metadata_ios` together (`macos/tools/ci/check_store_metadata.py` fails on
  drift). Review notes live only in `macos/fastlane/review_notes.txt`. Run
  `macos/tools/asc/precheck.py` after every deliver push (a stale
  `review_information/notes.txt` clobbered the live notes on 2026-10-01).
  `submit.py --confirm` is Kev's, via `!`. So are edits to `metadata_*` files and every
  `fastlane … metadata` deliver: the classifier blocks both even after Kev's yes (2026-10-23).
  Hand him a script or `!` lines, then read the live fields back over the ASC API.
  A new ASC version inherits the previous What's New in every locale, and precheck only checks it isn't
  empty: read `whatsNew` back before a submit (1.6.1 sat on the 1.6 notes, 2026-12-03). Translated store
  copy never promises an English-only matcher (`ToolNeedRouter.saidCues`, the egress ask) and holds
  privacy lines for a native read (`macos/docs/l10n/store-*-held.json`).
  Rank tracking is `macos/tools/asc/ranks.py`; its Mac ranks come from the web store, because the Search API can't see M1K3 on Mac.
- Store creative (iOS 27 header + search, iPhone/iPad only): render with
  `macos/tools/site/store_creative.py` (`--check` is the gate), then
  `macos/tools/asc/creative.py upload|place` (dry-run until `--confirm`, Kev's
  via `!`). A placement needs an editable version, CPP or PPO; never cancel a
  review to place art.
- **Optional Apple modules are gated on `#if canImport(X)`, never `#if compiler(>=N)`** (#586):
  PR CI's Xcode is older than the release runners' (nightly DMG, Xcode Cloud), so a compiler
  gate passes CI and breaks master. `Evaluations.framework` is a test-bundle framework the app
  target can never import. After a merge that adds an Apple framework, read the release-lane
  check-runs on the merge commit, not just PR CI. A NEWER API inside a module that is always there
  (FoundationModels) stays `#if compiler(>=6.4)` + `@available`: `canImport` can't tell SDK versions apart.
- Never pre-seed the model cache with `hf download` (cache poison).
- In-app A/B overrides go as argv (`M1K3 -prefillStepSize 512`): on macOS 27
  `defaults write app.m1k3` never reaches the sandboxed app. `log` is a zsh
  builtin — `/usr/bin/log show`. Stop a worktree build by PID, never
  `tell application id "app.m1k3"` (it quits the live app too).
- Speculative decoding of any kind (MTP, DSpark, DFlash, n-gram) loses on
  M1-class GPUs — verifying 2 tokens costs 1.86× one (measured 2026-09-26).
  Re-bench on M4+/M5 before reopening; don't re-run it on M1.
- Mini's window is the device's (`MiniContextWindow`, recorded at launch;
  4,096 is the floor, not the size). Tests never call `record` — a
  source-scan test fails the suite if one does.
- Verify-by-launch with a Debug build: `open -n --env M1K3_SCREENGRAB=1 --env
  M1K3_SCREENGRAB_PLATE=<plate> --env M1K3_SCREENGRAB_RUN=<token> <app>` (an
  isolated store; the window is pinned at 1440×900). Never exec the binary from
  a shell: it isn't foreground, so system sheets (Declared Age Range) dismiss
  and the API says `notAvailable`. No coordinate clicks while Kev is active.
  The harness isolates the STORES, not UserDefaults — a Full/Private onboarding
  door in a Debug build writes the live preferences — and the AX `press` helper
  (`macos/tools/screengrab/direct/ax.swift`) does not fire SwiftUI Button actions, so
  a sheet behind a button is a hand run or TestFlight, never a headless proof.
- **One embedder (Kev, 2026-10-10):** EmbeddingGemma 2 (`MLXEmbeddingService.embeddingGemma2`,
  pinned, MRL 512) is the Mac retriever; Qwen is A/B-only. Every cosine bar — chunk,
  memory, graph edge, distiller dedupe, forget suggestion — reads `EmbedderFloors` for
  the space the VECTORS are in (`MemoryStore.floors` follows the stored fingerprint until
  the graph re-indexes); never a constant. Gemma's dedupe 0.95 sits in a 0.011 gap:
  never lower it (an eaten contradiction is a lost correction). A new embedder means
  `M1K3_SELFTEST_EMBEDDER=<id>` through MEMEVAL / ABSEP / KEYEVAL / MEMSTAT, a measured
  floor set, and an exact identity match in `forFingerprint` — unmeasured variants fail closed.
- **Thinking is one decision per turn (#555):** the app builds Lil thinking-ON; `AgentRAGResponder`
  decides once (`ThinkingPolicy.shouldThink`) and sets `InferenceIntent.thinking` around the whole turn,
  which `MLXBrainProvider.effectiveThinking` reads over the construction flag. A new generation inside a
  turn inherits it; anything outside a turn (a bare eval arm, a utility) scopes its own `withThinking`
  or gets the construction flag, i.e. thinks to the cap. Before the fix the plain route did exactly that:
  20/44 with 11 empty answers at a 133 s median turn (`macos/docs/evals/2026-10-11-lil-555-router-*.json`).
- **Xcode Cloud builds only `release*` tags (Kev, 2026-10-17).** Merging to master starts no
  TestFlight build: the month's compute hours ran out by the 15th when every master push archived
  Mac + iOS. A build starts when `macos/tools/asc/release_tag.py cut --confirm` tags a green
  master commit; cutting one is Kev's call. A run CANCELED seconds after creation with no reason:
  suspect spent hours first (runs 537–541, 10-15→10-26), then a retired toolchain (PATCH the workflow and
  read the 409). NO run at all ~5 min after a tag push is a dropped push, not spent hours: compare the
  Release workflow repo's `gitReferences` with `git ls-remote` (2026-11-05: 100 vs 101, the new tag missing);
  re-trigger with a second annotated `<tag>-r2` on the same commit. The hours were back by 2026-11-04 (1.3.0 build 542 built in the cloud). When they're out, ship from
  here: `macos/tools/release/release-local.sh <that run's number>` (Mac + iOS + smoke), Kev's
  `upload-local.zsh`, `macos/tools/asc/testflight.py notes --build N --confirm`. The nightly DMG still ships master's Mac app.
- **Router retrains move both heads (2026-10-17, #631).** `macos/tools/router/train_tool_router.py` rewrites the gate
  (`ToolNeedRouterWeights`) AND the group head (`ToolGroupRouterWeights`). A gate fix ships the gate alone: restore
  the group head from master unless the router chateval arm has run on the new one. Its floor drop dispatched in-chat
  look-backs to `recent_activity`. Score held-out lines first, and keep the rig's lines out of training.
  The search head (`SearchRouterWeights`, #728 for #713, 2026-10-27) ships ON on the Mac as the untrained stub, which never vetoes;
  trained weights replace it only after the chateval arm passes on them.
- **An eval must wire like the app.** Chat-path chateval runs need `--router dispatch`: the Mac app routes
  every tier (`ToolRouterWiring.allTiersEnabled(whenUnset: true)`, ADR 0009's `toolRouterAllTiers`), and the
  default live arm has no router, so it never takes the plain route. When an eval disagrees
  with a live report, diff the eval's flags, router and responder against the app's composition first —
  the responder's injected closures included: `ChatCurveStage` built its responder with `Budget.default`
  until #690 (2026-10-26), so a history-window change never reached the curve while the app had it.
  The curve's `reusedTokens` is the turn's LAST reuse line; count cross-turn tail hits from `seed=conversation`
  above the persona length in the log, not from the sample (a tool turn's second send reads as a near-total hit).
- Entitlements by lane: Declared Age Range in all three (`M1K3-MAS`, `M1K3iOS`
  and the Developer ID `M1K3.entitlements`; `check_store_targets.py` requires
  it). PCC is required in both store lanes (`M1K3-MAS`, `M1K3iOS`) and forbidden in the
  Developer ID lane, whose profile lacks it: AMFI would kill the launch (`check_store_targets.py`;
  MAS-only until #585, 2026-10-12). The
  Developer ID lane embeds a profile since #518: macOS 27 sends every keychain
  call to the data-protection keychain, so a profile-less build can store
  nothing (-34018, no MCP server). CI's manual signing needs the portal profile
  "M1K3" (secret `MACOS_DEVELOPER_ID_PROFILE`); Xcode's managed one is refused
  there. PCC consent is
  `PrivateCloudArming` (ADR 0010: asked once, by message id): any new path that
  sends history to PCC goes through it.

<!--
Signed: Kev + claude-fable-5.1, 2026-09-24, Confidence 0.8, Prior: Unknown (the
file carried no signature). Rewritten as the imported standing-facts page:
dropped the `@.claude/project-memory.md` import (~14k tokens of chronicle on
every turn of every session), the graphify section (its graph file has not
existed since June) and the 2026-08-13 orientation banner; distilled the
carry-forwards that recent session blocks kept repeating.
Open: which carry-forwards go stale first — prune at the next /retro.
Review: Kev + claude-fable-5.1, 2026-09-25 — the two landing rules the
macos/CLAUDE.md trim dropped (never merge master in; a test-only unblock
rides the PR) live here now, and "every push builds all three" says
Swift-touching, which is what ci.yml's `swift` filter has always meant.
Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-09-26 (/debrief) — two standing facts
from #411: summon at once on the first head (folding before summoning
doubled that PR's CI round) + land.sh's never-waits trap; and the one iOS
MLX gate (an A12 iPad trapped warming Kokoro). Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-09-27 (/debrief) — three standing facts
from the perf sweep (#415/#416/#422): argv not `defaults` for in-app
overrides (+ the zsh `log` and quit-by-bundle-id traps); speculative
decoding is measured dead on M1; Mini's window is the device's.
Confidence 0.85.
Review: Kev + claude-fable-5.1, 2026-09-30 — PR granularity + push/land standing
permission, after Kev asked "are we hurting our zen?": the review loop caught
four real bugs that day and stays; the per-PR ceremony and the human relay
were the cost. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-01 (/debrief) — store-copy carry-forward
from #463: name/subtitle are record-wide (two metadata folders, one value), the
review notes have one home, and precheck runs after every deliver push (a stale
review_information/notes.txt overwrote the live Mac notes). Confidence 0.9.
Review: Kev + claude-opus-5-5, 2026-10-04 — the landing loop goes from size
tiers (two passes on anything substantive) to one pass by default, two only
for a risk surface or a logic-changing fold; `pr_watch.py --passes` now
defaults to 1. Kev: dev here had slowed under the two-pass loop. Kept from
2026-09-30: two rounds per PR, then carry. Confidence 0.75 — the 09-30 entry
says the loop caught four real bugs in a day, and nobody has measured how
many of those only the second pass found.
Review: Kev + claude-opus-5-5, 2026-10-04 (2) — the Open above is closed. The
audit of 132 merged PRs (#287–#480, final pass vs earlier passes, classified by
an offload model and spot-checked by hand) found 33 real catches only a later
pass made: 28 came after a fold (re-reviewed by that head's auto pass anyway),
17 sit on risk surfaces, and 2 would be lost outright (#292 marquee offset,
#320 latent persona hazard). So pr_watch now infers the passes from the diff
(47% of history would get 2, down from 89%), and a downgrade needs `--why`.
The challenger caught that migrations hide in *Store.swift. Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-10-01 (/debrief, #462) — the Debug-launch
recipe (an exec'd binary isn't foreground: the age sheet dismissed itself) and
the entitlement + PCC-consent seams. Confidence 0.85. Fold 2026-10-05: PCC is
in the Mac store lane only; the check requires only Declared Age Range there.
Review: Kev + claude-opus-5-5, 2026-10-05 (/debrief) — the release carry-forward:
the asc runbook from #490, verify before cancel, and relaunch until #491. 1.0.0 went to
review on build 453. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-07 (/debrief) — store-creative carry-forward
from #506: where the header/search generator and the Asset Library uploader live,
and that a placement waits for an editable surface. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-09 — entitlements by lane after #518: the Developer ID
lane embeds a profile (macOS 27's keychain), so Declared Age Range is in all three lanes and
PCC stays MAS-only. Confidence 0.85 (keychain verified by launch; the age sheet owed by Kev).
Review: Kev + claude-fable-5.1, 2026-10-10 (/debrief) — the one-embedder ruling (#547: Gemma 2
default, every cosine bar through EmbedderFloors for the vectors' space, the dedupe gap) and the
verify-by-launch limits that cost an afternoon (#544: the harness leaves UserDefaults live; AX press
does not fire SwiftUI buttons). Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-10 — the landing carry-forward after #550. A bare `--passes 0`
now exits 5 on any diff; pr_watch's own Review (5) flagged "bare `--passes 0` otherwise" as stale.
The owed passes must also end `VERDICT: APPROVE @ <full 40-char head sha>`: Kev's full-sha call,
since a 7-char prefix can be ground to match a new head. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-11 (/debrief) — three standing facts from the Lil thinking
runaway (#553/#555): one thinking decision per turn via `InferenceIntent.thinking`; evals of the chat
path run the app's router; the gate-vs-ruleset trap until #558. Confidence 0.85 (measured paired arms;
the #558 line retires with its fix).
Review: Kev + claude-opus-5.5, 2026-10-11 — #559 review fold: the router fact cites the code switch, not
just the ADR; the measured figure points at its eval file; the #558 bullet says when to delete it.
Review: Kev + claude-opus-5-5, 2026-10-13 — the #558 bullet retires with its fix: the gate now waits on
every check master's ruleset requires, read live. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-13 — two standing facts on top of the carry-forwards: act fast
with the measured house tooling (tdd.sh, --disable-xctest, the Debug compilation cache, land.sh,
parallel watches), and no brain auditions for now. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-14 (/debrief) — the release carry-forward gains the in-app event
path: a deep link is required, and the event's UI draft submission (platform null) is invisible to
`submit --platform ALL` until #605. Both hit live on the 1.1 release. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-14 — #605 lands: `submit` adopts the event's platform-less draft;
the carry-forward keeps the UI fallback until an API run proves it. Confidence 0.7.
Review: Kev + claude-opus-5-5, 2026-10-17 — Xcode Cloud builds only `release*` tags (`release_tag.py cut`):
the compute hours ran out on per-merge archives. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-21 — the same line names the local route (`release-local.sh`,
`upload-local.zsh`, `testflight.py notes`): 537–539 each shipped from hand-typed scratch scripts. Confidence 0.8.
Review: Kev + claude-fable-5.1, 2026-10-26 — two carry-forwards from the perf stream (#690, #691): "wire like the app"
now includes the responder's injected closures (the chat-curve ran `Budget.default` until #690) and how to count tail
hits; and an appended test can land in a trailing helper type past the suite's closing brace.
Review: Kev + claude-opus-5.5, 2026-10-28 — the header says what is live (both stores since 10-11 / 10-21), and the
auditions line carries Kev's two standing audition rulings (vision for Lil and Big; MoE Big closed on M1), which
lived only in session memory. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-28 (later) — Kev took the 10-28 audit's recommendations: try device work on
the devices before the PR loop (#655) with owed device checks riding the TestFlight notes; same-day PRs that clash
only on Review lines land in turn; score a heuristic on a blind set. Drift fixed: the classifier wants one "land" from
Kev per batch, runs 537–541, the search head ships on as the stub. Confidence 0.8.
Review: Kev + claude-opus-5.5, 2026-11-04 (overnight dream cycle, Kev: "clean up & align") — the freeze gets
its line (it lived only in memory); PCC is both store lanes since #585; the cancel-signature line says
"suspect", not "means", and that the hours are back; no `develop` branch; #609 and #728 cited over their
issues; precheck in the release chain; Info.plist joins the no-auto-pass list; repo-root paths; three
duplicate clauses cut. Every claim was checked on master 8b60c771. Confidence 0.85.
Open: auditions (10-18) vs the freeze (10-28) — does an audition run as measurement during the freeze? Kev's call.
Review: Kev + claude-opus-5.5, 2026-11-05 (Kev: "close off the open stuff") — the 11-05 dream cycle's audit, folded:
a CLAUDE.md/SECURITY.md/.claude docs PR needs two summons (`RISK_PROSE`, checked in pr_watch.py); the full list
outside the auto pass; `#if compiler` + `@available` stays right for newer FoundationModels API; the dropped-tag
signature and its -r2 re-trigger (build 544). Confidence 0.85.
Review: Kev + claude-fable-5.1, 2026-11-05 (debrief after #780 / TestFlight 545) — two release traps join the
Releasing line (uv-script shebangs; the Mac build left out of the TestFlight group), and a new carry-forward:
read a phone symptom from the phone's chat store, not a Mac replay. Confidence 0.85: each bit once today.
Review: same day (#782 fold) — both summoned passes read the phone-symptom bullet spliced inside Releasing;
it now follows Releasing's last line. No fact changed.
-->
Review: Kev + claude-fable-5.1, 2026-11-07 (Kev: "the PR flow does need some leaning out", on a reviewer's note that a
new contributor cannot parse the ceremony) — the Landing / granularity / CI-on-a-PR / never-merge-master / stacked-PR /
same-day-clash bullets (about 60 lines) moved VERBATIM to `macos/tools/ci/LANDING.md`, the runbook beside the scripts
that enforce them; this file keeps a short PR-loop bullet that paraphrases every ruling (both passes on cc42d2ce read
the first draft against the runbook and named the five it had dropped: the master-merge exception, stack retargeting,
`challenger` before heuristics, the two-pass mechanics, batching; all restored). No ruling changed. Confidence 0.85: the rules are unchanged and
`pr_watch.py` enforces the ones that matter; what a cold session loses is the long form, which the runbook link restores.

Review: Kev + claude-fable-5.1, 2026-11-09 (Kev: "Lift the freeze pal") — the freeze bullet becomes the record of the
freeze (10-28 → 11-09) and names the first 1.4 stream (#768, spike first). No other ruling changed. The 11-04 Open
(auditions vs the freeze) is moot now the freeze is over; the "Auditions are open again" bullet stands. Confidence 0.9:
the lift is Kev's word in-session; the stream pick was my recommendation, taken.

Review: Kev + claude-fable-5.2, 2026-12-03 (Kev: "make it easier to press on with the next local phase") — the freeze
bullet named the first 1.4 stream and a launch week that ended in November, four releases back. It now points at
`macos/ROADMAP.md`, re-swept the same day, and keeps the rulings still in force: ratings are the measure, #768 ships
nothing before its go/no-go, Kev posts, ideas go on #752, a store review jumps the queue. Dropped: "first 1.4 stream"
(1.4 shipped), the November post dates, and the #759 pointer (the roadmap has it). No ruling added.
Confidence 0.85: an independent read of this bullet against the old one found the #768 line missing from the first
draft, now restored; whether a cold session reads the roadmap first is unmeasured.

Review: Kev + claude-opus-5-5, 2026-12-03 (the 1.6.1 release debrief) — the store-copy bullet gains two traps from the
1.6.1 submit: a new version inherits the old What's New (precheck passes it because it isn't empty), and translated store
copy must not promise English-only matchers or ship unread privacy lines. No ruling changed. Confidence 0.85: both bit
today and were caught by hand; the precheck version-string check that would enforce the first is a follow-up.

Review: Kev + claude-fable-5.2, 2026-12-04 (Kev: "let's start working on version 2.0 with a QA run list of what I need
to test on Mac & iOS. That'll allow us to get code merged, and continue working") — the PR-loop bullet gains the 2.0
exception to device-before-PR: the check is written into `macos/docs/QA_2_0.md` in the same PR and run before the tag.
The words are Kev's; "in the same PR" and "before it is tagged" are my reading of how the list does that job. The #655
rule itself is unchanged and comes back when 2.0 ships unless Kev says otherwise. Confidence 0.8.
