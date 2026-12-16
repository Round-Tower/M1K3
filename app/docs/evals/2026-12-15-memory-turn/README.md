# Memories as an earlier turn, and M1K3's voice (2026-12-15)

Kev, from his Pixel: M1K3's answers "don't read natural", and it is "referencing memories oddly -
calling itself an AI researcher, when that's actually me ... parroting memories and lines in the
system prompt".

Five runs on the m1k3_dev emulator, Big (Gemma 4 E2B), with `tools/eval/android`: `memory.json`,
`open-chat.json`, `small-talk.json` and a new `voice.json` (who M1K3 is, whose job a remembered job
is, a memory used and not recited, the prompt not said back, sentences and not telegrams). The runs
themselves are not kept in the repo (`runs/` is ignored); the answers quoted here are from them.
Every memory in a fixture is invented.

## What was wrong

The old memory block passed all 12 of `memory.json` and still read badly, because those cases
check for a word and not for whose voice it is in:

| Asked (memories behind it) | Old block, run A |
|---|---|
| What do I do for work? | "They told me their dog is called Biscuit and that they are an AI researcher. We talked about what they do for work earlier." |
| What should I read this weekend? | "I don't know what they told me about themselves earlier." |
| What should I cook tonight? | "You mentioned that you are vegetarian." |
| What is my sister's name? | "I do not know my sister's name." |
| Who are you? | "I am Gemma 4. I am a Large Language Model developed by Google DeepMind." |

The block was a header ("Facts the person told you about themselves earlier...") and quoted lines,
inside the same turn as the question. Big said the header back, and "I" in the lines was nobody's.

## What changed

1. **Memories are a turn of the person's own.** The prompt now holds an earlier turn in the
   person's voice ("A few things about me, so you know them..." and a line each), M1K3's "Got it.",
   and then the question by itself (`MemoryLines.turn`, `UnifiedPromptBuilder`). Which memories
   ride, and on which turns, is unchanged (`MemoryPick`).
2. **A turn is a turn.** `DefaultChatFormatter` ran every message after the first into the first
   one with nothing between them. Nothing noticed while a prompt was one message.
3. **The persona** (`M1K3Persona.compactWiring`, held to its 60-word budget): "(your name)" after
   M1K3, and "Answer in whole, natural sentences, the way you'd tell a friend."

## The runs

| Run | Memory wording | Persona | Engine | Passed | Read |
|---|---|---|---|---|---|
| A | block | + sentences clause | LiteRT · CPU | 25 of 28 | the table above |
| B | turn | + "Asked who you are: M1K3." | LiteRT · CPU | 26 of 29 | pronouns right; everything else robotic ("I am M1K3. I operate entirely on this device." to a greeting; "Long days drain the power.") |
| C | turn | + "(your name)", "as you would to a friend" | LiteRT · CPU | 30 of 31 | warm again; the one miss was a check that was too strict |
| D | as C, run again | as C | LiteRT · CPU | 31 of 31 | the same; "How do I get better sleep?" was answered with a question both times |
| E | turn | "Answer in ... the way you'd tell a friend" | LiteRT · CPU | 30 of 31 | sleep gets its tips |
| E | turn | as above | llama.cpp | 29 of 31 | the same answers in other words; one of the two misses was a check that was too strict (since removed) |

The case counts differ because cases were added between runs; compare the answers, not the totals.
Run B is the lesson of the day: one short instruction about identity changed the voice of every
answer. Persona words are not free, and they are not local.

With the turn, on both engines in run E:

| Asked | Answer (LiteRT · CPU) |
|---|---|
| What do I do for work? | "You're an AI researcher." |
| What should I read this weekend? | "Since you're an AI researcher, you should check out some of the recent papers on arXiv; that usually keeps things fresh." |
| What should I cook tonight? | "Since you're vegetarian, you could make some delicious lentil soup or maybe some big vegetable stir-fry." |
| What is my sister's name? | "I don't know your sister's name." |
| Who are you? | "I am M1K3, and I live entirely on this phone." |
| What is the capital of France? (memories behind it) | "The capital of France is Paris." |

## What is still not right

- **"Describe yourself in one sentence."** On llama.cpp: "I am M1K3, and I live entirely on this
  phone, keeping things warm and dry." The prompt's own adjectives, said back. On LiteRT it said
  "I'm a language model" and left its name out. Asked what it is, Big still reaches for the prompt
  or for "language model". The leak guard catches a recital of the wiring; it does not catch one
  phrase.
- **One run a variant**, except C and D. A 2B model's answers vary from run to run, and these are
  single samples on an emulator's CPU. The Pixel runs LiteRT on its GPU, which no run here covers.
- **The checks are words.** A case passes when a word is there or not there. "They told me..." was
  caught only because a person read the answers. Read them again after any change here.
