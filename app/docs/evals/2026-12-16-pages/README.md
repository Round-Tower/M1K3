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

Run it with `scratch/canary`-style steps: `adb -s <emulator> install -r` both APKs and
`am instrument -e class app.m1k3.ai.assistant.ui.ArtifactSealCanaryTest`. Never
`connected*AndroidTest`: it uninstalls the app (and its brains) and hits every attached device.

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

## Not done

- No script runs. What a page does when touched is what CSS can do: no timer that counts, no
  calculator, no chart drawn from data. The Mac's ADR 0012 (Proposed) is the plan for a "Run"
  button; nothing of it is built here.
- No markdown documents as pages.
- The light paper was not looked at (the emulator's app is dark), and nothing was looked at on a
  phone's screen. Whether the facts in a quiz are right is the brain's: nobody checked them.
- A page is written with no memory of the person, on purpose. "A quiz on my notes" is not built.
- Mini and Lil were not asked for a page.
- A page is not kept apart from its chat: it is found again from the answer's words.
- Nothing ran on a phone.
