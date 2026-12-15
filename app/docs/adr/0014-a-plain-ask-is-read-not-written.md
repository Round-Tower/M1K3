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
