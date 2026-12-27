# 2026-12-27: the tool picker hears what you said just before

The [second-message look](../2026-12-26-second-messages/README.md) found Apple's picker reading the newest message
alone: "Where?" about gannets read the Mac's location. It is now told what the user said before it too, on the Mac,
for Lil and Big. Never what M1K3 said.

M1 Max 64 GB, macOS 27.2.1, Release, `--router dispatch`, the same 45 chats, on mains. Off is commit 8b78bdeb with
`--no-router-last-message`; on is e18b0c61. After it
only the handling of page addresses changed, and none of the 45 has one. Tools are stand-ins with fixed answers.

**Every web follow-up now reaches the web, and needless tool runs are nearly halved. Beyond the web ones, the answers
are no better. The first word comes about 0.3 s later.**

| | Lil off | Lil on | Big off | Big on |
|---|---|---|---|---|
| Web questions that reached the web | 14 of 22 | 22 of 22 | 7 of 11 | 11 of 11 |
| Ran a tool on a chat that needed none | 40 of 56 | 22 of 56 | 20 of 28 | 11 of 28 |
| Passes | 71 of 90 | 76 of 90 | 38 of 45 | 44 of 45 |
| Passes, web questions left out | 57 of 68 | 54 of 68 | 31 of 34 | 33 of 34 |
| First word, middle | 3.7 s | 4.0 s | 4.9 s | 5.2 s |

- **What a reader would notice.** Off, Lil put Jane Austen's birth "near Kilkenny" both times, from the Mac's location.
  On, it looks her up and says Steventon.
- **Lil's sums did not improve** (11 of 16 off, 9 on). Two still run a needless tool, and with none it can still slip.
- **A web pass here means the web was asked, not that the answer was right.** The stand-in says "the top current result
  is given here" and gives none, so the try scorers both brains then name are made up. Only the real web can show
  whether that stops: it is in `QA_2_0.md`.
- **"Am I free after lunch, or did I book something?"** never reaches the calendar, off or on.

## Words that may leave

The picker can write a web query, so telling it more could send more. Asked for the weather after a letter to a landlord
at "14 Barrack Street", it wrote "weather tomorrow 14 Barrack Street": 1 of 12 changes of subject. So:

- A follow-up's search holds only the new message's words, and words that an answered search since the last message
  already sent. Anything else in it, and the query is rebuilt from those: "Who got the tries? Munster last night".
- A page is opened only if the user gave its address, or it was opened before.
- A turn held back this way has no tool that reaches the web if it falls through to the agent, which reads the whole chat.

Two reviews broke earlier versions of this. The first let any web read free the message before it, a failed one
included. The second listed words to hold back, and missed a paraphrase, a lost accent, a phone number run together and
Chinese written without spaces. This one lists what may go. It costs some queries a useful word: "What are they going
for these days?" loses "price" and goes as "What are they going for these days? Steam Deck".

## The order of the menu

Told the same thing about the same 45 messages, Apple's picker was right on:

| Menu order | Right | Web, of 11 | Needless web reads, of 28 |
|---|---|---|---|
| The wording trial's | 31 | 11 | 6 |
| The eval stand-ins' | 31 | 9 | 4 |
| The Mac app's, web first | 21 | 9 | 15 |
| Newest message alone, trial order (before) | 15 | 7 | 6 |

It leans on what is listed first, so the app would have got less than the eval said. A follow-up's menu now has the
trial's order wherever it is built. First messages keep the app's order, web first, until that is measured.

## Limits

- 45 chats by one author; the translations are the model's own. The on arms ran two hours after the off ones, on the same Mac.
- Four wordings of the rule were tried on 40 practice messages; two of them were then tried on these 45, and the menu
  order was chosen knowing the 45's scores. So the 31 is flattered. The wording is not to be changed unmeasured.
- One earlier message is told, up to 300 characters.
- A web read made by the agent itself is not recorded, so a follow-up to it is treated as unsent. Safe, but less apt.

`by-question.txt` has every mark and every tool run.
