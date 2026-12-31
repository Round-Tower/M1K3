# M1K3 for Android (Kotlin Multiplatform)

Privacy-first, on-device AI via Kotlin Multiplatform. Your device is the cloud: the brains run on the phone. What uses the network is under Privacy below (ADR-0006 is the contract).

Note on naming: the product is **M1K3**. The internal `Ma*` class/file
prefix (`MaTheme`, `MaButton`, `MaBridge`, …) is a historical
design-system prefix from an earlier working name — it is not
user-facing and is not being renamed.

The applicationId is `app.m1k3`; the namespace and Kotlin package are `app.m1k3.ai.assistant`. Check which package is running before trusting a device result (a stale April build once had the old id).

## Commands
```bash
# Build
./gradlew :composeApp:assembleDebug
# installDebug and connected*AndroidTest hit EVERY attached device, Kev's own phone included.
# Never run them with his Pixel attached: adb -s <serial> install -r <apk> instead.
./gradlew :composeApp:installDebug
# The R8 build for a phone (release, debug-signed, arm64 only; docs/adr/0010)
./gradlew :composeApp:assembleOptimized -Pm1k3.abis=arm64-v8a

# Beside the Play build on Kev's phone (the store's signature refuses a local build over it): its own id, its own data
./gradlew :composeApp:assembleOptimized -Pm1k3.abis=arm64-v8a -Pm1k3.idSuffix=.try

# A build on Play's internal testing track is one command, from any branch (docs/PLAY.md).
# It tags HEAD, pushes, watches the run and reads the LANDED line. Without --yes it only says what would go.
../tools/play/ship.py build --yes
# The store listing (app/store/play/: words, icon, screenshots) goes the same way:
../tools/play/ship.py listing --yes

# Test
./gradlew :composeApp:testDebugUnitTest           # Unit tests
# Instrumented tests: never connected*AndroidTest (it uninstalls the app and its brains, on every
# attached device). On the emulator: ../tools/eval/android/emu.py canary, or install both APKs by
# serial and `am instrument` the class.

# Single test class
./gradlew :composeApp:testDebugUnitTest --tests "*.MemoryRepositoryTest"

# Native: always built -DCMAKE_BUILD_TYPE=Release, even for assembleDebug. After any native or
# CMake flag change, rm -rf composeApp/.cxx (CMakeLists.txt sets FORCE'd cache vars; a stale cache
# keeps the old ones). Confirm a native change shipped by the merged .so's mtime. IDE clang errors
# in nativeShared/ma/*.cpp are noise: verify with ./gradlew :composeApp:externalNativeBuildDebug

# Android on-device model eval (best model for the hardware, evaled, not
# assumed — see tools/eval/android/README.md)
cd ../tools/eval/android && ./run.py --device <serial> --models qwen35_0b8 \
  --fixtures standing --out runs/<name> && ./scorecard.py runs/<name>
# On the dev emulator: ./emu.py eval <name> <models> standing   (and ./emu.py canary)
```

**A fresh worktree does not build until it has two things the checkout leaves out:** `git submodule update --init app/composeApp/src/androidMain/cpp/llama.cpp` (no `--depth`, no `--reference`: the main copy is shallow and is refused) and a copy of `app/local.properties`. The unit tests run without the first.

**A phone's country is never its locale.** Kev's Pixel is English (United States) in Ireland: ask the network, then the SIM, then the setting (`CareCountry`).

## Test Performance

**gradle.properties is optimized for fast test execution:**
- Parallel builds (6 workers)
- Kotlin incremental compilation + caching
- ParallelGC for faster builds
- Kapt optimization for annotation processing

**PRs touching code/config under `app/` run Android unit tests (`.github/workflows/android-ci.yml`; `app/**/*.md`-only edits are excluded).** `ci.yml` has no Android job so master's ruleset checks stay unchanged, and `android-play.yml` runs the unit gate + store bundle on `android-*` tags. Local `./gradlew :shared:jvmTest :composeApp:testDebugUnitTest` remains the fast loop.

