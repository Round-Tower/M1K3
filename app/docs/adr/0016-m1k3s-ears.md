# ADR 0016: M1K3's ears are a small recogniser of its own

**Status:** Proposed (Kev asked for tinyasr in the recorder and voice mode; the shape is mine)
**Date:** 2026-12-31

## Context

Kev, 2026-12-31: "I'd love to get TinyASR running on device for our recording feature, and for speech rec."

A recording was written down by Big, the only brain that hears (ADR 0013): about five minutes for ten, with words dropped,
and nothing at all with Mini or Lil in. Voice mode and dictation used the phone's recogniser, which on some phones may use
the network (`SpeechWhere`). [What was measured](../evals/2026-12-31-ears/README.md): tinyasr writes ten minutes down in
14 seconds on a Pixel 9a, and is level with the Pixel's own recogniser on Irish voices.

## Decision

1. **M1K3's ears are a download of their own**, 34 MB, offered in first run beside the voice, in Settings > Voice and at the foot of the recorder's list.
   Pinned to a commit with a size and a SHA-256, through the one downloader, after a yes (ADR 0006): no new network caller.
2. **The recorder uses them first, whichever brain is in**, and a brain that can hear if they are not here or fail. ADR
   0013's decision 5 (a brain that cannot listen leaves the recording unwritten) now holds only without the ears.
3. **Voice mode and dictation use them too once they are here.** On accuracy that is a draw. What decides it: the sound can
   never leave the phone, the words come punctuated, and one download covers both. The phone's recogniser listens when the
   ears are missing, do not know the phone's first language, failed, or fell behind a speaker. Which one listens is chosen as each listen begins (`ChoosingSttEngine`).
4. **One language a listen, the phone's first.** The library never guesses. A phone in any other language keeps its own
   recogniser.
5. **English, Spanish, Italian and Portuguese**, one file. The en-ru-uk file heard Irish English a little better (14.7%
   of words wrong against 15.9% over 450 clips); the languages were judged worth it. `EarPack` is where to change it.
6. **The library is committed as built** (0.9 MB for a phone), with its source vendored beside it. Neither Gradle nor CI
   needs Rust. `tools/ear/build.sh` makes it again; `EarLibraryTest` fails when source and library part company.
7. **Everything native runs on one thread of its own**, pinned to the fastest cores, and the models are let go a minute
   after the last use.

8. **The ears write down out of sight** (`Listener.worksUnseen`; Kev, 2026-12-31: "let's do those follow ups"). ADR 0013's
   decision 6 was for the brain's sake: the chat's Stop and a brain switch cut its answer short and call it a success. Nothing
   does that to the ears. So a recording that ends with nobody there is written down then, and leaving no longer stops the
   writing. The recorder's card stays up and says so, with the processor held awake for three minutes past the recording at most. Writing down
   an older recording gets the same card, as one of Android's short services. If the ears fail
   out of sight, the rest waits for the person: a brain is never put in their place unseen. A live listen comes first: a recording is
   written in the gaps of a conversation, never over it.

## What this does not do

- **It does not tell speakers apart**, find paragraphs (tinyasr has a small file for that, not fetched), or pick a language.
- **It cannot be stopped by a crash guard.** The library is built to abort on a bug of its own, which would end the app. It
  refuses a damaged file rather than crashing, and the files are hashed first.
- **It is two weeks old**, by one author with Telegram behind it. That is why the source is vendored.

## Signed

Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.75. The app's own classes wrote down recorded speech on
Kev's Pixel 9a (`EarOnDeviceTest`). Kev then spoke to it there, 2026-12-31:
"worked very well over music and chat".
