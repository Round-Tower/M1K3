# ADR-0009: M1K3 Home, the launcher, and its senses

**Status:** PROPOSED (Kev decides)
**Date:** 2026-12-06
**Deciders:** Kev Murphy + Claude

MurphySig: kevin+claude-opus-5.5 / confidence 0.75 / 2026-12-06
Context: Kev, 2026-12-06: "we want to add Launcher support - with a minimalist UI, app selector, chat,
activity summary, overall device and user intelligence ... deeply integrate M1K3 into my Android device
for Christmas". He picked the one-field layout, the usage, notifications and calendar senses, and "load
on ask, sleep idle" for the brain. A challenger pass reshaped the first plan (the separate process, no
chat on the home, the offered-tools rule).

---

## Decision

1. **M1K3 Home is its own activity in its own process (`:home`).** It answers MAIN/HOME, runs with no
   Koin, no database and no brain, and has its own task. Android can reclaim the brain (in the main
   process) without killing the home, and the home draws at once after any kill. The app's
   MainActivity is unchanged as the app.
2. **One field.** Typing lists apps (exact, prefix, word start, initials) and an Ask row; Enter takes
   the top row, so what it does is on screen first. An ask opens the app's own chat through a
   non-exported alias (`.HomeAsk`). There is no second chat on the home: two chats on one brain wipe
   each other on a brain switch and stop each other's answers.
3. **The brain sleeps.** It loads when asked, stays warm ten minutes after a turn, and is freed under
   the engine's own locks (`LlamaCppEngine.sleep`); the next turn wakes it. Only llama.cpp sleeps today.