**Landing an `app/` PR:** `pr_watch.py` counts no auto review pass for `app/` Kotlin (its `AUTO_PASS_PATTERNS` cover `macos/` only). Summon `@claude review` twice at once, confirm `Android CI (unit tests)` is green (it is path-filtered outside master's ruleset, so `pr_watch.py` does not wait for a pending run), then `macos/tools/ci/land.sh <PR> --passes 2`.

**Instrumented test names:** minSdk 27 means DEX rejects backtick names with spaces in `androidInstrumentedTest`; camel-case them there (backticks are fine in commonTest, jvmTest and androidUnitTest).

**TDD + Domain-First Workflow:**
1. **Domain first** - Can this logic live in `domain/`? If yes, put it there.
2. Write failing test first (Red)
3. Implement minimal code to pass (Green)
4. Refactor while keeping tests green
5. Use `runCurrent()` in coroutine tests to avoid `advanceUntilIdle()` cleanup issues
6. Disable background jobs in ViewModels during tests with constructor params

## Structure

Two Gradle modules — `:shared` (pure Kotlin domain) and `:composeApp`
(Android app, Compose Multiplatform UI + Android platform code):

```
├── shared/src/
│   ├── commonMain/kotlin/app/m1k3/ai/domain/
│   │   ├── ai/               # LlmModel, M1K3Tier, InferenceTuning
│   │   ├── voice/            # VoiceLoopMachine, SilenceEndpointer
│   │   ├── chat/             # ChatFormat, ContextAssembler
│   │   ├── rag/              # Intent, IntentClassifier
│   │   ├── memory/           # MemoryChunk, SemanticChunker
│   │   ├── passages/         # Personal-knowledge domain
│   │   ├── repositories/     # Interfaces (Knowledge, Memory)
│   │   └── usecases/         # Business logic orchestration
│   └── commonTest/
├── composeApp/src/
│   ├── commonMain/kotlin/app/m1k3/ai/assistant/
│   │   ├── ai/               # AI interfaces, BaseLlmEngine
│   │   ├── chat/              # ChatScreenViewModel, ChatUiState
│   │   ├── voice/              # VoiceLoopController, VoiceTurnRunner
│   │   ├── embedding/           # EmbeddingEngine, EmbeddingEngineManager
│   │   ├── memory/                # MemoryManager, MemoryDataSource
│   │   ├── design/                 # Ma* design system (see naming note above)
│   │   └── di/                      # Koin modules
│   ├── androidMain/         # Android implementations
│   │   ├── ai/ma/            # Ma — our llama.cpp JNI bridge
│   │   ├── embedding/         # MiniLM, Gemma engines
│   │   ├── stt/, tts/          # Speech recognition, text-to-speech
│   │   ├── ui/                  # VoiceScreen, ChatScreen, SettingsScreen
│   │   └── tools/                # AndroidToolRegistry, executors
│   └── commonTest/
└── docs/adr/                # Architecture decision records
```

## Stack
Versions are `gradle/libs.versions.toml`'s; numbers copied here went stale (they were four months
old on 2026-12-11). Kotlin Multiplatform + Compose Multiplatform, SQLDelight + SQLCipher (AES-256 at
rest), ONNX Runtime (the Kokoro voice, among others), LiteRT-LM (Big), ML Kit GenAI (Gemini Nano as Mini).
minSdk 27 (Android 8.1), targetSdk 36. The store bundle is arm64-v8a only.

