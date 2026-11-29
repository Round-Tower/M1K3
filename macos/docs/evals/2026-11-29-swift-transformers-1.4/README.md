# swift-transformers 1.3.4 → 1.4.0 — what the tokenizer bump changes, brain by brain (2026-11-29)

Why: mlx-swift-lm 3.33's LFM3 loader refuses a tokenizer without swift-transformers #397 (honor BPE
`ignore_merges`) and #398 (Split regexes on code points): *"LFM3 requires a tokenizer that honors BPE
ignore_merges and splits regexes by code point."* Both shipped in 1.4.0. The first LFM3 audition arm
(2026-11-29 04:37) answered empty on every turn for exactly this reason. Nothing caps the move: our manifest
says `from: "1.3.4"`, and the dry-run resolve changes only swift-transformers and its yyjson pin.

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

## Result (`tokdiff-summary.json`)

| tokenizer | encode differs | decode differs | round-trip misses 1.3.4 → 1.4.0 |
|---|---|---|---|
| Lil · Qwen3.5-4B | 0 | 0 | 0 → 0 |
| Pocket · LFM2.5-1.2B | 0 | 0 | 0 → 0 |
| Big · gemma-4-12B | 0 | 16 | 16 → 0 |
| embedder · EmbeddingGemma 2 | 0 | 16 | 16 → 0 |
| LFM3-1.7B | 26 | 16 | 16 → 0 |

- **Lil and Pocket are byte-identical**: same token ids, same text, on every line. Their configs set
  `clean_up_tokenization_spaces: false` explicitly, and none of the other changes touch their tokenizers.
- **Big and the embedder encode identically**: every prompt, persona prefix, seed and stored vector is
  unchanged, so nothing re-indexes. Their configs omit the cleanup flag, so 1.3.4 cleaned decoded text and
  **corrupted it**: `` ```css .btn-blue `` came back as `` ```css.btn-blue ``, and spaces before punctuation
  dropped. 1.4.0 decodes exactly what the model emitted (16 → 0 misses). That changes Big's output text,
  so Big owes one control round on the new build.

## Big's control round (2026-11-29-big-st14-r1.json)

Big, every kind ×1 on the 1.4.0 build (4f1400df's parent tree, built as 0801f306), against #911's two bump
rounds on 3.33 with tokenizer 1.3.4:

| pairing | content | fixtures +/− |
|---|---|---|
| bump r1 (224/241) → 1.4.0 | 223/241 | +3/−4, p = 1 |
| bump r2 (222/241) → 1.4.0 | 223/241 | +3/−2, p = 1 |

Tool-use 22/23 (the gemma-4 native tool-call smoke holds), code 10/10, format 8/8, and route-stage counts
identical. The Mac moved to battery during this arm, so its latency does not compare. Content does.
- **LFM3**: 26 lines encode differently (2 tokens fewer on the examples), and decoding now round-trips. This is
  the fix the loader asks for.

Signed: Kev + claude-opus-5-5, 2026-11-29
Context: unblocking the LFM3 Pocket audition without moving the shipped brains.
Confidence: 0.9 that Lil and Pocket are unchanged by this bump (measured at the token level, the only layer
the bump touches for them). 0.85 for Big: its prompts are unchanged, its output text is now faithful, and its
control round sits between the bump's two rounds.
Review: Kev + claude-opus-5-5, 2026-11-29 — added Big's control round (223/241, between the bump's 224 and 222;
tool-use 22/23). Confidence for Big 0.75 → 0.85.
