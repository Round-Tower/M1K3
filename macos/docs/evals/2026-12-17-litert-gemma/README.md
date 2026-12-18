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
- **Fixed in code (2026-12-18), re-measure owed.** The bundle and the four tokenizer files are hash-pinned in
  `LiteRTCatalogue` and handed to the downloader per call, so a load whose files verify returns before any
  Hugging Face call. Read from the code, not measured: the nettop re-run (expect 0 bytes per load) and a load
  with Wi-Fi off are owed. For timed runs: the first LiteRT load after this change hashes the bundle (2.5 or
  3.5 GB) and the 32 MB tokenizer once to write receipts, so warm both brains first. `LiteRTFileCheck` and its
  `.verified` marker are gone, and an interrupted bundle download now resumes.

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
- **Gemma on LiteRT is slower:** a median answer of 7.5–7.7 s against 4.6 s, slower on 208 of 241 fixtures.
  Not in every kind: it is faster on vision (4.4–4.9 s against 6.6–6.9 s), where Qwen's persona cache is
  skipped. The instruction-following median also favours Gemma, but only because Qwen thinks on 2 of those 6
  fixtures; on the other 4 Gemma is slower. Where the time goes is in the next section.
- **The smoke run doesn't count against the gate:** it peaked at 5,095 MB footprint and 6,419 MB resident,
  because the 3.5 GB bundle's first download and first GPU compile fell inside its measured window.
- **Network:** the Qwen arm, none. The LiteRT arm, one Hugging Face metadata check per load (see the privacy
  checks above).

**By Kev's rule this is a tie, so both stay as Lil and the person picks.** It is not offered yet: ADR 0013's
owed list comes first (offline-first loading and the tokenizer pins, the capabilities the provider lacks, app
size), and the default, with the speed gap above, is Kev's call.

## Where the LiteRT arm's time goes, and what would close the gap (17 Dec, night)

Kev: "What could make LiteRT better?" Seven read-only lenses (scorecards, window, engine knobs, upstream,
offline, parity) plus a standalone window sweep, then a synthesis and an adversarial check of every number.
Measured from the scorecards, re-tokenised with each model's own tokenizer, and from the app's `litert` log:

- **Every LiteRT send was a full prefill** (489 of 489, `appends=0`). The largest KV after any send was 3,919
  of the 32,000 allocated; the median 2,070.
- **The 3.3 s median gap** (Qwen's 7 thinking fixtures left out) splits roughly into: about 1.4 s of fixed
  cost (Gemma prefills its ~1,870-token prompt every turn, Qwen reuses a cached persona and prefills ~270
  tokens), about 1.4 s of slower decoding (Gemma 34–37 tok/s in the app, a fit; Qwen 86, its own figure), and
  about 0.4 s of longer answers (108 against 90 tokens at the median). The split is a fit, the latencies are
  measured. Answer length leads only 3 of the 10 biggest gaps; decode speed leads the rest.
- **No Gemma answer was cut off.** The longest was 1,106 tokens (code-landing-page). Qwen hit its 4,096 cap
  three times.
- **Every fixture is a single turn.** In a real chat each LiteRT text turn re-prefills the whole history, so
  long chats would be slower than this audition shows. Not measured yet.

The levers, ranked (what each buys is measured where it says so, modelled otherwise):

1. **A 16K window, not 32K** (small). Measured standalone: +33% decode, +14% prefill, 1.36 GB less footprint
   (next section). Modelled in-app median: about 6.5–6.7 s. Lil's largest turn (8,000 history + 3,000 reserve
   + answer) still fits. **Measured in-app since (below): 17% faster, 1.4–1.5 GB less footprint, no quality change.**
2. **Pin the bundle and its tokenizer files** so a load makes no network call (small, blocks shipping).
   **Done in code since (2026-12-18, the privacy section); the nettop re-measure is owed.**
3. **A token check before each send**, a typed context-too-long error, and Lil's budget sized to the engine's
   real window (small to medium, blocks shipping). v0.20.1 refuses an over-long prompt before prefill
   (upstream `tasks.cc`), and today the agent then falls back to RAG with no history.
4. **Per-send timings in the scorecards** (small; the log line now has them, `fc14f397`).
5. **Reuse the persona prefix across turns** (medium): about 1.3–1.6 s off every turn. Needs a clone that
   doesn't copy a second full window, or v0.21.0's Session API.
