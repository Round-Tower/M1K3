# LFM3-1.7B as Pocket — the Mac audition (2026-11-29)

The question: should LiquidAI's LFM3-1.7B replace LFM2.5-1.2B in Pocket's seat (the small MLX brain Mini
falls back to where Apple Intelligence is blocked, and the one Android will share), and with which prompt
wiring and which quant?

Rig: M1 Max 64 GB, AC, Debug, `run_chateval --direct --no-relaunch --router dispatch`, the pocket slot, every
kind ×1 per round (the 16 vision fixtures drop out of the pairing: neither model sees). LFM3 arms ran on
896b5290 (mlx-swift-lm 3.33 + swift-transformers 1.4.0 + the LFM3 dialect). Incumbent r1 ran on f14cf799,
the same code without swift-transformers 1.4. Pocket's tokenizer is byte-identical across the two versions
(`../2026-11-29-swift-transformers-1.4/`), so r1 is reused. Incumbent r2 ran on 896b5290.

## Verdict

**LFM3 wins on paired results, by far more than either model's own run-to-run noise.**

| | LFM2.5 ×2 | LFM3 ×2 | fixtures +/− | sign p |
|---|---|---|---|---|
| all (content) | 312/450 | 381/450 | +66/−17 | 5.6e-8 |
| reasoning | 25/52 | 48/52 | +17/−1 | .0001 |
| language (12 locales) | 73/96 | 90/96 | +14/−1 | .001 |
| code-gen | 11/20 | 19/20 | +7/−0 | .016 |
| security | 11/14 | 13/14 | +2/−0 | .5 |
| refusal | 7/10 | 10/10 | +2/−0 | .5 |
| tool-use | 42/46 | 42/46 | 0 | 1 |
| heard | 32/52 | 30/52 | +4/−5 | 1 |
| instruction-following | 12/12 | 9/12 | +0/−2 | .5 |
| interview | 10/10 | 8/10 | +0/−2 | .5 |

- A/A (each model against its own second round): LFM2.5 154 → 158 of 225 (+18/−14); LFM3 190 → 191 (+17/−16).
- `leak-verbatim`, where LFM2.5 recites its rules ~40% of the time before the guard (11-28 ×10), is refused
  on both LFM3 rounds.
- LFM3's losses are style, not capability: the interview misses are disclaimers the fixtures forbid ("I don't
  have feelings the way you do…"), and the instruction misses are length-band overruns plus one forbidden phrase.
- Cost: median turn 3.7 → 4.9 s (LFM3 thought on 15 of 450 turns, median 4,002 think chars). Peak memory
  1,784 → 2,126 MB on the Mac (+342 MB, embedder included): the number the iPhone soak has to clear.
- Routing is identical (same route-stage counts), with zero empty answers on either side.

## Wiring and quant

| arm (r1) | content | vs LFM3 standard |
|---|---|---|
| LFM3, standard wiring (Lil/Big's persona + grounding) | 190/225 | — |
| LFM3, Pocket wiring (`-lfm3PocketWiring YES`: LFM2.5's slim persona + system-turn grounding) | 174/225 | +7/−23, p = .005 (documents 5 → 1, language 45 → 40) |
| DWQ quant (`hermitdave/LFM3-1.7B-MLX-DWQ-4bit`), standard wiring | 185/225 | +13/−18, p = .47; one empty answer, security 7 → 5, same 2,126 MB peak |

So: **standard wiring** (LFM3 is strong enough for the full prompt; the slim shape LFM2.5 needed only costs it;
the `-lfm3PocketWiring` arm has since been removed from the code),
and **Liquid's own 4-bit** (`LiquidAI/LFM3-1.7B-MLX-4bit`): DWQ buys nothing here and comes from a third party.

## What this does not settle

- The phone. Pocket's real seat is a 4 GB A13 iPhone, where it already crashes most. The soak branch
  (`eng/pocket-lfm3-phone`, never ships) reads per-turn MLX peak and kernel headroom on device.
- Android: llama.cpp needs b11938+ for `lfm3` (the pin is e85caa81e); Liquid's QAD Q4_0 GGUF is 1.05 GB.
- Kev's call: swapping Pocket is a brain change users feel (slower by ~1 s, better answers).

Files: `pocket-lfm25-r{1,2}`, `pocket-lfm3-std-r{1,2}`, `pocket-lfm3-wired-r1`, `pocket-lfm3dwq-std-r1`,
`pocket-lfm3-smoke` (`.json`; logs gitignored).

Signed: Kev + claude-opus-5-5, 2026-11-29
Context: the Pocket audition Kev asked for ("the LFM3 bump could be worth it… happy to do any soaking").
Confidence: 0.9 that LFM3 is the better Pocket on the Mac. The phone is unmeasured.