4. **Senses, consent first** (the Mac's `macos/docs/CONTEXT_TOOLS_PLAN.md` rule). Screen time,
   notifications and calendar are each off until switched on in M1K3; only then is the system asked.
   They are summaries (minutes, counts and app names, the next event's title and time), held in
   memory, never saved, never sent. The phone's vitals need no permission and are always shown.
5. **Facts per turn.** An ask from home carries the vitals and the senses that are on (`TurnFacts`) as
   context for that one turn, ahead of the question and never inside it. The web query is built from
   the question and the saved user messages only, so it never holds them; nor does the saved chat.
   The answer is saved like any answer.
6. **Only offered tools run.** Any tool the model names that the turn did not offer is dropped, on
   every path. A model holding private context could otherwise write a `web_search` call with it, and
   did not need web search switched on to do so.
7. **No new network.** ADR-0006 holds: nothing here calls out.

### Added in the second pass (2026-12-06, also PROPOSED)

8. **The home may wear what M1K3 wears.** It reads M1K3's settings file (another process's
   preferences) by hand, read-only, for the face and the sound and haptic switches. The 3D fox is
   built only while the home is on screen, and passes the same memory bar as in chat.
9. **A backdrop is a choice of three:** Conway's Life, the phone's wallpaper (live ones included,
   so another app's wallpaper can run behind M1K3), or black. The wallpaper is asked of the system
   only while it is the pick.
10. **Notifications are sorted, still unread.** People, events, updates and quiet ones, from the
    category, the conversation flag and the channel's importance. Decision 4's "never their words"
    stands.
11. **A fourth sense, Place.** Approximate location only (`ACCESS_COARSE_LOCATION`), one reading
    per return to the home, used on the spot. What is kept: a name Kev types for a place with its
    position to two decimal places, and counts of which apps were opened from home at each NAMED
    place and time of day. Nothing is counted under an unnamed spot: its id would be its map
    square, a trail of where the phone had been. A prompt gets the place's name and never
    coordinates. Forgetting a name deletes its counts.
12. **The home keeps habits.** Launch counts by named place and time of day live in `m1k3_home`,
    out of backups. Everywhere else, and with Place off, there is one place, "anywhere". They rank
    a "usually" row and nothing else.
13. **Wellbeing encourages and never scolds.** A lighter day than yesterday is said; a heavier one
    is not.
14. **A new home starts with four apps** (Kev, 2026-12-06): the phone's own Phone, Messages, Email
    and Settings, pinned once after anything already pinned. The row holds five. What is unpinned
    stays unpinned.
15. **Behind the phone's wallpaper the home wears the phone's colours** (Kev, 2026-12-06:
    "support Material 3 colours ... doesn't quite blend"): the Material You dark scheme Android
    draws from the wallpaper (Android 12+), for the clock, cards, field, chips, panels and themed
    icons; the fox drops its tube there. Behind Life or black the home keeps M1K3's own ink.

### Added in the third pass (2026-12-06, also PROPOSED)

16. **Two senses that look around, only when asked** (Kev, 2026-12-06: "buttons for Location based
    context / intellegence, BLE intellegence, local network intellegence"). *Nearby* counts the
    Bluetooth devices in range; *Network* says how the phone is connected and counts what answers
    on the local network. Each is a switch like the other senses, and each looks for about four
    seconds while its panel is open, never in the background. What a look finds is held in
    memory, shown in its panel, and rides an ask for ten minutes; nothing is written down.
17. **Counted, never listed.** A device that is not the user's own has no name anywhere: its
    name is not read from the scan, and no thing on the network is named on screen or in an ask's
    facts. Paired devices are named in the panel only; an ask carries counts. The Bluetooth scan
    is declared "never for location", so the system strips location beacons before M1K3 sees them.
18. **Decision 7 is narrowed, not dropped.** The Network look sends discovery questions (mDNS,
    a fixed list of service types, through the system's own resolver) on the local network: the
    first traffic the home itself causes. It leaves the phone but not the network, it happens
    only behind its own switch and only on Wi-Fi or a cable, and nothing here calls out to the
    internet. ADR-0006's rule (user-initiated network only) holds; its list of what does so grows by one.
19. **With the keyboard up, the home folds** to its clock, apps and field, typed into or not, so
    the field is never behind the keys.
20. **One blur, in one place:** what is behind the app list and the panels softens as they come
    over it (the wallpaper through the window's blur-behind, Life in the layout). Where the phone
    cannot blur (below Android 12, battery saver, blurs switched off) the list stays near solid.
21. **The lock screen gets M1K3 Life, a live wallpaper,** and nothing else yet. Conway's Life from
    M1K3's face, set through the system's own preview for the lock screen, the home or both. It
    reads nothing, so a locked phone shows nothing of its owner's. Asking M1K3 from a locked phone
    is not built: see "Not decided here".

### Added in the fourth pass (2026-12-06, also PROPOSED)

22. **A face in view rests; it never freezes** (Kev, 2026-12-06: "sometimes the avatar stops /
    hangs on the Launcher"). The first plan held the face still six seconds after a return or a
    touch, to save power; a fox stopped mid-step read as a fault. Now it is lively for those six
    seconds, then keeps moving gently (the fox drawn about thirty times a second), and holds
    still only under a panel or the app list, when the home is not in front, or at rest in
    battery saver.
23. **M1K3 looks and listens on the phone** (Kev, 2026-12-06: "I think we do need Vision on
    device"). Big only (Gemma 4 E2B), through its projector: a second file of about 986 MB that
    the person downloads from the Look panel, never fetched unasked. One picture or one sound
    clip is one turn that stands alone: no history, no tools and no web reach the model with
    it. The picture or sound goes to the brain and is dropped; the chat shows and saves words
    only ("[picture] …" and what M1K3 said). The camera and the microphone are asked for when
    their button is pressed, not before.
24. **The dash carries M1K3's own two buttons,** an eye (Look) and a gear (Settings), at the end
    of the look-around row. Both open M1K3's app; the home itself still holds no brain.

Added in the fifth pass (2026-12-06, from Kev's first evening with Look on the Pixel):

25. **The projector download is WorkManager work under a foreground service** (Kev: "download
    needs to survive being background with work manager - it failed for me trying to use
    vision"). It carries on when M1K3 is left or the screen locks, shows its progress as a
    notification, takes a cut connection up again from where it stopped by itself, and waits
    for the network when there is none. The Look panel's Download button is still its only
    starter (ADR 0006).
26. **The app list has a search, suggestions and a plain letter rail** (Kev: "the menu also needs
    a text search, or easy jumping to a letter - perhaps a suggestions too - depending on usage /
    recently open"). The search matches as the home's field does. Up to four suggestions: the two
    apps opened last from home within a day, then the most used, leaving out what the home
    already shows. For that the home keeps when each app was last opened, beside its launch
    counts, in its own prefs file, which Android's backup and device transfer leave out.

## Consequences

- Two processes of one app: home state lives in its own preferences file (`m1k3_home`), never shared
  with the app's (SharedPreferences is not safe across processes).
- The pulse is templates (`DayPulse`), not a model: instant and free, and plainer than a written summary.
- New permissions: `PACKAGE_USAGE_STATS` (special access), `READ_CALENDAR`, `REQUEST_DELETE_PACKAGES`,
  and a notification listener service. `<queries>` for launcher apps; no `QUERY_ALL_PACKAGES`.
- Second pass: one more permission (`ACCESS_COARSE_LOCATION`) and a `<queries>` entry for other
  home apps (their time is left out of screen time). Screen time is the home's own tally from
  usage events and will differ a little from Digital Wellbeing's.
- Second pass, known and left: a second place within 2.5 km of a named one cannot have its own
  name (naming it renames the first); the fox is rebuilt on each return and after typing; launch
  counts for uninstalled apps are never pruned; the face's position is written to state on layout.
- Second pass, open: "sense hear" in Kev's ask was read as "sense here" (place). If he meant
  hearing (ambient sound), that is a microphone on the home screen and its own decision.
- Third pass: two more permissions (`BLUETOOTH_SCAN` flagged never-for-location, and
  `BLUETOOTH_CONNECT`, used only to tell which devices are paired; M1K3 connects to nothing), and
  one exported service (`LifeWallpaperService`, bindable only by the system). The kinds of
  Bluetooth device ("tracker tag", "headphones") come from a table of public advert ids and will
  be wrong sometimes; the panel says "looks like". Below Android 12 the Nearby sense is not offered.
- Third pass, found: **no brain on Android can see or hear yet.** The native bridge is text-only
  (`ma_core` links llama.cpp without its multimodal library), no brain's projector is downloaded,
  and the chat carries no image. The vendored llama.cpp does hold that library with Gemma 4's
  vision and audio projectors, and the Big brain's repo has a projector file (about 986 MB), so
  Look and Listen are buildable for Big; they are their own stream, sized by that download.
- Fourth pass: llama.cpp's multimodal library joins the native build (about 1.3 MB on arm64).
  The `CAMERA` permission, declared and unused until now, is used; a second FileProvider (not
  exported) lends the camera one file in the cache, deleted once read. ADR-0006's list of
  user-started network grows by the projector download. On the Mac, through the app's own native
  code on the CPU, Gemma read a newspaper photo's headline in about 4 s and described a spoken
  clip in about 4.5 s; on the emulator (6 GB) a picked photo was read in about 24 s. On an 8 GB
  phone the open question is memory (3.1 GB of brain and about 1 GB of projector), and a resting
  face's cost to the battery is unmeasured.
- Fourth pass, found by running it: the phone decodes in pieces of 64 tokens and Gemma's picture
  (about 140) is decoded with attention that llama.cpp requires in one piece, or it aborts the
  process. The picture now goes in pieces of that size, which reads the headline as well in the
  one photo tried; one piece per picture needs a bigger physical batch for Big, a tuning change
  to measure on the Pixel first. Gemma answers a silent recording with "please play the
  recording", so a recording with nothing in it is caught before the brain is asked.
- Fourth pass, a naming wrinkle: the home already has a panel called Look (how the home looks).
  The dash's eye says "Show M1K3 something" and the app's panel is "Look and listen".
- Owed: an eval of what the small brains do with the facts block (tool and prompt words move them), and
  the Pixel checks in `macos/docs/QA_2_0.md` (Android section).

## Not decided here

Memory writing on Android (it needs the #288 distillation fence first), widgets, work-profile apps, and
a device-status tool (a tool schema change needs an eval first).

Asking M1K3 from a locked phone (an activity over the lock screen, a Quick Settings tile, or M1K3
as the phone's assistant app). Whoever holds a locked phone could ask it about its owner, so a
locked turn would need its own rule first: no documents, no senses, no history, no web. Look and
Listen from the locked phone are part of that.

Still open after decision 23: a picture kept in the chat (today only words are), looking without
leaving the home, a live camera view (the Mac's #768 rule applies: measure first), and whether a
smaller projector file sees well enough.

Review: Kev + claude-fable-5.2, 2026-12-06 — decisions 8 to 13, the launcher's second pass, added as
PROPOSED beside the first seven. Kev asked for each feature by name; the limits on them (approximate
location only, names not coordinates, labels not words, encourage not scold) are my proposals for him
to accept or change. Confidence 0.65.

Review: Kev + claude-fable-5.2, 2026-12-06 (later the same day) — decision 14 (Kev's ask, starter
apps), and decisions 11 and 12 narrowed by the pre-push review: habits are counted under named
places only. Confidence 0.7.

Review: Kev + claude-fable-5.2, 2026-12-06 (evening) — decision 15, the phone's colours behind its
wallpaper. Kev asked for Material 3 colours; which role takes which colour, the dark scheme always,
and Life keeping M1K3's ink are mine. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — decisions 16 to 21. Kev asked for the
buttons, more blur, the keyboard fix and a visit to the lock screen; "counted, never listed", the
on-demand-only looks, narrowing decision 7 for local discovery, and choosing a wallpaper as the
first lock-screen surface are my proposals. The no-eyes-no-ears finding is read from the code and
the model repo's file list, not from a run. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (fourth pass) — decisions 22 to 24. Kev named the fault
(the face hangs), said Vision on device is needed, and asked for the settings button. The resting
pace and its thirty frames, "one turn that stands alone", words-only in the chat, and the eight
second listen are my proposals. The Mac timings are measured; nothing here has run on the Pixel.
Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (fifth pass) — decisions 25 and 26, both Kev's asks.
His Pixel's log showed the cause of 25: the connection aborted twice in eleven seconds and the
process was frozen a minute later, on a download that ran in a plain coroutine. The retry counts,
the four seats, two recent and the one-day window are my picks. On the emulator the download
finished in the background across a 12 s network cut, byte for byte the same file; leaving the
app mid-download on the Pixel is not yet run. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (sixth pass) — no new decision; two things run under
decision 23. The listening panel shows the room's level as a row of bars, and "Answer in: Words /
Words and voice" sets the existing speak-replies preference (my reading of Kev's "output mode").
Traced, not solved: a name M1K3 kept bringing up. It is not in the app's words. What can carry a
name into a turn: the next calendar event's title (in the facts of every ask from the home while
Calendar is on), document passages (added to a question with no relevance floor, the top three
however far off), the person's own recent asks in the chat, and the name M1K3 calls the person
(the phone's first account when none is set). A floor needs measuring for this embedder before
any number is chosen. Confidence 0.5.

Review: Kev + claude-fable-5.2, 2026-12-06 (pre-push review, four independent readers) — a
correction first: an earlier change today (never pushed) scoped the "recent topics" line to the
conversation in front,
on my belief that a new chat inherited the last chat's topics. It did not (New chat deletes the
project's messages), and the scoping emptied the context of the chat on screen after any
restart, because the app shows the project's messages but starts a new conversation row. It is
reverted. Folded: the projector is fetched from one fixed commit and held to a SHA-256, and a
download follows redirects to https only; a brain switch waits for the turn in flight; a bare
"search it" never borrows a picture's or a sound's line; the launcher fixes listed in the 2.0 QA
list. Carried, with reasons, in the pull request: the calendar title is other people's words in
the prompt (fencing it changes the prompt, which needs the small-brain eval first); the
projector stays in memory between looks until the brain sleeps; `release()` still takes no
engine lock. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-06 (#956's two review passes) — backups stay on, as Kev
ruled, and settings still travel. Two more things now stay behind with M1K3 Home's file: the
encrypted chat database and the file holding its wrapped passphrase. The passphrase's key lives
in the phone's Keystore and never travels, so a restored database could not be opened and a
restored key file fails the first open. Chat history did not survive a move to a new phone
before this either; now the new phone starts clean instead of failing. Not run: a real restore
onto a second phone. Also folded: the look's JNI entry checks what the VM hands it. Confidence 0.65.

Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass; Kev: "would love love notification, email,
and location based intelligence summarise appearing on the laucher") — the row of count chips is
now a brief: a line for people, a line for mail, one for the rest, and one for where the day has
been, with "Brief me" to hand the same facts to M1K3. Two things here are new and are Kev's to
rule on. First, mail is its own kind, taken from the system's "email" category alone; still no
title, sender or word of any notification is read, so the line can say "2 emails in Gmail" and
nothing about who or what. A richer line would need the sender or the subject, which rule 3
forbids; I have not built it and would not without Kev's word. Second, new retention: the ids of
the NAMED places the home was opened at today, in order, six at most, in M1K3 Home's own file
(out of every backup). No time, no position finer than the place's own coarse cell id (already
kept there for each named place), nothing for a place without a name. The next reading after
the day turns takes it off the disk, as does Place no longer reading, whether switched off in
M1K3 or in the phone's settings; forgetting a place removes that place. It is not
added to an ask's facts. Also in this pass: the app offers to be the home (a card on an empty
chat from the second visit, three asks at most, a week apart; the choice is the system's sheet),
and a developer's build is now a debuggable one or the R8 `optimized` one (ADR 0010). "Brief me"
asks in the facts header's own words because, on the emulator's Mini, the plainer wording called
the clock tool once in three asks; three asks is a look, not an eval. Confidence 0.6.

Review: Kev + claude-fable-5.2, 2026-12-07. Kev: "Go for the Context Intelligence." Two things
built, both from what the phone already reads. The Day sheet's device rows gain "Brain": which
brain the chat is set to, and whether it is in memory or wakes on the next ask. It is the
phone's own state, not a sense: nothing is switched on for it and nothing new is read. The
brain's process leaves its own process id beside its settings while the brain is loaded
(`BrainPresence`), and the home, which already peeks at that settings file, believes it only
while that process is alive. No seconds are promised: the last load's time is a warm read, and
after a reboot the same load reads 2.6 GB cold. And a low battery before an event within the
hour is one pulse line ("Standup in 25 min, battery 12%."), which frees the second.

Three were considered and not built, after a challenger read checked against the code. A swap
of Big's engine when memory is short, and a memory warning before a look, both leaned on
Android's low-memory flag, which trips near 216 MB free: no signal at all for a 2 GB load, and
a load that does not fit ends with the process killed, not with a check that runs. An offline
line on the home was already there (the device rows say "Offline"), and a search with no
network already fails at once into an answer that says the search failed. Reading an event's
place, or a sender or a subject, is still Kev's ruling and still not built. Confidence 0.7: the
rules are tested and both rows were seen on the emulator (awake with the chat's brain loaded,
asleep after its process was killed).

Review: Kev + claude-fable-5.2, 2026-12-07 (night). **The Place sense may read precisely.** Kev
named his gym and the home kept saying he was there: "noticed that the place / location name
sticks - entered my gym in today, and still says I'm there.. I wonder can w use actual latlng
for this", and then "Yes on using precise location". The cause was the rule, not a stale
reading: with an approximate reading (Android blurs it to about 2 km) anything within 2.5 km of
a named place had to count as that place. This changes the earlier ruling that the sense is
"approximate location only", on Kev's word. What it changes and what it does not:

- The sense asks for precise location. Android's prompt still offers "Approximate", and the
  sense reads either way; a person who was already on approximate is offered the change from
  the Here panel, never asked unbidden.
- A place named under a precise reading is kept to about a metre. It reaches as far as the
  reading in hand is unsure, never less than 150 m and never more than 2.5 km, so a network fix
  good to 300 m a kilometre away is not the place. One named from an approximate reading keeps
  its 2.5 km reach, because its saved position is itself that far out, until the person stands
  in it and pins it; the Here panel asks "Pin it here" or "Somewhere else" when it meets one. A
  pinned place beats a rough one, and among equals the nearest wins.
- A pinned place's id is a bare number, not its coordinates, so the day's trail and the habit
  counts still hold no position. A new spot is placed only on a precise reading.
- Someone who answers "Keep approximate" is not offered precise again. The panel says how sure
  the reading is ("good to about 20 m"), in round numbers and never where.
- Unchanged: only places the person names are kept; a reading is used and dropped; coordinates
  never reach a prompt, the web or a log (an ask still gets only the name); the home's file is
  out of every backup; an unnamed spot is still only its 2 km square, and nothing is counted
  under it.
- First guesses, not measurements: "precise" is a reading that says it is within 100 m; a
  pinned place reaches 150 m; a precise reading goes off after three minutes where an
  approximate one lasts ten (the home asks only when it is opened). They want a walk between two
  real places on the Pixel, and the three-minute figure wants a battery reading.

Asked for and **not built**, each waiting on Kev:

- *A street address for a place, as context for M1K3* ("we could geo-location and resolve the
  address at street level to give contest to M1K3 also"). As far as is known here, Android's
  geocoder answers by sending the coordinates to Google's servers; that is a reading leaving the
  phone, which this ADR and ADR 0006 both rule out unless the person starts it. The shape that
  would fit: a "Look up this address" button when a place is named, one request, the answer
  kept with the place and handed to an ask beside its name. It needs Kev's yes with that cost
  said plainly, and a check of what the geocoder really does on his phone.
- *A map* ("would to bring back a map hahaha but not right now"). Not now, by his word.
  Cartogram draws with Google Maps, which is a network call and a key.

Confidence 0.7: the rules are tested, and walked on the emulator with Android's test location
provider (the emulator's own "geo fix" answers OK and moves nothing an app reads, which made a
first walk meaningless). With set positions and accuracies: at the pin the home read the pinned
place; 1.2 km away on a 12 m reading it read the rough place up the road and asked "Pin it
here" or "Somewhere else"; "Somewhere else" named that spot as a place of its own; 4.5 km away
it read no place; back at the pin it read the pinned place again; and a 300 m reading 600 m
from the pin did not read as the pin. No phone has walked it.

Review: Kev + claude-fable-5.2, 2026-12-07 (late night). **A pinned place may have its street
looked up, and that lookup leaves the phone.** Kev: "we could geo-location and resolve the
address at street level to give contest to M1K3 also" (context). I told him it would send
coordinates to Google and waited; he said "Let's do all 3 pal". This is the first thing the home
does that sends anything it sensed off the phone, so the earlier rule ("nothing sensed ... put in
a web query", "nothing leaves the phone") now has one named exception, and the rule around it is
strict:

- **Never unasked.** Nothing looks a street up by itself: not on naming a place, not on pinning
  one, not on a schedule. It is offered on the place's own sheet and runs on the person's tap.
- **Said first.** The offer says what leaves and to whom before the button that does it: the
  spot's position, to the phone's address service (Google's, on a phone with Google Play), once
  (`PlaceAddress.COST`). The Place sense's own description and the senses sheet now say "unless
  you ask for a pinned place's street" where they said "never sent anywhere".
- **Not again once it answers.** The answer is kept with the place and not asked for again. A
  lookup that fails can be tapped again, which sends the position again; the offer says "once it
  answers", not "once". The lookup and the saving of its answer belong to the home's process, not
  its screen (`StreetLookups`): run in the screen's own scope, a turn of the phone mid-lookup
  threw the answer away and offered to send the position a second time (pre-push security read).
  Moving a place drops its street, an answer for where a place used to be is not kept, and
  forgetting the street is one tap.
- **Only a pinned place.** A place named from an approximate reading is saved a kilometre or two
  out, and the street at that spot would be somebody else's.
- **What is sent** is the place's saved pin (about a metre), through Android's `Geocoder`. No
  account, name or note goes with it from M1K3; what the system service adds is the system's.
- **What is kept** is the street (or the area, with none) and the town, under a key of its own
  beside the place (the place's saved line is unchanged, so an older build still reads it). The
  service's house-number and postcode fields are never read, and a number at either end of the
  street is taken off, because some phones and some countries put it in the street's name
  ("12 Main Street", "Hauptstraße 12"); a numbered road keeps its number ("Route 66"). A
  location code or "Unnamed Road" is not taken as a street or an area, and a town alone is not
  an address: that lookup found no street, nothing is kept and it can be tried again
  (`PlaceAddress.line`). That is as far
  as it can promise: an area's name can be a building's, and what Google keeps of the request is
  Google's.
- **Who is told.** M1K3, with the place's name, in the facts for a turn asked from home ("at a
  place they named "Gym", on "Main Street, Kilbride""). Those facts are never saved and never part
  of a web query (decision 8). The home's own pulse line does not show the street.
- On a phone with no address service (`Geocoder.isPresent()` false) the tap answers "No street
  came back" and nothing is sent.

Not decided here, and Kev's: a map; looking streets up without a tap; any service other than
the phone's own. Confidence 0.7: the rules are tested and the lookup was run on the emulator at
a public landmark ("Trafalgar Square, Greater London"); it has not been run on his phone.

