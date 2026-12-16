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
4. **A page is asked for in a chat of its own** (`MakingAsk`): a brief and the ask, with no
   persona, chat, memory or note riding. A page, a quiz, flashcards and a guide each have a brief.
5. **The look, and what a page does when touched, are the app's** (`ArtifactHouseStyle`). The
   brain writes plain elements and no CSS; the sheet sets them, marks a tapped answer, counts a
   score. No script: one the brain wrote could add at run time what `disarm` takes out.
6. **A tap in a page is felt through a signal the sheet raises** (`PageFeel`): a picture asked
   for at an address only the view answers, read as one of six touches, only just after a touch.
   The CSP names that scheme for pictures; the view's block on network images is off for it.
7. **A page that was asked for opens by itself when it is whole.** One that turned up unasked
   waits for a tap on its card.
8. **A link in the person's own message can be tapped. One M1K3 wrote can be tapped only when
   its turn held nothing from outside** (`LinkOpenPolicy`): the address a brain writes after
   reading a note could carry the note. It opens in the private page (ADR 0006: a tap is the
   person's), never by itself.
9. **"open bbc.co.uk" still opens the phone's browser.** The private page keeps no sign-in.

## Consequences

- A page does what CSS can do and no more: no timer that counts, no calculator.
- Two seals, the Mac's and the phone's, on two engines. They share rules and not proofs.
- A page costs a long turn: 130 to 700 tokens on the emulator.
- A link M1K3 writes is often not tappable, by design: most turns with a memory or a note in
  them are not clean.
- Accepted limits of the page's sounds (`PageFeel`), named by the PR's reviews: a page cannot
  make a sound without a real touch, but just after one it can choose which of the six plays, up
  to three; and since those signals are picture requests, the view's own picture block is off,
  so a picture's way out is shut by three layers (the CSP, the app's empty answer, the view's
  network block) where it was four. The leak test loaded its picture channels with the CSP in
  place; it now also loads them with the CSP taken out, and the other two layers hold alone
  (ten channels, none out, each shown to get out of a plain view; the emulator, 2026-12-16).

## For Kev

1. **Script.** You asked for JavaScript for interaction. I did not build it: on this WebView a
   page with no script still got a connection out through one tag, and a script could add that
   tag at run time. What is built gives quizzes, cards, tick-lists, bars and timelines with CSS
   alone. A real "Run" button needs its own proof (the Mac's ADR 0012). Say if you want it tried.
2. **The palette, the spacing and the six sounds are mine.** Change any of them.
3. **Mini and Lil** go the same route and were not tried.
4. **A page knows nothing of you**, on purpose. A quiz on your own notes would put notes in the
   prompt, and is a decision of its own.

## Evidence

`docs/evals/2026-12-16-pages`: twelve of twelve asks back in the right shape across the four
kinds; the canary's failing first run, and none of 46 channels or four tapped ones after.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: ADR 0004 (2026-04-06), whose parser's tags are still read.
Confidence: 0.7. Emulator only. The seal is tested against the channels we thought of.
Review: Kev + claude-fable-5.2, 2026-12-16 (the PR's bot reviews, #986) — the accepted limits of the page's sounds are
written into Consequences, with the test that was owed for the picture channels (written and passed the same day).
