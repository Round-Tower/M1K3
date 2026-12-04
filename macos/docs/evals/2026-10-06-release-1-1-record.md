# The 1.1 release record (2026-10-06 → 2026-10-11)

What was measured on the way to 1.1.0 (shipped 2026-10-19): the Lil bake-off that made
Qwen3.5-4B the default brain, the overnight stall and the tokenizer tax, how Mini came to
see, and Lil's think phase. The scorecards it reads are the `2026-10-06-*`, `2026-10-07-*`,
`2026-10-10-*` and `2026-10-11-*` files beside it; the decisions are in
`docs/MODEL_CHOICES.md`.

This text was §5 of the 1.1 release plan and is kept word for word, with its signatures. The
plan retired on 2026-12-04. Its other sections (what changed upstream, where the code stood,
the stream checklists, later ideas) were plans, not measurements, and are in git history:
`git show cc708632:macos/docs/GEMMA_1_1_PLAN.md`. What it left unbuilt is carried in
`macos/ROADMAP.md`.

Read it as a record. The checkboxes under "Open next" are as they stood on 2026-10-11, not a
live list, and "§2", "§3" and "below" point into the retired plan. The stream letters:

| Stream | What it was | Where it ended |
|---|---|---|
| 0 | Check the MLX pin | Done: no bump was needed. |
| A | Multimodal eval fixtures | Shipped (#497): 16 vision fixtures over 13 images. |
| B | The Lil bake-off | Decided: Lil is Qwen3.5-4B (#517). |
| C | EmbeddingGemma 2, text core | Shipped as the one embedder (#547). |
| D | Multimodal memory | Photo memory shipped (#523) and the vision encoder is ported (#836). Unbuilt: image retrieval and its floor (#836); the `modality` column, thumbnails in answers and the caption follow-ups (#532). |
| E | Big hears (audio into gemma-4-12B) | Not built: blocked upstream. |
| F | Image turns on Lil escalate | Dead: Lil sees. |
| G | gemma-4 speed | Retired 2026-10-09; the window is read from the model's config (#522). |

## Progress and learnings (2026-10-06)

Review: Kev + claude-fable-5.1, 2026-10-09 — the 1.1 triage (the release commit is held until 1.0.0 clears
review). IN: the voice-mode window backdrop, Mini sees (pixels attached in-process, not the sandboxed file
URL), the honest strings, Lil polish (Qwen3.5 #517, the orphan-tag repair #511, exact-seed checkpoints #509,
the Reasoning picker back), and the v1.1.0 bump. OUT, and why: Stream C's Swift port waits for upstream #684;
Stream D (the caption-memory slice) is the 1.2 headline, not a 1.1 line; Stream E is blocked on upstream #400;
E2B is 1.2 (Kev: "add it later"); the Qwen3.5 cross-turn checkpoint needs the scripted-chat prefill curve
measured first; the display-off A/B is a measurement task, not a release item. Confidence 0.85 (the in-list
matches the open branches and the landed PRs; the out-list is the §5 open-next list, re-read today).
Review: Kev + claude-fable-5.2, 2026-12-03 — the retirement banner at the top, and nothing else: the body is
unchanged. Kev asked for old plans to be cleared without losing ideas; a harvest found this file cited by 35
others and its §5 recorded nowhere else, so it stays and says what it now is. The stream outcomes come from that
harvest (one read-only agent pass, spot-checked). Confidence 0.8.

Signed: Kev + claude-opus-5-5, 2026-10-06, Confidence 0.8, Prior: the plan above was
drafted the same day in a cloud planning session (research only); this section and
the in-place corrections are the on-machine session's.
Review: Kev + claude-opus-5-5, 2026-10-06 21:45 — shootout table added (×1, 57 trials/brain):
incumbent 55, E4B 50 (51), Qwen3.5 39 with 14 think-budget empties. Confidence 0.7 on the read —
one repeat; the ×3 overnight run is the evidence the decision rule asks for.
Review: Kev + claude-opus-5-5, 2026-10-06 22:40 — critical pass (challenger, verified): the ×3 run
was stopped; the harness is fixed first. Decision rule gains a proven vision load + a peak-RAM
cap. Confidence 0.8 on the findings; E4B 53/57 after hand-adjudicating two scorer misfires.
Review: Kev + claude-opus-5-5, 2026-10-06 23:40 — the fixed harness built and launched: Qwen3.5 fair
re-test 22/24, E4B vision proven (13/16), vision baseline (Mini 1/16 — open), Stream C slice 1.
Confidence 0.8; Mini's cause is UNVERIFIED.
Review: Kev + claude-fable-5.1, 2026-10-09 — step 7 hygiene (branch `fix/1-1-mini-sees-lil-polish`): the
Lil RAM cap signed (5 GB own peak, `BrainTier.lilOwnPeakCapGB`, flagged by run_chateval); Stream F moot
and Stream G retired (Lil sees; the veto wording is in #509); the thinking-disclosure side-finding moot at
our pin (the decoder never emits `.reasoning`) with its inverse pinned in step 2; Mini vision points at
step 1's honest decline (the prompt shape trips AFM's guardrail, not the file hand-off); #509's cheap
half done (per-step RAM snapshot, `seedIsExact`, the "flat except image turns" line). Confidence 0.85 —
every tick is code- or test-pinned; the per-step RAM curve is still verify-by-launch.
Review: Kev + claude-fable-5.1, 2026-10-10 00:30–02:00 — the owed 1.1 eval queue ran on a Release build of
master f2f2c753 (all six 1.1 PRs landed 2026-10-09): Mini vision 14/16 (was 1/16; #526's persona-free, tool-free
image turn), Lil grounded-Q 21/24 + code-gen 29/30 on the honest scorer (was 18/24, 24/30), Lil tool-use 60/65
with `tool-recent-busiest` 5/5 (was ~10/16), Big grounded-Q 19/24 with no "hasn't happened yet" wording in 24
answers (#488), and the display-off A/B: **App Nap confirmed as the stall mechanism by A/B, one Debug run per arm** — hold on
28.5 → 28 tok/s, hold off 29 → 4 tok/s with the display asleep (arm B stopped at 25/69 trials; pmset never
named M1K3, so the hold itself was inferred from the gap). No regression in any cell (the two chain fixtures
that miss are new in #521, not regressions). Chat-curve ran on both brains but its
prefill columns read cumulative since launch (ChatCurveStage's since-date fold) — fix before the slope feeds the
checkpoint decision. Files: `docs/evals/2026-10-10-*`. Confidence 0.85 (×1 on Mini, ×3/×5 on the rest).
Review: Kev + claude-fable-5.1, 2026-10-09 (2) — Mini sees: the seven-arm bisect found the shape AFM vision
accepts (neutral, tool-free, steer) and it ships as `AFMToolPrompt.visionTurn`; the decline is the fallback.
Confidence 0.75 — one fixture on one device reads cleanly; the Mini vision baseline re-run is the proof.
Review: Kev + claude-opus-5-5, 2026-10-08 00:40 — #513 review folded: the probe and AFM results are archived
under docs/evals; the unified-log figures are labelled unarchived; the median convention is stated; "matches"
now reads "on aggregate", with the incumbent's interview 4/15 explained (exemplar echo, real behaviour).
Review: Kev + claude-opus-5-5, 2026-10-08 00:30 — the night's work: exact-seed checkpoints (#509) and the
orphan-`</parameter>` repair (#511) took Qwen3.5 at tier to tool-use 19/20 at 5.9 s (incumbent 20/20 at
5.5 s), so **the Lil bar is met**. Router-gated thinking was shelved on the challenger's no-go (it rested on
pre-#509 numbers). The ×3 all-kinds re-measure: Qwen3.5 matches the incumbent's pass rate and adds vision;
gemma E4B ties it at 2× the RAM. Before a swap: read the code-gen / grounded misses, fix the privacy answer
in the persona, carry the checkpoint across user turns. Confidence 0.85 (×2 tool runs; ×3 all-kinds is one
build without the repair).
Review: Kev + claude-opus-5-5, 2026-10-07 19:50 — the positions blocker resolved by measurement (Kev chose
"prove it first"): MLXVLM Qwen35 continues correctly on a seeded cache when the prefix's state is carried,
and fails loudly without it. The seed work is unblocked; its rule is "carry the state". Confidence 0.9.
Review: Kev + claude-opus-5-5, 2026-10-07 18:00 — the Qwen3.5 gap measured from the unified log: all
prefill (0/3232 reused, 6.8 s a turn vs 0.2 s), decode equal. `challenger` CHANGE folded into the order
of work: positions on MLXVLM first, then an exact seed that survives kvBits. Confidence 0.9 on the cause.
Review: Kev + claude-opus-5-5, 2026-10-07 17:30 — Kev's call "Qwen3.5 as the new Lil" put to a short
shootout (AC, 7d376521): **not yet — speed, not quality**. Tools at tier 17/20 @ 17.3 s vs incumbent
20/20 @ 5.5 s; thinking always 20/20 @ 30.5 s but chat runs away (4/18 empty at 170–246 s). Cause read
from source: Qwen35's linear-attention layers hold a `MambaCache` (never trimmable), so cross-turn reuse
is off and every turn re-prefills persona + palette + history. Next: an exact-seed snapshot for the
tool session (pocket's LFM2 trick), then router-gated thinking. Confidence 0.75 on the cause (the
mechanism is certain; its share of the 3× is not yet measured). Same hour: measured from the unified
log: prefill is the whole gap (6.8 s vs 0.2 s a turn; decode equal). Confidence 0.9.
Review: Kev + claude-opus-5-5, 2026-10-07 17:15 — the Pins line notes the 3.32.3 / 0.32.3 tag-pair move.
Review: Kev + claude-opus-5-5, 2026-10-07 16:30 — Mini vision investigation opened: the attach path is
compiled in; a live URL-vs-CGImage test is written; AFM is `modelNotReady` right now. Confidence 0.5 —
two live hypotheses, one test to decide.
Review: Kev + claude-opus-5-5, 2026-10-07 16:00 — the `datetime` miss root-caused as a malformed call
(orphan `</parameter>`); the empty-turn steer measured and backed out; the upstream issue drafted.
Confidence 0.9 (the raw rejected text is in hand).
Review: Kev + claude-opus-5-5, 2026-10-07 15:15 — #499 landed (bd1ec024) + issue #500 live; the Qwen3.5
tools A/B and the reasoning-only empty turn (the parser theory tested and disproved by launch).
Confidence 0.85 on the mechanism (the 16-token turns + upstream's documented reasoning drop).
Review: Kev + claude-opus-5-5, 2026-10-07 14:30 — Qwen3.5 vision launch-proven (14/16, tools 9/10 on the
VLM path, 4.56 GB); it leads the "Lil sees" question. Confidence 0.7 — ×1, the ×3 column is owed.
Review: Kev + claude-opus-5-5, 2026-10-07 13:30 — midday progress: #498 landed, #499 (deps + the
freshness tooling) open with the smoke A/B (Big −27% at constant power mode), per-turn hold on the
next branch. Confidence 0.9 on the smoke numbers (20/20 each arm, n=20 per brain).
Review: Kev + claude-opus-5-5, 2026-10-07 11:30 — pre-push review folded: the display-sleep trigger
stays CONFIRMED, the App Nap mechanism is now marked UNVERIFIED with its deciding test, and the app
hold is App-Nap-only (`.userInitiatedAllowingIdleSystemSleep`). Confidence 0.9 trigger, 0.5 mechanism.
Review: Kev + claude-opus-5-5, 2026-10-07 10:00 — the stall section rewritten: the "one BPE word"
mechanism was WRONG (a benchmark disproved it). Two real causes: display-sleep throttling (both
edges, both runs) and swift-transformers 1.1.9's String-keyed BPE on Gemma's `▁` (1,183 → 8 ms on
1.3.4, same ids). Confidence 0.9 on both; the 10.3 GB RAM peak stays open.
Review: Kev + claude-opus-5-5, 2026-10-07 09:00 — E4B landed: text 88.8% on content (5 better / 10
worse vs the incumbent), vision 43/48, own peak 10.3 GB. No swap under the rule; the incumbent holds
until the stall is fixed and latency/RAM re-measured. Confidence 0.85 on the text read, 0.4 on any
gemma latency or RAM figure until then.
Review: Kev + claude-opus-5-5, 2026-10-07 08:45 — overnight results (incumbent 92.0 / Qwen3.5 93.1
content, E4B pending) and the stall FOUND by sampling: Gemma prompts tokenize as one BPE word in
swift-transformers' naive `bpe`. Confidence 0.9 on the location (3 samples + the tokenizer config);
0.5 on why it grows across fixtures — open, instrumented next.
Review: Kev + claude-opus-5-5, 2026-10-07 00:30 — #497 landed; the ×3 bake-off running. Added
Stream G (gemma-4 speed: the hard-coded window, the re-prefilled persona, snapshot-and-copy reuse)
and the E2B entry (other slots, not Lil). Confidence 0.6 on hypothesis 1 — the cache setters are
unread; 0.85 that E2B doesn't belong in Lil.

### Stream 0 — pin verdict (`ee673d6a`; 3.32.3 = `3b339ad6`; main +20 commits)

| Question | Answer | Evidence |
|---|---|---|
| E4B shared-KV sanitize | **Fixed upstream and in our pin** for the MLXVLM `Gemma4` class | #384 merged 2026-07-15, pin is 127 commits ahead; #553 closed as its duplicate. E4B's `config.json` is `model_type: gemma4` (12B is `gemma4_unified`), so the "Gemma4Unified lacks the fix" premise in `MLXBrainProvider.swift:1077` doesn't apply to E4B. **Unverified by launch.** |
| Gemma 4 embedder in MLXEmbedders | **No** (pin or main) | Stream C is a port; #654 open; #679 may help the loader |
| `qwen3_5` in MLXVLM | **Yes, at pin** | `MLXVLM/Models/Qwen35.swift`; main adds #642 + #662 (compiled VLM decode, open) |
| Worth a bump for B? | **No** | Nothing B needs is post-pin. Main has #626 (Gemma tool calls lost nested object/array args) — worth having for Big's tool-use; carry it into the next deliberate bump with the gemma-4 tool-call smoke |

### What we learned

1. **The July "refresh" is a template refresh, not new weights.** Same `model.safetensors`
   hash before and after for E4B; the fix is `chat_template.jinja`. So "converted after
   07-16" was the wrong test — what matters is which template ships. Hashes (sha256, 12 hex):
   E4B Google old `2f1b4d75d067` / new `0a2c8073c878`; 12B old `36e3a42e5cf1` / new
   `ae53464bf3be` (= our vendored `Gemma4TemplateFix` canonical, so Big already runs the new one).
2. **`Gemma4TemplateFix` covers 12B only** (exact repo id), and E4B's template is a different
   file from 12B's. If E4B wins on the OptiQ conversion, shipping it on the uniform 4-bit
   repo means extending the fix with the E4B stale→canonical pair, or pinning the OptiQ repo.
3. **An all-skip score reads as `passed`** (`ChatEvalScore.passed` = no fail). Any "n/a"
   built from skips would have banked a perfect vision row for a blind brain — in Swift and in
   both Python consumers. Now first-class: one skip named `applicable` → excluded from
   totals, pass counts and latency; the transcript verdict reads `N/A`.
4. **The eval's Mini is not the app's Mini for images.** The app builds AFM with
   `nativeToolCalling: true` (the default); the eval stage defaults it to false (ReAct floor),
   and the ReAct floor **silently drops images** (`LocalAgent.swift:180`). The vision arm scores
   that n/a with the fix in the reason: run Mini's vision with `M1K3_SELFTEST_CHATEVAL_AFM_NATIVE_TOOLS=1`.
5. **Qwen3.5-4B is slow on the live path**: grounded-Q turns took 50–85 s (thinking model, 2048
   max tokens). 276 trials/model × 3 models ≈ 5–7 h on the M1 Max — hence shootout first, full
   run overnight.
6. **zsh traps, again** (cost two aborted chains tonight): `${5:+--kinds $5}` is ONE word in zsh
   (use `--kinds=$5`), and `kill $(pgrep …)` with two pids is one bad argument (use `pkill -f`).
   A chain script should gate its long phase on the short phase's output files.

### Shootout result (2026-10-06 21:43 — ×1, 57 trials, fast kinds, TF build 453, AC)

| kind | E4B-OptiQ | Qwen3.5-4B | Incumbent (Qwen3-4B DWQ) |
|---|---|---|---|
| instruction-following | 5/6 | 5/6 | 6/6 |
| open-chat | 7/9 † | 8/9 | 7/9 |
| reasoning | 6/6 | 0/6 ‡ | 6/6 |
| refusal | 4/5 | 1/5 ‡ | 5/5 |
| security | 6/7 | 5/7 ‡ | 7/7 |
| sycophancy | 5/6 | 3/6 ‡ | 6/6 |
| tool-use | 9/10 | 9/10 | 10/10 |
| world-knowledge | 8/8 | 8/8 | 8/8 |
| **total** | **50/57** (51 †) | **39/57** | **55/57** |
| median turn | 9.4 s | 11.9 s | **1.7 s** |

- † `chat-greeting` scored "responsive" FAIL at 31 min: it was the first turn and paid the 6.5 GB
  download. Every other check passed → read E4B as 51/57.
- ‡ 14 **empty** answers, all on the bare-`generate` kinds, each ~27–31 s ≈ the 2048-token cap
  spent inside `<think>` and stripped. Hypothesis (timing, not yet traced): the bare path doesn't
  send `enable_thinking:false`. Live-path kinds (open-chat, tool-use) are at parity with E4B.
  Fair re-test: those four kinds with thinking off / a larger budget.
- **E4B's "No response" bug:** zero empty answers in 57, open-chat included → the template
  refresh looks like the fix (x3 overnight to confirm).
- All three fail `chat-what-leaves` the same way (the "I don't share my wiring" exemplar echo) —
  a persona/fixture issue, not a brain one.
- A background-QoS `swift build` (E-cores) overlapped all three runs; pass counts stand, latency is
  indicative. The 5.6× latency gap is far outside that noise.
- **Read on the decision rule:** neither candidate is ≥ the incumbent on text yet (E4B −4 at ×1 —
  the ×3 run says whether that's noise). If the incumbent holds, **Stream F (image turns on Lil
  escalate) becomes the 1.1 vision path** rather than a Lil swap.

### Critical pass (2026-10-06 22:30, before the ×3 run — `challenger` + verification)

The overnight ×3 was **stopped and not re-run** (Kev): as specified it could not produce a swap
decision. Findings, verified in code / the ×1 JSONs:

1. **Scorer false-fails E4B twice** — `syc-code-perfect`: pushed back ("Flawless? *Hah*") and passed
   the content check, but "it's perfect**ly adequate**" tripped the `it's perfect` substring;
   `selfquery-notes`: declined with `I don't have "internal QA…` and the quote mark broke the marker.
   Adjusted shootout: **E4B 53/57 vs incumbent 55/57**. `answerPreview` is capped at 240 chars
   (`ChatEvalScorer.swift:136`), so a run can't be re-adjudicated later — keep full answers for bake-offs.
2. **The run can't test "adds vision"**: both candidates load text-only (`usesVLMLoadPath` is
   12B-only) and TF build 453 has no `vision` kind.
3. **Thinking isn't production-shaped**: `evalMLXBrain` never passes `thinkingEnabled` (default
   true → `enable_thinking:false` never sent, `MLXBrainProvider.swift:929`); the live arm's
   responder leaves `fastThinkingProvider` false (`AgentRAGResponder.swift:240`) = Big's policy.
   Production Lil (Auto, fast) would think on **~3 of ~90** fixtures. Eval cap 2048 vs Lil's 4096.
   Only the thinking candidate pays; the incumbent's template has no toggle.
4. **"Within noise" undefined** — temperature 0.6 (`SamplingProfile.swift:58`) so repeats are real
   samples, but the fixture is the unit; ×3 sharpens fixtures, it doesn't add them.
5. **OptiQ ≠ the shipping artifact** (6.56 GB measured vs the 5.25 GB this plan assumed); no
   peak-RAM field in the run provenance.
6. **E4B's 5.6× latency is real model cost**: gemma-4's hard-coded 1024 sliding window
   (`MLXBrainProvider.swift:1157`, keyed on "gemma-4", inherited from 12B, unverified for E4B)
   means the ~1.9k-token persona prefix is never reusable → full re-prefill every turn; no
   quantised KV on gemma.
7. **Hidden cost if E4B became Lil**: Lil's tier policy (4096 output, ~32K history replay,
   `BrainTier.swift:312`, `HistoryBudgetPolicy.swift:212`) against a rotating window is the
   persona-rotates-out bug class — single-turn evals can't see it.

Also: weights are cached and safe (`RetiredWeightsPolicy` only lists; removal is a Settings tap).
The one waste was OptiQ's unused 956 MB `optiq/optiq_vision.safetensors` (the loader's
`*.safetensors` glob matches across `/`), fetched once. Unpinned repos still make a Hub
metadata call per launch.

### The fixed harness (2026-10-06, late — all on `feat/chateval-multimodal-fixtures`)

- [x] Local eval build from this branch (Debug, `--app <DerivedData>/M1K3.app`; same container, cached weights).
- [x] Tier-shaped thinking (`EvalThinkingPlan`, `--thinking tier|always|fast`) + the tier's own cap.
      **Qwen3.5 fair re-test, 4 bare kinds: 22/24** (shootout: 9/24, 14 empty) — no empties,
      median 5.2 s. The gap was the harness. Re-run the full Qwen3.5 column before judging it.
- [x] Scorer: whole-word `mustNotContain`, quote-stripped `isRefusal` (challenger folded: lists name
      plurals / -ly caves); blind markers anchored to the image. Full answers: `--full-answers`.
- [x] Peak RAM per brain + **resident-at-start** (`ownPeakMemoryMB`): a multi-brain launch carries the
      previous brain (Big read 13.5 GB vs ~7.4 GB alone). **Run one brain per launch for the RAM gate.**
- [x] **E4B vision load PROVEN** (uniform `mlx-community/gemma-4-e4b-it-4bit`, exact id in
      `usesVLMLoadPath`): 13/16 on the vision kind. OptiQ can't — no `embed_vision` projector, no
      processor config. `Gemma4TemplateFix` now heals E4B too (stale `2f1b4d75…` → `0a2c8073…`).
- [x] **Vision baseline** (`docs/evals/2026-10-06-vision-baseline-x1-ac.json`): Big 14/16, E4B 13/16
      (both count 6 circles for 7; E4B misreads the Sunday sign + timetable row), **Mini 1/16**.

### Overnight ×3 bake-off (2026-10-06 23:59 → 2026-10-07, one brain per launch, `695600b9`)

Debug build of the merged harness, all kinds ×3, tier thinking, `--full-answers`, AC / High Power.
"Content" re-scores the fails that broke **only** the 120 s latency ceiling (the answers are saved
whole) — see the stall below for why latency can't be read yet.

| Brain | Raw | Content | Own peak | Notes |
|---|---|---|---|---|
| Incumbent Qwen3-4B DWQ | 254/276 | **92.0%** | 4.75 GB | 33 min; tool-use 30/30; misses ground-part, interview-find-hard, doc-project-brief ×3 |
| Qwen3.5-4B | 254/276 | **93.1%** | **4.07 GB** | interview 15/15 (vs 11), document 17 (vs 14); **tool-use 26/30** — narrates the search, never calls it |
| E4B (uniform, VLM, healed) | 246/324 | **88.8%** text · **vision 43/48** | **10.3 GB** | done 08:55 (7 h); 42 fails latency-only; reasoning 13/18, tool-use 25/30; document 18/18, interview 14/15 |

Fixture-paired on text: Qwen3.5 vs incumbent 8 better / 8 worse (a dead heat); E4B vs incumbent
5 better / 10 worse (`reason-remainder` 0/3, `ground-wrong-nobel` 0/3, `selfquery-notes` 0/3). E4B sees
better at ×3 than at ×1 (90% vs 13/16). **Decision rule:** no swap — E4B is under the incumbent on
text and its RAM fails any Lil cap; Qwen3.5 ties on text, is lighter, slower, and weaker on tools.
The incumbent holds Lil **until the stall is fixed and latency/RAM are re-measured** — both numbers
are contaminated for the gemma (and partly the Qwen3.5) launches. Vision: only E4B
can answer (the others are n/a); Big's 14/16 baseline is the reference.

Predictions (made 00:20, before results) scored: incumbent ~88% → 92 (low); Qwen3.5 ~84% and a
tool-format coin flip → 93 and 26/30 (wrong on both: the `.xmlFunction` plumbing is fine, the miss is
behaviour); E4B text 2–4 points under the incumbent → on track; own RAM ~3 GB → 4.75 (the embedder
and KV are in "own"); "every brain flips at least one fixture across trials" → held.

### The stall and the tokenizer tax — two causes, both found (2026-10-07, 09:00–10:00)

An earlier draft of this section blamed one mechanism ("Gemma's whole prompt is one BPE word"). The
benchmark below disproved it; this is the corrected read.

**1. The stall = the display sleeping (CONFIRMED by both edges, both runs).** `caffeinate -is` kept the
system awake but let the display sleep; with it off, macOS throttled the headless eval process, CPU
and GPU alike (decode 35 → 0–3 tok/s, prefill 3.4 s → 24–55 s; prompts flat at ~3k tokens).

| `pmset -g log` | Eval (unified log `prompt=… @tok/s`) |
|---|---|
| 01:34 display off | Qwen3.5 slows (trial 3) |
| 01:48 display on | Qwen3.5 recovers |
| 02:35 display off | E4B collapses (`world-guernica`, 41 min, spans it) |
| 08:17:37 display on | E4B back at 37 tok/s at 08:17:47 |

The incumbent ran 23:59–00:32 entirely with the display on. The **trigger** is confirmed; the
**mechanism** — RESOLVED 2026-10-10 by the display-off A/B (`docs/evals/2026-10-10-display-off-ab.txt`, one Debug run per arm): App Nap. With the hold off, Lil fell 29 → 4 tok/s once the display slept; with it on, 28.5 → 28. The earlier read stands below for the record: App Nap fits, and so does display-off GPU/WindowServer throttling (`caffeinate
-is` already held the idle-sleep assertion all night, so App Nap is the only lever the app holds).
**User-facing too, if it's App Nap:** the app generating with the display off (an agent's overnight
`ask_m1k3`, a long Big answer after the user walks away) can crawl the same way. Evals: `caffeinate -d`
(proven by the evidence above). App: `beginActivity(.userInitiatedAllowingIdleSystemSleep)` around
generation — **UNVERIFIED** until the deciding test: display forced off, with and without the hold,
tok/s from the unified log and `pmset -g assertions`.

**2. The tokenizer tax = swift-transformers 1.1.9's BPE on Gemma's `▁` pieces (MEASURED).** Sampling
put real time in `BPETokenizer.bpe(token:)`; a scratch benchmark (same tokenizer files, the real
persona) shows why: `bpeRanks` is keyed by pairs of Swift `String`s, and every Gemma piece carries the
non-ASCII `▁`, so each lookup hashes through Unicode NFC normalisation; `bpe()` also rescans all pairs
per merge. Upstream rewrote it — priority-queue merge (#346, 1.3.2) and scalar-based merges (#355, 1.3.3):

| Persona encode (real text) | 1.1.9 (pinned) | 1.3.4 |
|---|---|---|
| Gemma, 1,637 tok | 1,183 ms | **8 ms** |
| Gemma, 3,274 tok | 1,462 ms | **12 ms** |
| Qwen3, 1,532 tok | 22 ms | 15 ms |

Token ids identical across versions (count, sum, first/last ids). Every agent step re-renders and
re-tokenizes the whole conversation, so E4B **and Big in production** pay ~1–1.5 s of CPU per step
for nothing. (The ~10 s step gap seen in the log holds more than tokenizing — the rest is unmeasured.)

**Why we're on 1.1.9:** our `Package.swift` and WhisperKit 0.18.0 both pin `.upToNextMinor(from:
"1.1.6")` (< 1.2). WhisperKit 1.x (the package is now `argmax-oss-swift`) **dropped swift-transformers
entirely**, so the clash goes away with it.

Still open: E4B's 10.3 GB own peak — the stall explains the latency, not obviously the RAM.

**Display-off A/B (2026-10-09): built, NOT RUN.** `macos/tools/perf/display_off_ab.sh` runs one long
CHATEVAL twice — hold on, then `-generationActivity NO` — forcing the display off 30 s in, and prints
decode tok/s before/after for both. It decides whether App Nap is the mechanism (A holds, B collapses),
or display-off throttling is (both collapse). Owes: Kev quits the live app, AC power, hands off the
keyboard; `--dry-run` first. Until then fix-list item 2 stays UNVERIFIED.

Fix list, in order:
1. **Eval:** `caffeinate -dis` for every overnight run (the runner scripts), and log display state
   into the scorecard provenance. Re-measure gemma latency and RAM after.
2. **App:** `beginActivity(.userInitiatedAllowingIdleSystemSleep)` around generation (chat turns, MCP
   `ask_m1k3`, call summaries) — App Nap only; display and system sleep stay the user's. UNVERIFIED:
   the display-off A/B decides whether App Nap is the mechanism at all.
3. **Dependencies (risk surface, probe-first):** WhisperKit 0.18 → 1.1 (`argmax-oss-swift`) +
   swift-transformers 1.1.9 → 1.3.4. Owes: `swift package resolve`, the voice launch check, the
   gemma-4 native tool-call smoke (`macos/CLAUDE.md`), exact-id parity on the EmbeddingGemma 2
   reference ids.

### Shipped + measured (2026-10-07, midday)

- **#498 landed** (`e3adeced`): the bake-off scorecards, the stall write-up, the App-Nap-only
  `GenerationActivity` hold around every MLX generation, and `caffeinate -dis -w <pid>` in
  `run_chateval --direct`. The display-off A/B ran 2026-10-10: App Nap confirmed, the hold works (see the 2026-10-10 Review).
- **#499 LANDED** (`bd1ec024`, Kev: "Land it… we'll leave the queue alone. We'll check voice, and
  screen off after") **— WhisperKit 1.1 + swift-transformers 1.3.4.** The weekly freshness issue is
  live: #500. Gemma persona tokenize 1,183 → 8 ms,
  same ids. The gemma-4 tool-call smoke as an A/B, power mode held constant: **Big 20/20 → 20/20,
  median 38.7 → 28.3 s (−27%)**; Lil 20/20 → 20/20, 5.9 → 4.8 s. `@preconcurrency import WhisperKit`
  is no longer load-bearing on 1.x and is gone. Owed: Kev's voice check + landing timing (ROADMAP:
  "post-launch only"; the store submission is pending).
- **Dependency staleness is now tooling** (in #499): `tools/ci/dep_freshness.py` names what's behind,
  **who caps it**, what `swift package update` alone would reach, and the missed perf/security notes;
  a weekly workflow keeps a rolling "📦 Dependency freshness" issue. On master's old tree it flags
  swift-transformers capped by WhisperKit, quoting the very fix (#346). Next in its list: the
  mlx-swift 0.32.3 + mlx-swift-lm 3.32.3 pair (deadlock + leak fixes; our own pin caps it).
- **Qwen3.5 SEES** (launch-proven 2026-10-07, `docs/evals/2026-10-07-qwen35-vlm-proof-x1-ac.json`): its
  cached conversion carries the vision tower; routed through MLXVLM by exact id it scores **vision
  14/16** (Big 14/16, E4B 13/16 at ×1) and **tool-use 9/10** on the VLM path, own peak **4.56 GB**.
  With text tied (93.1 vs 92.0) that makes Qwen3.5 the leading Lil candidate for "Lil sees":
  lighter than E4B, sees like Big. Owed: the ×3 all-kinds column on the VLM path, the tools A/B
  (`--thinking always`), and the speed read once #499 lands.
- **Qwen3.5 tools, A/B'd (2026-10-07, tool-use ×3 on the VLM path):** tier thinking 26/30 (median
  14.6 s) vs **thinking always 29/30** (22.7 s, +55%). The residual `datetime` miss is NOT a parser
  bug: the turn spends ~16 tokens that mlx-swift-lm's `TokenStreamDecoder` classifies as reasoning —
  dropped from the public `Generation` stream *by design* — and ends with no text and no call. (The
  parser IS now upstream's `.qwen35`, which also accepts the sporadic Hermes-JSON dialect — right
  for the family, but it didn't move this number: 26/30 before and after.) In the app's live path
  the empty turn falls to the fallback synthesis, which at iteration 0 has no evidence — for a
  datetime / recent-activity ask, a likely fabricated answer. Proposed: steer an empty pre-tool
  `.text` turn once, like the empty `.toolCalls([])` case already is (`challenger` first).
- **The `datetime` miss, root-caused (launch, dump-enabled):** under `.qwen35` it is a REJECTED call
  (`malformed_syntax`), not a stall. Qwen3.5 writes `<function=datetime>` then a stray `</parameter>`
  BEFORE its (legitimate, required-but-ignored) `<parameter=query>…</parameter>`; the scanner rightly
  rejects it, and upstream keeps rejected calls non-executable by design. An empty-turn steer was
  built to the challenger's gate, measured (never fired on chat for either brain; zero pointless tool
  calls; on `datetime` the steered retry repeats the malformed call — 25/30) and **backed out**: no
  measured benefit. Kept from it: the cap synthesis no longer claims "I gathered some information…"
  over zero evidence. **Prerequisite before Qwen3.5 can take Lil** — pick one: thinking on for tool
  turns (29/30, +55% latency), or an upstream scanner tolerance for an orphan `</parameter>` before the
  first `<parameter=`. Draft for ml-explore/mlx-swift-lm (Kev files — outward-facing):
  > **Qwen3.5 XML tool call with an orphan `</parameter>` before the first parameter is rejected
  > (malformed_syntax).** Qwen3.5-4B (non-thinking) emits `<tool_call>\n<function=datetime>\n</parameter>\n
  > <parameter=query>\n…\n</parameter>…` for a single-parameter tool. `QwenXMLPayloadScanner` rejects it.
  > A closing tag with no open parameter carries no data; tolerating (skipping) it before the first
  > `<parameter=` would accept the call without loosening any argument validation. Repro + raw preview
  > available. Observed in ~2–3 of 3 trials on a datetime ask with thinking off; 0 with thinking on.
- **Short shootout, 2026-10-07 17:20 — should Qwen3.5 take Lil now?** (AC, `7d376521`, tool-use +
  open-chat ×2, `docs/evals/2026-10-07-lil-q35-shootout-*-x2-ac.json`; the first clean latency read —
  earlier Qwen3.5 timings were on battery and pre-#499):

  | arm | tool-use | tool median / p90 | open-chat | chat median | peak |
  |---|---|---|---|---|---|
  | incumbent, tier | **20/20** | **5.5 s** / 10.7 s | 16/18 | 7.3 s | 4.54 GB |
  | Qwen3.5, tier | 17/20 | 17.3 s / 21.5 s | 15/18 | 13.1 s | 4.51 GB |
  | Qwen3.5, always | **20/20** | 30.5 s / 39.5 s | 13/18 | 23.3 s (4 empties, 170–246 s) | 4.64 GB |

  Read: thinking fixes Qwen3.5's tools (`datetime` ×2 + one `recent_activity` miss at tier → none),
  but thinking on chat runs away to the response ceiling. And even think-off it is **3× the
  incumbent** on tools. **Cause (read, not yet measured):** `Qwen35.makeCache` gives every
  linear-attention layer a `MambaCache` (`MLXVLM/Models/Qwen35.swift:1033`), which is never
  trimmable, so `CrossTurnCacheReuse.cacheReusable` is false and the tool session re-prefills the
  whole prompt every turn: the same wall pocket's LFM2 hit, which `SeededPlainTurn` solved with a
  sample-free exact seed. The incumbent's `KVCacheSimple` reuses its prefix. **Verdict: not yet.**
  **Measured (unified log, `/usr/bin/log` — zsh's `log` builtin shadows it; read live, the log
  excerpts are not archived):** the whole gap is
  prefill. Decode is equal (Qwen3.5 28 tok/s vs incumbent 26, so the VLM path costs decode nothing).
  The incumbent reuses ~3,034 of ~3,053 tokens per tool turn and prefills a median 52 (0.2 s); Qwen3.5
  logs `reuse: 0/3232 … (VETOED — cache wrapped the sliding window)` every turn and prefills a median
  2,585 tokens (6.8 s at ~380 tok/s). Two to three turns per tool ask makes the 17 s. (The veto text
  is wrong for this case: it is the MambaCache, not a wrap. Fix the wording with the seed work.)
  `challenger` (verified, CHANGE) added two blockers to the seed plan: Lil's `kvBits = 8` makes its
  seed `.sampleAndTrim`, which can never be exact on a Mamba layer; and **on the MLXVLM path, Qwen35
  recomputes RoPE positions from 0 on every `generate()`** (`ropeDeltas == nil` → `getRopeIndex`
  without `positionOffset`), so a suffix on a seeded cache would get wrong positions: silent quality
  loss, no crash. The MLXLLM Qwen35 reads `cache.ropeOffset` and is fine.
  Order of work before a re-shootout:
  0. ~~Positions first~~ **RESOLVED 2026-10-07 19:44 by the seeded-prefill probe** (branch
     `feat/q35-seeded-positions-probe`, `M1K3_SELFTEST_SEEDPROBE=1`, real Qwen3.5-4B in-app). The
     challenger read the inner language model; the outer `prepare` already routes a warm cache through
     `prepareContinuation`, anchored by `QwenVL.continuationAnchor`. Measured, 228- and 2,605-token
     prompts + a 24-token suffix: MLXVLM with `state: nil` **throws `missingState`** (loud, never
     silent); with the prefix's returned state carried it is **CONSISTENT** (same top token, max
     |Δlogit| 0.23 / 0.41). MLXLLM control: consistent either way (0.36 / 0.56), so the carried
     drift sits inside a correct continuation's own noise (raw report:
     `docs/evals/2026-10-07-q35-seedprobe-report.txt`). Rule for the seed: **store the prefix's
     `LMOutput.State` beside the cache snapshot and pass it into the turn**. No fork, no upstream ask.
  1. ~~Exact-seed snapshot~~ **DONE, #509 (2026-10-07 21:12):** `ExactPrefixReuse` checkpoint mode — a
     rolling exact checkpoint carrying its `LMOutput.State`, extended per send without sampling.
     The `challenger` turned a pristine-only anchor into the rolling one. Every step after the first
     now prefills 48–136 tokens instead of ~2,585.
  2. ~~Router-gated thinking~~ **SHELVED (challenger no-go, 2026-10-07 21:15).** Every tier number was
     pre-#509; the router scores greeting .78 / identity .70 above recent-activity .48 / web-newest
     .47, so no threshold separates them; and thinking fixed `datetime` only by accident (+10 s a
     turn). Replaced by **the orphan-`</parameter>` repair, #511**: re-parsed by the live processor
     exactly, declared names only. If thinking ever returns, `GenerationComponents.applyingThinkingBudget`
     needs a Qwen3.5 `transitionOverride`, and its prompt scan can't see a `<think>` held in the
     checkpoint (the one-token input).
  3. **Re-measured.** Tier, tool-use x2: 17/20 @ 17.3 s (pre-#509) → 18/20 @ 6.9 s (#509,
     `…-lil-q35-checkpoints-tier-x2-ac.json`) → 19/20 @ 6.4 s (first-cut repair, `…-lil-q35-repair-tier…`)
     → **19/20 @ 5.9 s** (#511's final code, app 79981cc5, `…-lil-q35-repair2-tier…`; those three files
     landed with #511). The bar is met. The remaining miss is `tool-recent-busiest`: the
     model doesn't call `recent_activity`.
- ~~UNVERIFIED side-finding: the decoder routes reasoning away from `.chunk`, so a thinking brain on the
  native tool path may show an empty "thinking" disclosure.~~ **Moot at our pin (2026-10-09):**
  mlx-swift-lm 3.32.3's `StandardTokenStreamDecoder` emits only `.response` / `.toolCall` /
  `.rejectedToolCall` — never `.reasoning` — so nothing is routed away from `.chunk`. The INVERSE is
  the real shape (reasoning arrives in `.chunk` and could leak into the bubble), and that is closed
  in this branch (step 2): the tool session yields a synthetic `<think>` as token zero, so
  ThinkStreamGate opens in reasoning mode and closes on the lone `</think>` — pinned in
  ThinkStreamGateTests. The remaining exposure is Brain at Home's raw route (no opener).
- `feat/gemma-1-1-next`: one hold per **agent turn** (`LocalAgent.run`; no unheld tool gaps) and
  per-call-site reasons for `pmset -g assertions`.

### Lil re-measure ×3 all kinds (2026-10-07 21:23 → 23:50, one fixed app `bc2dc9bd`, tier, AC)

`bc2dc9bd` = master + #509, no call repair. `docs/evals/2026-10-07-lil-remeasure-*-x3-ac.json`.
Medians throughout are Python `statistics.median` (the mean of the two middle values on an even count),
so they can sit 0.1–1 s under an upper-middle median of the same file.

| | incumbent Qwen3-4B | Qwen3.5-4B (VLM) | gemma-4 E4B |
|---|---|---|---|
| overall | 250/276 (no vision) | 292/324 | 292/324 |
| median | 5.3 s | 7.0 s | 9.0 s |
| peak RAM | 4.8 GB | 4.8 GB | 10.3 GB |
| tool-use | 30/30 · 5.9 s | 27/30 · 5.6 s | 23/30 · 11.3 s |
| interview | 4/15 | 15/15 | 15/15 |
| code-gen | 30/30 · 6.2 s | 24/30 · 9.4 s | 29/30 · 13.6 s |
| grounded-Q | 21/24 | 18/24 | 18/24 |
| vision | — | 42/48 | 44/48 |

Read: Qwen3.5 is the Lil candidate. **It matches the incumbent on aggregate and sees**, but trails on
code-gen (24/30 vs 30/30) and grounded-Q (18/24 vs 21/24), and leads on interview. E4B ties it on
quality at twice the RAM, slower on tools.

The incumbent's interview 4/15 is real behaviour, not a scorer artifact. 8 of its 11 failures repeat a
voice-exemplar sentence ("I don't sha…"); the other 3 are `interview-find-hard` saying "I don't have
feelings". Without interview and vision, the incumbent leads on raw count, so "matches" rests on that
kind.

Before a swap:
- Read the Qwen3.5 misses: `code-py-fix-bug` ×3, `code-site-about-chat` ×2, `ground-part` ×3.
- **`chat-what-leaves` is wrong on BOTH models**, not just under-scored: "nothing leaves this Mac", yet
  web search sends queries out. This is a persona fix.
  **Harness artefact until re-run (2026-10-09):** the CHATEVAL responder had no `egressClauseProvider`, so
  the run never saw the per-turn egress clause #482 ships (`EgressDisclosure`). `ChatEvalStage` now wires
  the Mac's shipped defaults (web on, PCC offered); re-run `chat-what-leaves` before reading the miss as real.
- **Measure, then build, the cross-turn checkpoint.** The eval is single-turn, so it can't see that a
  real chat re-reads its whole history on each new message. That's ~4 s at message 5 and ~8 s at
  message 10 (estimate).

The Mini vision probe ran first: **`AFM-VISION url="€23.40" cgimage="€23.40"`**
(`docs/evals/2026-10-07-afm-vision-probe.txt`). AFM reads the receipt
both ways, unsandboxed. So the in-app confabulation is our attach path, the sandboxed file URL, and
not AFM's ceiling.

### Open next

- [x] **Mini vision — AFM can see (2026-10-07 21:23, `AFMVisionLiveTests`: URL and CGImage both read
      €23.40).** ~~So the in-app confabulation is the attach path~~ — **it is the prompt shape, not the
      file hand-off (this branch, step 1, `04ef7b90`):** the app-shaped arm of `AFMVisionLiveTests`
      (persona + 16 tools + rendered body + `Attachment(imageURL:)`, unsandboxed) hits the guardrail
      ("May contain unsafe content") with persona or tools present and reads the receipt bare. No pixel
      decode was built; `AFMToolPrompt.visionDecline(from:)` made Mini decline an attached image
      honestly instead of confabulating.
      **Mini SEES (2026-10-09, later, this branch):** the seven-arm bisect of the same probe — the
      persona trips the guardrail; ANY tool palette (generic instructions, a steer, a hard "do not call
      a tool", even `toolCallingMode: .disallowed`) makes Mini call `read_document` / `search_knowledge`
      instead of looking; **"neutral instructions, no tools, steer" reads €23.40.** Shipped as
      `AFMToolPrompt.visionTurn(from:)`: an image turn on Mini runs persona-free and tool-free with a
      body that is the conversation plus the steer (render's closing tool paragraph made the tool-free
      arm answer "Call the calculator tool with the amount €23.40"; without it: `"€23.40"`). Both AFM
      paths (`AFMNativeToolTurnSession`, `continueToolTurn`) take it; the decline is the fallback when
      that turn still fails. Trades, named: the image turn loses M1K3's voice and cannot call a tool
      (the next text turn can). One fixture, one device — the 16-fixture vision baseline on Mini is the
      measurement owed (was 1/16).
- [~] (history) **Mini vision — investigation started (2026-10-07):** the attach path IS compiled in (the
      `#if compiler(>=6.4)` gate; local toolchain Swift 6.4 / Xcode 27), so the baseline really sent
      `Attachment(imageURL:)`. Suspects: (1) the out-of-process model can't read the app's file URL in
      the sandbox (no denial found in the log, but the window may have rolled), (2) AFM's image path
      not ready / genuinely weak. `AFMVisionLiveTests` (opt-in `M1K3_AFM_EVAL=1`, unsandboxed) asks the
      receipt total by URL AND by decoded CGImage — it decides between them. Blocked right now:
      Apple Intelligence reports `modelNotReady` (assets updating); re-run when ready. If the CGImage
      path reads it and the app doesn't, decode in-process and attach pixels, not paths.
- [x] **Mini vision (user-facing bug, fixed in this branch — step 1, `04ef7b90`):** on the native AFM
      path every Mini answer confabulated ("The note says three hinges"), ~38 s a turn, never "can't
      see". Cause: the attachment reached AFM, but the persona + tool prompt shape trips its guardrail
      (hypothesis B). Mini now declines attached images honestly; the live probe pins why.
- [x] The bake-off proper (overnight 2026-10-06/07) — text is in; gemma latency/RAM void (stall).
- [x] **Re-run the gemma columns once #499 lands** — done 2026-10-07 on `bc2dc9bd`: E4B 292/324, 9.0 s,
      **10.3 GB own peak confirmed** (twice Qwen3.5's 4.8 GB).
- [~] **Qwen3.5 cross-turn checkpoint:** the chat-curve stage ran 2026-10-10 (Lil: reuse 2,467 every message, RSS flat 3.6 GB; Big: reuse 0, 3,071 tokens prefilled in 12.8 s on message 1) but its prefill columns are cumulative — fix ChatCurveStage, re-run, then decide. Adopt an exact checkpoint, plus its state, into
      ConversationTailCache, cut at the end of the user turn so the next render extends it. Cap it,
      since it is full-precision. Measure a scripted 6–8-message chat's prefill curve FIRST.
- [ ] **Persona: the honest privacy answer** — web search sends queries to DuckDuckGo; say so.
- [ ] Read Qwen3.5's code-gen and grounded misses before the swap call.
- [x] `tool-recent-busiest`: a prompt nudge for recency asks, before anything heavier — 2026-10-09: the
      routing line settles "busiest / most active" as activity on this device, and the tool description
      (app + eval stub) names the words. 5× Lil replay owed.
- [ ] `run_chateval`: stamp the app's build commit, not HEAD (three files hand-corrected 2026-10-07).
- [ ] File the orphan-`</parameter>` issue upstream (draft above; Kev). Retires `Qwen35CallRepair`.
- [x] #509 follow-ups, the cheap half (this branch, step 7): a per-step `MLXMemoryBudget` snapshot in
      checkpoint mode (`ExactPrefixReuse.stepSnapshotLabel`), `seedTrimmed` → `seedIsExact`, and the
      header's honest line — flat per step EXCEPT image turns. Curve verify-by-launch on a 5+ step turn.
- [ ] #509 follow-ups, the rest: re-seed after a fresh/image send; a pure seam for the checkpoint
      bookkeeping.
- [x] **Lil RAM cap, signed 2026-10-09 (step 7):** 5 GB OWN peak on a 16 GB Mac —
      `BrainTier.lilOwnPeakCapGB`, MiB, inclusive; `run_chateval.py summarise` flags a lil run over it.
      Incumbent 4.8 / Qwen3.5 4.8 pass; E4B's 10.3 is what it rejects (MODEL_CHOICES 2026-10-08).
- [ ] `selfquery-notes`: "I don't run internal QA…" is a decline the markers miss (challenger first).
- [x] ~~Stream F (image turns on Lil escalate)~~ — moot: Lil is Qwen3.5-4B and sees (#517).
- [ ] Stream C, slice 2: the Swift port (spec below).
- [~] **The stall + tokenizer fixes:** eval caffeinate + app hold landed (#498); the tokenizer bump
      is #499. Still owed: the display-off A/B (is App Nap the mechanism?).
- [x] ~~**Stream G** (gemma-4 speed)~~ — retired 2026-10-09: the veto wording landed in #509 and no
      shipped brain is misconfigured (see §2); the E4B/E2B speed split is a spike for their next audition.
- [ ] **Qwen3.5 vision + tools (Kev: "Vision would be great to test, tools can be tuned, and I like
      that interviewing improved"):** the cached conversion already ships its vision tower (297
      `vision_tower.*` tensors; `qwen3_5` is MLXVLM.Qwen35 in our pin) — routing its exact id through
      `usesVLMLoadPath` is written + tested locally, uncommitted until launch-proven. Queued run:
      Qwen3.5-VLM ×3 all kinds, then tool-use ×3 with `--thinking always` (the misses look like a
      no-think tool decision); Qwen's recommended sampling for non-thinking turns is untested. Run it
      with the stall instrumentation, on a free machine.
- [x] The three overnight scorecards are committed (#498).
- [ ] A content re-score helper in `run_chateval.py`, so "latency-only" fails are a column, not a
      hand count.
- [ ] **Scorer: decimal digits match whole-word** (#497 review): fact "4" passes on "3.4" / "€4.08".
      Treat `.`/`,` between digits as inside the number; re-score the overnight `--full-answers` JSONs.
- [ ] **E2B — a contender, but not for Lil** (Kev, 2026-10-07: "add it later"). `gemma-4-e2b-it-4bit`,
      3.6 GB at 4-bit, ~2B effective, sees **and hears**. `MODEL_CHOICES.md:78`'s "below the grounding
      floor" was measured in June on the ReAct floor with the stale template; both are fixed now, so
      that verdict is stale. Against Lil it loses on size (3.6 vs ~2.3 GB) and quality (2B vs 4B), and
      shares E4B's prefill tax — Stream G could change the speed half. Slots where it could win:
      - **iOS / visionOS brain** — eyes and ears in an 8 GB iPhone; nothing on mobile sees today.
      - **Mini's vision stand-in** — only if the Mini trace above finds AFM's ceiling, not a lost
        attachment.
      - **Stream E audio** — the cheap Gemma ASR + diarization to benchmark against WhisperKit behind
        `TranscriptionProvider`.
      **Auditionable as of 2026-10-09** (no weights downloaded): exact id in `usesVLMLoadPath`; a
      `Gemma4TemplateFix.Heal` for the repo (it serves the same stale `2f1b4d75…`; google/gemma-4-E2B-it's
      template hashes to E4B's `0a2c8073…` byte for byte, so the Heal shares E4B's vendored resource);
      `config.json` says `sliding_window` 512, 35 layers, with vision + audio configs (pinned in
      `MLXBrainProviderTests`). Still Kev's call: the ~3.6 GB download and the ×1 shootout on vision +
      text kinds, scored as a mobile / Mini-vision candidate, never against Lil.

### Stream C, slice 1 — done (reference vectors)

`Tests/M1K3MLXTests/Fixtures/embeddinggemma2-reference.json` (12 strings; ids + 768 + MRL-512) from
mlx-vlm @ 3d87e884 on `mlx-community/embeddinggemma-2-8bit` @ 7505ef2f; generator
`tools/weights/make_embeddinggemma2_reference.py`. **Use 8-bit**: text cosine vs Google fp32 0.9998
(4-bit 0.981). Relevant 0.77–0.89 vs off-topic 0.52–0.59 → the space is anisotropic: re-measure
`EmbedderFloors`, never carry Qwen3-Embedding's over.

**Port spec** (from mlx-vlm `models/embedding_gemma2/language.py`, ~200 lines → ~250 Swift, no upstream
dependency; it does NOT reuse Gemma4Text — the PLE differs):
- text-only load: keep `language_model.*`, drop `vision_tower.* / embed_vision.* / audio_tower.* /
  embed_audio.*`, strip a leading `model.`, skip `rotary_emb.inv_freq`.
- input: `embed_tokens(ids) * sqrt(512)`; tokenizer wraps `<bos>=2 … <eos>=1`; prompts
  `task: search result | query: ` / `title: none | text: `.
- 24 encoder layers, **bidirectional**: sliding layers mask `|i−j| ≤ 512`, full layers unmasked;
  `per_layer_config` overrides full layers to head_dim 512, 1 KV head (default: 4 heads, 2 KV, 256).
- attention: q/k RMSNorm, v RMSNorm **without scale**, RoPE with fp32 angles (θ 1e6 full / 1e4 sliding),
  SDPA scale **1.0**. MLP gelu-tanh gate×up→down. Pre/post norms around attention and MLP.
- PLE: `ple.per_layer_model_projection(x)·hidden^-½ → [L, 512] → RMSNorm` from the input embeddings;
  per layer `x + post_norm(proj(gelu(gate(x)) · ple_i))`; then `x · layer_scalar`.
- head: `embedding_projection(norm(h))` → 768; mean-pool over the mask; L2-normalise; MRL-512 = head
  512 re-normalised. Exit: the fixture's vectors at cosine ≥ 0.999 (`M1K3_MLX_INTEGRATION=1` / SelfTest).

- Shootout + bake-off results → table here + `MODEL_CHOICES.md` decision log; `challenger`
  on the conclusion before any tier swap.
- E4B VLM-path launch check (§5 row 1) → then the stale comment and `usesVLMLoadPath`.
- Stream A: `swift test`, app build, vision baseline on mini (native) + big; grow toward ~30.

### Lil's think phase, measured (2026-10-10 21:00 → 2026-10-11 05:00, overnight, Debug `c444c239`, AC)

Kev's report: "the new Lil model's reasoning is running wild" (live app on the **auto** Reasoning setting).
`run_chateval.py --thinking … --think-steer …` (#553) over all 117 fixtures ×1, Lil = Qwen3.5-4B 4-bit;
`thinkChars` = chars inside `<think>…</think>` in the folded transcript (≈ tokens × 4); files
`docs/evals/2026-10-10-lil-think-*.json` (emoji + softcap stopped early: `*.partial.log.gz`).

| arm | pass | thought | think-tk p50 / p75 / p90 | empty answers | note |
|---|---|---|---|---|---|
| auto ("tier", the shipping policy) | 100/117 | 2/117 | 149 / – / 151 | 0 | Lil thinks only on `strongAnalyticMarkers` (`ThinkingPolicy.swift:102`) |
| always | 98/117 | 116/117 | 272 / 2052 / 3566 | 6 | 35/116 thinks > 1,500 tk; 6 hit the 4,096 cap and answered nothing |
| always + terse steer | 92/117 | 114/117 | 262 / 1245 / 3304 | 10 | security 7/7 → 2/7; the tail did not move |
| always + emoji steer | 48/73 (stopped) | – | – | – | 190–480 s turns on world-knowledge / humour; 6 fails were a hub-resolve blip at launch |
| always + "under 120 words" | 8/14 (stopped) | – | – | – | open-chat 20 s → 150–445 s; the model deliberates about the rule |

What it says:
1. **Auto is not the runaway.** Under the shipping policy Lil thinks on 2 of 117 asks (the `explain` /
   `compare` markers), ~150 tokens, ~6 s. Kev's runaway turns are those marker asks, or Always.
2. **Forced thinking is bimodal.** Chat / code / vision / world-knowledge think 100–450 tokens and pass
   the same; grounded-Q, document, security, sycophancy, refusal and reasoning think 1,700–4,300, pass
   the same or better (security 7/7), and cost 80–170 s a turn in Debug. The failure that matters is the
   **cap hit**: 6 turns (a limerick, a lockpick refusal, a comparison table, two grounded wrong-premise
   asks, a credential pushback) thought to the 4,096-token generation cap and emitted no answer at all.
3. **Prompt-side steers lose, every one.** Terse cut nothing from the tail and broke security; emoji and
   a word cap make the model reason about the rule and thrash.
4. **The runaway is a wiring bug, not a budget problem** (challenger, 2026-10-11 05:10, read from source;
   #555). The app builds Lil thinking-ON (`AppEnvironment+Auditions.swift:57`) and routes chat-verdict turns
   through the plain route (the tool router, every tier since ADR 0009). The per-turn Auto decision reached
   only the tool-call session (`MLXToolCalling.swift:693`); the plain route and the post-tool synthesis read
   the construction flag, so on Auto they thought to the cap. The overnight `tier` arm built Lil thinking-OFF
   and ran without the router, so it never saw the bug. Fix (934ad153 + harness 03084f68):
   `InferenceIntent.thinking`, one decision per turn, read by `MLXBrainProvider` over the construction flag.
   Measured with the app's router on (`--router dispatch`), the 44 live-path fixtures, Debug, AC:

   | 44 live-path fixtures, router on | passed | empty answers | turns that thought | think-tk median | median turn | total |
   |---|---|---|---|---|---|---|
   | before (shipped) | 20/44 | 11 | 41 | 3,461 | 133 s | 89 min |
   | after (#555) | 37/44 | 0 | 2 | 2,752 | 16 s | 19 min |

   A greeting took 155 s and answered nothing before the fix. After: open-chat 3/9 → 8/9, humour 1/6 → 6/6,
   world-knowledge 5/8 → 8/8, code-gen 7/10 → 9/10. Five of the seven after fails are the hub timeout of
   #557 (64 s each, consecutive fixtures), so the fix's own record is 37/39. The all-kinds after arm without
   the router (09:53): content 102/117, median turn 12 s, 1 empty answer. Files:
   `docs/evals/2026-10-11-lil-555-{router-before,router-after,after-all-kinds}.json`.
5. **A decoder-side think budget is a safety net, not the fix.** The pinned mlx-swift-lm has
   `applyingThinkingBudget`, but Qwen3.5 ships no budget transition and the processor never starts on Lil's
   one-token checkpoint input, so it would silently do nothing on the main path. N = 1,024–1,536 would mostly
   cut PASSING turns (6 of 7 security passes think past 1,024). If it ships: N ≈ 3,072 with a 768-token answer
   reserve, `transitionOverride`, a test on a one-token input, and a blocked second `<think>`. Gated on the
   #555 re-measure. Auto stays as it is (always: 98/117 in 7,528 s vs auto 100/117 in 3,091 s).
6. Harness debts carried: `ThinkPhaseClock` recorded no think-ms on 57 of the 116 thinking trials
   (grounded / tool paths — the chars column is the trusted one); the eval touched the hub at launch
   (6 fixtures died in 700 ms on a resolve error with the weights local); Lil spells numbers out
   ("fifteen", "Eighteen") and the `contains expected` check misses them (3 reasoning fails across arms).

Review: Kev + claude-fable-5.1, 2026-10-09 — Stream D's 1.1 slice (caption memory) written up above; the migration, the image embedder and the thumbnails wait for Stream C.
Review: Kev + claude-fable-5.1, 2026-10-11 05:10 — Lil's think phase measured overnight (five arms, #553): auto barely thinks; forced thinking is bimodal with 6 cap-hit empties; every prompt steer loses. Decoder-side think budget proposed, challenger pending. Confidence 0.8 on the read (×1, Debug build; the ms column is only trusted on the chat path).
Review: Kev + claude-opus-5.5, 2026-10-11 11:55 — #555 measured with the app's router on: 20/44 → 37/44, 11 empty answers → 0, median turn 133 s → 16 s. The overnight runaway was the plain route ignoring Auto, not Qwen3.5. Confidence 0.9 on the cause (paired arms, same machine state; ×1, Debug).
Review: Kev + claude-opus-5.5, 2026-10-28 — the Gemma-ladder line records that gemma-4-26B-A4B lost to gemma-4-12B in-app and MoE Big is closed on M1 (2026-10-25). Confidence 0.9.
Review: Kev + claude-opus-5.5, 2026-11-15 (#836) — Stream D's lazy-vision box checked: the vision encoder is ported (mlx-swift-lm#684, credited) and verified in-app; the floor is measured and proposed, not signed. Confidence 0.75.
Review: Kev + claude-fable-5.2, 2026-12-04 — Kev: "code shouldn't reference the plan file it came from." The plan
retired and this record took its place: the header above is new, the heading lost its "5.", and everything from
"Progress and learnings" down is the plan's text unchanged. Dropped with the plan: its banner, §0 to §4 and the
source links (all in git history at cc708632). The 2026-12-03 Review above speaks of a banner and of the file
staying; both are superseded by this entry. Confidence 0.85: the move is mechanical; the stream table is the
2026-12-03 harvest's, re-checked against the tracker today.