6. **LiteRT-LM v0.21.0** (released 17 Dec, 21:13Z): the Session API, `Conversation.close()`, callback-lifetime
   and cancel-deadlock fixes, recoverable overflow. Hours old and a 0.x preview: wait for a soak.
7. **Shorter answers** from a Gemma-only persona clause (small): about 0.4 s at the median, more in the tail,
   but some of the length bought format wins (Heard 38/52 against 33/52).
8. Smaller or later: E2B as Lil (decodes 73–75 tok/s in the spike; never scored), a per-image visual budget,
   thinning the 141 MB Mac dylib to arm64 (about 70 MB). Leave alone: the CPU knobs (`.cpu(threadCount:)` is
   silently dropped), int8 KV and ring-buffer attention (another backend), MTP on M1.

Projected medians all lean on models; the in-app A/B below replaces the first one with a measurement (6.3 s
measured against 6.5–6.7 s modelled).

## The window A/B, in-app (17–18 Dec, night)

Kev: "Happy to test against this." One signed Release eval app for all four arms, built from `a3b6c5c5` (the window
knob plus per-send timings on the `litert send` log line), LiteRT Gemma 4 E4B in the Lil seat, all 241 fixtures,
`--router dispatch`, on AC, the live M1K3 quit. A-B-B-A: 16,384, 32,000, 32,000, 16,384. Per-send figures come
from the app's own log (`window/sends.tsv`); the analysis is `window/analyse.py`.

| Arm | Window | Passed | Median answer | Own footprint | Own resident | First token (median) | Decode | Prefill |
|---|---|---|---|---|---|---|---|---|
| C1 | 16,384 | 214/241 | 6.29 s | 3,070 MB | 3,796 MB (first load) | 1.60 s | 47.3 tok/s | 1,162 tok/s |
| D1 | 32,000 | 209/241 | 7.58 s | 4,589 MB | 1,392 MB | 1.87 s | 36.4 tok/s | 996 tok/s |
| D2 | 32,000 | 217/241 | 7.53 s | 4,467 MB | 1,944 MB | 1.87 s | 36.3 tok/s | 997 tok/s |
| C2 | 16,384 | 213/241 | 6.36 s | 3,069 MB | 1,899 MB | 1.59 s | 46.3 tok/s | 1,171 tok/s |

- **Quality doesn't move:** 427 against 426 of 482. D1 to C1 moved 10 up and 5 down (sign p 0.30), D2 to C2
  8 up and 12 down (p 0.50); the 32K arms against each other moved 16 up and 8 down (p 0.15). Routing was
  identical in all four.
- **Faster:** per fixture, 16K is quicker on 216 of 241, by a median 1.19 s; the whole suite takes 1,596 s against
  1,923 s (17% less). The median answer falls from 7.5–7.6 s to 6.3–6.4 s, against Qwen's 4.6 s.
- **The log agrees with the standalone sweep:** decode 46–47 against 36 tok/s (the sweep: 48.7 and 36.7), prefill
  about 1,165 against 997 tok/s. Pieces per second are read as tokens per second because they match the sweep.
- **Lighter:** own footprint 3,069–3,070 MB against 4,467–4,589 MB, 1.4–1.5 GB less. C1's resident peak is its
  first load at a new window (the GPU cache compiles and the whole bundle is read); C2, warm, is 1,899 MB.
- **Nothing failed or overflowed:** no agent fallback, no failed stream, no 3 s purge stall in any arm; LiteRT's
  own log confirms each window (`target_number=16384`). The largest KV was 4,359 tokens, so this audition never
  came near 16K. Single-turn fixtures again: a long chat would, and needs owed item 3 (a token check before
  each send) before 16K is the default.
- **The Mac was shared:** another session's Android emulator and iOS Simulator ran throughout (`window/watch.log`,
  every 30 s). Other processes averaged 152% CPU during C1, 68% during D1, 33% during D2 and 24% during C2. The
  heaviest-loaded arm was a 16K one, and the two 16K arms agree within 0.07 s, so the load didn't make the
  result. The watcher stopped at its 2-hour limit about a minute before C2 ended.

**Read: 16K should be the Lil seat's window.** It takes 17% off every answer and 1.4 GB off the footprint for
nothing in quality. It ships with the send guard and an engine-aware budget (ADR 0013), and once, because each
window size leaves its own GPU cache behind. The next lever is the persona prefix (about 1.4 s of the remaining
1.7 s gap).

