# Asking your recordings: how a transcript is cut decides whether it is found

2026-12-31. Kev: "start with EmbeddingGemma 2 and asking recordings".

A recording was filed in pieces of up to 300 words. Asked "what time is the NCT and where" of a one-minute note that says so, M1K3
answered that it did not know. The note was one piece about five things.

Two spoken notes were made with the Mac's voices and written down by M1K3's ears, mistakes and all. Twelve questions each has an
answer to, ten it has not. Scored through the app's own embedder on the emulator (`m1k3.eval.embed_set`), at its floor of 0.27; found means over the floor and
among the nearest three.

| Note one (chosen on) | pieces | found | unrelated let through |
|---|---|---|---|
| 300 words, as it was | 1 | 5 of 12 | 0 of 10 |
| 120 words | 2 | 8 of 12 | 1 of 10 |
| 60 words | 4 | 8 of 12 | 1 of 10 |
| whole sentences, up to 60 words | 5 | 12 of 12 | 1 of 10 |
| **whole sentences, up to 40 words** | 6 | **12 of 12** | **0 of 10** |
| whole sentences, up to 25 words | 10 | 12 of 12 | 0 of 10 |

40 was taken over 25 because the brain is handed three pieces, and more of what was said around the answer reads better.

| Note two (another voice, other subjects, run once) | found | unrelated let through |
|---|---|---|
| 300 words | 6 of 12 | 0 of 10 |
| whole sentences, up to 40 words | **11 of 12** | 0 of 10 |

Missed: "who is the chimney specialist". His name is in the next sentence, which does not say chimney.

**In the app, with Big (LiteRT · CPU), on the emulator:** seven questions after the change or on the way to it. Every one with an answer in a
recording got it, but the NCT answer gave the day and when to leave and left out the half past eight it was asked for. Two with none (a capital, a
radiator) got no "Hear it". The chip's moment was checked against the sound for one: 0:26 begins inside the sentence it should.

**Not known:** real rambling speech, long recordings, two people, Mini and Lil, and whether two shared words is the right bar for the chip.

Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.75: two short synthetic notes, and I wrote the questions.
