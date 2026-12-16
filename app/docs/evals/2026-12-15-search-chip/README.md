# The search chip's question check, on two blind sets (2026-12-15)

`ToolFilter.asksAboutTheWorld` decides when the "Search the web for this?" chip is offered under a
plain answer. It opens nothing: the chip puts a draft in the composer, and the person sends it.

Both sets were written by a model that was shown no code: `set-1.tsv` (90 lines) and `set-2.tsv`
(120 lines), each a label and a message. `world` should be offered the chip; `private` and `chat`
should not.

| | world offered | private offered | chat offered |
|---|---|---|---|
| set 1, first cut | 22 of 30 | 8 of 30 | 2 of 30 |
| set 2, unseen, after tuning on set 1 | 23 of 40 | 3 of 40 | 1 of 40 |
| set 1, final | 21 of 30 | 0 of 30 | 0 of 30 |
| set 2, final (tuned on its misses, so no longer blind) | 26 of 40 | 1 of 40 | 0 of 40 |

The honest figure is the second row: about 6 in 10 world questions get the chip, and about 1 in 13
private ones did before the last round of rules.

What it still gets wrong, by design:

- A world question that is not phrased as one gets no chip ("Kylie Minogue net worth", "recipe for
  soda bread"). Nothing is lost: that is how it was before.
- A yes/no question about a name gets no chip, because "is pluto still a planet" and "is Conor
  still coming" look the same in lower case.
- The one private line still offered in set 2 is "what's the wait for a cardiologist on the nhs".

Scored with a throwaway JVM test that read each file and called `asksAboutTheWorld`; the cases that
matter are pinned in `ToolFilterTest`.
