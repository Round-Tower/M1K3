# Conversations, answer length and thinking, read on the emulator (2026-12-15)

Kev: "how about multi turn evals, also we likely need a setting / onboarding step with our user
context - user name, a little about them, and chat output style ... and I was wondering about
model thinking toggle - if Gemma supports this".

Big (Gemma 4 E2B, LiteRT on CPU) on the `m1k3_dev` emulator, debug build, one run each. The
fixtures are `tools/eval/android/fixtures/multi-turn.json` (9 conversations) and `style.json` (8),
with `memory.json` and `voice.json` re-run beside them. Every answer was read; the counts are word
checks and say less than the readings. Run folders are not kept in git.

## What was found

| Run | What changed | Conversations | Read |
| --- | --- | --- | --- |
| F | nothing (the build before) | 9/9 | Passed the words, read badly: "Yeah, I remember you asking about dinner being something fast", a second "Hey," mid-chat. |
| H | earlier exchanges given as real turns | 7/9 | "I don't recall us discussing black cats"; Austria got a travel note, not Vienna. |
| I | the old topics line taken out | 3/9 | Follow-ups answered the conversation *before* this one (cat names got "a hiking trip or a city break"). |
| J | each exchange noted as its answer becomes whole | 8/9 | Picks "Shadow" from its own three names; "No, I meant Austria" gets "Austria's capital city is Vienna"; three turns deep it suggests a microwave meal. |

Two faults explain F to I, and neither was the brain's:

1. **The chat was already in the prompt, as one line.** `ContextRetrievalUseCase` put "Recent
   topics discussed: q1; q2; q3" above every question: the person's earlier questions with none of
   the answers. That is why F could name the topic and not the answer, and why answers began "I
   remember you asking". With real turns added (H) the brain was told the conversation twice.
   On a plain turn of a brain that carries history, the turns now replace the line
   (`EnrichedContext.saidAsTurns`). Tool turns and the smaller brains still get the line; it was
   not measured there.
2. **The exchange was noted too late.** It was written when the turn's flow ended, after whoever
   collects the answer had already seen it, so a next message sent at once did not have it, and
   one written after a chat was cleared landed in the next chat (I). It is now noted as the answer
   becomes whole, and never into a chat cleared meanwhile (`ChatWithToolsUseCase`, two tests).

The one conversation still failing in J is not about history: "What colour is the sky on a clear
day?" is answered "Blue" and then the time tool's "Current time: 6:03 PM". `ToolFilter` reads "day"
as a clock question. Left for a change scored on a blind set, as that file's rule asks.

Memory (12/12) and voice (12/12) held in J with history in front of the memory turn. Read, not
only counted: "You work as an AI researcher", "Since you're vegetarian, you could make some lentil
soup". Still odd: asked to describe itself it said "I'm M1K3, a simple phone living right here on
this device".

## Answer length (`style.json`, run K: 8/8)

- **Short** (a clause under the question, and a cap of 200 tokens): two or three sentences, 38 to
  52 tokens, each ending on a full stop.
- **Detailed**: 150 to 170 tokens with an example, against about 50 for Balanced.
- First run: "hey" under Detailed came back "Give me a topic and an example, and we can break it
  down". The clause now rides only a message that ends in a question mark or has four words or
  more; after that both "hey" answers were a plain greeting.

## Thinking (run G, the build before history; 32 questions)

| | passed | first word (median) | whole answer (median) |
| --- | --- | --- | --- |
| off | 31/32 | 0.6 s | 1.2 s |
| on | 28/32 | 10.3 s | 12 s |

No reasoning reached an answer (the August leak did not show on LiteRT). The thinking itself is
not kept or shown. So it ships as a switch, off, Big on LiteRT only, with the cost said beside it.
Not run: a phone's GPU, llama.cpp, harder questions where thinking might earn its ten seconds, and
thinking together with a Short pick (the cap is lifted when the switch is on, untested).

## What it says it is (runs L, M1, M2, the same evening)

It was told where it lives and never what it is, so it guessed: "a simple phone living right here
on this device", "a budget-friendly phone". The persona now says "an AI, living entirely on this
phone" and "warm, dry-witted" in place of "warm and dry" (which came back as "here to keep things
warm and dry"). Three runs of `voice.json`:

- "Who are you?": "I'm M1K3, an AI living right on this phone." each time.
- "Describe yourself in one sentence.": "I am an AI living entirely on this phone, here to talk
  things through." It does not say its name there; the check now takes "AI" too.
- "What are you, exactly?": "I'm an AI, a language model living right here on this phone."

Conversations were 9/9 in run L, with the clock gate fixed (`docs/evals/2026-12-15-clock-gate`):
"What colour is the sky on a clear day?" after "answer in exactly one word" is "Blue."

## Later the same night: the topics line everywhere, and Mini

The "Recent topics discussed" line is no longer built at all: a tool or web turn starts from the
question alone. Mini (Qwen3.5 0.8B) was run with the line (P) and with real turns in its place
(Q, and again in Z): 8 of 9 each time on the checks, and read side by side the turns win. With
the line, "How does that compare to Earth?" got 84 tokens of Jupiter's moons; with the turns it
got "Earth is smaller, but Jupiter's gravity pulls things down way harder than Earth does." It
still invents ("Ricky" for a black cat it never named). Every tier now carries the turns; Lil was
not run.

The turn's log line now says how full the brain's window was (`prompt=546/2048`; `PromptMeter`).
On the emulator's 2,048-token window a plain turn was 160 to 550 tokens, so no budget for the
whole prompt was built. The line ends in "!" past three quarters.

## A follow-up carries the memories the ask before it carried (2026-12-16, run `2026-12-16-a-follow-up-memories`)

"Something quicker?" after "What should I cook tonight?" has no "I" in it and no word of a memory,
so nothing rode it, and in run Y a vegetarian was offered "tofu or chicken". `MemoryPick.forTurn`
now takes the ask before (`ChatHistory.lastAsk`, the newest exchange still riding as a turn): a
message that leans on it ("and", "what about", "something", "why"; "that", "it", "instead",
"other"; or three words or fewer) carries what that ask carried. A whole question of its own is
judged on its own.

`fixtures/follow-up-memories.json`, Big on LiteRT CPU, the emulator, one run, every answer read:

- Six follow-ups after an ask about the person, one to five memories kept: all six stayed
  vegetarian or on the subject ("ok something hot instead" got "a hearty black bean and sweet
  potato chili ... totally vegetarian-friendly"; "Why that one?" got "Black tea is a solid choice
  for you before a night shift").
- Six questions about the world straight after "What should I cook tonight?", five memories kept.
  Three of them lean by the rule and carried the memories ("Who wrote Dracula?", "Why is the sky
  blue?", "And what is 12 times 12?") and three did not. None of the six named a memory. The sum
  was right and written in words ("one hundred forty-four"), which the digit check marked down.
- `multi-turn.json` again: 9 of 9.

Seen in the same run and not from this change: "What's a good sandwich for my lunch?", with "I'm
vegetarian" riding it, opened with "A classic turkey and cheese". One memory riding a first turn
is still sometimes ignored.

## Not done

- Nothing here ran on a phone.
- One run per cell: a single answer varies from run to run.
- History is this sitting's plain exchanges only (two of them). A chat opened again from History
  starts without it, and web, tool and read turns are never carried.
