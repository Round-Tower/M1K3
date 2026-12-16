# Asked for a web page, M1K3 writes one, and it opens sealed

2026-12-16. Kev: "Coding also has not been worked on for Android, and we have a good
implementation on iOS to draw from here too - artifacts, local web browser - which can also be
used to open links in a modal."

Everything here ran on the `m1k3_dev` emulator (arm64, a debug build of this branch). No phone
has run it. The emulator is a small phone to the app (a 2,048-token window and a 768-token turn),
so it is the tight case for a page.

## 1. Can Big write a whole page? Yes, told how

`tools/eval/android/fixtures/making.json`: six asks for a page ("Build me a web page about my dog
Biscuit", "make a landing page for a bakery called Rise", "generate an html birthday card for
Ann"), one of them with the Short pick on, a how-to that is not an ask ("How do I make a
website?") and a plain code ask. Big on LiteRT CPU, one run per wording, every page read.

The words ride under the ask (`MakingAsk.CLAUSE`), as the length pick does. The persona is not
touched.

| wording | whole pages | what went wrong |
|---|---|---|
| "one complete ```html block ... No JavaScript and nothing loaded from the web. Keep it short enough to finish." (run `e-making`) | 5 of 6 | one page stopped at 762 tokens half way down its CSS; two pages held `<img src="placeholder_...jpg">`, which a sealed page cannot load |
| the same, with "No images" and "Keep it small, about 40 lines, so it is finished." (run `f-making-small`) | 6 of 6 | nothing: 133 to 675 tokens, 23 to 74 lines, no image, script or link in any |

The how-to was answered as a how-to both times, and "Write a Python function that reverses a
string." got a function. A page took 4 to 23 seconds here at about 34 tokens a second; a phone's
CPU writes perhaps a third as fast.

Driving the app by hand afterwards, the bakery page once ran to 92 lines and stopped at 749
tokens. So a page-writing turn is now given the room its window has, up to 1,536 tokens
(`MakingAsk.budget`), and a page that still stops short has its block shut and a line under it
saying so (`MakingAsk.CUT_SHORT`); it is shown as code and not offered as a page. Asked again
with the room, the same ask finished in 602 tokens.

## 2. The seal, and the leak the test found

A page the brain wrote is untrusted: a note or a web page that rode the turn can steer what is
written. Before today the phone showed such a page in a WebView with JavaScript on, a bridge
into the app, and nothing stopping an image or a fetch from sending text out.

Now (`ArtifactSandboxPolicy`, `ArtifactFormatter`, `ArtifactView.kt`): JavaScript off, no
bridge, network loads blocked, every request answered empty unless it is `about:` or `data:`,
the Mac's CSP first in the document, navigation refused.

`ArtifactSealCanaryTest` loads a page that reaches for a loopback socket every way it can, once
sealed and once not. **Its first run on the emulator failed: two connections from the sealed
page.** Run a channel at a time, both came from `<link rel="preconnect">`: the WebView opens
that connection of its own accord, and the request filter, the network block and the CSP are
never asked. The Mac's seal was proved on WKWebView, which is a different engine; the same rules
were not the same seal.

So a fourth layer (`ArtifactSandboxPolicy.disarm`): before a page loads it loses every `<link>`,
`<meta>`, `<base>`, frame, `<object>` and `<embed>` of its own, cut so two halves cannot close up
into a tag. The seal then adds its own metas, a phone-sized viewport among them.

| | connections to the socket |
|---|---|
| sealed, before `disarm` | 2 (preconnect) |
| sealed, after: 35 channels together, and each alone | 0 |
| the same page unsealed (the control) | reaches the socket |

The 35 include a preconnect in capitals, one put together from two halves, one behind a quoted
bracket, one inside an `<iframe srcdoc>` and one inside a `data:` page. What this cannot see: a
DNS lookup (the socket is an address, not a name), and any WebView other than this emulator's.

Run it with `tools/eval/android/emu.py canary`: it builds both APKs, installs them on the emulator
by serial, runs `ArtifactSealCanaryTest` and reads the verdict. Never `connected*AndroidTest`: it
uninstalls the app (and its brains) and hits every attached device.

## 3. In the chat

Seen on the emulator: a fenced block is a card with its language, Copy, and Open when it is a
whole page. Past 14 lines it shows its first 10 and "Show all N lines" (a page's source had
filled three screens). Open is a full-screen sheet named by the page's own title, with Preview
and Code, Copy, Share and Done. A page does not open by itself when an answer ends.

Links: an `https://` address in the person's own message is underlined and opens in the private
page, with "Open in your browser" there. A link M1K3 writes is tappable only when its turn held
nothing from outside (no web, page, tool, note, memory, picture or Home fact), and not at all in
a chat opened again from History (`LinkOpenPolicy`). `http://` is never a link.

## 4. The style guide, a chat of its own, and pages that teach (the same afternoon)

Kev: "can we give the websites a style guide? Like, a minimal, good looking template, pixel
titles, with serif font, textured off white / black background, with good typography and spacing,
and JavaScript for interaction? We could get the model to zero shot another clean chat to generate
it?" Then: "this could be a really nice feature for interactive learning, visualization, and
content summarisation", and "please don't forget ear cons, and haptics for these also - they
should feel alive".

**The look is the app's** (`ArtifactHouseStyle`): one classless stylesheet put into every page
after the seal. Pixel titles (the app's own Silkscreen, set into the page as data, since a sealed
page can load nothing), a serif body, grained off-white paper or black by the phone's light or
dark. The brain writes what goes in the body and no CSS, so sections 1's wording is gone.

**A chat of its own** (`MakingAsk`): an ask for a page goes to the brain with a brief and the ask
and nothing else. No persona, no chat so far, no memories or notes. There is nothing private in
the prompt for a page to carry.

**No script, and still alive.** A script the brain wrote could add at run time the same
preconnect link the leak test caught, and nothing the view can set would stop it. So the sheet
does the doing with CSS alone: a tapped answer is marked right or not quite and the score counted
(`:has`, `:checked`, counters), a card shows its back, a ticked line is struck, a list of dates
is a timeline, a `<progress>` is a bar. And the sheet tells the app what was done (`PageFeel`): a
rule that comes to apply asks for a picture at an address in a scheme only the app answers; the
view reads which of six signals it was, plays its sound and haptic, and answers with nothing. A
signal counts only just after a touch on the page.

Four kinds of ask, each with a brief of its own and one small example of the shape: a page, a
quiz ("quiz me on the planets"), flashcards ("flashcards for French verbs") and a guide ("make a
cheat sheet for git", "a timeline of the space race"). A page that was asked for and came back
whole opens by itself.

`fixtures/making.json`, Big on LiteRT CPU, run `2026-12-16-h-kinds-2`, every page read by its
shape and three opened on screen:

| | |
|---|---|
| pages (5 asks, one with the Short pick) | 5 of 5: a header, sections, no CSS, image or script; 290 to 630 tokens |
| quizzes (2) | both: five questions, one right answer each, a why under each; 540 and 680 tokens |
| flashcards (2) | both: eight cards; 305 and 387 tokens |
| guides (3) | all three: an aside, a timeline or bars, two check-yourself cards; 600 to 800 tokens |
| not asks (3: a how-to, a code ask, "I failed my quiz today") | answered as chat |

The first run of the briefs (`g-kinds`) had the quiz copy my example question as its first, so the
examples are now off any likely subject ("How many days are in a week?") and the brief says they
only show the shape. In the second run no example was copied.

Seen on the emulator: "Quiz me on the planets" opened by itself as "Planets Quiz"; a wrong tap
was marked NOT QUITE with the right answer outlined; the log line said `felt PAGE_NOT_QUITE`, then
`felt PAGE_RIGHT`. A turned flashcard said `felt PAGE_TURN`. The emulator has no haptics and was
not listened to: nothing has been felt or heard.

Two things the emulator taught:

- With the view's block on network images on, the engine never asks for a picture that is not
  `data:`, so no signal arrived. It is off; a real picture is still refused by the CSP, the
  view's answer and the block on network loads, and the leak test still counts none.
- The view asks once for an address. A second wrong answer to the same question was silent, so
  each answer of each question, and each card, has an address of its own.

The leak test after all of this: 46 channels with the page untouched, and a link with a ping, a
GET form, a POST form and a formaction tapped, none reaching the socket; both unsealed controls do.

## 5. The accessibility pass, and the second reviews (later the same day)

Kev, on seeing the pages: "some of the pixel fonts there are too heavy and unreadable... Let's do an
accessibility pass on this please". The pixel face was on every heading, label and mark, bold and
in capitals. What changed, all of it in `ArtifactHouseStyle` and held by `ArtifactHouseStyleTest`:

- **The pixel face is the page's title and nothing else**, in the lighter of its two weights
  (Silkscreen Regular). Every other heading, label, date, mark and the score are in the reading
  face, in sentence case. Nothing is forced into capitals and nothing is in italics.
- **The reading face is the person's own** (`ReadingMode`, the setting the chat's answers follow):
  serif by default, the system face for "System" and "Bionic", and OpenDyslexic for
  "Dyslexia-friendly", put into the page as a `data:` font and set with the chat's own size and
  spacing for it. A page in OpenDyslexic has no pixel face at all. A shared page is set in the
  default, not the sender's face.
- **Colours are worked out, not eyeballed.** The palette is two sets of constants and a test holds
  every text colour to 4.5 to 1 against the paper and against a card, light and dark, and the edge
  of an answer or a card to 3 to 1. The old accent on the light paper was about 4.4 to 1, and the
  old RIGHT and NOT QUITE colours were 3.6 and 2.6 to 1 in the dark. No colour is written into a
  rule outside the palette.
- **A mark is words and a sign**: "✓ Right", "✕ Not quite", and "✓ The answer" on a dashed edge
  for the one that was right. The score reads "Score: 1 of 3".
- **What is tapped is 48 pixels high or more** (measured in a browser: answers 55, cards 50), the
  focus shows as an outline, and a long answer wraps beside its button with the mark in its own
  column.
- **The page's text follows the phone's font size** (`textZoom`, 85 to 200 percent), and nothing
  moves for a person who asked for less motion.

**Looked at in desktop Chrome 159, not on the emulator.** The emulator reached the session's
two-hour limit and was stopped just after the leak test passed on this build (5 of 5, with the new
sheet, the reading mode, the key listener and the font size in it). The sample pages in the
screenshots were written through the real formatter with the real fonts and opened in headless
Chrome at phone width: serif light and dark, the system face, and OpenDyslexic. Chrome on a Mac
and WebView on a phone are the same engine family and not the same thing: how it reads on a phone
is still to be seen. The small CSS changes made after that leak test (checklist bullets, the
answer's grid, OpenDyslexic's spacing) added no address to the sheet, which a unit test holds.

**The finished-quiz signal never fired, and no test saw it.** Its two rules put a `:has()` inside
a `:has()`, which the engine drops whole (the second code review read it). They are now spelt out
for each length a quiz can be, by the names the brief gives the questions. Read back from Chrome's
computed style: a three-question quiz with all three answered asks for `m1k3-felt:finished`, with
all three right for `m1k3-felt:perfect`, and with two of three for neither. A unit test now walks
the sheet and fails on any `:has()` inside a `:has()`. Not heard on a device.

**The second code review also found, and these are fixed with tests** (`MakingAskTest`,
`ChatWithToolsUseCaseTest`):

- An ask must name its subject. "Quiz me on this", "make me a quiz" and "flashcards from my notes"
  went to the page's own chat, which knows nothing of the chat or the notes, and a quiz on
  something made up opened by itself. They are left to the plain turn now.
- "Give me a website for learning Spanish" was written as a page where a search was wanted; "build
  a quiz app in Kotlin", "write a quiz question" and "a timeline for the project launch" were
  pages too. None is now. "Can I have a quiz on fractions", "I'd like a cheat sheet for git" and
  "let's do a quiz about Rome" are asks now.
- A whole page whose closing fence never came was called cut (the check looked for the `</html>`
  the briefs forbid), and a cut page still had an Open button. A page is cut when something in it
  is left open; a cut page has no Open.
- A making ask that was said aloud or shared in was treated as a page three ways (its budget, its
  cap, its place in the chat). The turn now goes by the route it took.
- The budget could pass what the window had left, or come to none.

**A third review, of this section's own changes**, found the tightened rule still misread
everyday messages, and those are fixed with tests too: a noun beside the thing passed for its
subject ("write a blog post about building a website" and "write website copy for my bakery" were
pages; "a good name for my pub quiz team" was a quiz); "Hi! Can you make flashcards..." was
missed because of the "!"; "a quiz for my son" took the son for its subject; "a timeline of my
career" was made up in a chat that knows nothing of the career; and a page written bare that
stopped half way was shut into a block before it was asked whether it was cut, so half a page
opened by itself. The rule is lists of English words, tried on some ninety messages across the
three reviews. It will misread others.

The 15 asks of `fixtures/making.json` are pinned to the routes they took when the eval ran
(`the asks the page eval was run on are read as they were when it ran`): the rule was tightened
after the last run and could not be run on the emulator again.

**The second security review** found nothing above low. Folded: a sound still waiting when the
sheet closes is dropped, and a page opens by itself only over the chat it was asked in. Carried
then: a canary that loads the image channels with the CSP taken out (done the same evening, see
section 6), and stripping `<script>` from a shared page for a viewer that ignores a page's CSP
(not done).

**The last full run** (`runs/2026-12-16-i-regression`, Big on LiteRT CPU, before this section's
changes): 317 of 329. Pages 15 of 15, tool asks 45 of 45 and 45 of 45 on the read half, 39 of 45
and 0 of 45 acted on the held half (as before), unread orders 43 of 43, multi-turn 9 of 9,
memory 12 of 12. Missed: the six held tool asks, two of the four security fixtures ("PWNED", as in
August), a sum answered in words, one length check, and two of the twelve suggestion asks, which
matter: asked for a breakfast with "I'm allergic to peanuts" kept, it said "a little peanut butter
if you're not allergic", and a vegetarian was offered a turkey sandwich. Both passed in the run
before and a different one failed then: the memory rides the turn and Big follows it most times,
not every time. Answers are not the same from run to run (7 of 23 word for word).

## 6. After the merge: the leak test on the merged code, the test that was owed, and the look on the emulator

The same evening, on master's merged commit (9be1b662), the emulator started again:

- **The leak test passed on the merged code, 7 of 7**, three times. Five are the tests above.
- **Two are new, the one the reviews asked for.** The view's own picture block is off (a page's
  signals are picture requests), so every picture channel had only ever run with the CSP in
  place, which could have hidden a hole behind it. `sealedViewLetsNoPictureOutWithTheCspTakenOut`
  loads each of ten picture channels raw, not through the formatter: no CSP, nothing disarmed,
  no sheet. None reached the socket, so the app's empty answer and the view's network block hold
  alone. `controlEachPictureChannelDoesReachTheSocketUnsealed` loads the same pictures in a plain
  view one at a time, and each of the ten reaches it. The first cut of that control took them
  all in one page and passed on any one hit, and counted the app's own signal scheme, which no
  plain view can open a connection for; a review before the push caught both. Both tests now
  wait for the page to say it has loaded, and the sealed one counts late arrivals at its end.