## AI Models
- **Mini M1K3** — Qwen3.5 0.8B; on a phone where Gemini Nano (ML Kit / AICore) is ALREADY on the device, Mini answers with that instead (`SystemBrain.kt`). M1K3 never starts Nano's download. Suggested under 4 GB.
- **Lil M1K3** — Qwen3.5 2B. Suggested at 4 to 7 GB.
- **Big M1K3** — Gemma 4 E2B. Suggested at 8 GB and up. The only brain that sees, hears and carries memories (and writes down recordings where the ears are not here).
- **M1K3's ears** (tinyasr, 34 MB, asked for in Settings > Voice or the recorder; ADR 0016) write recordings down with any brain, and hear voice mode and dictation in the phone's first language if it is English, Spanish, Italian or Portuguese. Without them: Big for recordings, the phone's `SpeechRecognizer` for voice. Its library is committed: after touching `third_party/tinyasr` or `tools/ear/m1k3_ear.c` run `tools/ear/build.sh` (needs rustup's Android targets) or `EarLibraryTest` fails.
- RAM is total memory rounded DOWN to whole GiB, and it only sets the suggestion: every brain is offered on every phone.
- **Engines:** `Ma` (our own JNI bridge to llama.cpp; GGUF Q4_K_M, GBNF grammar-constrained native tool calling) serves all three. Big also runs on LiteRT-LM, CPU or GPU, and **a new Big is LiteRT · CPU** (Kev, 2026-12-10; `BigEngineChoice.kt`, ADR 0008). See `M1K3Tier.kt`.
- **Qwen3.5 GGUFs come from unsloth, not bartowski:** bartowski's carry an MTP head mainline llama.cpp refuses (`HttpModelDownloadManager.kt`).
- **Qwen's chat template opens `<think>` itself**, so the native path uses `StreamingThinkTagParser(startInThinking = true)`. `stripNativeTemplatePrefix` strips template role markers only, never content tags. Whether to think is `ThinkingPolicy`'s call.
- **`ma_core.cpp`:** prompt decode is chunked by `n_batch` (upstream asserts on longer calls); a quantized KV cache (Q8_0) needs flash attention.
- **EmbeddingGemma-300m**: embeddings (768-dim, GGUF via the Ma bridge — same runtime + tokenizer as the brains). About 334 MB, fetched only after a yes (the card on Documents, or Settings ▸ Grounding; `NotesSearchStore`). Until then a note is found by its exact words, and notes saved meanwhile get their vectors when the file arrives. A note is offered to the brain only at or above a measured nearness (`PassageRelevance`, 0.27 for this embedder; `docs/evals/2026-12-11-passage-floor`), and Big on LiteRT · CPU alone is handed notes under a measured header (`NoteLines`; Big on llama.cpp and Mini did WORSE with it, Lil and LiteRT · GPU are unmeasured): do not reword it, widen it or move the floor unmeasured.

