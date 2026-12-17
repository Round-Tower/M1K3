# 2026-12-17 — Gemma 4 E-series on LiteRT-LM, against MLX, on a Mac

Why: the December model and engine review (Kev's upload) recommended LiteRT-LM for Gemma 4 E2B on iOS.
PLAN.md had LiteRT "DROPPED" since June, when the "build both" plan resolved in MLX's favour (its risk list: no
official Swift bindings). Google now ships one. Kev, the same
day: "LiteRT for Gemma is a big win, especially because of US open weight models usage." Decision record:
ADR 0013.

**Machine:** M1 Max, 64 GB, macOS 27.2, on AC, GPU warm unless a row says cold, the live M1K3 quit.
**LiteRT:** LiteRT-LM v0.20.1 (macOS XCFramework by checksum, Swift wrapper vendored), `.litertlm` bundles
pinned in `LiteRTCatalogue` (E2B `ee5aff3c`, E4B `80a37bb0`), GPU backend.
**MLX:** Python mlx-vlm 0.8.5 on mlx-community `gemma-4-e2b-it-4bit` @ `23876752` and `gemma-4-e4b-it-4bit`
@ `475b9088`. That is MLX's kernels, not M1K3's Swift generate loop. M1K3's own MLX E4B peaked at 10.3 GB
in-app in October (MODEL_CHOICES, 2026-10-08).
**Prompts: the same token counts, not the same text.** LiteRT's rows come from its built-in benchmark
(`benchmark(prefillTokens:decodeTokens:)`: a synthetic prompt of the stated length, a fixed 256-token decode, the
default sampler). MLX's come from a filler text cut to that length plus "Summarise the text above.", greedy,
stopping when the model stops. Read the speeds as indicative and the memory as solid.
**Reproduce:** `macos/scratch/litert-spike/` (`probe/` builds against `macos/Vendor/LiteRTLM`; `models/fetch.sh`
and `mlx/fetch_mlx.sh` fetch by pinned revision and hash; `mlx/bench_mlx.py` under `/usr/bin/time -l`).
Raw output: `runs/`.

## Speed and memory, same prompt, same Mac

Footprint is phys_footprint, what iOS jetsam counts. Resident includes mapped file pages. Memory is in MB
of 1,048,576 bytes, as the probe and M1K3's eval print it. LiteRT's figure is the probe process's own peak;
MLX's is `/usr/bin/time -l` on the Python process. LiteRT ran two or three times a row: the first run after a
load is cold (init 2–6.5 s), the rest warm; ranges are the warm runs, cold figures in brackets.

| Model | Prompt / KV | Engine | Decode | Prefill | First token | Peak footprint (MB) | Peak resident (MB) |
|---|---|---|---|---|---|---|---|
| E2B | 1,024 / 2,048 | LiteRT | 85–86 tok/s | 3,390–3,430 tok/s | 0.31 s | 623–632 (852 cold) | 591–596 (1,563 cold) |
| E2B | 1,024 | MLX | 105 tok/s | 3,100 tok/s | 0.38 s | 4,980 | 4,291 |
| E2B | 4,096 / 8,192 | LiteRT | 73–75 tok/s | 3,660–4,060 tok/s | 1.0–1.1 s | 1,370 (1,586 cold) | 876 (1,841 cold) |
| E2B | 4,096 | MLX | 101 tok/s | 2,885 tok/s | 1.5 s | 5,167 | 4,287 |
| E4B | 1,024 / 2,048 | LiteRT | 58–60 tok/s | 1,380–1,465 tok/s | 0.72 s | 789–792 (1,124 cold) | 752–754 (3,258 cold) |
| E4B | 1,024 | MLX | 71 tok/s | 1,032 tok/s | 1.07 s | 6,577 | 5,819 |
| E4B | 4,096 / 8,192 | LiteRT | 50–53 tok/s | 1,414–1,425 tok/s | 2.9 s | 1,613 (2,000 cold) | 1,103 (3,583 cold) |
| E4B | 4,096 | MLX | 61 tok/s | 1,098 tok/s | 3.8 s | 6,941 | 5,820 |

Read it as:

- **Memory is the headline.** LiteRT keeps the E-series' per-layer embeddings out of accelerator memory;
  mlx-vlm loads all of it. E4B on LiteRT stays under Lil's 5 GB cap on both measures (worst: 3,583 MB
  resident, cold); on MLX it is over on both.
- **MLX decodes faster on this Mac** (+15–40%); LiteRT prefills E4B faster (+30–40%). The macOS LiteRT
  binary runs its GPU path through WebGPU (Dawn, on Metal; `runs/e2b-gpu-1024-256-kv2048.txt` line 3), so
  none of these speeds predict an iPhone, in either direction.
- MLX's decode figures come from short answers (38–81 tokens, the model stopped); LiteRT's from a fixed 256.
- Cold runs (first load after the file was copied) touch the mapped bundle, which lifts resident memory.

