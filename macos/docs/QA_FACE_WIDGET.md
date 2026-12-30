# M1K3's face on the Home Screen: the phone checks

The face widget is not part of 2.0 (Kev, 2026-12-30), so its checks live here and not in
`QA_2_0.md`. They are run on a phone before the release that carries it.

Add the **M1K3** widget, small and medium (long-press the Home Screen ▸ Edit ▸ Add Widget ▸ M1K3). The Simulator
freezes widget timers, so none of this can be judged there. (the face widget PR)

- [ ] **It moves.** Watch the small one for a minute. *Expect:* the eyes change about once a second (a blink, a
  glance each way), the mouth every ten seconds, and now and then a mark above the head. Never plain numbers.
- [ ] **Tap the face.** *Expect:* M1K3 does not open. A line appears under the face at once, the mouth talks for
  ten seconds and stops by itself on a smile, and four taps in a row give four different lines. Leave it: the line
  is gone within about twenty minutes (WidgetKit may be late taking it down).
- [ ] **Tap the line, not the face.** *Expect:* M1K3 opens on the chat.
- [ ] **Leave it over the hour**, for example from ten to until ten past. *Expect:* still a face, still moving.
- [ ] **Night.** After 11 pm, or with the clock set to it. *Expect:* eyes shut, Zs ticking above. A tap wakes it to
  say a night line, then it sleeps again. From 7 am it is awake.
- [ ] **Reduce Motion** (Settings ▸ Accessibility ▸ Motion). *Expect:* the same face, nothing moving; a tap still
  shows a line.
- [ ] **Tinted and clear Home Screen** (long-press ▸ Edit ▸ Customise). *Expect:* the face and its box are still
  drawn, in the tint; nothing is a filled block.
- [ ] **VoiceOver.** *Expect:* the face reads "M1K3's face" (or "…, asleep"), never a running clock, and a
  double tap says a line.
- [ ] **StandBy** (charging, on its side, the medium widget). *Expect:* a face; when the screen dims it holds
  still, and it never shows a timer's `--:--` or numbers.
- [ ] **A phone in Arabic** (Settings ▸ General ▸ Language & Region), if it is easy that day. *Expect:* the same
  face, not mirrored, no numerals. *Hard to set up.*
- [ ] **In German.** *Expect:* the line under the face and the gallery's description are German. One night line, "Go to
  bed. I'll mind the screen.", stays in English until a native speaker has read it.

---
- [ ] **Change time zone.** Add the widget in the afternoon, then set the phone to New York (Settings ▸ General ▸
  Date & Time). *Expect:* it sleeps and wakes by the new local time. If it keeps the old hours until a tap, that is
  a bug: the times are fixed when the timeline is built.
