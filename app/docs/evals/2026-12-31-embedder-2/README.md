# EmbeddingGemma 2 on Android: better at ranking, no gap for a floor. Not taken.

2026-12-31. Kev: "Does android have an embedding model yet? GemmaEmbed 2 is the obvious choice".

**Question:** should `embeddinggemma-2-text-270m` (LiteRT-LM, int4, 165 MB) take the place of `embeddinggemma-300m-q8_0`
(llama.cpp, 334 MB) for finding notes? **Answer: not this build of it.** The bar was written first (`rule-before-run.txt`)
and it fails the first thing asked of it: on the tuning set an unrelated question scores above a right answer, so there is no floor.

Run on the m1k3_dev emulator through Google's own `EmbeddingEngine` (`EmbedderAuditionTest`). The holder's numbers are its stored
ones, on the same questions.

| Tuning set: 16 notes, 82 questions | EmbeddingGemma 2, int4 | EmbeddingGemma 300M |
|---|---|---|
| the right note is nearest | **38 of 38** | 37 of 38 |
| the right note, lowest score | 0.676 | 0.287 |
| an unrelated question, highest score | **0.696** | 0.250 |
| room for a floor | none (0.020 the wrong way) | 0.037 |

| Memory set (decides nothing) | EmbeddingGemma 2 | 300M |
|---|---|---|
| the right memory is nearest | 17 of 25 | **19 of 25** |
| in the nearest three | 22 of 25 | **24 of 25** |

- **One question makes the difference:** "How do I get better sleep?" against the note on medicines (0.696). The next
  unrelated one is 0.646, under every right answer. It is also the question that started the floor on 11 December, so it is not one to
  leave out.
- Everything it scores sits in a narrow, high band (0.59 to 0.86). The Mac saw the same with its 8-bit build at 512 numbers, and
  took it for other reasons (`macos/docs/MODEL_CHOICES.md`, 2026-10-10).
- It opened in about a second and took 61 ms for a hundred words, on the emulator.

**The blind set was scored by the same run and has not been opened or kept**, so it is still blind for the next challenger.

**What would reopen it:** an 8-bit LiteRT build; wanting pictures or sound found by meaning (the 440M and 740M files); or a way of
judging nearness that is not one fixed number. Each needs its own rule written first.

Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8 in the numbers; 0.6 that one outlier in nine should decide,
which is why the rule was fixed before looking.
