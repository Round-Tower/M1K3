# ADR 0011: M1K3 as the phone's assistant app

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file).
Status: accepted for the entry and the offer; the wake word is reviewed here and not built.
Confidence: 0.7. Walked on the `m1k3_dev` emulator (Android 16) and installed on the Pixel 9a the
same evening; what the Pixel's own triggers do with it is Kev's to see (`macos/docs/QA_2_0.md`).

## Context

Kev, 2026-12-07: "we need the open to make M1K3 the default assistant on device - a prompt, a
nice modal with steps, and an open settings directly onto the default assistant selector - and
review what's needed to tie into these features - push to talk would be awesome, raise on voice
command".

## What Android allows

Read off the emulator, not from memory:

- **An app cannot ask for the assistant role.** The home role has a request sheet; this one has
  none. The person picks it under Settings, "Default digital assistant app".
- **The nearest page an app can open** is `Settings.ACTION_VOICE_INPUT_SETTINGS`: the assistant
  page, with "Default digital assistant app" as its first row. One tap short of the picker.
- **To be offered in that picker an app needs an exported activity for
  `android.intent.action.ASSIST`** (or a voice interaction service). With the activity private,
  the role controller logged "Package does not qualify for the role" and the picker listed only
  None and Google; exported, M1K3 was listed and could be chosen.
- **Choosing a non-system assistant shows Android's warning**: "The assistant will be able to
  read information about apps in use on your system, including information visible on your
  screen or accessible within the apps."
- **The trigger hands over one event.** The assist key started the entry once; there is no
  press-and-release to follow, so a true hold-to-talk is not on offer.

## Decision

1. **One entry, `.AssistEntry`**, an alias of `MainActivity` for the assist action. It is
   exported, because Android requires it, and held behind
   `android.permission.BIND_VOICE_INTERACTION`, which only the system has. On the emulator the
   system's assist key opened it and a start from adb's shell was refused ("Permission Denial
   ... requires android.permission.BIND_VOICE_INTERACTION"). The standing rule is unchanged: no
   way in that another app can start opens the microphone (`MicrophoneEntriesTest`). What that
   does not cover, and no assistant can: an app that makes the SYSTEM fire its assist trigger
   (Android offers apps a call for it, and an accessibility service the person has switched on
   can press keys) gets whatever the chosen assistant does. That is the platform's path, the
   same for every assistant, and it shows M1K3's voice screen in front when it happens.
2. **It opens voice mode, listening** (`LaunchShortcut.ASSIST_ENTRY` is Talk). That is the "push
   to talk": call the assistant, talk, and the voice loop hears the end of the turn.
3. **M1K3 takes nothing the trigger hands over.** No voice interaction service, so no screen
   text and no screenshot can reach it, and the launch's extras are not read. Taking either
   would be a new sense, which is Kev's ruling under ADR 0009 and is not asked for here.
4. **The offer** (`AssistantOffer`): a card on an empty chat, after the home's offer has had its
   turn and never on the day that one was answered; a sheet with three steps in the phone's own
   words; a button that opens the assistant page; and a row in Settings that is always there.
   The cadence is the home offer's: from the second visit, a week after a no, three noes in
   all, where a no is "Not now" or the steps closed without M1K3 being chosen. The sheet says
   what Android's warning means for M1K3: it takes nothing from the screen. Both offers wear
   one card in M1K3's own dress (Kev, of the first cut: "the styling needs to be more onbrand",
   then "no avatar please").

## Considered and not built

- **A voice interaction service.** It is the fuller integration (an overlay in place of a
  screen, the lock screen, and it is what the system's own wake word hangs off). It is also the
  thing that receives the screen. Not needed for the entry, so not built.
- **A headset's button.** It arrives as a different action from a different sender, which the
  permission above would refuse, and there was no headset to try it with. Not claimed.

## "Raise on voice command": reviewed, not built

- **The phone's own low-power wake word** (the kind "Hey Google" uses) runs through APIs that,
  as far as is known here, only system apps may use. That was not checked against the current
  platform documentation in this pass, so it is recorded as likely, not settled.
- **The route open to an installed app** is its own listener: a small wake-word model in a
  foreground service with the microphone type. Its costs are a standing notification, the
  green microphone indicator lit for as long as it listens, a battery cost nobody has measured,
  and a model for the phrase.
- **It ships nothing before numbers**, as realtime vision did (#768): battery per idle hour,
  false wakes per hour of ordinary noise, and misses, each against a bar set first.

## Not measured, not seen

- Kev, the same evening, on the Pixel: "Gemini still seems to load on long press of home too".
  Not diagnosed: the phone was off the cable. A Pixel's long-press of Home has its own switch,
  apart from the assistant choice, so it may never have been the assistant's to answer; or
  M1K3 was not yet the role's holder. To be read off the phone.
- The Pixel's own triggers (hold power, the corner swipe) with M1K3 chosen; another maker's
  settings pages; a call from the lock screen; a call while another app holds the microphone.
- Whether the picker's listing survives an update of the app (the role was held across two
  reinstalls on the emulator).
