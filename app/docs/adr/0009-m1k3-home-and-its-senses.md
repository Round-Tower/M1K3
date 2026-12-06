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
- Owed: an eval of what the small brains do with the facts block (tool and prompt words move them), and
  the Pixel checks in `macos/docs/QA_2_0.md` (Android section).

## Not decided here

Memory writing on Android (it needs the #288 distillation fence first), widgets, work-profile apps, and
a device-status tool (a tool schema change needs an eval first).

Asking M1K3 from a locked phone (an activity over the lock screen, a Quick Settings tile, or M1K3
as the phone's assistant app). Whoever holds a locked phone could ask it about its owner, so a
locked turn would need its own rule first: no documents, no senses, no history, no web. Look and
Listen (decision 21's neighbour): which brain, and whether a download near 1 GB is acceptable.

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
