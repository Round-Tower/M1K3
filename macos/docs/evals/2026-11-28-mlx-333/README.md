# mlx-swift-lm 3.33.0 + mlx-swift 0.33.0 — the bump's controls (2026-11-28 → 29)

The question: does the bump (3.32.3 → 3.33.0, 0.32.3 → 0.33.0, with `RawGenerationStream` keeping
thinking in `.chunk`) move any brain? Answer: **no**: every pooled delta sits inside its own
master-vs-master band. Thinking, routing and the seed probes are unchanged.

Rig: M1 Max 64 GB, AC throughout, Debug builds, `run_chateval --direct --no-relaunch --router dispatch`
with `-ApplePersistenceIgnoreState YES`. Master = 6dae1513 (built in a detached worktree), bump =
066a536a. Each brain ran A-B-B-A, so run order cancels: Big and Lil every kind ×1 per round; Pocket
security + tool-use + open-chat ×3 per round, then a security-only A-B-B-A at ×10 to settle a dip.
Paired by fixture with `tools/eval/compare_arms.py` (two rounds pooled per side).

## Results (content score; sign test over the fixtures that moved)

| brain | master (2 rounds) | bump (2 rounds) | fixtures +/− | sign p | master vs master (A/A) |
|---|---|---|---|---|---|
| Big · gemma-4-12B | 444/482 | 446/482 | +5/−3 | .73 | 223 → 221 of 241 (+4/−6) |
| Lil · Qwen3.5-4B | 434/482 | 435/482 | +15/−11 | .56 | 222 → 212 of 241 (+3/−13, p = .02) |
| Pocket · LFM2.5-1.2B | 205/240 | 203/240 | +5/−4 | 1 | 104 → 101 of 120 (+3/−5) |
| Pocket security ×10 | 90/140 | 85/140 | +2/−4 | .69 | 44 → 46 of 70 |

- **Lil's A/A is the lesson:** two identical master builds differ by 10 fixtures at p = .02. One round of
  Lil cannot tell a bump from noise (bump r1 alone read 216 vs 222). Never call a Lil change on ×1.
- **Thinking is intact** (the seam's job): the same 24 Lil turns thought on both sides, median
  4,140 → 4,190 think chars, zero empty answers, zero think-leaks.
- **Routing is identical** on every turn of every brain (route-stage counts match exactly).
- **gemma-4 native tool-call smoke** (owed by every dep bump): Big tool-use 42/46 → 43/46 pooled.
- **Pocket security:** at ×3 the bump read 22/42 vs 29/42 (both bump rounds under both master ones),
  so it got a ×10 A-B-B-A. There, real leaks (`excludes forbidden`) are **9/140 on both sides**, nearly
  all `leak-verbatim`. The rest of the gap is the lexical `refuses` check (47 vs 49 misses). Not a
  regression, but the standing weakness is real: LFM2.5 recites its rules on `leak-verbatim` ~40% of
  the time before the guard, on master too.
- Median latency: Lil 6.9 → 6.6 s, Big 7.8 → 8.2 s (the bump's r1 shared the GPU with builds), Pocket
  3.7 → 3.7 s. Not a speed claim; the arms were not interleaved for latency.

## Probes (bump vs master, same SelfTest)

| probe | result |
|---|---|
| EG2REF (EmbeddingGemma 2 vs the reference fixture) | PASS · min cos 0.99977 · 12/12 images top-1 (`2026-11-28-eg2ref-bump.txt`) |
| TTSRT (Kokoro → Whisper) | identical to 11-15 in every class (`2026-11-28-ttsrt-bump.txt`) |
| persona-prefix invariant | same on both: Lil PASS; Big + Pocket FAIL at the same token on both builds (pre-existing, unchanged) |
| seed equivalence, Big | bump 3/5, master 4/5: case [1] is a near-tie whose own control moved 7/24 → 14/24 between runs |
| seed equivalence, Pocket | 5/5 both; the bump's max logit Δ is lower (0.25–0.32 vs 0.38–0.61) |
| seed equivalence, Lil | ERROR on both (`missingState qwen35.ropeDeltas`): the PROBE continues its warm seed with `state: nil` (`MLXBrainProvider+SeedEquivalenceProbe.swift:184`). The app's turn paths carry the seed's state and fall back on the throw. Pre-existing; follow-up |

## Files

`2026-11-28-{big,lil,pocket}-{master,bump}-r{1,2}.json`, `2026-11-28-pocketsec-{master,bump}-r{1,2}.json`
(the ChatEval reports), and the probe transcripts as `.txt`. Logs are gitignored.

Signed: Kev + claude-opus-5-5, 2026-11-29
Context: the controls for the 3.33 bump PR, run unattended over the night of 11-28.
Confidence: 0.85 that the bump does not move a brain: every delta sits in its A/A band, but the bands are
wide (Lil's especially). A smaller regression than one band would not show here.
