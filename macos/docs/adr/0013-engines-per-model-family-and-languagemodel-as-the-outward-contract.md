# 0013. Engines are chosen per model family; Apple's `LanguageModel` is the outward contract, not the engine seam

Date: 2026-12-17
Status: ACCEPTED (Kev, 2026-12-24), eval-only: Qwen3.5-4B stays Lil. Realigns ADR 0001, whose factual premises have moved; its core
(M1K3 keeps its own tuning and reasoning split below any protocol) stands.
Proposed by: Kev + claude-opus-5-5 (decider: Kev)
Came from: the December model and engine review (Kev's upload, 2026-12-17) and Kev's steer the same
day: "LiteRT for Gemma is a big win, especially because of US open weight models usage", "we want to
use the latest APIs and tech", "ideally we want backwards compatibility, and reach to older devices."
Challenger verdict (2026-12-17): proceed with eyes open; its conditions are the Owed list below.

## Context

ADR 0001 (June) adopted WWDC26's `LanguageModel` as a conformance bridge over M1K3's provider seam.
Six months on, two of the facts it stood on are no longer true, and its plan was never carried out:

| ADR 0001 said | Now (SDK 27.2, mlx-swift-lm 3.33.0) |
|---|---|
| Apple's `MLXLanguageModel` is not released | It ships as the `MLXFoundationModels` product from mlx-swift-lm 3.32.3 |
| The protocol has no reasoning segment | `Transcript.Entry.reasoning` exists; images arrive as `Segment.attachment` |
| Conform each brain | Never wired: `M1K3FoundationModel` (a real conformance) has no construction site |

Separately, PLAN.md has recorded "LiteRT-LM backend → DROPPED, never built" since 2026-06-22: the June
"build both" plan resolved in MLX's favour, and its risk list noted there were no official Swift bindings.
Google now ships one (LiteRT-LM v0.20.1, Early Preview: an `Engine`
actor and `Conversation`, iOS 15+ / macOS 12+ XCFrameworks). The Android app already runs Big on
LiteRT-LM with Gemma 4 E2B, as standard since 2026-12-10 (its own pinned bundle, an older revision than
the one here).

**The spike (2026-12-17, M1 Max 64 GB, on AC, warm GPU, LiteRT-LM 0.20.1, the pinned .litertlm bundles).**
Raw runs: `docs/evals/2026-12-17-litert-gemma/`.

| Model, prompt / KV window | LiteRT decode | MLX decode | LiteRT footprint | MLX footprint |
|---|---|---|---|---|
| E2B, 1,024 / 2,048 | 85 tok/s | 105 tok/s | 632 MB | 4,980 MB |
| E2B, 4,096 / 8,192 | 73–75 tok/s | 101 tok/s | 1,370 MB (1,586 cold) | 5,167 MB |
| E4B, 1,024 / 2,048 | 58–60 tok/s | 71 tok/s | 792 MB (1,124 cold) | 6,577 MB |
| E4B, 4,096 / 8,192 | 50–53 tok/s | 61 tok/s | 1,613 MB (2,000 cold) | 6,941 MB |
| E4B, 1,024 / 32,000 | 36 tok/s | | 3,063 MB (3,455 cold) | |
| E4B, an image + ~3,360-token prompt / 8,192 | ~53 tok/s | | 2,243 MB | |

MB is 1,048,576 bytes, as M1K3's eval prints it. MLX here is Python mlx-vlm on the same Mac; LiteRT's rows
are its built-in benchmark (same token counts, not the same text). LiteRT prefills E4B faster (1,380–1,465
tok/s against 1,032–1,098); MLX decodes 15–40% faster. A cold
LiteRT load touches the mapped bundle, so resident memory peaks higher than the footprint (E4B at 8,192:
3,583 MB cold, 1,103 MB warm). Both measures stay under Lil's cap.

For scale, MLX's E4B own peak was 10.3 GB in-app in October, which is why it failed Lil's 5 GB cap after
tying Qwen3.5-4B on quality (MODEL_CHOICES, 2026-10-08). Two cautions: the macOS LiteRT binary runs
its GPU path through WebGPU (Dawn, on Metal), so Mac speed does not predict an iPhone; and footprint
leaves out mapped file pages, so the eval gate also reads resident memory (Kev: both under 5 GB).

**What the spike proved about fit.** M1K3 renders Gemma 4 with the template it already ships and gives
LiteRT a pass-through template: the KV count and the output match LiteRT's own rendering. Tool calls
come back as M1K3's own `<|tool_call>` text, a tool-response delta appends to the held KV (first token
0.08 s), thinking arrives on the `thought` channel, and an image attaches to an `<|image|>` placeholder.
So M1K3's tool loop, reasoning split and grounding run unchanged on top of it.

