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

## Consequences

- Two processes of one app: home state lives in its own preferences file (`m1k3_home`), never shared
  with the app's (SharedPreferences is not safe across processes).
- The pulse is templates (`DayPulse`), not a model: instant and free, and plainer than a written summary.
- New permissions: `PACKAGE_USAGE_STATS` (special access), `READ_CALENDAR`, `REQUEST_DELETE_PACKAGES`,
  and a notification listener service. `<queries>` for launcher apps; no `QUERY_ALL_PACKAGES`.
- Owed: an eval of what the small brains do with the facts block (tool and prompt words move them), and
  the Pixel checks in `macos/docs/QA_2_0.md` (Android section).

## Not decided here

Memory writing on Android (it needs the #288 distillation fence first), widgets, work-profile apps, and
a device-status tool (a tool schema change needs an eval first).
