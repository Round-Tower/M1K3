# Who writes the Home Screen face's line (2026-12-28)

The face widget says one short line when it is tapped. The first plan was to have Apple's on-device model
write it, asked straight from the widget extension (that call works: on an iPhone 17 Pro, iOS 27.2, it
answered in 0.4 to 1.1 s with no app launch). Before wiring it in, five wordings were sampled on Apple's
model on a Mac (macOS 27.2), 288 calls, each a new session, read by hand. The lines were not good enough to
show unread, so the widget says lines we wrote (`FaceWidgetLine`).

| Wording | Asked | What came back |
|---|---|---|
| 1. "one short line, eight words at most: warm, dry, a little cheeky" | 48 | 48 of 48 repeated the adjectives back ("Warm, dry, a little cheeky."), in all five languages |
| 2. "you are fond of them and you tease them gently" | 32 | 18 of 32 cloying ("Another tap, darling. I adore you."); 1 refused by Apple's safety filter |
| 3. "the way a fond, dry-witted friend would", temperature 1.0 and 1.4 | 32 | the best of the five, about half usable; the rest odd or sour ("Coffee stains my bottom lip.", French "Je suis inutilisable."), 5 asked a question though told not to |
| 4. "talk about the tap, the time of day, or being a face on a screen" | 80 | 15 of 32 English lines invented a clock time ("Another tap at 3:15."); 3 refused by the safety filter |
| 5. reword one of our own lines in your own words | 96 | 12 of 48 English lines came back word for word; others answered the line instead of rewording it ("Evening. Tell me about your day." became "My day was good."); 1 refused |

Other languages (German, French, Spanish, Brazilian Portuguese) were weaker than English under every wording.
Every call took 0.5 to 1.0 s after the first.

**Why it matters more here than in chat.** In chat a weak line sits among others and the person asked for
it. On the Home Screen the line is the whole of what the face says, nobody reads it first, and a refusal
or an invented time has nowhere to hide.

**What was not tried.** A larger brain (Lil cannot run in a widget extension, and iOS refuses GPU work to an
app in the background; a tap that wakes the app did get GPU work through on the same phone, which is
the door a later version could use). Guided generation. Any wording after these five. Scoring by anyone
but the author, on a Mac rather than a phone.

**If this is reopened:** the bar is a blind read of at least 100 lines per language with no invented facts,
no refusals shown, and nothing a stranger would find odd on their Home Screen.