## Key Patterns
- Sealed classes for UI state
- `expect`/`actual` for platform code
- Koin for DI (`di/` modules)
- Flow for async streams
- **Never mount Filament/3D before the brain is resident.** The fox goes only behind `Companion3DPolicy`; co-initialising them once hit 7 GB RSS and the system killed the app.
- **Never `runBlocking` an ML Kit or AICore probe on main:** it answers through a main-looper callback and deadlocks (ANR). Use `SystemBrainResolver`.
- **A prompt change is read, not counted.** Run the on-device eval and read every answer (`earlier` turns too): word checks passed "I remember you asking about dinner". One run varies; the persona (`M1K3Persona.compactWiring`) is held to 60 words and one added sentence shifts every answer, so length and the like ride under the question (`AnswerStyle`).
- **What rides a plain turn on Big:** the last two plain exchanges as real turns (`ChatHistory`, noted at `ChatEvent.Complete`), then memories as a turn, then the question. Web, tool and read answers never re-enter the prompt. Memories ride when the person speaks of themselves, shares a word with one, asks for a suggestion ("suggest a dinner"), or follows up an ask that carried them (`MemoryPick.forTurn`; `MemoryAsksBlindSetTest` scores the suggestion rule on a half never read). The embedder was measured for this and cannot pick a memory by inference (`docs/evals/2026-12-16-memory-asks`): do not add a cosine floor for memories.
- **A command is read, not written by the brain (ADR 0014).** `ToolAsk` reads a plain ask from the person's words and the tool runs first; no brain on any engine is handed a tool that changes the phone (given them, Big acted on 14 of 150 near-misses and Mini on 2). The torch is not a tool (Kev, 2026-12-16): an ask for it gets `ToolAsk.leftToThePhone`. The volume is read only when plainly asked for. A change to `ToolAsk` is scored by `ToolAskBlindSetTest` on the unread half of `docs/evals/2026-12-15-tool-asks/blind-set.json`: counts only, never open the odd-numbered items, and the bar is no not-ask acted on. The phone's tools are pinned in `AndroidToolRegistryRehearsalTest`.
- **Clear words about dying or self-harm get fixed words first** (`domain/care`, #1045): before any brain, search, tool, memory or page, and the chat after is quiet (no tools, web, memory or chips). Words, numbers and patterns are the Mac's, held to its two Swift files by `CrisisReplyMacParityTest`: change them there first. The country is the network's, then the SIM's, then the region setting's (`CareCountry`). Never put a number in a prompt, never log it, never call it detection. Unclear wording still goes to the brain like any message.
- **A page the brain writes opens sealed (ADR 0015).** No script, no network, and `ArtifactSandboxPolicy.disarm` first: the rules ported from the Mac still let `<link rel="preconnect">` connect on Android's WebView. `ArtifactSealCanaryTest` is the proof (seven tests, two of them the picture channels with the CSP taken out) and must pass, with its controls, after any change to `ArtifactView.kt`, the policy, the formatter or `ArtifactHouseStyle`. Run it with `tools/eval/android/emu.py canary` (it builds both APKs, installs them on the emulator by serial and reads the verdict); **never `connected*AndroidTest`**, which uninstalls the app and its downloaded brains. Never turn JavaScript on for a page: what a page does when touched is CSS in the app's sheet, and a tap is felt through `PageFeel`'s signals.
- **A kept memory that is a limit is said again under a suggestion ask** (`MemoryLines.SUIT_ME`): without it Big broke the limit in about 5 of 20 hard asks (beef for a vegetarian, peanut butter with a peanut allergy kept), with it 1 to 4 of 20 over ten runs: the count moves run to run, and with the hour, which is in every prompt (`DeviceContextFormatter`). Compare wordings in one sitting, more than one run each. Change its words, or the memories' opening, only with `fixtures/memory-limits.json` run again and every answer read: its word checks are wrong both ways (`docs/evals/2026-12-16-memory-limits`). Never describe M1K3 as keeping to an allergy.
- **A page is asked for in a chat of its own** (`MakingAsk`: a page, a quiz, flashcards, a guide): a brief and the ask, no persona, chat, memory or note. The brain writes the body and no CSS; `ArtifactHouseStyle` is the look, set in the person's `ReadingMode` with its colours held to WCAG AA by a test (the pixel face is the title only: Kev found it "too heavy and unreadable" anywhere else). An ask must name its subject ("quiz me on this" is the plain turn's, which has the chat). CSS in the sheet never puts a `:has()` inside a `:has()`: the engine drops the rule. A brief's words change only with `fixtures/making.json` run again and the pages read (`docs/evals/2026-12-16-pages`).
- **A tool runs only from words the person typed or said to M1K3.** Text another app hands over, by Share or by "Ask M1K3" over a selection (`SharedIn`; `ownWords = false`), is answered and nothing more: no `ToolAsk`, no page route, no tappable link, not said back later, and no web search. A search that would have run is offered under the answer as the chip's draft, for the person to read and send (`ChatResponse.searchWithheld`; Kev, 2026-12-17: ask first), and a bare "search the web" typed after it drafts it too (`WebGrounding.HELD_THEIRS`). The draft holds only what can be seen. Known gap: who wrote a message is not stored, so after the app is closed and reopened a bare search inside ten minutes can still borrow another app's text.
- **A link is tapped only by `LinkOpenPolicy`:** the person's own always; one M1K3 wrote only when its turn held nothing from outside (no web, page, tool, note, memory, picture, Home fact), and never in a chat reopened from History.
- **A recording is found by the sentence** (`TranscriptChunker`, whole sentences to 40 words): in 300-word pieces 5 of 12 questions found their answer, this way 12 (`docs/evals/2026-12-31-recordings`). "Hear it" under an answer (`RecordingMoments`, `MomentFinder`) shows only where a sentence of a recording shares two words with the question and answer, one of them new in the answer, and plays from that word's time (`<start>.times` beside the WAV; none when a brain wrote it down).
- **EmbeddingGemma 2 (int4, LiteRT) was auditioned for notes and not taken**: better at ranking, no gap for a floor (`docs/evals/2026-12-31-embedder-2`; its blind set is unopened). A new embedder gets its own rule, written first.
- **What an engine can do is the engine's own word, never the brain's name.** Big is `Gemma4_E2B` in `currentModel` whichever engine reads it, so `currentModel.runtime` says llama.cpp while LiteRT answers. Ask the loaded engine (`BaseLlmEngine.keepsPromptPrefix`, `MediaCapable`, `PromptMeter`); a new engine answers those and nothing in the chat changes. Every load and swap runs through `ChatScreenViewModel.loadBrain`, one at a time: a brain still loading cannot be freed.
- **A follow-up (`FollowUp`) is offered only under a plain turn** (`ChatResponse.plainTurn`): a tap sends it at once as the person's own words (Kev, 2026-12-24), so nothing from another app, a page, a document, a note or a tool may have shaped it.
- **Android's regex engine refuses a bare `}`.** Write `\}`. The JVM the unit tests run on takes it, so voice mode crashed in builds 20 and 21 with every test green; `AndroidRegexTest` reads the source for it.
- **M1K3 says hello, and no brain is asked.** An empty chat opens with a line from `Greeting` (domain: hand-written, picked by the clock, the day's first one with the time and the name the person gave M1K3, never a guess from the phone's account), typed in under the wordmark in the pixel face (the dyslexia-friendly reading mode keeps its own); a hello's day turns at five in the morning, not midnight (`Greeting.dayOf`); voice mode opened from inside the app says a few words first (`VoiceLoopEvent.Welcome`), and says none when the Talk shortcut or the assist trigger opened it (it listens at once, or opens paused when Talk did not come through M1K3's own entry). The line is never a message, never stored and never sent to a brain (`ChatUiState.hello`; `ChatScreenViewModelGreetingTest`). A hello is counted only when it landed in front of the person or its welcome was begun (`ChatScreenViewModel.helloLanded`, `Greeter.said`): asking a `Greeter` for a line writes nothing, so an eval's chats do not use up the day's. A generated welcome was tried and removed: the brain greeted itself. Change a line in `Greeting` freely; its tests hold the rules (short, no filler, no promise about privacy, nothing about memory).
- **A new screen is added with `screen(route)`, not `composable(route)`** (`MainActivity`): it gives the screen an opaque backing, or the one behind shows through while they change places. Going back is one change however it is asked for (`ScreenChange.backEnter`/`backExit`, passed as both `pop*Transition` and `predictivePop*Transition`): leave the predictive pair unset and navigation-compose 2.10 shrinks the leaving screen to 0.7 on every back swipe.
- **The emulator is driven by `tools/eval/android/emu.py`** (`start`, `install`, `canary`, `eval <run> <models> <fixtures>`, `adb ...`): it talks to `emulator-5560` by serial and refuses a phone. It dies at the background time limit: start it with the longest timeout before a long eval, or the run hangs on a dead device. Read a run with `tools/eval/android/answers.py runs/<name>`, which prints every answer and only a count for a held-out set.
- **`*.png` is gitignored.** A new picture asset needs `git add -f` and a test that it is there (`FoxPreviewFramesTest`), or the Play build ships without it and says nothing.
- **SQLite:** `IN (...)` does not keep input order (re-sort in Kotlin), and the test driver doesn't turn on `foreign_keys`, so repositories cascade deletes by hand.