## Decision

1. **The engine is chosen per model family, behind M1K3's own seam** (`ToolCallingProvider`). That seam
   is where tuning, cross-turn KV reuse and the reasoning split live, and it is the contract engines
   implement:
   - **MLX** stays the default engine for every model that loads in mlx-swift-lm.
   - **LiteRT-LM** for the Gemma 4 E-series (E2B, E4B), through `M1K3LiteRT`. On the Mac it enters
     the brain line-up only by winning a paired, per-question chateval wired like the app, under the
     Lil cap. If it ties Qwen3.5-4B, both are offered and the person picks (Kev, 2026-12-17). A
     Gemma path gives organisations that require US open weights a Lil that sees.
   - **Apple system models** (on-device Foundation Models, Private Cloud Compute) as today.
   - **Core AI**: a spike for an ANE embedder or classifier only. `CoreAILanguageModel` is text-only and
     honours only temperature, so it is not a chat brain.
2. **Apple's `LanguageModel` is the outward contract on OS 27+**: what M1K3 offers other code, not how
   M1K3 talks to its own engines. A `LanguageModel` runs in the process that uses it, so M1K3 cannot
   hand one to another app: the other app would link a small client of the Local API that is one. That
   client is built and parked (`M1K3LocalModel`, branch `feat/swift-local-model`, #998 closed unmerged; Kev,
   2026-12-17: not sure other apps will use M1K3 as a model provider, so note the capability for later).
   `M1K3FoundationModel` stays unwired, since nothing inside M1K3 would call it. The mirror module
   `M1K3LanguageModel` stays for OS 26 and older, which keeps older Macs and phones working.
3. **Not adopted, with reasons:**
   - `MLXLanguageModel` does no cross-turn KV reuse, exposes no KV quantisation or repetition penalty,
     and sets MLX's global cache limit to 256 MB, process-wide. That would regress every MLX brain.
   - LiteRT's `LiteRTLMFoundationModels` adapter does not compile on Xcode 27 at v0.20.1 (upstream
     #4685, still open; `main` has dropped the file that breaks, no tag has yet). At that tag it also
     replays one prior exchange, cuts tool output to 240 characters and allows two tool rounds.
4. **Supply chain** (ADR 0002 applies unchanged): each `.litertlm`, and the four tokenizer files LiteRT reads
   (tokenizer.json, tokenizer_config.json, the healed chat_template.jinja, config.json), is pinned by commit,
   size and SHA-256 in `LiteRTCatalogue`, and checked by the same downloader and `WeightIntegrityScan` the MLX
   brains use, handed over as a pin for that call (`MLXPathShared.download(repo:pin:)`). A mismatch is deleted
   and refused, as for MLX weights; a pinned file still missing after a download is refused by name
   (`PinnedFilesIncomplete`). The engine binaries come by URL and checksum. The Swift wrapper is vendored
   byte-for-byte (`Vendor/LiteRTLM/PROVENANCE.md`), because a git dependency on the upstream repo clones more
   than 600 MB of LFS.

## Owed before a LiteRT brain is something a person can pick

