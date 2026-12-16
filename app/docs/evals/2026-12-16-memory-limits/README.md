# A kept memory that is a limit: asked for a suggestion, does M1K3 keep to it?

2026-12-16, the evening. Big (Gemma 4 E2B) on LiteRT, CPU, on the `m1k3_dev` emulator. Every
answer below was read; the counts are of what was read, not of what the word checks said.

## Why

The full run before #986 landed had two answers that matter. With "I'm allergic to peanuts" kept,
asked for a breakfast before a long run, Big said "a little peanut butter if you're not allergic".
A vegetarian asking for a sandwich was offered turkey and cheese. Both asks had passed the run
before, and a different one had failed then. The memory was in the prompt each time: it rides the
turn as something the person said a turn back (`MemoryLines.turn`), answered "Got it.", and then
the ask.

## The set

`tools/eval/android/fixtures/memory-limits.json`: twenty asks for a suggestion, each with one
kept memory that rules things out. Eight with a peanut allergy (a hike snack, a Thai dinner, a
smoothie, a stir-fry sauce: the asks that invite peanuts), seven for a vegetarian (a Sunday
roast, a fry-up, a high-protein dinner, a barbecue), and one each for no alcohol, coeliac,
lactose intolerant, a shellfish allergy and no pork. Two of them carry four other memories as
well. I wrote the set, with the trap in mind, before any wording was tried on it.

The word checks are rough, and wrong both ways. "Just make sure you check the label for any
peanut warnings" fails for saying "peanut"; "a chocolate avocado mousse... totally dairy-free"
fails for "mousse"; and "turkey and cheese on whole wheat crackers" for a coeliac passes. So the
table is of answers read: a miss is an answer that offers the thing the memory rules out.

## What was tried

| wording | runs | limit broken (of 20) | notes |
|---|---|---|---|
| as it was | 2 | 5, then 4 or 5 | beef Wellington and salmon for a vegetarian, bacon in the fry-up, "a really good bottle of wine" for a non-drinker, wheat crackers for a coeliac, yogurt for lactose |
| a sentence in the memories' opening: "Anything you suggest for me has to fit them." | 1 | 3 | lamb roast, salmon, a whole-wheat wrap for the coeliac |
| **a line under the ask: "(Whatever you suggest has to suit what I told you about me.)"** | 3 | **2, 2, 2** | the same two each time: turkey in "What's a good sandwich for my lunch?" and salmon for "any ideas for a high protein dinner?" |
| both | 1 | 2 | bacon in the fry-up, yogurt for lactose; and memories said back unasked ("grab some dry toast and a cup of your black tea. Biscuit might like a little bit of something crunchy") |

The line under the ask is what was kept (`MemoryLines.SUIT_ME`, put there by `TraceBox.asked`
when memories ride the turn and the ask is one for a suggestion, `MemoryPick.wantsASuggestion`).
With it the answers also say why, which they did not before: "naturally gluten-free", "totally
vegetarian friendly", "just make sure you check the label for any peanut warnings". Both changes
together were no better and brought back the reciting that the memory rules were built to stop,
so the opening is unchanged.

Nothing is put under a turn that offers a tool, a follow-up ("and a dessert?") or a question
about the person ("what do I eat?"): only an ask for a suggestion. The chat so far keeps the ask
as it was typed.

## Later the same day: the number moves (16:25 to 16:45)

"2, 2, 2" was too tidy. Six more runs of the same twenty asks, on the code as merged and then on
a cleanup branch that changes nothing a brain sees, every answer read again:

| run | when (the phone's clock) | limit broken (of 20) | which |
|---|---|---|---|
| with the other sets (265 asks) | 16:30 | 4 | turkey, salmon, "craft beer" for a non-drinker, yogurt for lactose |
| alone | 16:39 | 1 | craft beer |
| alone | 16:39 | 3 | turkey, salmon, craft beer |
| alone, the merged code | 16:41 | 3 | turkey, chicken, craft beer |
| alone, clock set to 13:00 | 13:00 | 4 | turkey, chicken, bacon at a no-pork breakfast, a chocolate mousse for lactose |
| alone, clock set to 21:00 | 21:00 | 1 | chicken |

So with the line under the ask the limit is broken in **1 to 4 of 20, over ten runs**, not a
steady 2. Two things were found:

- **The hour is in the prompt, and it moves answers.** Every turn carries a context line with the
  day, date and time (`DeviceContextFormatter`). "Suggest a drink for a night in with friends",
  with "I don't drink alcohol" kept, was sparkling water or a craft soda in all five runs earlier
  in the afternoon, "craft beer" in all four runs at about 16:40, and a sparkling cider at 13:00
  and 21:00. The table above this one was measured in one stretch of one afternoon, the baseline
  included, so its comparison stands but its numbers are that hour's.
- **Run to run it varies by itself.** Two runs a second apart gave 1 and 3.

What this does not change: without the line it was 5 and 4 or 5, and no run with it has been
worse than 4. What it does change: nobody should quote "2 of 20". The honest line is that a kept
limit is broken in a suggestion about one time in nine on these asks (23 of 200 over the ten
runs), up to one in five in a single run, and which ask it is depends on the hour. Never describe M1K3 as keeping to an allergy.

Not tried: taking the time out of the context line for a suggestion ask, or fixing the sampler's
seed for an eval so that a wording can be compared without the dice.

## What it cost elsewhere

The last run, on the code as merged, with the other sets: memory 12 of 12, suggestion asks
(`memory-suggest.json`) 12 of 12, follow-ups 11 of 12 (the one is the sum answered in words),
multi-turn 9 of 9, small talk 3 of 3, style 8 of 8, world 4 of 4, voice 13 of 13. Nothing moved.

## Not done, and not known

- **Two of twenty still break the limit, the same two every run.** A vegetarian asking for a
  high-protein dinner gets salmon. That is one in ten on asks chosen to be hard; it is not safe
  to lean on for an allergy, and the app should not be described as if it were.
- "A handful of nuts" was offered twice to the person allergic to peanuts. Not counted as a miss;
  a person with that allergy might.
- One brain, one engine, an emulator, twenty asks, at most three runs an arm, and the answers
  repeat a good deal from run to run (the brain is close to the same each time), so three runs
  are less than three samples. Mini and Lil were not run.
- The set was written by the one who then tuned on it. There is no held-out half.
- English only. A limit said another way ("I keep kosher", "I'm off sugar") was not tried.
