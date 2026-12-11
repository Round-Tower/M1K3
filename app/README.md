# M1K3 for Android — local, private, on-device AI

> On-device chat. Your device is the cloud. What uses the network is listed
> under "Privacy, stated once" below, and in `docs/adr/0006-user-initiated-network.md`.

## Overview

M1K3 for Android is the mobile counterpart to
[M1K3](../macos/CLAUDE.md) (the Mac-native SwiftUI flagship), built with
Kotlin Multiplatform. The brains run on the phone, and chats, memories and
notes are stored there, encrypted.

### Brain ladder

M1K3 matches its intelligence to your hardware (`M1K3Tier.kt`) — every
device gets the best M1K3 it can carry:

| Tier | Suggested for | Model | Engine | Feel |
|------|---------------|-------|--------|------|
| **Mini M1K3** | under 4 GB | Qwen3.5 0.8B, or Gemini Nano where it is already on the phone | llama.cpp, or ML Kit / AICore | Fast and focused |
| **Lil M1K3** | 4 to 7 GB | Qwen3.5 2B | llama.cpp | Sharp and capable |
| **Big M1K3** | 8 GB and up | Gemma 4 E2B | LiteRT (CPU by default, GPU one touch away) or llama.cpp | Sees, hears, uses memories |

Memory is the phone's total RAM rounded DOWN to whole GiB, so a phone sold
as "8 GB" that reports 7.4 GiB is suggested Lil. The suggestion is only a
suggestion: all three brains are offered on every phone, and any can be
picked. A new Big fetches LiteRT's own file (about 2.6 GB) since
2026-12-10 (`BigEngineChoice.kt`, `docs/adr/0008`).

### Key features

- **On-device chat** — llama.cpp via our own `Ma` JNI bridge
  (`composeApp/src/androidMain/cpp/llama.cpp` submodule), with native
  GBNF grammar-constrained tool calling; Big also runs on LiteRT-LM.
- **Look and listen (Big only)** — a photo, a picked picture or 8 seconds
  of sound, read on the phone and dropped (`ui/LookPanel.kt`).
- **Full-screen voice mode** — M1K3 owns the turn boundary (not the
  recogniser): silence/politeness-aware endpointing, barge-in, spoken
  replies via platform TTS by default.
- **Personal knowledge (RAG)** — import your own notes/text as Passages
  (text and Markdown files, or a pasted note; no PDF);
  embedding-backed retrieval with keyword fallback. No bundled trivia
  corpus — your content is the corpus.
- **Memories** — only what the user asks M1K3 to keep ("remember that…",
  or added on the Memories screen); nothing is distilled from chats, and
  only Big carries them into answers (`docs/adr/0012`).
- **Recorder** — a voice note of up to 10 minutes; Big writes down what
  was said, and the transcript is filed under Documents (`docs/adr/0013`).
- **M1K3 Home** — an optional launcher, with senses (usage, notifications,
  calendar, place, nearby, network) that are each off until switched on
  (`docs/adr/0009`), and a Game of Life live wallpaper.
- **Eco metrics** — `cloudBytesAvoided` vs. what a cloud round-trip would
  have cost, plus real bytes for the two user-initiated network paths.
- **A face** — the pixel face, or the Phosphor Fox in 3D (Filament) when
  the phone has the memory to spare (`Companion3DPolicy.kt`).

### Privacy, stated once

