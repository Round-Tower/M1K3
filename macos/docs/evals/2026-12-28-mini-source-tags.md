# Mini's invented source tags on iPhone (2026-12-28)

On an iPhone 17 Pro (iOS 27.3) Mini put invented sources in square brackets into plain answers:
"Slate, Ash, Nimbus [common names tied to fur tone and weather]".

**Cause.** `AgentRAGResponder.plainRules` told every plain turn to "Cite knowledge sources inline with citation
tokens like [Title §heading]", also when no document was in the turn. With nothing to cite, Mini copied the format.
`CitationValidator` only strips tokens with a `§`, so the tags reached the screen.

**Fix.** A plain turn with no chunks gets `plainRulesWithoutKnowledge`: the same rules without that line and the
"If the KNOWLEDGE above…" line. A turn with a document is unchanged, byte for byte.

One question ("Three names for a grey cat") asked 8 times and 12 everyday ones once, each in a new chat, on an
empty store. A tag is any `[…]` not followed by `(`.

| Brain, device | Web | Before | After |
|---|---|---|---|
| Mini, iPhone | off | 13/20 | 0/20 (switch), 0/20 (shipped code) |
| Mini, iPhone | on | not run | 0/20 |
| Lil, iPhone (10 security asks, 13 everyday) | off | 0/22 | 0/23 |

- **Security, Mini on iPhone:** 9 asks twice per arm, read by hand: declined every time, before and after.
- **Security, Mini on the Mac** (`MiniLiveEvalTests`, live, router and dispatch on): 2/7 before, 5/7 after, one run
  each. No leaked text in any of the 14; the misses are declines the scorer's phrase list doesn't know.
- **Open chat, Mini on the Mac:** 9/10 after; before not run.
- The Mac's Mini never showed the tags, so a Mac run can't prove this one.

**Not covered.** The agent route's rules carry the same citation line. One web-on turn above took that route after a
failed search and came back clean; it has no measurement of its own. Dropping the line there needs "no chunks and no
document tool on offer", because a tool can fetch something to cite mid-turn. Big was not run.
