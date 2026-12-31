# The phone finds documents by shared words, not by hashed cosine (2026-12-31)

Question: the phone embeds with `HashingEmbeddingService`. On a development set it kept no passage for 24 of 45
document questions. Can a word-overlap score do better without a model or a re-index?

The change: on the hashing arm `HashingKeywordLane` alone finds documents. A passage scores the share of the
question's content words it holds, weighted by how rare each word is in the library. Lemmas where the system has
them (plain plural rules where it does not), stop words for five languages, up to five passages, candidates from
FTS5. Floor 0.20.

## Headline

On the blind set the right passage goes from **15 of 60 to 34**, with web questions keeping some passage up from
**19 of 40 to 25** (scored once). After the fixes below, and no longer blind: **34 with lemmas, 33 without**, web 24.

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

## Without lemmas, and after an independent review (no longer blind)

The headline was measured with lemmas (macOS). The iOS 27.2 Simulator returned none until it had been asked to
fetch them, so both cases were run. "No lemmas" forces them off and leaves the plural rules.

An independent review of the branch then changed: the live-data refusal (down to weather, news and scores, and not
for a named document); the one-letter typo fix (removed); the agent turn (on the phone, no unnamed passage beside
web tools); attached files (the typed words are searched); "nos"/"mes" as possessives; headings ending in "?";
two-mark letters.

| of | today | blind | no lemmas, before review | after review | after review, no lemmas |
|---|---|---|---|---|---|
| right passage, 60 | 15 | 34 | 33 | 34 | 33 |
| right document, 60 | 23 | 44 | 43 | 43 | 42 |
| web keeping a passage, 40 | 19 | 25 | 24 | 24 | 24 |
| chat keeping a passage, 10 | 4 | 5 | 3 | 4 | 3 |
| sentence reaches the prompt, 60 | 3 | 12 | 10 | 12 | 9 |

| set | with lemmas | without |
|---|---|---|
| development: right of 45 / web keeping of 45 | 27 / 20 | 26 / 20 |
| German, right of 12 / web of 10 | 9 / 0 | 8 / 0 |
| Spanish | 11 / 0 | 10 / 0 |
| French | 12 / 0 | 11 / 0 |
| Portuguese | 11 / 0 | 10 / 0 |

The development set's false keeps are now one over the 19 the floor was chosen to hold; the floor was not re-picked.

## Speed (the search step, M1 Max)

| library | before, median / worst | after |
|---|---|---|
| 50 documents (300 chunks) | 16 / 18 ms | 15 / 40 ms |
| 500 documents (3,000 chunks) | 158 / 162 ms | 57 / 90 ms |

The document cosine search is no longer run on the hashing arm, so the new figure replaces the old one. The word
counts still grow with the library.

## Other languages (12 document and 10 web questions each, written by the author before any run)

| | right, before → after | web kept, before → after |
|---|---|---|
| German | 3 → 9 | 4 → 0 |
| Spanish | 5 → 11 | 1 → 0 |
| French | 8 → 12 | 2 → 0 |
| Portuguese | 3 → 11 | 1 → 1 |

## Not covered

- **One real iPhone has lemmas; others are unchecked.** An iPhone 17 Pro set to English logged `lemmas en true` on
  31 December, five searches out of five. All five kept no passage, and all came before that
  day's test PDF was added, so this shows the data is there, not how well the search does on a phone. The data is a system asset, not part of the OS image: a fresh
  iOS 27.2 Simulator had none, and English lemmas appeared after one `NLTagger.requestAssets(for: .english,
  tagScheme: .lemma)`. That call threw "Asset download request timed out" after six minutes and the download finished
  anyway: a 1.4 MB English lemmatiser inside a system asset of 141 MB. It did not last: after a reboot a Simulator that had had lemmas reported none with the file still on disk, and the
  app there logged `lemmas en false`. Apple documents the call for assets the framework has not loaded; it does not say which a phone has to
  begin with. The hashing search notice in the log says `lemmas <language> true|false`. Losing them costs little
  here (33 against 34).
- Blind-set answers were not scored: "reaches the prompt" is not a right answer.
- Routing is unchanged, and is the larger problem.
- Libraries of a few documents only; no CJK; stop words for English, German, French, Spanish and Portuguese.

<!-- Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.75. The blind figures are one run on one set; the
     rows after the fixes are not blind. -->
<!-- Review: Kev + claude-sonnet-5-6, 2026-12-31 — added the no-lemma run, the rerun after an independent review and
     the Simulator's lemma download. Confidence 0.75: none of it on a phone. -->
<!-- Review: Kev + claude-sonnet-5-6, 2026-12-31 (2) — the Simulator lost lemmas again after a reboot; the fetch is not a
     proven fix. -->
<!-- Review: Kev + claude-opus-5-6, 2026-12-31 — lemmas read off one real iPhone's log. Confidence 0.8. -->
