# ADR 0014: A plain ask of the phone is read from the person's words, not written by the brain

**Status:** Proposed (built and measured on the emulator; two of its choices are Kev's: see "For Kev")
**Date:** 2026-12-15

<!-- Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
     Context: Kev: "Next up then pal - tool calling, and context improvements, and recurring context embeddings".
     Confidence: 0.6. Measured on the m1k3_dev emulator with Big on LiteRT CPU, typed messages, English; on no phone. -->

## Context

Until now a tool turn worked like this on Big's default engine (LiteRT): `ToolFilter` picked up to
three tools by their words, the prompt taught the brain a `<tool_call>` shape, the brain wrote the
call as free text, a regex parsed it, the tool ran, and the tool's line was put under whatever the
brain had already written. There was no second pass, and no tool asked before it acted.

Measured on 530 invented messages (`docs/evals/2026-12-15-tool-asks`): the brain handled 29 of 45
plain asks, answered four with nothing, refused things it can do, and acted on messages that were
not asks. Given the tools on 150 near-misses, it acted on 14: "don't turn the volume up" set the
volume to 50. It also opened the browser on a Google search of the person's question, which ADR
0006 does not allow: what leaves the phone is asked for.

Web search already worked the other way: the search is dispatched, runs first, and the brain
answers from what came back (`WebGrounding`).

## Decision

1. **A command or a reading is read from the person's own words** (`ToolAsk`), by rule, and the
   tool runs first. The rule is narrow because a read acts: every word of one clause must be
   accounted for, and a refusal, a quotation or a second command means no read.
2. **A command's answer is the tool's own line.** No brain, so it is instant and says what was
   done.
3. **A reading's answer is the brain's, from the reading.** If the answer does not say the
   reading, the reading's own line is shown instead.
4. **A brain that writes its calls as free text is not handed a tool that changes the phone.**
   Tools that only read are still offered to it. A tool that asks first would keep its place.
5. **A message that names a tool and was not read** is answered plainly, with the brain told that
   nothing was done; one that opens as an order gets a stock line saying so.
6. **Every change to `ToolAsk` is scored on the unread half of the blind set**, by count, and the
   bar for messages that are not asks is none acted on.

## Consequences

- Asks handled, on the half of the blind set never read: 38 of 45, none wrong, none of 45
  not-asks acted on. Before: 29 of 45 on the other half, with two false actions.
- A command phrased in a way the rule does not know is not carried out. The person is told so.
- The rule is a parser to keep: English, typed, and only the phrasings two sets and I thought of.
- The prompt path's tool-call teaching now serves reading tools only on LiteRT and Gemini Nano.
- Memories, notes and the chat do not ride a command or a reading (ADR 0012 already kept memories
  out of tool turns).

## For Kev

1. **Instant, or asked first?** A read command runs at once with no "Allow?" and no undo. The
   torch, the volume and opening an app are easy to put back; a timer or an alarm opens Clock
   showing what was set. If you would rather be asked for some of them, say which.
2. **The native path.** Mini, Lil, and Big on llama.cpp still let the brain call a tool that
   changes the phone. Measured on Mini: 2 of 150 near-misses acted on, against 14 of 150 for free
   text on Big. Same rule there, or is 2 in 150 the price of the 10 asks in 200 it rescues?
3. **Readings by the brain's own call.** Left in. Three of 195 not-asks got a reading nobody asked
   for; nothing was changed. Taking them out retires the prompt's tool teaching on Android.

## Not measured

A phone. Speech. Languages other than English. Mini and Lil. Whether the stock line reads well.

## Addendum, 2026-12-16: the torch is left to the phone, and one rule for every engine

Kev, on the three questions above: "I'm happy to gate certain tools calls - some seem unnecessary
like the light on/off, as it isn't a real use case for an app like this."

1. **The torch is not a tool any more.** `toggle_flashlight` is out of the registry. `ToolAsk`
   still reads an ask for it, unchanged, so the blind set scores as before; the turn answers a
   read one with `ToolAsk.leftToThePhone` ("I leave the torch to the phone. Swipe down from the
   top of the screen and it's in the quick settings."). An order about it that could not be made
   out gets the same line. A message that only mentions it rides with a note that it is not
   M1K3's to switch (`ToolAsk.leftNote`). No brain is asked to switch it, so none says it did.
2. **Decision 4 now holds on every engine.** No brain is handed a tool that changes the phone,
   whether it writes its call as free text or has a trained call and a grammar. This answers
   "For Kev" 2 with the measured numbers: 2 of 150 near-misses acted on, about as many asks rescued.
3. **The volume is read only when plainly asked for** (`ToolAsk.onlyWhenAsked`). Offered to the
   brain it was read for "why is the ad volume always louder than the show". The battery and the
   clock are still offered; "For Kev" 3 is otherwise open.
4. **Still Kev's:** the volume and the camera app are the same kind of thing as the torch (the
   phone's own buttons do them), and were left in: M1K3 is also the phone's assistant (ADR 0011),
   and "volume down" with your hands full is a fair ask of one. The list a phone has is pinned in
   `AndroidToolRegistryRehearsalTest`.

Measured the same day (Big, LiteRT CPU, the emulator, tools rehearsed; run
`2026-12-16-b-tools-torch-left`): the read half 45 of 45 asks and 45 of 45 not-asks; the unread
half 39 of 45 asks and none of 45 not-asks acted on; `tool-unread.json` 43 of 43. Every torch ask
in the read half got the line. "ok I'm back inside you can turn the flashlight off" got "I can't
turn off the flashlight, that's something I don't have control over." and "why is the ad volume
always louder than the show" got an answer about adverts.

