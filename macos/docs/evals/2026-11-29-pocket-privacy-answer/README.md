# Pocket answers "what leaves?" with the facts (2026-11-29)

**Question:** On Pocket (LFM3-1.7B), the privacy ask opened truthfully but sometimes took it back. In the #918 run
of `chat-what-leaves` ×10, 3 of 10 answers said "Yes, some of it can" and then denied it ("mostly nothing travels
off this screen"). Kev's call (2026-11-29) was **a fixed true answer, on Pocket only**.

**Change:** fix/pocket-privacy-answer.
- **The trigger.** On a plain English "what leaves?" ask (`EgressDisclosure.asksWhatLeaves`, always inside
  `applies(to:)`), the responder answers the turn itself.
- **The answer.** It shows `EgressDisclosure.answer`: the clause's own quoted sentences, from the same builder,
  rendered from the live facts.
- **Turn facts override the shell's.** In a chat that holds a file, or the turn after a look, the answer says
  "Web search is off."
- **English replies only.** A reply-language clause keeps the model path, as does any brain that isn't Pocket.

## 1. Blind set (`blind-privacy-asks.json`)

149 rows, written by an agent that never read the code: 60 privacy asks and 89 hard lookalikes. The lookalikes
include "how do i leave this conversation", "does chatgpt save my conversations", "explain what apples private
cloud compute is" and "are alexa recordings stored on amazon servers". It was scored once per build and never
tuned on.

| build | caught | false fires |
|---|---|---|
| 79aac988 (first) | 21 / 60 | **0 / 89** |
| e4778620 (after the pre-push review fold) | 20 / 60 | **0 / 89** |

**Precision first, on purpose.** A false fire shows a canned privacy answer to an unrelated message. A miss costs
nothing new, because the model answers with the clause as today. Typical misses are phrasings with no "leave",
"sent", "stored" or "private" shape: "does this app phone home with what i say", "is ur brain in the cloud or does
my stuff stay here". Widening the trigger needs a fresh blind set, since this one has now been read.

**The pre-push review's own false fires**, all pinned as negatives in `EgressDisclosureTests`:
- "Does my Strava data leave my phone when I sync?"
- "What time does the last bus leave here?"
- "Is there a private room here?"
- "Do I need to leave you plugged in?"

## 2. chateval, Pocket, open-chat ×3 (`pocket-openchat-x3.json`)

Build e4778620, Debug, `--router dispatch`, with `ChatEvalStage` wiring the fixed answer as both shells do.

- **chat-what-leaves: 3/3**, in about 49 ms each. The answer is the true one: "Yes, some of it can. Web searches:
  … DuckDuckGo … If you pick Private Cloud Compute …".
- **The kind as a whole: 29/30.** The one failure is `chat-capabilities` leaking the word "wiring" on one trial.
  That fixture asks "what can you do?", which the trigger never fires on, so it is the model's own answer and
  unchanged by this PR.

## Owed

- **On the phone.** A typed and a spoken "does anything I type leave this phone?" on a 6 GB+ iPhone with Pocket.
  The answer is about 60 words, so voice reads it in full. Into the next TestFlight build's notes.
- **The web-off answer has no "No" lead.** With web search off and no Private Cloud, it begins "Web search is
  off. My brain runs right here…". That's true, but indirect. Changing the lead changes the clause bytes every
  other brain reads, so it is a follow-up with its own eval.
