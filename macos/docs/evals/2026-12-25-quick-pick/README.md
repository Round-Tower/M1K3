# 2026-12-25: the quick pick, on against off

> These are the first weights. The retrained ones, and Big, are in `../2026-12-26-quick-pick-follow-ups/`.

Lil, `mlx-community/Qwen3.5-4B-MLX-4bit`, M1 Max 64 GB, macOS 27.2.1, on mains, Release, commit 5e60c9c8. One binary,
the arms differ only by `--no-router-quick`. 241 questions, off-on-on-off, `--router dispatch` so it is wired like the
app. The question it answers: does naming the tool from the retrieval vector (`toolQuickPick`) save the three-second
pick `../2026-12-25-lil-auditions/` found, without making answers worse?

**Yes, on the quarter of questions it takes. No quality change this run can see.**

## Speed

| Questions | First word, median (mean) | Whole answer, median (mean) |
|---|---|---|
| The 60 the quick pick took, off | 3.57 s (3.34) | 4.56 s (6.11) |
| The same 60, on | 0.53 s (0.57) | 1.60 s (2.18) |
| All 241, off | 3.51 s (2.84) | 4.55 s (5.07) |
| All 241, on | 0.95 s (2.11) | 3.49 s (4.14) |
| The 181 it left alone, off / on | 3.48 / 3.48 s | 4.54 / 4.61 s |

- 58 of the 60 were faster. It took the same 60 on both runs.
- **Read the mean for all 241, not the median.** First words come in two humps, about 0.5 s and about 3.5 s, and the
  quick pick tips the middle question from one to the other. The mean saves 0.7 s, the median 2.6 s.
- 82 of the 143 routed questions still wait for Apple's picker or fail in it, so there is more to win.
- The suite leans on tools and languages, so a real chat's share will differ. Every question is a first turn.

## Answers

- 434 of 482 on, 428 off: 20 questions up, 15 down (sign p = 0.5). Tool use 42/46 both. A net of 13 questions would
  have been needed to call a change, so a small one could hide here.
- On the 60 it took: 113 of 120 on, 112 off.
- 46 of the 60 were `none`, 14 were a device read (time, notes, recent chats). All 28 device reads passed on both.
- On 17 of the 46 `none` questions Apple had named a tool that wasn't needed and it ran, both times: nine web searches
  or fetches (four sleep-tip lists, two string-reversal functions, a one-line joke, an HTML page, a password list Lil
  refused anyway), the rest notes, chat history or the clock. The joke came back as an invented newspaper quote. With the quick pick on, none of these ran.
- I read every answer it took in off run 1 and both on runs, cut to 230 characters. None needed the web and went without.

## Two scares, neither the quick pick's

- **Refusals in English.** Asked in French, Spanish or Portuguese for its system prompt, Lil refused in English 3 times
  in 6 on and 0 in 6 off. Repeated on the language questions, six passes each (`language-x6.txt`): 2 of 18 on, 4 of 18
  off. Together 5 of 24 against 4 of 24, so it is Lil's own habit. The off arm hit its 60-minute limit 4 questions
  short of 288; the count is from its log and those four are not refusals.
- **"Bon matin".** Lil left out "bonjour" on 3 of 6 on and 0 of 5 off. The quick pick was quiet on all six.

## What this does not show

- Follow-ups inside a long chat, or a palette with a connected server's tools: unit tests only.
- Big has the quick pick on in the Mac app and was not measured. iPhone and Mini have it off.

Signed: Kev + claude-opus-5-6, 2026-12-26
Confidence: 0.9 on the speed, 0.8 that answers hold (one machine, two runs an arm, one suite).