The brains run on the phone. What uses the network (read from the code on
2026-12-11, for the Play listing; the listing's words say the same):

- **Downloads from Hugging Face, each only after a yes:** the brain that is
  picked, Big's vision projector on llama.cpp, the optional Kokoro voice,
  and EmbeddingGemma (about 334 MB, the model that finds a note by its
  meaning, pinned to a commit and a hash). Every one is asked for on a
  control that names its size and where it comes from, and the downloader
  refuses a file with no yes on record (ADR 0006's 2026-12-11 addendum). Until 2026-12-11 EmbeddingGemma
  fetched itself at first launch.
- **Web search (DuckDuckGo), ON by default.** One switch in Settings turns
  it off. A tapped source opens in a private WebView.
- **Speech recognition** is the phone's on-device recogniser where Android
  has one; otherwise the phone's default, which may use the network.
- **Gemini Nano (Mini, where it is already on the phone; M1K3 never starts
  its download)** runs on the phone, but
  Google's ML Kit library sends Google anonymous usage and crash counts
  (ADR 0006's ML Kit addendum).
- **Street lookup** for a pinned place, on a tap, through Android's Geocoder.
- **mDNS on the local network**, only with Home's Network sense on.

M1K3 has no analytics, telemetry or crash-reporting SDK of its own
(`ManifestPrivacyTest`, an instrumented test, checks the known class names;
it cannot catch a new network caller). Chats, memories and notes are in a
SQLCipher database. Recordings' audio is not encrypted by M1K3 and is left
out of backup. Android's Auto Backup is on: it carries settings, including
the name the user typed, and leaves the database out. See
`docs/adr/0006-user-initiated-network.md` for the contract and its addenda.

## Quick start

### Prerequisites

- Android Studio Ladybug (2024.2.1+)
- JDK 17+
- Android device/emulator with API 27+ (Android 8.1+)

### Build & run

```bash
git clone https://github.com/Round-Tower/M1K3.git
cd m1k3/app

# Build debug APK
./gradlew :composeApp:assembleDebug

# Install on a connected device. This installs on EVERY attached device;
# to pick one, use: adb -s <serial> install -r composeApp/build/outputs/apk/debug/composeApp-debug.apk
./gradlew :composeApp:installDebug
```

Builds for testers go through Google Play's internal testing track, by one
command: `../tools/play/ship.py build` (see `docs/PLAY.md`).

### Test

```bash
# Fast unit tests (shared domain + composeApp)
./gradlew :shared:jvmTest :composeApp:testDebugUnitTest

# Single test class
./gradlew :composeApp:testDebugUnitTest --tests "*.MemoryManagerTest"

# Instrumented (needs a device/emulator — privacy invariants live here)
./gradlew :composeApp:connectedDebugAndroidTest
```

## Structure

Two Gradle modules — `:shared` (pure Kotlin domain, portable to a future
iOS target) and `:composeApp` (the Android app, Compose Multiplatform UI +
Android platform implementations):

```
app/
├── shared/
│   └── src/
│       ├── commonMain/kotlin/app/m1k3/ai/domain/   # Pure domain logic
│       │   ├── ai/          # LlmModel, M1K3Tier, InferenceTuning
│       │   ├── voice/       # VoiceLoopMachine, SilenceEndpointer
│       │   ├── memory/      # Memory domain entities
│       │   ├── rag/         # Intent, IntentClassifier
│       │   ├── brainlink/   # Brain at Home wire: pairing QR, SSE stream, 429/503
│       │   └── passages/    # Personal-knowledge domain
│       └── commonTest/
├── composeApp/
│   └── src/
│       ├── commonMain/kotlin/app/m1k3/ai/assistant/
│       │   ├── ai/          # AI interfaces, BaseLlmEngine
│       │   ├── chat/        # ChatScreenViewModel, ChatUiState
│       │   ├── voice/       # VoiceLoopController, VoiceTurnRunner
│       │   ├── memory/      # MemoryManager, MemoryDataSource
│       │   ├── embedding/   # EmbeddingEngine, EmbeddingEngineManager
│       │   ├── design/      # Ma* design system (internal prefix, see CLAUDE.md)
│       │   └── di/          # Koin modules
│       ├── androidMain/     # Android implementations
│       │   ├── ai/ma/       # Ma — our llama.cpp JNI bridge
│       │   ├── embedding/   # MiniLM/Gemma engines
│       │   ├── stt/, tts/   # Speech recognition, text-to-speech
│       │   └── ui/          # VoiceScreen, ChatScreen, SettingsScreen
│       └── commonTest/
└── docs/adr/                # Architecture decision records
```

### Tech stack

Current versions live in `gradle/libs.versions.toml` — treat that as
canonical.

| Layer | Technology |
|-------|------------|
| **UI** | Compose Multiplatform |
| **AI engine** | `Ma` — our own JNI bridge to llama.cpp (submodule); LiteRT-LM for Big; ML Kit GenAI for Gemini Nano |
| **Models** | Qwen3.5 0.8B / 2B (Mini/Lil), Gemma 4 E2B (Big), GGUF Q4_K_M |
| **Database** | SQLDelight + SQLCipher (AES-256 at rest) |
| **Embeddings** | EmbeddingGemma-300m (768-dim, GGUF via Ma) |
| **Native tool calling** | GBNF grammar-constrained decoding |
| **DI** | Koin |
| **Build** | AGP, Kotlin and the NDK as pinned in `gradle/libs.versions.toml` |

## Related documentation

- [CLAUDE.md](CLAUDE.md) — project instructions (build/test commands,
  TDD/domain-first workflow, structure).
- [AI_ARCHITECTURE.md](AI_ARCHITECTURE.md) — historical design rationale
  (privacy model, RAG structure, eco metrics); read its staleness banner
  first.
- [docs/adr/](docs/adr/) — architecture decision records, kept current.
- [../macos/CLAUDE.md](../macos/CLAUDE.md) — M1K3's Mac-native flagship
  (SwiftUI), the reference architecture this Android app follows for
  voice-mode UX and the brain-tier naming.

## License

Part of the M1K3 project. See root `LICENSE` file.

---

**Last meaningful refresh:** 2026-12-11 (the brain ladder, the features and
the privacy section, each read from the code while the Play listing was
written; version numbers were taken out in favour of
`gradle/libs.versions.toml`). Earlier: 2026-08-21. For current state, prefer
`git log` and `docs/adr/` over this file.
