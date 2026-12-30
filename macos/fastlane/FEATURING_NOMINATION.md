# App Store featuring nomination: M1K3 2.0 (paste-ready)

Submit in **App Store Connect → M1K3 → Featuring → Nominations → +**. Apple asks for at least three weeks'
notice and reads the widest slots up to three months ahead, so send it once 2.0 has a likely week. It does not
need the build. A submitted nomination can still be edited, except its type and its apps.

**2.0 is aimed at Tuesday 19 January 2027** (Kev, 2026-12-29). A draft with the text below is in App Store Connect
(43b49073-a881-4924-8a50-0da16142e468): 19 January to 16 February, the Ramadan event attached. Apple's three weeks
end on 29 December, and it was sent that day (state SUBMITTED, read back).

The 1.1 launch nomination this file held is in git (`git log -- macos/fastlane/FEATURING_NOMINATION.md`). Whether
it was ever sent is not recorded: look under Submitted first, and leave it alone if it is there.

**Nomination name** (60; this is 55)
> M1K3 2.0: a local AI you can talk to, on Mac and iPhone

**Type** → **App Enhancements** (cannot be changed after it is sent)

**Description** (1,000; this is 992)
> M1K3 is a private AI assistant for Mac, iPhone and iPad. It runs on the device and works offline. Ask out loud and it answers in a natural voice. Ask your own PDFs and notes. Online, it can look things up, and it shows its sources.
>
> 2.0 is about honesty and speed. On the Mac, Lil, the mid-size brain, now checks that a web page holds the answer before it replies, and says so when it can't find one. Follow-up questions keep their context there, and many answers start sooner. On iPhone and iPad, every memory it keeps is in one list you can read. Everywhere, each brain is named by its model.
>
> Its face is a wireframe fox. Turn it with a finger; leave it and it sits, then lies down.
>
> Built with SwiftUI, Liquid Glass, Foundation Models, App Intents and MLX. An iPhone can borrow a Mac's bigger brain over Wi-Fi, encrypted.
>
> No account. Privacy label: Data Not Collected. Web search is on by default; one switch turns it off. Private Cloud Compute is off until you pick it.
>
> Priority: high.

**Publish date** → **Range**: the week 2.0 is likely out, to four weeks after it.

**Related apps** → M1K3 (6780230835) only.

**Platforms** → macOS, iOS (iPhone), iOS (iPad). Not visionOS: there is no visionOS build.

**Countries or regions** and **Localizations** → leave what is filled in.

**In-App Events** → attach the approved ones that fall in the range: `ramadan-eid-2027` (8 Feb to 11 Mar) and
`st-patricks-2027` (14 to 17 Mar). Add `lunar-new-year-2027` (5 to 7 Feb) once it is approved. Leave out any that
ends before 2.0 is out.

**Supplemental materials** (5 at most)
1. https://apps.apple.com/app/id6780230835
2. https://m1k3.app
3. https://m1k3.app/brains
4. https://testflight.apple.com/join/Fxp2F5Je
5. https://github.com/Round-Tower/M1K3

**Helpful details** (500; this is 489)
> Built by one dyslexic developer, Kevin Murphy, in Ardmore, Ireland. Accessibility is part of the design: VoiceOver, Voice Control, reading modes in the chat, answers you can hear, and Reduce Motion respected. The app is in English, and most of it in German, French, Spanish and Brazilian Portuguese. It wears seasonal looks, such as Ramadan, St Patrick's Day and Nowruz. The source is published, so the privacy claims can be checked. Video or a walkthrough on request: hello@round-tower.ie

## Before it is sent

- Every 2.0 line above is on master and not yet on the stores. If one is pulled from 2.0, take its line out.
- "Many answers start sooner" is the quick pick (#1011): in our runs it took about a quarter of questions, and those
  began about three seconds sooner. Don't put a number on all answers.
- The page check (#1024), the follow-ups (#1017) and the quicker start (#1011) are on the Mac only, so the text says
  "On the Mac". The page check is Lil's alone. If one reaches the iPhone before 2.0, say so.

## Not claimed (keep it that way)

No download numbers. No "open source" (FSL-1.1: say the source is published). No "no cloud" and no "never leaves":
web search is on by default and Private Cloud Compute is an opt-in brain. No companion, friend or pet.

<!--
Signed: Kev + claude-fable-5.1, 2026-09-15, Confidence 0.85
Format: MurphySig v0.4 (https://murphysig.dev/spec)
Prior: cartogram/CartogramMac/fastlane/FEATURING_NOMINATION.md and
  dyslexia-ai/ios/marketing/press/apple-featuring-2026-09.md (the shape).
Context: fields and caps read off Apple's nominations template
  (developer.apple.com/help/app-store-connect/reference/nominations-template);
  "in-app events are iPhone and iPad only" is the form's own note. Every
  framework named is in the 1.0 tree; the privacy label state was clicked
  by Kev on 2026-09-15. Kev pastes and submits — the form is his click.
Review: Kev + claude-opus-5.5, 2026-10-11 — Mac App Store live: CTAs and install copy switch from TestFlight.
  The store listing leads the supplemental links; TestFlight stays as the iPhone & iPad beta;
  /install dropped to keep the five-URL cap. Confidence 0.85
Review: Kev + claude-opus-5-5, 2026-10-14 — truth pass for 1.1: "AI companion" → the store's "local,
  offline AI agent"; "no network path" and "no cloud" go (web search is on by default, Private Cloud
  Compute is an opt-in brain) in the store copy's own terms; the event is Halloween in the Lair (Waking
  Up never shipped); the iPhone and iPad debut is the launch. Caps re-counted. Confidence 0.8
Review: Kev + claude-opus-5.5, 2026-10-29 — the screensaver is parked for 1.3.0, so the nomination no longer lists it.
Confidence unchanged.
Review: Kev + claude-opus-5.6, 2026-12-28 — rewritten for 2.0 as App Enhancements (the 1.1 App Launch text is in git).
  Fields, caps and the three weeks' notice re-read on Apple's page today. Confidence 0.75: each claim was checked
  against its merged PR, not against a 2.0 build.
Review: Kev + claude-opus-5-6, 2026-12-29 — the date, and the draft made over the API (`POST /v1/nominations`,
  `submitted: false`), so this form is no longer paste-only. Confidence 0.8.
-->
