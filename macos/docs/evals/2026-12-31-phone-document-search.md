# The phone finds documents by shared words, not by hashed cosine (2026-12-31)

Question: the phone embeds with `HashingEmbeddingService`. On a development set it kept no passage for 24 of 45
document questions. Can a word-overlap score do better without a model or a re-index?

The change: on the hashing arm `HashingKeywordLane` alone finds documents. A passage scores the share of the
question's content words it holds, weighted by how rare each word is in the library. Lemmas, a one-letter typo fix,
stop words for five languages, up to five passages, candidates from FTS5. Floor 0.20.

## Sets

- **Development** (100 questions, three short documents). The floor was chosen on this alone, before the blind set
  was opened: most document questions right while no more web questions kept a passage than before (19 of 45).
  28 of 45 right against 21.
- **Blind** (120 questions over eight fictional documents of about 5,000 characters: car insurance, a holiday-flat
  booking in German, a gym agreement, a job offer, a physiotherapy sheet, residents' minutes, a school-trip letter,
  a washing-machine manual). Written by a session that had seen neither the code nor the other sets. 60 document
  questions with the answering sentence, 10 whose answer no document holds, 40 web, 10 chat; 7 of the 120 in German.

Method: the whole responder, the phone's Mini route with Apple's picker, a 600-token grounding budget, web tools
stubbed. Before and after are two builds (`aa65fdcb` and the branch) run by one harness. "Right" means the answering
sentence is in a kept passage. Run on a Mac (M1 Max); nothing was run on a phone.

## Blind result (the headline; scored once, `0ac88eb8`)

| | before | after |
|---|---|---|
| document questions: answering sentence kept, of 60 | 15 | 34 |
| right document kept | 23 | 44 |
| nothing kept | 20 | 13 |
| web questions keeping a passage, of 40 | 19 | 25 |
| chat messages keeping a passage, of 10 | 4 | 5 |
| no-answer questions keeping a passage, of 10 | 6 | 8 |
| answering sentence reaches the prompt, of 60 | 3 | 12 |
| web and chat `lookup_fact` picks answered from a document, of 7 | 4 | 4 |
| web or chat answers listing a document they never read, of 50 | 7 | 9 |

The false keeps level on the development set did not hold on new documents.

Routing caps the last-but-two row: with every passage right, 18 of 60 document questions could reach the prompt.
22 were picked as a web search and 17 routed to chat. Picks were identical in both builds.

## After three known fixes, no longer blind (`092f3f1c`, one rerun)

The fixes: a three-letter word finds its plural; a kept document beats a lookup only when the question says "my" or
"our"; a web answer no longer lists a document it never read.

Right passage, false keeps and reach did not move (34, 25 of 40, 12). Lookups answered from a document: 4 to 0.
Web or chat answers listing a document after a web tool: 9 to 4, and those four are lookups that found nothing under
the stub and fell back to a plain turn that did read the passages.

Later commits add plain plural rules for a system with no lemmas. With lemmas the path is unchanged, so these rows
were not rerun.

## Live, on the iPhone Simulator, web on (a fictional one-page lease)

"can i get a dog?", "how much notice do i have to give?" and "when do i get my deposit back?", on `aa65fdcb` and on
the branch: Apple's picker sent all three to web search on both, and none of the six answers came from the lease
(a dog-adoption site, employment notice, general deposit advice). The one visible difference: before listed the lease
under the dog answer, which never read it; after does not. The branch now keeps a passage for all three; routing
leaves it unread.

## Speed (the search step, M1 Max)

| library | before, median / worst | after |
|---|---|---|
| 50 documents (300 chunks) | 17 / 19 ms | 15 / 41 ms |
| 500 documents (3,000 chunks) | 163 / 167 ms | 59 / 86 ms |

## Other languages (12 document and 10 web questions each, written by the author before any run)

| | right, before → after | web kept, before → after |
|---|---|---|
| German | 3 → 9 | 4 → 0 |
| Spanish | 5 → 11 | 1 → 0 |
| French | 8 → 12 | 2 → 0 |
| Portuguese | 3 → 11 | 1 → 1 |

## Not covered

- **Lemmas may be missing on a device.** Every figure above had them. The iOS 27.2 Simulator has none, though inside
  the app the system says it does. There the scorer spells out plain plurals instead; irregular forms miss. An earlier
  variant without lemmas scored 37 of 61 against 41 on another set. Whether a real iPhone has them is unchecked.
- Blind-set answers were not scored: "reaches the prompt" is not a right answer.
- Routing is unchanged, and is the larger problem.
- Libraries of a few documents only; no CJK; stop words for English, German, French, Spanish and Portuguese.

<!-- Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.75. The blind figures are one run on one set; the
     rows after the fixes are not blind. -->
