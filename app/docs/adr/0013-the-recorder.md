# ADR 0013: The recorder keeps the sound, and M1K3 writes down what was said

**Status:** Proposed (Kev asked for the recorder; the shape below is my proposal, and two of its
choices are his to confirm: see "For Kev")
**Date:** 2026-12-09
**Since:** M1K3's ears (ADR 0016, 2026-12-31) write recordings down where they are on the phone; decisions 4 to 6 are
about the brain that does it where they are not: the ears need no brain, and write out of sight.

## Context

Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and everything
pushed into memory". Earlier that day: "another idea was to use Gemma for audio transcription".

What was measured that day, on Big's LiteRT file (Gemma 4 E2B):

- **It transcribes when asked to "transcribe".** Asked to "write down exactly what is said", it
  answered a spoken question instead of writing it down (Pixel 9a, GPU and CPU). With the word
  "transcribe" in the prompt it wrote the question down: 12 of 12 runs, three wordings, four
  synthetic clips, an emulator's CPU.
- **Its accuracy is middling, whatever the wording.** The same content words were dropped or
  swapped under all three prompts: "oat milk" became "milk", "in May" became "in a row", a name
  lost its capital. A 59 s clip came back in one call with the last two of thirty items wrong.
  Every clip was a synthetic voice in clean sound; no real voice has been tried.
- **Its speed is about half real time** on the Pixel (an 11 s clip in about 6 s).

So what M1K3 writes down is a useful draft and not a record.

## Decision

1. **The sound is kept, and it is the record.** Each recording is one WAV file. The transcript is
   M1K3's, shown as such, with the sound beside it to check against. This departs from ADR 0009's
   decision 23, where a sound given to Look and listen "goes to the brain and is dropped": that
   is a look, this is a recorder, opened and started by the person for the purpose of keeping.
2. **A recording begins only at its screen, with Record pressed there. It carries on out of
   sight only under a card.** *(Revised 2026-12-09; see "Revised" below.)* When M1K3 goes out of
   sight (Home, another app, the screen off) the recording carries on, and the phone shows a card
   that says M1K3 is recording, counts the time, and has Stop. The card is a foreground service
   of the microphone kind: Android gives the microphone to an app that is not in front only
   while one is up, so no card means no recording out of sight. With M1K3's notifications
   switched off the card could not be seen, so it is not started and the recording stops on
   leaving, as it first did; the stage says so. Swiping the card away is Stop, and so is swiping
   M1K3 out of the recent apps. Closing the recorder inside M1K3 (Leave, Back) stops the recording
   and keeps it: it never runs behind another of M1K3's screens. Nothing but the recorder's own
   screen starts a recording; the ways in from M1K3 Home and the chat open it waiting. Ten
   minutes at most.
3. **Recordings stay on the phone.** They live in the app's files that the phone's backup never
   takes. The transcripts are in the documents database, which is left out of backup too. The
   sound is not encrypted by M1K3 (the database is); it has the protection the phone gives every
   app's private files.
4. **The brain writes it down a window at a time** (thirty seconds, each cut moved to a pause),
   and each finished window is saved at once. A silent window is never sent: asked about
   silence, the brain invents a line.
5. **The recorder never loads or switches a brain.** It asks the app's brain as it is. One that
   cannot listen leaves the recording kept and says so; one that was never loaded fails the ask,
   and the recording says it could not be written down. Either way "Write it down" is there for
   later.
6. **It writes down only while its screen is in front.** The chat's Stop and a brain switch both
   cut an answer short without calling it a failure; they live on other screens, so a window can
   only be believed while the recorder's own screen is the one open. Leaving abandons the window
   under way and keeps the finished ones. A recording that ends because the person left is kept
   and waits for them: it is not written down behind their back. A window the brain was changed
   under is thrown away.
7. **What was said is filed in the documents library, once, whole**, as a document of its own
   kind (`TRANSCRIPT`), with the day and time as its title and at the head of its text.
   M1K3's retrieval then finds it as it finds any document, and names it under an answer. Filing
   reads back what it filed and fails if a word is missing: the library's usual chunker drops a
   short passage beside a long one, which would have lost the end of a long transcript.
8. **Nothing goes into Memories.** ADR 0012 keeps Memories to what the person asks M1K3 to
   remember, in their own words, with nothing distilled. A transcript is neither short nor a
   say-so, and its words are the brain's reading of the sound.
9. **Deleting a recording deletes what was written down from it**, transcript first. If the
   transcript will not go, the sound stays too.
10. **No network.** Nothing here reaches it (ADR 0006).

## What this does not do

- **It could not play the sentence an answer came from.** *(It can since 2026-12-31: "Hear it" under the answer. Each word's time is
  kept beside the recording when M1K3's ears wrote it down, and transcripts are cut by the sentence so that a question finds them:
  `docs/evals/2026-12-31-recordings`.)*
