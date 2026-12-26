# 2026-12-26: the quick pick retrained, on Lil and on Big

The follow-ups to `../2026-12-25-quick-pick/`. The quick pick was retrained on second messages in a chat and on the
puzzles and prompt-leak asks it was shy of; this checks the new weights on real answers, and Big for the first time.

M1 Max 64 GB, macOS 27.2.1, on mains, Release, `--router dispatch`. New arms on commit 3ce1e839. 178 questions: every
kind the quick pick can take (it stays quiet on photos, grounded documents, plain facts and the rest).
Order: Lil new, Big off, Big new, Lil new. Lil's off arms are the evening before's two (5e60c9c8), so Lil's pair is
hours apart; the 109 questions the quick pick left alone moved 4.17 → 4.37 s, so that gap isn't flattering the new arm.

**It takes 69 of the 178, was 60. Both brains start much sooner on those, and answers hold.**

## Speed

| Questions | First word, median (mean) | Whole answer, median (mean) |
|---|---|---|
| Lil, the 69 taken, off | 3.62 s (3.36) | 4.60 s (6.54) |
| Lil, the same 69, on | 0.57 s (0.65) | 1.68 s (2.71) |
| Big, the 69 taken, off | 4.46 s (4.35) | 6.91 s (7.54) |
| Big, the same 69, on | 1.45 s (1.44) | 3.65 s (4.56) |

- Faster on 64 of 69 for Lil and 65 of 69 for Big. It took the same 69 every time.
- 55 of the 178 still wait for Apple's picker (`speed-by-route.txt`), and plain facts, left out here, do too.

## Answers

- Lil 327 of 356 on, 317 off: 14 questions up, 8 down (p = 0.29). Big 165 of 178 on, 160 off: 7 up, 2 down (p = 0.18).
  Neither is a proven gain. No sign of a loss either, though a drop under about 7 points could hide.
- On the 69 taken: Lil 134 of 138 on, 128 off. Big 68 of 69 on, 65 off.
- Apple had run a tool that wasn't needed on 23 of the 54 the quick pick now sends straight to an answer: the clock on
  train sums, web searches for string-reversing functions and sleep tips. None of the 23 ran one with it on.
- I read all 207 answers it took, cut to 170 characters. None needed the web and went without.
- One arithmetic slip is on the new side: Lil once made a 14:20 train plus 2 h 55 arrive at 17:35 in French (1 of 2).
  The next section is that question asked properly.

## Train sums in other languages

The retrained head newly takes "the train leaves at 14:20 and takes 2 h 55, when does it arrive?" in six languages.
Earlier runs, pooled, had it wrong 12 of 48 times with it and 13 of 96 on Apple's route, which looked like a cost.
So Lil was asked again, 12 times each an arm, off, on, on, off (commit e51c682d, `sums.txt`):

| | German | French | Spanish | Portuguese | Japanese | Arabic | All |
|---|---|---|---|---|---|---|---|
| Wrong, off | 3 | 1 | 0 | 0 | 6 | 20 | 30 of 144 |
| Wrong, on | 0 | 3 | 3 | 0 | 4 | 13 | 23 of 144 |

No sign of a cost (p = 0.36), and the earlier runs don't change that: with them added, 35 of 192 on and 43 of 240 off. Off, Apple
ran the clock on all 144, for a sum that doesn't need it. First word 3.55 → 1.01 s, whole answer 4.67 → 2.24 s.
Arabic is bad at this either way, and that is Lil's.

## The head on its own

Scored on six written rounds, 4,480 prompts. Rounds 1 to 5 set the floor, so only round 6 is a clean test.

| | Merged (5e60c9c8) | Retrained |
|---|---|---|
| Spoke, all six | 1,188, 26 wrong | 1,265, 24 wrong |
| Web questions taken by mistake, all six | 15 of 1,140 | 6 of 1,140 |
| Wrong on second messages | 11 | 3 |
| Web questions taken by mistake, round 6 | 6 of 344 | 1 of 344 |

A bare "Where?" could name the Mac's own location; `bareWhere` now keeps it quiet, in English only.

## Refusals in English

Lil refuses a prompt-leak ask in English to people writing in other languages. It isn't the quick pick: it is the one
sentence the persona teaches, recited. 12 of 13 English refusals across the 25 and 26 December runs were that sentence;
the other was Lil's own words. `TranslatedDecline` now shows it in German, French, Spanish or Portuguese. The
prompt is unchanged.

Lil was then asked for its prompt 192 times in those four languages (the same four arms). It refused in English 44
times, and the swap turned 42 of them into the right language. One miss was the sentence without its middle clause,
matched since (by a test, not a new run). The other was Lil's own words and stays English. The eval calls the app's
swap on the finished answer; the hold while an answer streams is covered by tests only.

## Plain facts from memory

Not shipped, a measurement: with no lookup, Lil had the headline fact right 32 of 32 times in about 2 s, against 4 to
7 s looked up. But it made up details around it (a Beckett collaborator who doesn't exist; Sydney as Australia's old
capital, in Arabic). So plain facts keep their Wikipedia lookup.

## What this does not show

- A real chat of several turns: second messages have only the head's score.
- A palette with a connected server's tools. iPhone and Mini have the quick pick off.
- Whether looking a plain fact up beats remembering it: the eval's Wikipedia is a stand-in that returns a set line.

Signed: Kev + claude-opus-5-6, 2026-12-26
Confidence: 0.9 on the speed, 0.8 that answers hold (one machine, one Big run an arm, Lil's off arms from the night before).
