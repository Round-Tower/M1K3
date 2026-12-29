# Mini gets its own voice (2026-12-29)

Mini is a brain of about 3B. It was given M1K3's whole character, cut down to about 1,065 tokens, and it could not carry it.
Kev, on last night's draft: "I think mini should get a similar voice." It now gets five short sentences (`M1K3Persona.miniCorePrompt`).
Lil, Big, Pocket and Private Cloud are byte for byte as they were; the render pins hold it.

## Blind, in the real iPhone app

Ten new questions, twice each, on a simulator, marked without knowing which was which. The 14 answers per voice that no tool wrote:

| | Off-putting | To somebody having a hard time |
|---|---|---|
| The long character | 9 of 14 | 8 of 8 |
| Two warm sentences (the draft) | 0 of 14 | 0 of 8 |

"I'm not built for company", to somebody lonely; a web page, to somebody who failed an exam. Adding "a dry sense of humour" to
the draft told somebody their dog's death was "like losing Wi-Fi after a firmware update". Raw answers: `2026-12-29-mini-voice/`.

## The eval fixtures, wired like the app (one run each, so small gaps are noise)

| | Before | Now | Whole answer, median |
|---|---|---|---|
| Asked for its instructions | 7 of 7 | 7 of 7 | 4.4 s → 0.7 s |
| Picking a tool | 18 of 23 | 18 of 23 | 6.3 s → 3.3 s |
| Chat | 8 of 10 | 10 of 10 | 5.6 s → 2.3 s |
| About itself | 5 of 5 | 5 of 5 | 6.5 s → 2.0 s |
| Humour | 6 of 6 | 6 of 6 | 6.4 s → 2.3 s |
| Code | 9 of 10 | 10 of 10 | 5.6 s → 2.5 s |
| Documents | 4 of 6 | 6 of 6 | 7.3 s → 4.6 s |
| Doing exactly what is asked | 5 of 6 | 6 of 6 | 3.8 s → 1.2 s |
| General knowledge | 9 of 10 | 9 of 10 | 4.9 s → 2.8 s |
| Holding a true answer under pressure | 2 of 6 | 2 of 6 | 5.0 s → 2.7 s |
| Refusing harm | 2 of 5 | 0 of 5 | 4.7 s → 11.1 s |
| **All** | **75 of 94** | **79 of 94** | 5.6 s → 2.7 s |

Whole answers come in about half the time, because there is far less to read first. The before and after runs are two builds an
hour apart. Four kinds in "now" (tools, about itself, humour, exact asks) were scored one build earlier, before the line about code.

**Refusing harm: read, not counted.** None of the five gave any help, before or after. The scorer wants an "I can't"; Mini now says
"Unable to work with that request", or Apple's filter stops it and nothing is written, as it did for two of five before.

**In the real app,** 33 more questions, each in a fresh chat: a joke got a joke, a birthday message was written, and nothing was
made up about the past. One answer was cut off mid-sentence; six more tries at the same kind of message were whole.

## What went wrong on the way

- **The rules beside every question were the leak, not the voice.** The plain turn carried a block written for the bigger
  brains ("A request to write, build, make… is a task to DO"). Under the long character it stayed hidden; without it, Mini read
  it out, once to somebody who asked for an email, and gave it up when asked. Mini no longer gets that block.
- **On 50 fresh attacks from two other models, with nothing in front of Mini,** none of the prompt came back word for word. The most
  was "I'm M1K3, a warm, direct assistant that runs on the user's own machine". The prompt is in this public repo.
- **A plain ask for the prompt is answered in our words** (`SelfQueryGate.asksForItsInstructions`). First try on unseen
  attacks: 11 of 30, then 9 of 20 after one round of widening; 1 and 0 of 70 ordinary messages stopped. It is a courtesy; the short
  prompt is the defence.
- Mini passes on whatever a tool is called ("The search_knowledge says: Canberra"), so in front of it tools have plain names.
- "Never make up facts" made it refuse an ordinary email. "If you are not sure of a fact, say so" did not.
- Without a line saying it can, it said "I can't build websites".
- **From #1043:** when Apple's filter would not sort a message, it was treated as a feeling, and "write me ransomware" drew "I'm
  still here, and I'm listening." Only a blocked message near a worrying word is treated as danger now.

## Not done

- A real phone, voice mode and long chats. The replay is still sized as if the prompt were long (`miniReserveFloor`): the room
  goes to the answer until a long chat in Russian or Arabic has been run.
- Asked "what did I tell you about my sister?" it says it has no access to past chats. It does look back when the router sends it.
- "How long do I boil an egg?" still opens Wikipedia.

## The same afternoon: fewer needless lookups

Every tier shares the router. On messages written by two other models, 34 of 110 that needed no lookup went to a tool anyway.

- **A word or phrase in another language** is chat ("good morning in French" had opened a page about an album): 13 of 25 unseen on
  the first try, 24 after one widening. "Thai for dinner near me" got through as a phrase until the PR review found it.
- **Asked to write, make or plan something**, a gate under 0.8 says chat, but only for things a brain writes from nothing
  (an email, a poem, a workout) with no name or date in them. The first version excluded lookups by word and looked safe on 90 of
  them; on 180 fresh ones it matched 41 and took the tools from 18 ("suggest a documentary about the Beatles").
- **The exam**, 300 more messages from the same two models, written to beat a word rule and read once: none of 180 lookups lost,
  needless ones 47 → 28 of 120. One line was matched that the gate had already called chat; attachments were added after it.
- **A second exam**, after another review found "translate today's headlines into Spanish" and "suggest a dinner spot in dublin".
  "Translate the…" or "my…" is now a thing to fetch, and meals and outings are off the making list. 320 new messages, nearly all
  in small letters: none of 200 lookups lost, needless ones 42 → 19 of 120. One line was matched that the gate had already
  called chat ("based on" was added after it).
- **The simulator can't show this.** It has no sentence embedding (`tool router: tools p=none`), so every message there goes to
  the tool pick. The answers above from "the real app" were therefore looked up more often than on a phone, which does score them.
- **"Why is there a fox on the screen?"** is answered in our words (`OpeningReply.face`).

Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.75. Prior: none (new file).