- **It will not find a recording by when it was made.** Retrieval reads passages; the day is at
  the head of the first passage only. "What did I record on Tuesday" is not answered.
- **A transcript is whatever was said near the phone**, by anyone, a video included. Once filed
  it reaches M1K3's prompt as any imported document does, with the same standing: words that try
  to steer the brain are not told apart from yours. The tools a turn offers, and the rule that
  only an offered tool runs (ADR 0009), are what stand in the way; nothing here adds to them.
- **There is no "delete all recordings"**, and no limit on how many are kept beyond the phone's
  room (a recording is refused when the phone has under about 58 MB free).
- **Retrieval may quote a mistake as your document.** About one content word in ten was wrong in
  the clips tried. The line under an answer says "From your documents", not "M1K3 misheard".
- **It does not tell speakers apart**, and it has not been tried on two people talking.
- **It does not write down out of sight.** A recording that ended while the person was away
  is written down when they are back at the recorder (decision 6 is unchanged).
- **It does not stop for voice mode.** A recording carrying on under its card while voice mode
  is opened has not been tried; the two would share the microphone.
- **It does not tell the idle clock it is working.** A brain put to sleep between two windows
  wakes for the next one; that costs a load, not a wrong answer.

## For Kev

- **"Pushed into memory" was read as the documents library**, for decision 8's reason. If you
  meant Memories, that is a different design (and ADR 0012 would need to change first).
- **Keeping the sound** is decision 1. The other way is to drop it once it is written down, as a
  look does: smaller, and nothing audible left on the phone, but then nothing to check the
  transcript against.
- **Other people's voices.** A recorder records whoever is in the room. The screen says "Record
  other people only when they know and agree", and does nothing more.

## Consequences

- A new document kind, `TRANSCRIPT`. It is not offered when a note is pasted in by hand.
- The Documents screen lists transcripts with everything else, and can delete one; the recording
  then shows as not written down, and can be written down again.
- A new folder in the app's no-backup files, `recordings`.

## What the reviews changed (2026-12-09)

A challenge of the first design, then a quality read and a security read of the code, each by a
reader who had not written it. The first cut of the code broke decision 6 (a recording stopped by
leaving was written down with nobody there) and could lose the end of a long transcript to the
library's chunker; both are fixed and tested. A quick Back after Record could leave the
microphone running, because the stop was reset as the recording began: the stop is now the
recorder's to hold. The security read found no way for another app to start a recording, no
transcript text in any log, and no file of the recorder's inside the phone's backup.

## Revised: recording carries on out of sight (2026-12-09)

Kev, with the first build on his Pixel: "It does cancel when recording and M1K3 moved to the
background"; asked whether carrying on was what he meant, "Yes pal, background recording is what
I meant". Decision 2 above is rewritten for it. What changed: a foreground service with a card (`RecorderService`), three ways of leaving
where there was one (`Recorder.left`, `closed`, `letGo`), and a recording that ended with nobody
at the screen is written down on their return instead of waiting in the list (so is writing that
leaving cut short). What did not: a recording still starts only from the recorder's screen,
nothing is written down out of sight, and no other app can start the service (it is not exported;
`MicrophoneEntriesTest` pins that). Other things can STOP a recording, and that is accepted: an
app with notification access or a paired watch can press the card's Stop, and any app that
brings M1K3 forward on another of its screens closes the recorder. Stopping keeps the recording
and takes nothing.

A pre-push read of the first cut found the rule "no card, no recording out of sight" broken
three ways, all fixed: Android 14 lets a person swipe any card away, and the microphone ran on
(swiping it is now Stop); the card's own kind could be switched off with the service still
starting (now checked); and nothing ever asked for the notifications permission, so on a fresh
install there would be no card and the recording would stop on leaving with no word why (Record
now asks for it with the microphone, and the stage says "Notifications are off, so this stops if
you leave" when it has none). It also found that Record then Home at once stopped the recording
(the card counts from when it is asked for: `CardHold`), that swiping M1K3 out of the recent
apps left a recording running behind whatever opened next (now Stop), and that a refused card
could end the app (the service is started plainly and then put in the foreground). The same day the stage gained voice mode's Life backdrop, and M1K3 Home's dash and
the chat's bar gained a button that opens the recorder waiting (`LaunchShortcut.RECORD`, which
opens no microphone).

Walked on the emulator (Android 16, a silent microphone): Record, Home, the file still growing
under the card eight seconds on; Stop on the card kept it and took the card down; the return
wrote it down; Leave inside M1K3 ended a recording. Not tried: a real phone, the screen off for
minutes, a call or voice mode arriving mid-recording, notifications switched off, the card swiped
away, M1K3 swiped out of the recent apps.

## Not verified

The microphone ran on an emulator with no sound (a recording was kept, and M1K3 said it heard
nothing in it). Writing down ran on the emulator's CPU from two synthetic clips placed on the
shelf by hand. Nothing has run on a phone, and no real voice has been through it.