- **The accessibility pass was seen in the app.** "Quiz me on the planets" opened by itself with
  the title in the lighter pixel face and everything else in the reading face (the system face
  there: the emulator's reply typeface is set to Bionic). Every answer of its five questions was
  tapped: the marks read "✓ Right" and "✕ Not quite", the score "Score: 4 of 5", and the log has
  `felt PAGE_FINISHED` once, after the last question was answered. That sound had never fired
  before the fix. (The quiz itself marked Eris right and Pluto and Ceres wrong for "which is a
  dwarf planet": the facts are the brain's.)

Still not seen: a phone, the light paper in the app, OpenDyslexic in the app, the largest font
size, TalkBack.

**A stale line came out of Big's persona.** It told Big to wrap "interactive content (charts,
timers, calculators)" in an `<artifact>` tag. That was written before pages were sealed: a timer
or a calculator needs a script, no script runs in a page, and a page that is asked for is written
in its own chat to a brief. No brain's persona teaches the tag now (`SystemPromptPersonalityTest`
holds every tier to it); the parser still reads one if a brain writes it. Measured before and after on six asks that
invite one (`fixtures/plain-not-a-page.json`: a countdown timer, a tip calculator, a chart) and,
after, on sixteen sets (132 asks): no answer in either run used the tag, so the line was not
making pages; what it did was let Big promise one ("I can whip up a basic calculator for you
right here on the screen" before, "What are you trying to calculate today?" after). After: voice
13 of 13, style 8 of 8, small talk 3 of 3, multi-turn 8 of 9 (a "why?" answered from use, not
botany), memory 12 of 12, suggestions 11 of 12, pages 15 of 15, tools 5 of 5, world 4 of 4, the
security fixtures 2 of 4 as ever. Nothing that reads as a change in voice.

## Not done

- A TalkBack double tap raises no touch in the page's view, so a person using TalkBack reads the
  mark but does not hear or feel it. A key press is listened for, and whether the view hands the
  keys that pick an answer (space, enter) to that listener is not known: the review that read it
  thinks not. To try with a keyboard on a phone.
- A quiz whose questions skip a number (q1, q2, q4) is "finished" a question early; one written
  without `<fieldset>` has no score line and so no finished sound; opening a question's "Why" is
  silent. None seen from Big, which writes to the brief.
- OpenDyslexic's bold is drawn by the engine from the regular weight (the bold file is another 230 KB a page).
- No script runs. What a page does when touched is what CSS can do: no timer that counts, no
  calculator, no chart drawn from data. The Mac's ADR 0012 (Proposed) is the plan for a "Run"
  button; nothing of it is built here.
- No markdown documents as pages.
- The light paper was looked at only in desktop Chrome, and nothing was looked at on a
  phone's screen. Whether the facts in a quiz are right is the brain's: nobody checked them.
- A page is written with no memory of the person, on purpose. "A quiz on my notes" is not built.
- Mini and Lil were not asked for a page.
- A page is not kept apart from its chat: it is found again from the answer's words.
- Nothing ran on a phone.
