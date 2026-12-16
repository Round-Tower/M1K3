# ADR 0015: A page M1K3 writes opens sealed, and a link is tapped only when its turn was clean

**Status:** Proposed (2026-12-16). Supersedes ADR 0004's bridge and its pages that run script.

## Context

Kev, 2026-12-16: "Coding also has not been worked on for Android, and we have a good
implementation on iOS to draw from here too - artifacts, local web browser - which can also be
used to open links in a modal."

The Mac and the iPhone keep this in one pure module (`M1K3Preview`): a fenced html block is a
page, it opens beside the chat or in a sheet, and it opens sealed (no script, nothing loaded).
The phone had an older design (ADR 0004): `<artifact>` tags shown in a WebView inside the chat
bubble, with JavaScript on, a bridge into the app, and nothing blocking a load. A page is
written by the brain, and what the brain writes can be steered by a note, a web result or a
picture that rode the turn. That view was a way out for whatever was in the prompt.

## Decision

1. **A page is found from the answer's words** (`CodeBlockDetector`): a fenced html block, an
   `<artifact>` tag, or an answer that is a whole document. Nothing is stored beside the chat.
   Half a page (a block that stopped before `</html>`) is code.
2. **A page opens sealed, always** (`ArtifactSandboxPolicy`): no JavaScript, no bridge, no
   network load, the CSP first, no navigation, and before any of that the page is disarmed of
   the elements none of those are asked about (`<link>`, `<meta>`, frames, `<object>`, `<embed>`,
   `<base>`). The fourth layer is there because the test found a preconnect getting out.
3. **The seal is proved on a device, not by its rules.** `ArtifactSealCanaryTest` must pass,
   with its control, before a change to the view, the policy or the formatter ships.
4. **A page is asked for in words under the ask** (`MakingAsk`), not in the persona, and only
   under an ask read as one. It is told to write no script and load nothing.
5. **A page does not open by itself.** The chat shows a folded code card with Open.
6. **A link in the person's own message can be tapped. One M1K3 wrote can be tapped only when
   its turn held nothing from outside** (`LinkOpenPolicy`): the address a brain writes after
   reading a note could carry the note. It opens in the private page (ADR 0006: a tap is the
   person's), never by itself.
7. **"open bbc.co.uk" still opens the phone's browser.** The private page keeps no sign-in.

## Consequences

- A page cannot do anything: no timer, calculator or chart. CSS can animate and `<details>` can
  fold, and that is all.
- Two seals, the Mac's and the phone's, on two engines. They share rules and not proofs.
- A page costs a long turn: 130 to 700 tokens on the emulator.
- A link M1K3 writes is often not tappable, by design: most turns with a memory or a note in
  them are not clean.

## For Kev

1. **Open by itself?** The iPhone opens the first page of a finished answer in its sheet. Here
   it waits for a tap (`ArtifactOpenPolicy.autoOpen` is written and not used).
2. **Pages that run.** The Mac's ADR 0012 has the design (a Run button, proved sealed first).
   Not started here.
3. **Mini and Lil** are not told how to write a page, and were not tried.

## Evidence

`docs/evals/2026-12-16-pages`: six of six pages whole under the second wording; the canary's
failing first run, and none of 35 channels after.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: ADR 0004 (2026-04-06), whose parser's tags are still read.
Confidence: 0.7. Emulator only. The seal is tested against the channels we thought of.
