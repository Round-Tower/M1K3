# 2026-12-17 — Gemma 4 E-series on LiteRT-LM, against MLX, on a Mac

Why: the December model and engine review (Kev's upload) recommended LiteRT-LM for Gemma 4 E2B on iOS.
PLAN.md had LiteRT "DROPPED" since June for want of a Swift binding; Google now ships one. Kev, the same
day: "LiteRT for Gemma is a big win, especially because of US open weight models usage." Decision record:
ADR 0013.

**Machine:** M1 Max, 64 GB, macOS 27.2, on AC, GPU warm unless a row says cold, the live M1K3 quit.
**LiteRT:** LiteRT-LM v0.20.1 (macOS XCFramework by checksum, Swift wrapper vendored), `.litertlm` bundles
pinned in `LiteRTCatalogue` (E2B `ee5aff3c`, E4B `80a37bb0`), GPU backend.
**MLX:** Python mlx-vlm 0.8.5 on mlx-community `gemma-4-e2b-it-4bit` @ `23876752` and `gemma-4-e4b-it-4bit`
@ `475b9088`. That is MLX's kernels, not M1K3's Swift generate loop. M1K3's own MLX E4B peaked at 10.3 GB
in-app in October (MODEL_CHOICES, 2026-10-08).
**Prompt:** the same filler text cut to the stated token count, plus "Summarise the text above.", greedy.
**Reproduce:** `macos/scratch/litert-spike/` (`probe/` builds against `macos/Vendor/LiteRTLM`; `models/fetch.sh`
and `mlx/fetch_mlx.sh` fetch by pinned revision and hash; `mlx/bench_mlx.py` under `/usr/bin/time -l`).
Raw output: `runs/`.

## Speed and memory, same prompt, same Mac

Footprint is phys_footprint, what iOS jetsam counts. Resident includes mapped file pages. Memory is in MB
of 1,048,576 bytes, as the probe and M1K3's eval print it. LiteRT's figure is the probe process's own peak;
MLX's is `/usr/bin/time -l` on the Python process. Two runs a row for LiteRT, the warm one first.

| Model | Prompt / KV | Engine | Decode | Prefill | First token | Peak footprint (MB) | Peak resident (MB) |
|---|---|---|---|---|---|---|---|
| E2B | 1,024 / 2,048 | LiteRT | 85–86 tok/s | 3,390–3,430 tok/s | 0.31 s | 623–632 | 591–596 |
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

**Vision + a 3,382-token prompt (a receipt photo):** both models read it right ("12.40 EUR … CAFE LUNA").
E4B: first token 2.8 s, footprint peak 2,217–2,243 MB, resident peak 1,278–1,457 MB. E2B: 1.2 s,
footprint peak 1,945–1,947 MB. `runs/vision-long.txt`.

## Does M1K3's grammar survive the engine? (the pass-through template)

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

## The in-app Lil audition (owed)

The challenger arm is wired (`--model lil=litert-community/gemma-4-E4B-it-litert-lm`; `ChatEvalStage` builds a
`LiteRTBrainProvider`), and every brain run now records its own footprint and resident peaks
(`BrainRun.processMemory`). Rules set by Kev, 2026-12-17:

- **Gate:** both own peaks (footprint and resident, sampled every 20 ms) at or under 5 GB, on both arms.
- **A tie:** both stay offered as Lil and the person picks; Kev picks the default later.
- **Shape:** Release build for both arms, A-B-B-A, all kinds, `--router dispatch`, one brain per launch,
  sockets checked during the run.

**Blocked on 17 Dec:** the Release eval app would not sign. The Mac team profile for `app.m1k3`
(1 Oct) does not hold the only Apple Development certificate on this Mac (made through the API key on
12 Dec), and the app's entitlements (Private Cloud Compute, declared age range) need a profile, so an
unsigned or ad-hoc eval build would not launch either. The fix is the certificate step already on Kev's
desk list.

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
