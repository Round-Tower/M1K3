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
- **Where M1K3 stands is `macos/ROADMAP.md`** (re-swept 2026-12-03; 1.6.2 live on both stores since 12-12, master at 2.0.0;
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
  Kev runs that list's gate in full, and samples the rest, before 2.0 is submitted (Kev, 2026-12-28; the file
  says which check is which, and why).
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
  never showed the iPhone's recited opener (0/24 turns); the phone's `chat-history.sqlite` (plus its
  `-wal` and `-shm` sidecars under WAL), copied with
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

<!-- Signed: Kev + claude-fable-5.1, 2026-09-24; reviewed through 2026-12-13. Signature and review history: macos/docs/CLAUDE_MD_HISTORY.md — add new Review: entries there, not here. -->
