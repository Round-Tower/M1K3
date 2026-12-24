# CLAUDE.md — macos/

Guidance for Claude Code under `macos/`, the **live product**: M1K3, private on-device AI
with live voice, a knowledge graph, document memory, an embedded agent, call transcription,
a 3D avatar and an MCP server. The **macOS 26** app (`M1K3App/`, Swift 6.2, Liquid Glass +
on-device Foundation Models) is the primary shipping surface; the same `Sources/` package
graph drives the iOS 26 / visionOS 26 shell in `M1K3iOSApp/` (`M1K3iOS` / `M1K3visionOS`
targets in `project.yml`). `../app/` is the separate KMP Android effort.

Read on demand, not up front: `docs/MODULE_MAP.md` (every package target and its role;
the doc-drift CI job pins it to `Package.swift`), `ROADMAP.md` (what's next, kept live),
`PLAN.md` (the signed build log — append, never rewrite), `../.claude/project-memory.md`
(the session chronicle — its last block, only when continuing a thread).

## Build & test

```bash
swift test --parallel --disable-xctest       # the local full run: all Swift Testing, so skip the empty XCTest pass
                                             # (CI keeps plain --parallel: Xcode 26's swift test exits 1 with the flag)
tools/dev/tdd.sh M1K3VoiceTests [VoiceMood]  # inner loop: builds ONE test target, runs only its tests
swift build -c release --product M1K3MCP     # the stdio MCP server binary
xcodegen generate                            # project.yml is the source of truth; M1K3.xcodeproj is a gitignored artifact
xcodebuild -scheme M1K3 -destination 'platform=macOS' -skipPackagePluginValidation build | xcbeautify
```

- **CI** (`../.github/workflows/ci.yml`, `macos-26` runner, `M1K3_MLX_INTEGRATION=0`):
  `swift test --parallel` gates every compilable PR; the App-shell and iOS+visionOS
  xcodebuild jobs run on a PR only when the diff touches what they compile, and on every
  Swift-touching push to master/develop (a docs- or tools-only push skips them). Python under `tools/` is tested by the guards job, not the
  Swift job. **A `release*` tag starts Xcode Cloud → TestFlight** (`tools/asc/release_tag.py cut`;
  a master push no longer does, since 2026-10-17's compute-hours outage) — the one `Release`
  workflow archives `M1K3` + `M1K3iOS` into the single `app.m1k3` store record;
  `tools/ci/check_store_targets.py` pins the bundle-ID / privacy-manifest / Info.plist
  invariants it depends on.
- **No short wall-clock bounds in tests.** Swift Testing starts every test at once; on the
  3-core runner wall time is mostly pool wait. Separate the two outcomes by ≥ 30 s or
  assert which side acted (`tools/ci/check_wall_clock_bounds.py` enforces it).
- **Landing:** `tools/ci/land.sh <PR> [--passes N]` gates on `tools/ci/pr_watch.py`, whose
  rules are pinned in `test_pr_watch.py`; the pass rules (one by default) are in `tools/ci/LANDING.md`. The
  gate waits on every check master's ruleset requires, read live (#558). Verify a merge by `state` +
  `mergedAt`, never by an exit code. **A PR that conflicts with master runs no `pull_request` CI and gets no
  bot pass**, silently: when checks don't appear, read `gh pr view --json mergeable` first.

## The metallib wall

`swift test` cannot run MLX/Metal — the metallib resolves only inside a built `.app`. So
MLX / WhisperKit / Kokoro code is verified two ways: unit tests on the pure policy layers
against fakes (`M1K3_MLX_INTEGRATION=1` and `M1K3_AUDIO_INTEGRATION=1` switch on the heavy
and the speaker-playing suites — locally, never in CI; the audio one is the SYSTEM voice,
Kokoro is MLX/Metal and cannot run under `swift test` at all), and **`SelfTest.swift`** in
`M1K3App/`, the headless on-device harness: drop a `.m1k3-selftest.json` in
`~/Library/Containers/app.m1k3/Data/` keyed by env-var name (`M1K3_SELFTEST=1`, `_MODEL`,
`_MEMLOOP`, `_CHATEVAL`, `_KEYEVAL`, `_MEMSTAT`, `_MEMBLOCK`, `_OUT` — the file header
explains each), launch the `.app`, read the report. Mini (AFM) on macOS 27 is the
exception: `M1K3_AFM_EVAL=1 swift test --filter MiniLiveEvalTests`. A change touching
MLX / Metal / RealityKit / voice is **verify-by-launch** — name the verify owed rather than
claiming it proven from `swift test`.
An eval arm's app comes from `tools/eval/build_eval_app.py` (signed, from a clean commit): leave the
worktree untouched until it reports, or the stamp reads `-dirty` and it refuses; trust its report, not a
wrapper's exit code. The app's own logs: `/usr/bin/log show --predicate 'subsystem == "app.m1k3"'` (in
zsh, bare `log` is a builtin and finds nothing).

## Architecture in one breath

Protocol-seam first: pure, dependency-free logic in the core targets so `swift test`
drives TDD in seconds; heavy backends (MLX, WhisperKit, Kokoro/MLX, GRDB) isolated behind
protocols in their own targets. `M1K3App/` is a thin shell; `AppEnvironment` (+ its
`AppEnvironment+*.swift` extensions) is the composition root. Target by target:
`docs/MODULE_MAP.md`.

- **Brains** (`BrainTier.swift`): Mini (Apple Foundation Models — or Pocket shown as Mini where
  Apple Intelligence is blocked: `LFM3-1.7B` on the Mac and 6 GB+ phones, `LFM2.5-1.2B` on 4 GB phones), Lil (`Qwen3.5-4B-MLX-4bit` via MLXVLM — sees; exact-seed
  checkpoints because its MambaCache never trims),
  Big (`gemma-4-12B-it-4bit`, 16 GB floor, excluded on mobile). First run is Mini-first
  (`HelloView`); Lil/Big are opt-in upgrades. The why: `docs/MODEL_CHOICES.md`.
- **LiteRT-LM** (`M1K3LiteRT`, ADR 0013) can run the Gemma 4 E-series instead of MLX, eval-only: linked
  only when `M1K3_LITERT=YES`. Its KV window is allocated up front and sets decode speed (16K answers 17%
  faster than 32K), and each window size leaves its own GPU cache in `Caches/litert`. The eval default window
  is 16K (`LiteRTWindow.standard`); `--litert-window 32000` still reaches 32K. LiteRT pins (the bundle and the
  four tokenizer files) live in `LiteRTCatalogue`, passed to the downloader per call, never in `PinnedWeights`.
  A change to its pins, downloads or sends is proven by `tools/eval/litert_drill.py` (resume, tamper, no network).
- **Tool calling** (`LocalAgent.run`): native when the brain has a resolvable tool-call
  format — Qwen3.5 → `.qwen35` (+ `Qwen35CallRepair`), gemma-4 → `.gemma4` — else the ReAct floor.
- **MCP, two surfaces:** the in-app HTTP server on `127.0.0.1:4242/mcp` while the app
  runs (`M1K3App/MCPHostController.swift`), and the `M1K3MCP` stdio binary
  (`docs/MCP_SETUP.md`). `ask_m1k3` is submit-and-poll: ~8 s inline, then a job id for
  `get_answer`; `list_jobs` recovers lost ids.

## Conventions specific to this repo

- **Everything is `app.m1k3`** — bundle ID, log subsystem, Keychain, sandbox container
  (renamed from `dev.murphysig.M1K3` 2026-06-14; translate old refs on read). MLX weights
  live inside the container under `Library/Application Support/models/<org>/<repo>/`,
  never Caches (macOS purged the brains twice, #92). `DEVELOPMENT_TEAM` is pinned in
  `project.yml` — a stable signing identity keeps Keychain/TCC grants.
- **`Package.swift` pins mlx-swift-lm to the 3.33.x tag line and mlx-swift to 0.33.x, together**
  (2026-11-28: 3.33.0 for LFM3; its manifest requires mlx-swift 0.33.x). A mlx-swift
  MINOR move bumps `MLXEmbeddingService.kernelTag` (a guard test enforces it) and so re-indexes
  every store once. Kokoro links raw MLX, so an MLX bump owes a voice launch check. In 3.32.x+
  `UserInput.Image` is a struct with a `source` enum, and `newCache(parameters:)` throws. Since 3.33
  a `<think>` family's reasoning would stream as `Generation.reasoning`, which our loops drop:
  `RawGenerationStream` clears `reasoningConfig` on every loaded container, so thinking stays in `.chunk`.
  `tools/ci/dep_freshness.py` says what's behind, **who caps it** and which missed
  release notes matter (a weekly "📦 Dependency freshness" issue runs it). Dep bumps are probe-first
  (`swift package resolve`) and **every bump owes a gemma-4 native tool-call
  smoke**: `M1K3_SELFTEST_CHATEVAL=1 M1K3_SELFTEST_CHATEVAL_BRAINS=big
  M1K3_SELFTEST_CHATEVAL_KINDS=tool-use` (the 08-08 bump took tool-use 5/5 → 0/5 and only
  the smoke caught it).
- `xcodebuild` needs `-skipPackagePluginValidation` (mlx-swift's `CudaBuild` plugin).
- **`rg -rn` is a footgun** — `-r` is `--replace`. Use `rg -n`.
- Parallel sessions share `macos/.build` and the index: commit from an isolated worktree
  off `origin/master` and stage only your own paths (`git add -A` sweeps other sessions'
  uncommitted files).
- SwiftLint pre-commit is advisory; pre-existing length/cyclomatic violations on large
  files are a standing "don't chase" set.
- **Provider façades forward every capability.** An `as?` capability protocol on an `InferenceProvider`
  is forwarded by BOTH `SwappableInferenceProvider` and `RuntimeInferenceProvider` in the same commit,
  with a test through the façade; never cast a provider to a concrete type (ask `BackendRouting`).
- **A new persisted `Codable` field is Optional.** The synthesized decoder ignores defaults, so an old
  record throws `keyNotFound` and the whole file is lost; pin it with a strip-the-key decode test.
- **Docs move in the same commit as the code.** A new `.library` product, app surface, or
  type moved between the app and `Sources/` updates `docs/MODULE_MAP.md` (CI-pinned), the
  surface tables in `../README.md` / `../CONTRIBUTING.md`, and `docs/IOS_VISIONOS_PORT.md`.

<!-- Signed: Kev + claude-fable-5.1, 2026-09-25, Confidence 0.85, Prior: Unknown (the file
carried no signature). Leaned from 254 lines / 23 KB to ~90 lines: the Module map moved to
docs/MODULE_MAP.md (drift checker repointed), CI + landing detail lives in tools/ci/LANDING.md and
.github/workflows/README.md, SelfTest key prose lives in the file header. Every fact kept is
one a cold session needs before its first edit. Open: anything that turns out to be missed
on turn one goes back — measure at the next /retro. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.85 — the dep-bump bullet points at
tools/ci/dep_freshness.py (what's behind, who caps it); the WhisperKit/swift-transformers clash it
named is gone with WhisperKit 1.x. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-08, Confidence 0.85 — Lil is Qwen3.5-4B (VLM) again. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.8 — the MLX pin bullet: back on the 3.32.x / 0.32.x
tag pair; the kernelTag re-index and the voice-check obligations named. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-13, Confidence 0.85 — the Landing bullet: master's ruleset
requires eight checks now, and the gate reads them live (#558); "no required status checks" was stale. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-13, Confidence 0.8 — Build & test: `--disable-xctest` (no test
imports XCTest) and tools/dev/tdd.sh, the one-target inner loop; `swift test --filter` rebuilt every
dependent test bundle and ran an empty XCTest pass. -->
<!-- Review: Kev + claude-opus-5-5, 2026-10-17, Confidence 0.85 — CI: a `release*` tag starts Xcode Cloud, not a
master push (the compute hours ran out on per-merge archives); `tools/asc/release_tag.py cut` cuts one. -->
<!-- Review: Kev + claude-opus-5.5, 2026-10-21, Confidence 0.8 — two conventions promoted from auto-memory
(the façade forwarding rule and the Codable keyNotFound trap) when MEMORY.md went 135 → 36 lines; both bit
in-session before they were written down. -->

Review: Kev + claude-fable-5.1, 2026-11-07 — the two pointers to the root CLAUDE.md's landing rules now name `tools/ci/LANDING.md`, where they moved.
Review: Kev + claude-opus-5-5, 2026-11-28 — the MLX pin bullet: 3.33.x / 0.33.x (LFM3), and the RawGenerationStream seam that keeps thinking in `.chunk` on 3.33. Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-11-29 — the Brains line: Pocket is LFM3-1.7B on the Mac and 6 GB+ phones, LFM2.5-1.2B on 4 GB phones (BrainTier.pocketModelID). Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-12-18 — promoted from the LiteRT session: a conflicting PR runs no CI, the eval-app
build needs a clean tree and `/usr/bin/log` (not zsh's `log`), and a LiteRT line under Architecture. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-12-18 — the LiteRT line: the eval default window is 16K, 32K still reachable. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-12-18 — the LiteRT line: its pins live in `LiteRTCatalogue` and reach the downloader per call (ADR 0013). Confidence 0.85.
Review: Kev + Claude Code, 2026-12-24 — the LiteRT line names its drill. Confidence 0.9.
