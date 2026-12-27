# "Christmas in the Lair": the Christmas & New Year event (in-app event, iPhone + iPad)

The look: `christmas` (Dec 2 – Jan 7, local calendar): candy red at rest, a brighter red speaking (tinsel gold until 2026-12-27), frost thinking, pine listening. No greeting line: the look is the greeting (Kev, 2026-12-11). The event card ends Jan 2 (Apple's 31-day cap), so the copy names no end date.

The "Seasonal looks" opt-out in Settings covers it, and nothing leaves the device. Force it for art or
checks with `-seasonalLook christmas`. The calendar logic is in `Sources/M1K3Avatar/SeasonalLook.swift`,
and why this event exists is in `../CALENDAR.md`.

**Gate:** the build that carries this look (1.6) must be live on the iOS App Store before the event
publishes (christmas-2026-b: 2026-12-12T10:00:00Z; the first card published 2026-11-25). Read `itunes.apple.com/lookup?id=6780230835` first. If the look isn't
live yet, move `publishStart` (and `eventStart` if needed): never publish ahead of the build.

Event (the first, christmas-2026): 2026-12-02T10:00:00Z → 2027-01-02T09:00:00Z; christmas-2026-b starts 2026-12-13T10:00:00Z. It starts at 10:00Z, local midnight in UTC−10, so no zone east of
Hawaii sees the card before the look is on. It ends by 10:00Z on the look's last day, local midnight in UTC+14,
so no zone sees the card after the look is off. Deep link: `m1k3://event/christmas`.

**2026 ran two events.** `christmas-2026` (6838408727) published Dec 2 with stills and copy that promised
"a festive hello". The 1.6.2 hotfix took that line out (Kev, 2026-12-11: "less villain, more quiet"), and Apple
refuses edits to a PUBLISHED event (409 STATE_ERROR.UPDATE_LOCALIZATION_NOT_ALLOWED, measured that day), so the
spec became `christmas-2026-b` (6846202713): the new copy, the video below, priority HIGH, from Dec 13. The first
card runs out on Jan 2; its line stays true for anyone still on 1.6.1. Next year `events.py next` re-dates this spec
from the look's first day: rename it and set `priority` back to NORMAL then.

## The video (2026-12-11)

Both slots are 10.3 s seamless loops of the real app, 30 fps, no audio, checked by `events.py` against Apple's
table. In `../../../../marketing/events/christmas/` (git-ignored, like the stills): the two `.mp4`s, and in <!-- claims: skip (git-ignored art dir) -->
`source/` the raw capture and `vidcompose.py`, which rebuilds them. <!-- claims: skip (git-ignored art dir) -->

- **Capture.** The 1.6.2 Mac Debug build (hotfix/1.6.2, Developer ID signed with the "M1K3" profile: this Mac has
  no Mac Development identity) on the `companion-fox` plate, `-selectedBrain mini -seasonalLook christmas`, beside
  the live app (`M1K3_SCREENGRAB_ALLOW_LIVE=1`, MCP and the HUD off). A borderless black window sat directly behind
  it, as for the stills, and the window's rectangle was recorded for 50 s with `screencapture -v -R`. The iOS
  Simulator can't load the fox (its RealityKit load never finishes there), so the phone isn't the source.
- **No pointer.** `screencapture -v` and ffmpeg's `-capture_cursor 0` both record the pointer on macOS 27, so the
  window was moved clear of it first; the pointer is read before and after the take.
- **No CRT roll.** The backdrop's roll band sweeps the window in about 22 s. The loop comes only from the frames
  where it is outside the fox's rectangle (725–1265 of that take); `rollscan.py` finds them. <!-- claims: skip (git-ignored art dir) -->
- **Compose.** compose.py's own analysis and defaults (card ×0.6875, fox top 10%; details ×0.8125, fox top 20%),
  run on every frame with ONE rectangle (the fox's union over the loop plus the margin), so the fox moves as it did
  in the app. The loop is the span whose end frames differ least: 0.056 mean difference at the seam against 0.85 for
  a typical frame step.

## Copy (`event.json`; en-US below, the other eleven locales in its `localizations` table)

| Field | Cap | Text |
|---|---|---|
| name | 30 | Christmas in the Lair (21) |
| shortDescription | 50 | M1K3 dresses up for the holidays. (33) |
| longDescription | 120 | Through Christmas and New Year, the Phosphor Fox glows candy red and gold. (74) |

Counts are Python `len`. These are drafts by the model; ar-SA and ru need a native read before submission.
