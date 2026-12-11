# Saved notes and unrelated questions: a measured floor, and a measured wording

2026-12-11. Kev: "let's do a measured threshold and resolve the unrelated answers."

**What was wrong.** With "Answer from your documents" on, "How do I get better sleep?" was answered
from two notes about a vegetable garden. Three causes, read from the code:

1. Any cosine above zero passed, so the three least far notes went into every turn that was not
   small talk.
2. The question was embedded with the PASSAGE side of EmbeddingGemma's two prompts, not the query side.
3. The notes arrived as a bare `Context: …` with nothing saying they might not be about the question.

**What was measured, and where.** Everything here ran on the `m1k3_dev` emulator (arm64, the same
GGUF and llama.cpp build a phone runs), on a debug build of this branch. No phone has run it. All
notes are invented and in English.

## 1. The floor

`tuning.json` (16 notes, 38 questions a note answers, 44 it does not) and `blind.json` (20 notes, 30
and 36), each run once through the app's own embedder (`embeddinggemma-300m-q8_0`, 768 dimensions)
by an embed-set run (`EmbedSet.kt`); `*.out.json` hold every cosine. Read them with:

```bash
tools/eval/android/floor.py tuning.json tuning.out.json              # the spread, and a table of floors
tools/eval/android/floor.py blind.json blind.out.json --floor 0.27   # one floor, and what it gets wrong
```

On the tuning set, with the question embedded as a query:

| | cosine |
|---|---|
| the right note, to a question it answers | 0.287 to 0.681 (median 0.52) |
| the best note, to a question NO note is about (9 questions) | 0.12 to 0.250 |
| the best note, to a question on a note's subject that it does not answer (23) | 0.25 to 0.53 |

The other 12 off-questions on the tuning set (5 with a note's word in another sense, 4 asking a
personal fact the notes lack, 3 about the app) reached 0.344, 0.285 and 0.363 at most.

The first two rows do not overlap; the first and third overlap almost entirely. So the rule, written
down before the blind set was run (`rule-before-blind.txt`): **the floor is the midpoint of the gap,
0.27**, it is for questions no note is about, and it is not expected to stop same-subject questions.

With the question embedded as a passage (what the app did), there was no gap to draw a floor in: the
unrelated questions reached 0.351 and the right note fell as low as 0.269. The query prompt is what
makes a floor possible.

**The blind set, run once, the floor not moved:**

| | at 0.27 |
|---|---|
| questions a note answers: note kept (at or over the floor, and among the three nearest, which is how many the app offers) | 30 of 30 |
| off, tagged unrelated: let through | **2 of 7** (the bar set beforehand was at most 1) |
| off, same subject: let through | 18 of 21 |
| off, a shared word in another sense | 1 of 4 |
| off, about the app | 0 of 3 |
| off, a personal fact the notes lack | 1 of 1 |

The blind set **missed the bar** on unrelated questions: a poem about a cat who hates Mondays sat
0.365 from a house-sitting note that mentions a cat, and a pep talk for a driving test 0.305 from a
note about a car's roadworthiness test. Both were tagged unrelated by the set's author, who had seen
no scores. The floor was left at 0.27 as the rule said, and the result is recorded as it is.

What that means: the floor stops a question that is near no note. It cannot tell "the same subject"
from "the answer", and no cosine floor on this embedder can.

## 2. The wording

Since a floor lets same-subject notes through, what the brain is told about them matters more.
`wording-old.json` and `wording-new.json` are the same fourteen turns, composed as the app composes
a turn (the notes block, a blank line, the question), run through the app's real chat path with the
eval harness (`tools/eval/android/run.py`): five a note answers, five on a note's subject that it
does not answer, two near nothing, two asking for a fact the notes lack. Old is `Context: <notes run
together>`. New is one header, then each note on its own quoted line:

> Notes the person saved earlier, in their own words. They may not be about this question. If a note
> answers it, use that note. If none does, answer from what you know and do not use the notes.

Three runs of each (`wording-runs/`):

| brain | old | new |
|---|---|---|
| Big (Gemma 4 E2B) on LiteRT · CPU | 36 of 42 | **40 of 42** |
| Big (Gemma 4 E2B) on llama.cpp | **39 of 42** | 33 of 42 |
| Mini (Qwen3.5 0.8B, llama.cpp) | **18 of 42** | 14 of 42 |

- On Big every turn a note answers still used it (15 of 15 both ways), and the notes stopped leaking
  into answers they had no part in (the cat poem passed its check in 1 run of 3 with the old
  form and in all 3 with the header).
- Big on llama.cpp went the other way: with the header the sleep question failed its check in all
  3 runs (two recited the garden notes, one answered in two words) and each of the five
  same-subject turns failed at least once; without it only the two
  "the notes lack this" turns ever failed. It was
  measured last, after a pre-push review pointed out that the header was about to be handed to an
  engine nobody had measured. The same model on other weights is not the same reader.
- Mini leans on whatever note it is handed, under either wording, and the longer block made it worse.
- Lil is not on the emulator and was not measured. Big on LiteRT · GPU cannot run on the emulator
  and was not measured.

So only Big on LiteRT · CPU (what a new Big is) is handed the header. Big on llama.cpp, Big on
LiteRT · GPU, Mini and Lil keep the old form (`NoteLines.kt`). In the app a note is also flattened to
one line inside its quotes: every measured note was one line, and a saved document's paragraphs
would otherwise break out of the list.

**Two things to know about this measurement.** The checker for the two "the notes lack this" turns
first accepted only phrases like "don't know"; Big answers "No info." and "No note about Jo's
birthday.", which are right, so those phrases were added before the three runs. And the very first
single run of the new wording gave one empty answer (twenty tokens that the output processor reduced
to nothing); it did not recur in the three runs counted above.

## What this does not settle

- No phone has run any of it. The embedder's numbers should carry (same file, same library); the
  brain's are a small sample on an emulator.
- A same-subject note still reaches the brain. On Big the wording handles it most of the time; on
  Mini and Lil nothing does yet.
- Fourteen turns, three runs. Enough to choose between two wordings on one brain, not to promise a rate.
- A floor is per embedder. `PassageRelevance` gives an embedder with no measured floor nothing at all.
