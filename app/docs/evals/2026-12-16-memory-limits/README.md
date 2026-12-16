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