## Domain Layer First (IMPORTANT)

**All shareable business logic goes in `domain/` as pure Kotlin—no platform dependencies.**

This is as important as TDD:
1. **Testable** - Unit tests run instantly without emulators/mocks
2. **Shareable** - Works across Android, iOS, Desktop
3. **Maintainable** - Clear separation from platform noise

### Domain Structure
```
domain/                 # shared/src/commonMain/kotlin/app/m1k3/ai/domain, by subject
├── chat/            # a turn: MakingAsk, ChatHistory, LinkOpenPolicy, artifact/ (pages)
├── memory/          # KeptMemories: what is kept, picked and said back
├── tools/           # services/ (ToolAsk, ToolFilter: what an ask is), web/ (WebGrounding)
├── home/, launch/   # M1K3 Home and the ways in
├── ai/, system/     # brains, their config, the persona
├── repositories/    # data access interfaces
└── usecases/        # orchestration that needs more than one of the above
```

### When to Use Domain Layer
- Business logic (validation, calculation, transformation)
- Use cases (orchestrating multiple operations)
- Entity definitions (data models)
- Service interfaces (contracts for platform implementations)

### When NOT to Use Domain Layer
- Android Intents, Context, Views
- iOS UIKit, CoreData
- Platform-specific APIs (Camera, Sensors)