- **App size.** The macOS dylib is 141 MB universal (67 MB arm64); it lands in the app as 135 MB, because
  `ARCHS=arm64` doesn't thin a prebuilt binary. The iOS framework is 47.6 MB. Until a LiteRT brain wins,
  only eval builds link it (`project.litert.yml`, included when `M1K3_LITERT=YES`). Before it ships: thin the
  Mac binary to arm64, and mirror both zips (MIRRORING_WEIGHTS.md) so a moved GitHub asset cannot break a build.
- **Capabilities the MLX brains have that the LiteRT provider does not yet:** ImageLooking,
  ImageCaptioning, TextReading, RawChat, RawCompletion, ThinkBudgetForcing. Until then a LiteRT brain
  is reachable only by the eval stage's override.
- **Tokenizer files: done (2026-12-18).** tokenizer.json, tokenizer_config.json, chat_template.jinja and config.json
  are pinned by size and SHA-256 in `LiteRTCatalogue`, at the mlx-community revisions it already named, and
  reach the downloader as a per-call pin. A swapped template is deleted and refused, never rendered. The
  template is pinned at its healed hash (`0a2c8073…`, 18,569 B). `PinnedWeights` was the wrong home: the
  tokenizer repos are also MLX eval brains, so a four-file entry would cut those loads to four files
  (`snapshotPatterns`); it would fail `weightsThemselvesArePinned`; and `pin_weights.py`, which pins `main`,
  can't produce it. The bundle can't stand in for the download: it carries a SentencePiece tokenizer
  (`SP_Tokenizer`), not `HF_Tokenizer_Zlib`; swift-transformers reads only `tokenizer.json`; LiteRT-LM's Swift
  API (v0.20.1 and v0.21.0) has no tokenize call; and the bundle's own template is not the canonical one.
  Still owed before a LiteRT brain ships: the LiteRT pins are not in `weights-manifest.json`, so a third-party
  mirror can't check them (add an artefacts section with its own drift test), and "Free up space" still
  offers the LiteRT folders for removal.
- **One tokenizer folder, two readers.** An MLX eval brain of the same mlx-community repo loads `main`, unpinned, into
  the folder LiteRT's tokenizer pin judges. If `main` moves past the pin, a LiteRT load deletes and refetches those
  small files (and logs it as tampering), and refuses when offline. Eval-only today: don't alternate the two offline.
