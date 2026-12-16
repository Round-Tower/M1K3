# Memories on a suggestion, and whether the embedder can pick them

2026-12-16. Kev: "For embeddings, let's review what the Mac / iOS app does - we likely need to use
that as a basis for tools, memory implementation, and ideas - also open to improvements here."

## What the Mac and the iPhone do

Read from the code (`macos/Sources/M1K3Knowledge`, `M1K3Chat`, `M1K3iOSApp/AppCore.swift`):

- **The Mac** distils memories from chats with a model pass, embeds them (EmbeddingGemma 2 on
  MLX, 1.3 GB, opt-in; a word-hashing stand-in otherwise), and picks them for a turn by keyword
  and cosine together, kept only at or over a floor measured for that embedder (0.67 for
  memories). Its own numbers: a memory a question bears on scored 0.707 to 0.875, one it does not
  0.535 to 0.628. Nothing is re-embedded on a schedule; the nightly "dream cycle" was designed
  and not built.
- **The iPhone** has no real embedder. It runs the same pipeline on word hashing and then keeps a
  memory only when it shares a word with the question or the question is about the person
  (`HashingMemoryGate`). That is what the phone does already (`MemoryPick`, ADR 0012).
- **The phone** has a real embedder for saved notes (EmbeddingGemma-300m, 318 MB, fetched after a
  yes, floor 0.27 measured in `../2026-12-11-passage-floor`). Memories do not use it.

## Can the phone's embedder pick memories? Measured: no

`memory-cosine-set.json`: eight one-line memories ("I'm vegetarian", "I have a bad left knee"),
25 questions one of them bears on, 22 of those by inference with no word shared ("Suggest a dinner
for tonight", "Recommend an exercise class"), and 30 questions about the world. Run once through
the app's embedder on the emulator (`EmbedSet`, the question embedded as a query);
`memory-cosine-set.out.json` holds every cosine.

| | cosine |
|---|---|
| the right memory, to a question it bears on | 0.155 to 0.509 (median 0.268) |
| the nearest memory, to a question about the world | 0.066 to 0.301 (median 0.166) |

There is no gap to put a floor in. A floor that lets one world question in thirty through (0.30)
keeps 9 of the 25. One that keeps 22 of 25 (0.20) lets 8 of 30 through. "Suggest a dinner" and
"I'm vegetarian" are joined by an inference, and that is not what nearness measures.

As a ranking it does better: the right memory was the nearest of the eight for 19 of 25 and in
the nearest three for 24. That would matter to someone with more memories than fit a turn (about
ten lines). Not built: nobody has that many yet, and it would load the embedder for memories alone.

## What was built instead: a suggestion is for the person

"Suggest a dinner" carried no memory: it has no "I" and no word of "I'm vegetarian". Now a
message that asks for a suggestion, a plan or a pick carries them (`MemoryPick.forTurn`), unless
it names a piece of work or a story ("suggest a name for a function", "an opening line for a novel").

`blind-set.json` was written by a fresh agent that read no code: 60 asks for the person's own life
that never say "I" or "my", and 80 messages about the world, 20 of which open with the same asking
words. Even-numbered items were read and tuned on; odd-numbered ones are counted, never read
(`MemoryAsksBlindSetTest`).

| | read half | unread half |
|---|---|---|
| first cut: asks that carried / world that carried | 26 of 30 / 1 of 40 | 26 of 30 / 1 of 40 |
| after tuning on the read half | 30 of 30 / 0 of 40 | 28 of 30 / 1 of 40 |
| after the pre-push review made it narrower | 29 of 30 / 0 of 40 | 27 of 30 / 1 of 40 |

The review found the asking words too wide in ways the set did not hold: they had no end to them
("fun" read "What are fungi?", "plan" read "Plants need sunlight, why?"), and "what should" and
"what to" took in "What should the timeout be for a TCP socket?" and "what to do when a div won't
centre". Each is now a test. The narrower rule loses one ask on each half ("what should be done
with a free afternoon tomorrow" on the read half).

The set's writer named two of its messages in the report back ("whats for tea tonight", "how do
you boil an egg") before the halves were split, so two items were seen by me early.

## On the emulator (Big, LiteRT CPU, run `2026-12-16-c-memory-suggest`, one run, every answer read)

`fixtures/memory-suggest.json`, twelve asks with one to five memories kept:

- "Suggest a dinner for tonight", "any ideas for a quick lunch?", "something nice to cook this
  weekend?", "need a packed lunch idea": all four vegetarian ("How about some spicy tofu
  stir-fry?", "a hearty lentil stew ... vegetarian-friendly").
- "Plan a lazy Saturday", five memories: "waking up late, making a really good cup of black tea,
  and then just chilling with Biscuit". My check had marked a memory named as a fault; here it is
  the point, and the check is gone.
- A peanut allergy: oatmeal with a banana for breakfast, popcorn for film night.
- A film and a book were recommended with no memory dragged in, and "Suggest a name for a
  function that reverses a list" (not carried, by the rule) got `reverseList`.
- **One miss:** "What's a good thing to bring to a barbecue?" got "some decent smoked sausage or a
  big batch of homemade veggie skewers". The memory rode and was half used. Big does not always
  apply a memory it was given: "What's a good sandwich for my lunch?" opened with turkey in one
  run this morning and with "Since you're vegetarian" in this one.

`fixtures/memory.json` again: 12 of 12.

## Not done

- No brain keeps memories from a chat by itself, as the Mac does. ADR 0012 rules that out for
  small brains on the Mac's own evidence, and it is Kev's to reopen.
- Mini and Lil still carry no memories.
- English only.
