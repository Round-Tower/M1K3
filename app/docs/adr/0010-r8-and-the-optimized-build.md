# ADR 0010: R8, and an optimized build for a development phone

**Status:** Proposed (Kev asked for it; the rules and the build type are my proposals)
**Date:** 2026-12-06

## Context

Kev, 2026-12-06, with voice and vision on the phone: "it's also time to introduce R8 - and get
the app as optimized as possible".

What was there: `release` had `isMinifyEnabled = true` and a rules file ("PHASE1.5"), but it had
never built. R8 stopped on desktop-only classes that jvector refers to. The rules kept all of
Compose, coroutines, kotlinx.serialization and five app packages whole, so even building it would
have shrunk little. The only build anyone ran on a phone was `debug`: 254.6 MB, debuggable (so
ART compiles it conservatively), carrying LeakCanary and the x86_64 libraries.

## Decision

1. **The rules keep only what is reached by name from outside the code R8 sees.** Ma's bridge
   and its token callback (looked up from C), the libraries whose native code reaches back into
   Java (ONNX Runtime, SQLCipher, Filament, LiteRT-LM), jvector (reflection), and ML Kit's
   registrar constructors. Libraries that ship their own rules get none. Each keep in
   `composeApp/proguard-rules.pro` names who reaches it.
2. **A build type `optimized`: `release` signed with the debug key.** It installs over a debug
   build on a development phone. It is never a store build.
   `./gradlew :composeApp:assembleOptimized -Pm1k3.abis=arm64-v8a`
3. **`optimized` keeps its info and warning log lines; `release` drops them**
   (`proguard-quiet-logs.pro`). A phone under test is read over adb; a shipped build has no reader.
4. **`-Pm1k3.abis`** chooses the native libraries in the file. The default stays both (arm64 and
   x86_64, for emulators and CI); a build for one phone passes `arm64-v8a`.

## What was measured (emulator `m1k3_dev`, arm64, 2026-12-06)

| | debug | optimized |
|---|---|---|
| File | 254.6 MB | 91.4 MB |
| Code (dex, uncompressed) | 92.5 MB | 7.5 MB |
| Native libraries | 176 MB (two ABIs) | 83.9 MB (arm64) |
| Cold start, home (median of the warm three) | about 870 ms | about 435 ms |
| Cold start, chat | about 820 ms | about 440 ms |

Run on the optimized build: M1K3 Home, the app list and its search, a chat turn on Mini, the
encrypted chat history read back after a restart, Settings, Big loading, a look at a picture
(50 tokens in 27.6 s), and start-up with no missing-class or missing-method line in the log. The
first run did have one: ML Kit could not build `CommonComponentRegistrar`; the registrar rule
fixed it.

## Not run under R8, and why each is kept whole instead

- **The 3D fox (Filament):** the emulator cannot draw it.
- **Kokoro's voice (ONNX Runtime):** not downloaded on the emulator, whose read-aloud used the
  system voice.
- **The system brain (ML Kit):** does not run on the emulator.
- **The second engine (LiteRT-LM):** cannot run on ANY optimized build: it is offered only in a
  debuggable one (`BigEngineChoice`), so its keep rule is unproven until that gate changes.
- **Voice mode, the notification listener, the live wallpaper, a projector download:** not
  exercised on this build (the download's worker class is confirmed unrenamed in `mapping.txt`).

These are the checks in `macos/docs/QA_2_0.md` for the first optimized install on the Pixel.

## Consequences

- A non-debuggable build cannot be inspected with `run-as`; its files are read through the app
  or not at all. Going back is one install of the debug build.
- What the app switches on only when debuggable is off in this build too: the second engine,
  forcing the 3D fox on, the eval harness (`tools/eval/android/run.py` cannot drive it) and
  keeping a log file by default.
- `mapping.txt` (under `build/outputs/mapping/optimized/`) is needed to read a crash trace from
  an optimized build; it is not kept anywhere yet.
- 84 MB of the 91 is native: ONNX Runtime 36 MB, LiteRT-LM and LiteRT about 20 MB, llama.cpp and
  its seven CPU variants about 16 MB. The next cut is a product choice (does the second engine
  stay?), not a compiler setting.

## Not decided here

- Signing and shipping `release` to a store.
- A baseline profile of M1K3's own start-up (the libraries' profiles are in the file already).
- Dropping LiteRT-LM or ONNX Runtime.

Review: Kev + claude-fable-5.2, 2026-12-06 — first writing. R8 is Kev's ask; the keep-by-name
rule, the `optimized` build type, the log split and the ABI property are my proposals. Sizes and
start times are measured on the emulator only. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review of the build files. Corrected
here: the second engine cannot be reached on an optimized build at all, and neither can the
eval harness; the LiteRT keep matched no class and is gone; engine and exception names are kept
so the turn log stays readable; the log-stripping file never covered `println`. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass; Kev: "let's review model selection and
inference engine as now it's back to just basic namings") — the optimized build is a developer's
build again in what it says: `DevBuild.isDev` is true for a debuggable build or one that sets the
`m1k3_dev_build` resource (debug and `optimized` do, `release` sets it false, pinned by
`DevBuildTest`). On it the brain rows name the model and the engine that answers; that is all
it changes. Unchanged from the correction above: the second engine, the fox switch beside it and
the eval harness stay behind the debuggable flag, so the optimized build always answers on
llama.cpp. The kept log stays behind it too: a Debug build keeps one by default at every level,
and it can hold parts of chats, so the build on a carried phone keeps none until asked. Opening LiteRT there is one run on the Pixel away, and is Kev's call.
Confidence 0.65.

Review: Kev + claude-fable-5.2, 2026-12-07 (Kev: "let's test it - LiteRT is a game changer for
Android") — that call is made, and three lines above are no longer true. On the optimized build
the second engine, the fox switch beside it and the eval harness are now reachable
(`DevBuild.isDev`); a `release` build still has none of them. LiteRT-LM ran under R8 on the
Pixel 9a: 48 answers, no missing class, so the keep rule
(`-keep class com.google.ai.edge.litertlm.** { *; }`) is proven for the calls the app makes; the
numbers are in ADR 0008's 2026-12-07 review. The eval harness answers a non-debuggable build only
on Android 11 or later, and only when its fixtures file is already inside the app's own outside
folder with its results beside it (`EvalAccess`). Other apps cannot write there from Android 11;
before that any app with the storage permission could, and minSdk is 27, so older phones are
refused. A debuggable build takes any path, as before. What a run can do once started is what
the chat can do: the tools run unasked, as they do for the person, which is why the door is the
folder and not the prompt. Unchanged: the
kept log is off on this build until switched on, and a non-debuggable build still cannot be
inspected with `run-as`. Confidence 0.7.

Review: Kev + claude-fable-5.2, 2026-12-10 (Kev: "I think we need LiteRT as standard") — the
second engine is no longer a developer-build row: a `release` build offers it too
(ADR 0008's 2026-12-10 review). The fox switch and the eval harness stay on `DevBuild.isDev`.

