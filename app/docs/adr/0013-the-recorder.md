# ADR 0013: The recorder keeps the sound, and M1K3 writes down what was said

**Status:** Proposed (Kev asked for the recorder; the shape below is my proposal, and two of its
choices are his to confirm: see "For Kev")
**Date:** 2026-12-09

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
2. **It records only while its screen is open and Record has been pressed.** No service, nothing
   in the background, nothing with the screen off. Leaving the screen stops the recording and
   keeps it. Ten minutes at most.
3. **Recordings stay on the phone.** They live in the app's files that the phone's backup never
   takes. The transcripts are in the documents database, which is left out of backup too. The
   sound is not encrypted by M1K3 (the database is); it has the protection the phone gives every
   app's private files.
4. **The brain writes it down a window at a time** (thirty seconds, each cut moved to a pause),
   and each finished window is saved at once. A silent window is never sent: asked about
   silence, the brain invents a line.
5. **The recorder never loads or switches a brain.** It asks the app's brain as it is. One that
   cannot listen, or is not loaded, leaves the recording kept and unwritten until the person
   presses "Write it down".
6. **It writes down only while its screen is in front.** The chat's Stop and a brain switch both
   cut an answer short without calling it a failure; they live on other screens, so a window can
   only be believed while the recorder's own screen is the one open. Leaving abandons the window
   under way and keeps the finished ones. A window the brain was changed under is thrown away.
7. **What was said is filed in the documents library, once, whole**, as a document of its own
   kind (`TRANSCRIPT`), with the day and time as its title and first line. M1K3's retrieval then
   finds it as it finds any document, and names it under an answer.
8. **Nothing goes into Memories.** ADR 0012 keeps Memories to what the person asks M1K3 to
   remember, in their own words, with nothing distilled. A transcript is neither short nor a
   say-so, and its words are the brain's reading of the sound.
9. **Deleting a recording deletes what was written down from it**, transcript first.
10. **No network.** Nothing here reaches it (ADR 0006).

## What this does not do

- **It will not find a recording by when it was made.** Retrieval reads passages; the title line
  is in the first passage only. "What did I record on Tuesday" is not answered.
- **Retrieval may quote a mistake as your document.** About one content word in ten was wrong in
  the clips tried. The line under an answer says "From your documents", not "M1K3 misheard".
- **It does not tell speakers apart**, and it has not been tried on two people talking.
- **It does not record with the screen off**, or while another app is in front.
- **It does not tell the idle clock it is working.** A brain put to sleep between two windows
  wakes for the next one; that costs a load, not a wrong answer.

## For Kev

- **"Pushed into memory" was read as the documents library**, for decision 8's reason. If you
  meant Memories, that is a different design (and ADR 0012 would need to change first).
- **Keeping the sound** is decision 1. The other way is to drop it once it is written down, as a
  look does: smaller, and nothing audible left on the phone, but then nothing to check the
  transcript against.
- **Other people's voices.** A recorder records whoever is in the room. Nothing here asks them.

## Consequences

- A new document kind, `TRANSCRIPT`. It is not offered when a note is pasted in by hand.
- The Documents screen lists transcripts with everything else, and can delete one; the recording
  then shows as not written down, and can be written down again.
- A new folder in the app's no-backup files, `recordings`.

## Not verified

The microphone ran on an emulator with no sound (a recording was kept, and M1K3 said it heard
nothing in it). Writing down ran on the emulator's CPU from two synthetic clips placed on the
shelf by hand. Nothing has run on a phone, and no real voice has been through it.