### Pattern: Interface in Domain, Implementation in Platform
```kotlin
// shared: domain/tools/web/PageFetcher.kt
interface PageFetcher {
    suspend fun fetch(url: String): PageFetch
}

// composeApp: androidMain/.../web/PageReader.kt
class PageReader(...) : PageFetcher {
    // Android's HTTP stack; the domain decides when a page may be read
}
```

## Privacy
- **Your device is the cloud.** The brains run on the phone.
- **What uses the network** (read from the code, 2026-12-11; `PageReader` added 2026-12-15): `HttpModelDownloadManager` (Hugging Face: the picked brain, Big's projector, Kokoro, the ears, and EmbeddingGemma, each only after a yes); `WebSearchExecutor` (DuckDuckGo, **ON by default**, one switch off), the private WebView a tapped source or a tapped link in a chat opens in, and `PageReader` (one GET of a web answer's first source, only on a tap of "Read <site>", under the same switch); `AddressLookup` (Android's Geocoder, on a tap); mDNS on the LAN with Home's Network sense on; Android's `SpeechRecognizer` where the phone has no on-device recogniser and M1K3's ears are not here; ML Kit's own anonymous usage and crash counts to Google where Gemini Nano is Mini. See `docs/adr/0006-user-initiated-network.md`.
- **Every download is accepted first** (Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice animation for each required"). `HttpModelDownloadManager` refuses a file with no yes on record (`DownloadConsent`, `DownloadGate`; `DownloadNeedsAYesTest`). A yes is written only by a control that names the size and the host (onboarding's pick, the brain ask `BrainFetchAsk`, the notes card and row, the voice row, the Look panel's button). It lasts until the file lands, the fetch stops or it is cancelled, it is left out of backups, and it is never a standing permission: a touch on a brain always asks (`askThenFetch`), whatever is on record. Loading an engine never fetches. A new download needs its own ask and its `DownloadArrival` picture.
- **Never write "nothing leaves the phone", "user-initiated only" or "no data collected"** in copy, docs or a listing: the list above is why. The Play listing's words (`store/play/listing/en-US.md`) are the checked wording.
- **No analytics, telemetry, or crash reporting of our own.** `ManifestPrivacyTest` (instrumented, so device-only) checks the known SDK class names; it cannot catch a new network caller.
- **A `ToolFilter` change is scored on a blind set** written without seeing the code, including private questions about third parties ("What was Tom's diagnosis"). Sets of "my" questions alone missed the leak.
- **Talk starts listening at once only through the non-exported `.TalkShortcut` alias**: the referrer can be spoofed. A locked phone's card can't start listening.
- **SQLCipher** (AES-256) holds chats, memories and notes. `SqlCipherEncryptionTest` (instrumented) is the trip-wire that the database really is encrypted. Recordings' audio is not encrypted by M1K3. Auto Backup is on (Kev, 2026-12-06) and carries settings, the typed name included; the database is left out.

## Docs
- Build/architecture overview: `README.md`
- AI details (historical design rationale, banner-guarded): `AI_ARCHITECTURE.md`
- ADRs (kept current): `docs/adr/`
- Delivery to testers and the Play listing: `docs/PLAY.md`
- Reference architecture (Mac-native flagship): `../macos/CLAUDE.md`
