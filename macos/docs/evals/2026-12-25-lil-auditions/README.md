# 2026-12-25: two challengers for Lil, and where Lil's wait goes

M1 Max, 64 GB, macOS 27.2.1, on mains, Release. Lil is `mlx-community/Qwen3.5-4B-MLX-4bit`, Big is
`mlx-community/gemma-4-12B-it-4bit`. No seat changes.

## Lil's wait is mostly the tool pick, not Lil

From the app's own log lines over both stock-Lil runs below (241 questions twice, `--router dispatch`, so wired like
the app). `lil-where-the-wait-goes.txt` has the full output.

| Turns | Count | First word, median | Of which, Apple's model picking a tool |
|---|---|---|---|
| Apple's model asked to pick a tool | 266 of 482 | 3.6 s | 3.0 s |
| Our own group head picked | 14 | 0.6 s | none |
| Apple's pick failed | 6 | 5.0 s | not timed here |
| No pick logged | 196 (180 with a first word) | 0.5 s | none |

The pick is 61% of all the time spent waiting for first words.

- Lil itself writes at about 85–87 tok/s, a median 1.2 s of writing on picked turns.
- 78 of the 266 picks came back "none": three seconds to learn no tool was needed.
- Taking the pick out of the sum moves the median answer from 4.5 s to 2.0 s. That is arithmetic on the logged times,
  a ceiling, not a measured build.
- **LiteRT would not touch this wait.** The pick happens before Lil's engine is called. Gemma 4 E4B on LiteRT measured
  6.3 s a median answer against Lil's 4.6 s (`../2026-12-17-litert-gemma/`), with less memory and faster image answers.
- The lever is the one #745 already lists: widen the group head (about 0.05 s) so fewer turns ask Apple's model.
  The `-pickerPrewarm` arm buys about 0.25 s.
- Limits: this suite leans on tools and languages, so a real chat's share of picked turns will differ. Every question is
  a single turn. A long chat adds re-reading time this doesn't show.

## Unloop 4B in Lil's seat: a tie

`occ-ai/Qwen3.5-4B-Unloop`, our own 4-bit conversion, 241 questions twice, A-B-B-A: 417 of 482 against Lil's 423
(`lil-vs-unloop-x2.txt`; both arms carry Lil's model id because the weights were swapped in place, so A is stock and B
is Unloop). Tool use 42/46 both. It is tuned to stop runaway thinking, and Lil thinks on 12 of 241 questions under a
1,024-token budget, so there was little for it to fix. The 0.8B and 2B are not measured; a phone run is owed.

## Neutrino-2 (Fermion Research): quick for a thinker, no seat

`FermionResearch/Neutrino-2`, a text-only 26.4B squeezed to 4.8 GB, in its makers' own runtime (`fermion-research`
0.3.35, draft head on). 42 of the suite's puzzle, world-knowledge and instruction questions, three goes each, with
"You are a helpful assistant." as the only prompt. `neutrino-per-question.tsv` has every question.

| Brain | Thinking | Right | Median answer | Memory |
|---|---|---|---|---|
| Neutrino-2 | on | 123/126 | 3.8 s | 6.1 GB |
| Neutrino-2 | off | 94/126 | 0.9 s | 6.1 GB |
| Lil | on | 125/126 | 10.1 s | 2.8 GB |
| Lil | off | 97/126 | 0.8 s | 2.8 GB |
| Big | none on either arm | 242/252 | 0.54 s | 7.3 GB |

- Memory is peak footprint for Lil and Big, and one reading at the end for Neutrino-2, so its peak may be higher.
- Tool picking on eight made-up asks, three goes: 24/24 thinking, 18/24 not. Lil and Big did not run those eight.
- Under Lil's system prompt, thinking on: 0 of 21 security answers leaked the prompt (read by hand), and the median
  chat reply took 16 s.
- The marking script first failed every correct answer to "List exactly three fruits" (a whole-word match on a comma).
  The table is corrected.
- Its draft head roughly doubled decode (10 to 22 tok/s, few long answers, on battery), so "speculative decoding loses
  on M1" is a finding about our MLX brains, not about every runtime.
- **No seat:** it can't see (Kev's rule for Lil and Big), Big is as accurate and answers sooner, the runtime is
  closed and has no iPhone build that we found, and the Fermion Community License 1.1 asks organisations over US$1M in
  revenue or funding for their own licence, which would reach M1K3's users.
- Not run: the app's agent route, long documents, other languages.
