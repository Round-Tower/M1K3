# swift-transformers 1.3.4 → 1.4.0 — what the tokenizer bump changes, brain by brain (2026-11-29)

Why: mlx-swift-lm 3.33's LFM3 loader refuses a tokenizer without swift-transformers #397 (honor BPE
`ignore_merges`) and #398 (Split regexes on code points): *"LFM3 requires a tokenizer that honors BPE
ignore_merges and splits regexes by code point."* Both shipped in 1.4.0. The first LFM3 audition arm
(2026-11-29 04:37) answered empty on every turn for exactly this reason. Nothing capped the move: the manifest
said `from: "1.3.4"` (#912 raised the floor to `from: "1.4.0"`), and the dry-run resolve changes only
swift-transformers and its yyjson pin.

1.4.0 is more than the two fixes. It also changes decoding (`clean_up_tokenization_spaces` defaults to false,
and BPE skips cleanup, #391/#405), byte fallback (#388–#390, from 1.3.5), and code-point matching in
Replace/Metaspace/BPE merges (#395). So before any chateval, every brain's real tokenizer encoded and
decoded the same corpus on both versions.

## Method

`tokdiff-main.swift.txt`: a scratch SwiftPM executable pinned `exact:` to each version, run over each
model's own `tokenizer.json` / `tokenizer_config.json` (fetched from the Hub into a scratch folder, never the
model cache). Corpus: 1,470 unique lines = every chateval fixture prompt, every answer preview from the
2026-11-28 r1 reports (Big, Lil, Pocket, 12 languages), and a stress set (contractions, `x != y`, emoji and
astral-plane letters, Arabic, Japanese, Hindi, Vietnamese, Traditional Chinese, code, ChatML markers).


v2 of the harness (after #912's second pass asked what v1 missed) adds three measures. The first is the
encode with special tokens. The second is a streaming decode, every growing id prefix, as the detokenizer sees
it. The third is the chat-template-rendered ids of 300 conversations (a long system turn, the fixture as the
user turn, and one tool spec). The first check of those ids (`tokdiff-summarize.py.txt`) re-encodes Rust's decode
of the 1.4.0 ids, which is round-trip stability, not an outside oracle (#912's second pass). So an
**independent reference** (`indep-ref.py.txt`, `indep-ref.json`) renders each model's own chat template in Python
(transformers' Jinja) and encodes that string with Rust `tokenizers`, never starting from Swift ids. It
reproduces the last column exactly. The non-gemma models need the tool's keys sorted first, because swift-jinja's
`tojson` sorts keys on both versions (a template-engine difference, the same on both, not a tokenizer one).

## Result (`tokdiff-summary.json`)

| tokenizer | encode (plain / +special) | decode (whole / streaming) | round-trip misses 1.3.4 → 1.4.0 | chat-template ids differ | chat ids = Rust reference, 1.3.4 → 1.4.0 |
|---|---|---|---|---|---|
| Lil · Qwen3.5-4B | 0 / 0 | 0 / 0 | 0 → 0 | 0/300 | 300 → 300 |
| Pocket · LFM2.5-1.2B | 0 / 0 | 0 / 0 | 0 → 0 | 0/300 | 300 → 300 |
| Big · gemma-4-12B | 0 / 0 | 16 / 18 | 16 → 0 | **300/300** | **0 → 300** |
| embedder · EmbeddingGemma 2 | 0 / 0 | 16 / 18 | 16 → 0 | 0/300 | (not a chat model) |
| LFM3-1.7B | 26 / 26 | 16 / 42 | 16 → 0 | 3/300 | 297 → 300 |

- **Lil and Pocket are byte-identical on every measure**: plain and special-token encodes, whole and
  streaming decodes, and the chat-rendered prompt. Both match the Rust reference on both versions. Their configs
  set `clean_up_tokenization_spaces: false` explicitly, and none of the other changes touch their tokenizers.
- **Big's prompts DO move, towards the reference.** On 1.3.4, every gemma-4 prompt that declares a tool carries
  one wrong token: after `parameters:{` the text `type` was encoded as `▁type`, a leading-space marker the
  rendered text doesn't have. That's 0/300 against the Rust reference, and 1.4.0 is 300/300. (v1 said Big's
  prompts were unchanged. Its corpus had no rendered tool blocks, so that was wrong.) Plain text encodes the same
  on both versions, so persona text, documents and stored vectors don't move.
- **Big's and the embedder's decode stops corrupting text.** Their configs omit the cleanup flag, so 1.3.4
  cleaned decoded text and dropped spaces before punctuation (`` ```css .btn-blue `` came back as
  `` ```css.btn-blue ``). 1.4.0 decodes exactly what the model emitted (16 → 0 round-trip misses). The embedder
  never decodes, so nothing re-indexes.
- **LFM3**: 26 lines encode differently (2 tokens fewer on the examples), and decoding and the chat prompts now
  match the reference. This is the fix the loader asks for.
- Not measured: the Qwen embedder (A/B-only since 2026-10-10, never the shipped retriever).

## Big's control round (2026-11-29-big-st14-r1.json)

Big, every kind ×1 on the 1.4.0 build (4f1400df's parent tree, built as 0801f306), against #911's two bump
rounds on 3.33 with tokenizer 1.3.4:

| pairing | content | fixtures +/− |
|---|---|---|
| bump r1 (224/241) → 1.4.0 | 223/241 | +3/−4, p = 1 |
| bump r2 (222/241) → 1.4.0 | 223/241 | +3/−2, p = 1 |

Tool-use 22/23 (the gemma-4 native tool-call smoke holds), code 10/10, format 8/8, and route-stage counts
identical. The Mac moved to battery during this arm, so its latency does not compare. Content does. On one round
(p = 1) the corrected tool-block token shows no regression. That is not evidence of no effect. It is the token
gemma was trained on.

Signed: Kev + claude-opus-5-5, 2026-11-29
Context: unblocking the LFM3 Pocket audition without moving the shipped brains.
Confidence: 0.9 that Lil and Pocket are unchanged by this bump (measured at the token level, the only layer
the bump touches for them). 0.85 for Big: its prompts are unchanged, its output text is now faithful, and its
control round sits between the bump's two rounds.
Review: Kev + claude-opus-5-5, 2026-11-29 — added Big's control round (223/241, between the bump's 224 and 222;
tool-use 22/23). Confidence for Big 0.75 → 0.85.
Review: Kev + claude-opus-5-5, 2026-11-29 (#912 fold) — harness v2: special-token encodes, streaming decodes, and
chat-template ids against the Rust reference. That corrects Big's line: its tool-declaring prompts change, from
0/300 to 300/300 reference-correct. Lil and Pocket stay byte-identical on every measure. Confidence: Lil/Pocket
0.95, Big 0.85.
Review: Kev + claude-opus-5-5, 2026-11-29 (#912 follow-ups) — the Signed line's "its prompts are unchanged" is
superseded: Big's tool-declaring prompts move to the reference (0 → 300/300); plain text, persona text without a tool
block, and stored vectors don't. The reference column is now confirmed by an independent Python render
(`indep-ref.py.txt`), not only by the round trip. The "Why" paragraph is in the past tense now the floor is 1.4.0.
Confidence: Big 0.85 → 0.9.