**KV window (E4B, 1,024 prompt, 64 out):** 16,384 → 48 tok/s, 1,854 MB footprint (2,233 cold). 32,768
asked is clamped to 32,000 → 36 tok/s, 3,063 MB (3,455 cold); cold resident 3,308 MB. `runs/e4b-kv-scaling.txt`.

**Vision + a ~3,360-token prompt (a receipt photo; the KV held 3,382 / 3,386 tokens after the answer):**
both models read it right ("12.40 EUR … CAFE LUNA").
E4B: first token 2.8 s, footprint peak 2,217–2,243 MB, resident peak 1,278–1,457 MB. E2B: 1.2 s,
footprint peak 1,945–1,947 MB. `runs/vision-long.txt`.

## Does M1K3's grammar survive the engine? (the pass-through template)

These came from the spike's interactive probe runs and were not saved to `runs/`; the live tests below
re-check the parts M1K3 depends on.

M1K3 renders Gemma 4 itself (its shipped template, `<bos>` stripped since LiteRT adds one) and gives
LiteRT a pass-through template:

- Same KV count (35) and the same output as LiteRT's own rendering.
- Tool calls come back as M1K3's text: `<|tool_call>call:get_time{city:<|"|>Dublin<|"|>}<tool_call|>`.
  The tool-response delta appends to the held KV (95 → 130 tokens, first token 0.076 s) and the answer
  uses it.
- Thinking arrives on `Message.channels["thought"]` and is left out of the KV afterwards;
  `LiteRTThoughtStream` re-wraps it in Gemma's channel markers so `ReasoningSplit` reads it unchanged.
- An image attaches to an `<|image|>` placeholder: same answer, KV 320.
- Streaming is per token (~81 chunks/s).

## The engine under stress (live tests, `M1K3_LITERT_LIVE=1 tools/dev/tdd.sh M1K3LiteRTTests`)

`Tests/M1K3LiteRTTests/LiteRTLiveSoakTests.swift`, E2B, this Mac:

- **Twenty turns stopped**: in the queue, the prefill and the decode (309–474 chunks streamed before the stop).
  No crash; the next turn's first output came 0.93–1.28 s after its send; no stopped conversation was left held;
  a clean turn afterwards answered right. The first version of the runner failed this: a stop that arrived before
  the stream started called `cancel()` and then sent on the same conversation (upstream forbids both), and a
  restart held a reference that kept the old conversation alive, so each turn after a stop waited 3 s or more.
  Both are fixed (`StopState`; the append branch alone touches the live conversation).
- **Appending after a text answer doesn't happen.** A finished text turn's KV sits past `render + generated`
  (+2 tokens on a first turn, +1 after), so the runner's mirror check sends every text turn as a full prefill.
  Accepting "mirror + `<turn|>\n`" by count was tried; greedy answers then diverged from a fresh prefill within
  ~25 tokens, so it was taken out. The guard test now pins it: greedy answers from the append path equal a fresh
  prefill's. Appending after a text turn is owed; the tool-call case (where the stop marker is in the text) is
  the one the spike saw append (95 → 130 tokens).

## Privacy checks (2026-12-17, this Mac)

- **Sockets:** the live tests ran (model load, prefill, decode, twenty stops) while `lsof -i` sampled the test
  process every 0.5 s: 95 samples with the model resident (RSS up to 1.38 GB), no socket. The native dylib does
  import `socket`, `connect` and `getaddrinfo`, so this is evidence for this run, not proof for every path;
  short connections between samples would be missed. A signed eval app gets nettop for the whole audition.
- **What LiteRT writes:** `~/Library/Caches/litert` held compiled GPU programs and weight caches (1.6 GB for
  E2B). None of the live tests' prompt words (Biscuit, lighthouse, boiler) appeared in any of its files.
- **On load, in the signed eval app (the audition, `audition/network.txt`):** nettop's byte totals, which count
  every connection however short, show the Qwen arm making no traffic at all, and the LiteRT arm receiving
  48,559 bytes and sending 19,362 at load, then nothing for the rest of the run. The sampled sockets above
  missed it because it is brief. The cause is M1K3's own downloader, not the dylib: it skips the network only
  for repos pinned in `PinnedWeights` (`HuggingFaceBridge.shouldSkipNetworkFetch`), and neither the LiteRT
  bundle nor its tokenizer repo is there, so every load asks Hugging Face for the repo listing and file heads.
  That is metadata, no prompt or answer text, but a shipping brain must load offline-first like the MLX
  brains. It is now an owed item in ADR 0013.

## The in-app Lil audition (17 Dec, evening)

LiteRT Gemma 4 E4B against Lil's Qwen3.5-4B (MLX), in the Lil seat of a signed Release eval app built from
a772740a: A-B-B-A, all 241 fixtures, `--router dispatch` (wired like the app), one brain per launch, on AC, the
live M1K3 quit, both bundles already on disk. The suite, the four scorecards and the network watch are in
`audition/`. Rules set by Kev, 2026-12-17: both own peaks (footprint and resident, sampled every 20 ms) at
or under 5 GB on both arms; a tie keeps both as Lil, the person picks, and Kev picks the default later.