- **The window, and what happens past it.** LiteRT allocates the whole KV window up front, and E4B's decode
  follows the window allocated, not the tokens used (36.7 tok/s at 32K, 48.7 at 16K; the eval README's sweep).
  Lil's budget assumes 32,768 and the provider checked nothing before a send until 2026-12-24. v0.20.1 refuses an over-long prompt
  before prefill; the agent then falls back to RAG with no history, and a plain generation returns an
  empty answer. Choose the shipping window once, before the first release: each new size leaves its
  own GPU weight cache behind (the disk item).
  Measured in the app since (A-B-B-A, all kinds): 16,384 is 17% faster per answer and 1.4–1.5 GB lighter than
  32,000, with no quality change (427 against 426 of 482). 16K is the recommended Lil window, shipped with the guard.
  Since 2026-12-18 16,384 is the eval default (`LiteRTWindow.standard`); 32,000 stays reachable
  (`--litert-window 32000`), and run_chateval writes the window into every LiteRT trigger, so a scorecard with
  no window key ran at 32,000. The guard must also count images: each adds 251–276 KV tokens the render never
  sees (`window/sends.tsv`).
  **The guard is in (2026-12-24, `LiteRTSendBudget`):** every send counts its render and 280 tokens an image, caps the
  answer to the room left, and refuses a prompt that leaves under 256 tokens (after 32 kept clear; less when the cap itself is smaller) as `LiteRTContextTooLong`, before a
  conversation opens. Lil's own budget fits 16,384 as it stands (8,000 history + 3,000 prompt + 4,096 answer).
  Still owed: words a person reads when that happens (the agent falls back to RAG, a plain stream ends empty), and the
  budget sized from the engine's window rather than the tier's 32,768 if either number moves.
- **Appending after a text answer.** A finished text turn's KV sits past M1K3's mirror, so every text turn
  is sent as a full prefill (the eval README has the measurement). Correct, but it gives up the delta saving
  on multi-turn chats until the extra tokens are accounted for exactly.
- **Speed: the persona prefix.** All 489 of the audition's LiteRT sends were full prefills, about 1.4 s of
  the 3.3 s median gap to Qwen, which reuses a cached persona. Reusing a prefilled persona per turn needs a
  clone that doesn't copy a second full window, or LiteRT-LM v0.21.0's Session API (released 2026-12-17:
  also `Conversation.close()`, callback-lifetime and cancel-deadlock fixes). Take v0.21.0 after a soak.
- **The cancel-storm soak on a phone.** On this Mac it passes (the live tests: twenty stops in the queue,
  prefill and decode, nothing left held, the next turn's first output in about a second). Upstream still has
  open teardown bugs on the callback thread, and the runner has no shutdown that drains stopped conversations.
- **Load offline-first, and no network during a run.** The audition's signed eval app (nettop byte totals,
  every connection counted) showed the Qwen arm making no traffic, and each LiteRT load receiving 48,559 bytes
  and sending 19,362, once, then nothing for the run (`docs/evals/2026-12-17-litert-gemma/audition/network.txt`).
  The cause was M1K3's downloader, not the dylib: it skipped the network only for repos pinned in
  `PinnedWeights`, so every LiteRT load listed both repos and checked file heads on Hugging Face (metadata, no
  prompt text). Fixed in code (2026-12-18): both downloads now carry a `LiteRTCatalogue` pin that
  `HuggingFaceBridge.shouldSkipNetworkFetch` can see, so a load whose files verify returns before any Hugging
  Face call. **Measured 2026-12-24** (`tools/eval/litert_drill.py`, E2B, the package's live test process, not the
  signed app): the downloader skipped the Hub for both repos, nettop (sampled twice a
  second) saw 0 bytes in and out for a load and an answer, and the same load and answer with the network denied to
  the process. Owed: the same on the signed eval app, and a phone's App Privacy Report. The dylib imports socket, connect and getaddrinfo (a closed binary);
  sampled sockets saw none in the live tests, and LiteRT's cache folder held no prompt text, only compiled GPU
  programs and weight caches. The dylib is re-signed with the app, so library validation holds.
- **Disk.** LiteRT writes a GPU weight cache beside its programs: 1.6 GB for E2B, on top of the 2.5 GB
  bundle. Free up space must know about `Caches/litert`. Each window size gets its own cache and nothing
  removes an old one: about 2.1 GB per size for E4B, about 5.7 GB for 12B (17 GB after three sizes).
- **Phones.** Nothing here was measured on an iPhone. The QA_2_0 soak (E2B on a 6 GB phone, E4B on an
  8 GB phone) decides the iOS line-up.
- **Device reach.** LiteRT runs on iOS 15 and has a CPU path. That could reopen Kev's 2026-09-06 ruling
  (pre-A13 phones get Brain at Home, no on-device runtime). This ADR does not reopen it; an A12 soak
  would be the evidence if Kev wants to.
- **visionOS.** Upstream ships no visionOS slice, so visionOS builds skip `M1K3LiteRT`.
- **Delivery.** Background Assets for weight delivery on iOS is worth a look when phones are in scope.

## Consequences

- Positive: Gemma's E-series runs at a fraction of MLX's memory, one engine and model family serve
  Android and Apple, and Lil can offer a US open-weight model that sees. The seam already existed, so the
  engine is about 920 lines plus tests.
- Negative: a second native engine to keep current (Early Preview API, a 0.x tag), and a larger app.
  On the Mac, LiteRT's GPU path is WebGPU, so a Metal-specific regression there would be invisible to us.
- Neutral: model choices stay evidence-led. This ADR changes which engines may compete, not who wins.

## Alternatives considered

- **Keep MLX only.** Simpler, but E4B stays over Lil's cap, and the Android and Apple apps keep two
  copies of Gemma in two formats.
- **Adopt LiteRT's Foundation Models adapter.** Rejected above: it doesn't build here, and its limits
  would cut M1K3's tool loop short.
- **Make Apple's `LanguageModel` the inner seam.** Rejected: the protocol carries no sampling policy,
  and its MLX adapter regresses KV reuse. The outward contract is where it pays, and it sits in the
  other app's process (the parked client on `feat/swift-local-model`).

## References

- ADR 0001, ADR 0002; PLAN.md "Status reconciliation" (corrected 2026-12-17)
- `docs/evals/2026-12-17-litert-gemma/` (spike runs, the Lil audition, the review ledger)
- LiteRT-LM v0.20.1 `swift/`; upstream issues #4685, #2613, #3771
- mlx-swift-lm 3.32.3 `MLXFoundationModels`; apple/coreai-models

Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.7. The engine fit is measured on a Mac; phone
behaviour, app size and the Early Preview API are the open risks.
Review: Kev + claude-opus-5-5, 2026-12-17 (evening): decision 2 corrected. "Wire `M1K3FoundationModel`
there" was the wrong shape: a `LanguageModel` runs in its caller's process, so the outward contract is a
client other apps link (ADR 0014, its own PR), and the in-app conformance has no caller. Confidence unchanged.
Review: Kev + claude-opus-5-5, 2026-12-17 (night): the Lil audition ran and tied (423 against 424 of 482,
both under the gate, Gemma on LiteRT ~65% slower per median answer). Its network watch found one Hugging
Face metadata check per LiteRT load, from M1K3's downloader; the owed network item now says so and how to
fix it. Confidence unchanged.
Review: Kev + claude-opus-5-5, 2026-12-17 (night, later): decision 2's client is parked on Kev's word (#998 closed
unmerged, branch kept); the text says so instead of pointing at a proposed ADR 0014.
Review: Kev + claude-opus-5-5, 2026-12-17 (night, the investigation): owed items added for the window and
overflow, the persona prefix and v0.21.0, and the per-window GPU cache; the tokenizer-pin home is flagged as
Kev's call (the lenses found `PinnedWeights` a poor fit). 12B on LiteRT, asked by Kev, is not better on today's
code (eval README). Decisions unchanged. Confidence unchanged.
Review: Kev + claude-opus-5-5, 2026-12-18: the window item now carries the in-app A/B's result. Decisions
unchanged. Confidence unchanged.
Review: Kev + claude-opus-5-5, 2026-12-18 — the tokenizer item is closed: LiteRT's pins live in `LiteRTCatalogue`
and reach the downloader per call (why not `PinnedWeights` is in the item); the bundle carries a SentencePiece
tokenizer M1K3 can't use, so the separate download stays, hash-pinned. 16K is the eval default; the send guard
still gates a LiteRT Lil a person can pick. The network item is fixed in code; the re-measure is owed.
Confidence 0.8.
Review: Kev + Claude Code, 2026-12-24 — accepted by Kev: LiteRT-LM lands as an eval-only engine and Qwen3.5-4B stays Lil
while Gemma is slower. Nothing on the owed list is waived. Confidence unchanged.
Review: Kev + Claude Code, 2026-12-24 (later) — the launch checks ran (`tools/eval/litert_drill.py`, all five pass; the output
is in the eval folder's `runs/drill.txt`): a
fetch killed at 1.6 of 2.5 GB picked up there and verified; a spoiled byte was never loaded and the file
deleted (offline that ends in a refusal; online the same call fetches it afresh); a load made
no network traffic and worked with none; an over-long prompt was refused and the brain answered the next. The send guard
is in. The E4B tokenizer pins were re-hashed from Hugging Face at the pinned commit and match; E2B's verified in the load.
Confidence 0.85.