**The flip (2026-12-18): 16,384 is the eval default** (`LiteRTWindow.standard`). 32,000 stays reachable with
`--litert-window 32000`. run_chateval now writes the window into every LiteRT trigger, set or not, so a scorecard
with no `M1K3_SELFTEST_CHATEVAL_LITERT_WINDOW` key predates the flip and ran at 32,000 (`window/analyse.py`
already reads it that way). The shipping window still waits for the send guard.

## The KV window, swept (E4B, standalone)

LiteRT allocates the whole window when a conversation opens. The probe, GPU, 256-token decode, the first run
at each window discarded (it compiles). `runs/e4b-window-sweep.txt`.

| Window | Prompt | Warm runs | Decode tok/s, median | Prefill tok/s | First token | Footprint peak (MB) | Resident peak (MB) |
|---|---|---|---|---|---|---|---|
| 4,096 | 1,500 | 5 | 59.8 | 1,217 | 1.25 s | 1,016 | 772 |
| 8,192 | 1,500 | 5 | 52.8 | 1,171 | 1.30 s | 1,345 | 785 |
| 12,288 | 1,500 | 5 | 49.7 | 1,136 | 1.34 s | 1,725 | 789 |
| 16,384 | 1,500 | 3 | 48.7 | 1,101 | 1.38 s | 2,086 | 801 |
| 24,576 | 1,500 | 3 | 41.3 | 1,019 | 1.50 s | 2,799 | 814 |
| 32,000 | 1,500 | 3 | 36.7 | 968 | 1.58 s | 3,446 | 825 |
| 8,192 | 6,000 | 3 | 51.9 | 1,332 | 4.52 s | 1,880 | 1,369 |
| 16,384 | 6,000 | 3 | 46.4 | 1,232 | 4.89 s | 2,550 | 1,420 |
| 32,000 | 6,000 | 3 | 37.0 | 1,076 | 5.60 s | 3,839 | 1,513 |

- **Decode speed follows the window allocated, not the tokens used:** a 6,000-token prompt decodes as fast as
  a 1,500-token one at the same window. So at 32K every answer pays for room it never uses.