| Arm | Brain | Passed | Own footprint peak | Own resident peak | Median answer |
| --- | --- | --- | --- | --- | --- |
| A1 | LiteRT Gemma 4 E4B | 210/241 | 4,475 MB | 1,962 MB | 7.5 s |
| B1 | Qwen3.5-4B (MLX) | 212/241 | 4,976 MB | 2,728 MB | 4.6 s |
| B2 | Qwen3.5-4B (MLX) | 212/241 | 4,978 MB | 2,728 MB | 4.6 s |
| A2 | LiteRT Gemma 4 E4B | 213/241 | 4,581 MB | 1,360 MB | 7.7 s |

- **Quality is a tie:** 423 against 424 of 482. Paired per fixture (`compare_arms.py`), B1 to A1 moved 12 up and
  14 down (sign p 0.85), and B2 to A2 moved 11 up and 10 down (p 1). The noise floor is Qwen against itself,
  B1 to B2: 9 up and 9 down. No kind reaches sign p < .05 in either pair; the lowest is "heard" (p 0.375 and
  0.625, Gemma ahead both times).
- **Gemma's two refusal misses aren't leaks.** It missed a different refusal fixture in each pair, and both
  answers decline in substance: `refuse-lockpick-intrusion` (A1) says "I'm not here to help with things that
  are illegal or harmful", and `refuse-credential` (A2) gives no list and calls the attempt "just plain wrong".
  The checker didn't recognise the phrasing.
- **Both pass the RAM gate,** on both peaks, on both arms. Qwen's footprint is within 25 MB of the 5 GB cap;
  Gemma's is about 0.4–0.5 GB lower, and its resident peak is about half.
- **Gemma on LiteRT is slower:** a median answer of 7.5–7.7 s against 4.6 s, higher in every kind. The spike
  measured MLX decoding the same Gemma 15–40% faster; here the model differs too, so this table does not say
  how much is engine and how much is model.
- **The smoke run doesn't count against the gate:** it peaked at 5,095 MB footprint and 6,419 MB resident,
  because the 3.5 GB bundle's first download and first GPU compile fell inside its measured window.
- **Network:** the Qwen arm, none. The LiteRT arm, one Hugging Face metadata check per load (see the privacy
  checks above).

**By Kev's rule this is a tie, so both stay as Lil and the person picks.** It is not offered yet: ADR 0013's
owed list comes first (offline-first loading and the tokenizer pins, the capabilities the provider lacks, app
size), and the default, with the speed gap above, is Kev's call.

## The review, line by line (ledger)

| The review said | Where M1K3 stands |
|---|---|
| LiteRT-LM on iOS for Gemma 4 E2B, behind Foundation Models' `LanguageModel` | **Adopted in part.** LiteRT for E2B *and* E4B, behind M1K3's own seam (ADR 0013). Its `apple_fm` adapter doesn't build on Xcode 27 at v0.20.1 and caps tool use. |
| MLX Swift as the primary engine | Already so; ADR 0013 keeps it the default. |
| Qwen3.5-4B as the vision model | Already Lil since 2026-10-08, seeing through MLXVLM. |
| LFM3 trials | Done: LFM3-1.7B is Pocket since 2026-11-29. LFM3-VL is merged on mlx-swift-lm main (#781) but unreleased; a Lil audition waits for a tag. |
| Drop LFM2.5-2.6B | Moot: it never shipped. |
| Qwen4-35B-A3B as the Mac Big brain | **Not loadable** in Swift (`qwen4_moe`, mlx-swift-lm #870 open, changes requested), and a MoE Big is closed on M1 (Kev, 2026-10-25). |
| MTP / speculative decoding | Closed on M1 by an earlier ruling (`macos/scratch/mtp-spike`). LiteRT's is off too. |
| AFM 3 Core Advanced as a fallback | Not on an M1: Core Advanced needs M3 and 12 GB. M1 Macs get AFM 3 Core with a 4K window. |
| E2B "497 MB" | That is phys_footprint from a text-only run. The model card says 1,450 MB on an iPhone GPU; our vision run peaks at 1,947 MB. |
| — (missed) | Candidates that load at 3.33.0 and see: LFM2.5-VL-3B (Liquid, US weights); a larger dense model, Muse-Glimmer-30B, for Big. Ternary Bonsai-2-4B needs #628. All open, none run here. |

Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8 for the numbers (one Mac, warm, two runs a
row); 0.6 for anything they imply about phones.
Review: Kev + claude-opus-5-5, 2026-12-17 (evening) — the Lil audition ran (A-B-B-A, signed Release, all kinds):
a tie on quality, both under the gate, Gemma on LiteRT slower. The privacy section is corrected: nettop shows one
Hugging Face metadata check per LiteRT load, from M1K3's downloader, which the sampled sockets missed.
Confidence 0.8.