- **The knee is at 16K:** 8K to 16K is nearly flat, 16K to 32K costs 25% of decode speed.
- **Footprint grows in a line, about 88 MB per 1,000 window tokens;** resident barely moves (the KV sits in
  GPU buffers, which footprint counts and resident doesn't).
- **Disk:** each new window size writes its own GPU weight cache (about 2.1 GB for E4B) to `Caches/litert`,
  and nothing removes an old one. Choose the shipping window once, and give Free up space that folder.

## Gemma 4 12B (Big): LiteRT against MLX

Kev: "I wonder does Gemma 12B run better on LiteRT also?" Same Mac, live M1K3 quit, GPU idle before every
run. LiteRT: the probe on `litert-community/gemma-4-12B-it-litert-lm` @ `b1a0eaf6` (`gemma-4-12B-it.litertlm`,
6,883,278,368 bytes, sha256 `58fd31b7…`), GPU, 256-token decode. MLX: mlx-vlm 0.8.5 on the shipped Big's
exact files (`PinnedWeights` @ `73bcf090`, the healed template), Python from a venv under `/usr/bin/time -l`,
asked for a long answer so it decodes the full 256 (`LONG=1`). Two warm runs a row; the first load at each
window in brackets. `runs/12b-litert-vs-mlx.txt`; reproduce with `scratch/litert-spike/fetch12b.sh` and
`bench12b.zsh`.

| Prompt / KV | Engine | Decode tok/s | Prefill tok/s | First token | Peak footprint (MB) | Peak resident (MB) |
|---|---|---|---|---|---|---|
| 1,024 / 4,096 | LiteRT | 29.5–29.6 | 342 | 3.03 s | 1,466–1,471 (2,430 first) | 689–695 (7,660 first) |
| 1,024 / 16,384 | LiteRT | 28.0–29.4 | 328–330 | 3.13–3.16 s | 2,845–2,856 (3,902 first) | 714–716 (7,620 first) |
| 4,096 / 16,384 | LiteRT | 28.6–29.2 | 324–325 | 12.6–12.7 s | 3,068–3,080 | 896–909 |
| 1,024 / 32,000 | LiteRT | 28.3–28.5 | 314 | 3.29–3.30 s | 4,613–4,624 (5,654 first) | 746–758 (7,215 first) |
| 1,028 | MLX | 35.2 | 237 | 4.41 s | 8,233–8,236 | 7,340–7,345 |
| 4,100 | MLX | 34.6–34.7 | 239–240 | 17.2 s | 10,134–10,139 | 7,343–7,344 |

- **MLX decodes about 20% faster** (35 against 29 tok/s). Unlike E4B, the window barely moves 12B's decode
  (29.5 at 4K, 28.4 at 32K): a dense 12B is bound by its weights, not its KV.
- **LiteRT prefills about 40% faster** (324–342 against 237–240 tok/s), so its first token comes sooner: 3.0
  against 4.4 s on a 1K prompt, 12.6 against 17.2 s on a 4K one. End to end, a 1K prompt and 256-token answer
  is a tie (about 11.8 s each); a 4K prompt is about 13% faster on LiteRT (21.4 against 24.6 s).
- **In the app the prefill edge mostly vanishes:** MLX Big reuses its cached persona and prefills only the new
  tokens, while LiteRT re-prefills everything every turn (lever 5 above). So on today's code, no: 12B does not
  run better on LiteRT. It would need prefix reuse first.
- **Memory needs a caveat.** LiteRT's process footprint is far lower (1.5–4.6 GB by window, against MLX's
  8.2–10.1 GB), but the 6.9 GB of weights are not in it: the first load's resident peak (7.2–7.7 GB) shows the
  whole bundle being read, and warm runs map the weights into GPU buffers that footprint doesn't count. That
  matters for iOS, where jetsam reads footprint; on a Mac the RAM is still used. Where exactly it is counted is
  UNVERIFIED: `vmmap` and `footprint` stalled on the probe (it isn't debuggable), so it wasn't sampled.
- **Disk:** the bundle is 6.9 GB, and each window size adds a GPU weight cache of about 5.7 GB (17 GB after
  three windows). On a phone that is a real cost.
- **Cold start:** the first load at a new window takes 13–16 s (it compiles and writes that cache); MLX loads
  in about 2 s from a warm file cache.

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
| E2B "497 MB" | That is the model card's MacBook Pro M4 Pro **Neural Engine** row (phys_footprint, 1,024 in / 256 out, 2,048 context; card at `ee5aff3c`). Its M4 Max GPU row is 1,623 MB, and the card says 1,450 MB on an iPhone GPU; our vision run peaks at 1,947 MB. |
| — (missed) | Candidates that load at 3.33.0 and see: LFM2.5-VL-3B (Liquid, US weights); a larger dense model, Muse-Glimmer-30B, for Big. Ternary Bonsai-2-4B needs #628. All open, none run here. |

Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8 for the numbers (one Mac, warm, two runs a
row); 0.6 for anything they imply about phones.
Review: Kev + claude-opus-5-5, 2026-12-17 (evening) — the Lil audition ran (A-B-B-A, signed Release, all kinds):
a tie on quality, both under the gate, Gemma on LiteRT slower. The privacy section is corrected: nettop shows one
Hugging Face metadata check per LiteRT load, from M1K3's downloader, which the sampled sockets missed.
Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-12-17 (night) — Kev asked what would make LiteRT better and whether 12B
runs better on it. Added: where the audition's time goes and the ranked levers (seven lenses, a synthesis and an
adversarial check), the E4B window sweep, and 12B against MLX. Corrected: Gemma is not slower in every kind
(vision is faster), and the E2B "497 MB" is the card's Neural Engine row. Confidence 0.8 for the measured rows;
0.5 for the modelled medians, which the in-app window A/B is there to replace.
Review: Kev + claude-opus-5-5, 2026-12-18 — the in-app window A/B ran (A-B-B-A, 964 fixture runs): 16K is 17%
faster and 1.4–1.5 GB lighter than 32K with no quality change, measured from the app's own per-send log. A
shared Mac is recorded, not hidden. Confidence 0.85 for the A/B.
Review: Kev + claude-opus-5-5, 2026-12-18 — the flip note: 16,384 is the eval default from today, and every LiteRT
trigger carries its window, so a scorecard with no window key ran at 32,000. Confidence 0.9.
Review: Kev + claude-opus-5-5, 2026-12-18 — the pins note: LiteRT's files are hash-pinned and a verified load skips
Hugging Face, in code; the nettop re-measure is owed, and the first load after the change hashes once (warm before
timing). Confidence 0.8.
