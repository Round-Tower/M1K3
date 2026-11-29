# Pocket's look-backs (2026-11-29)

**Question:** Kev's iPhone 17 Pro soak (LFM3-1.7B as Pocket, 49 turns) missed 12 answers, and 9 of them were
follow-ups that point back at an earlier turn. Five of those had gone to a tool:
- "What did I ask you first in this chat?" went to datetime, twice.
- "Which of those needs the least preparation?" went to datetime.
- "Now explain it to a biology student" went to web_search.
- "Remind me what the fox did in the story" went to search_knowledge.
- "¿Puedes resumir esa historia…?" went to web_search.

The clock answers also misread the tool: "the feed runs until midnight", "just past seven-thirty" at 19:56.

**Change:** fix/pocket-lookbacks.
- `ToolNeedRouter.pointsBackInChat` gains narrow English back-reference cues.
- `ToolDispatch.clockCorrected` drops a clock pick on a turn that names no time or date.
- Typed MLX turns get the earlier-user trace, and it pins the chat's first message.
- `DateTimeTool` now reads "8:58 pm" beside "20:58" and "Only if asked: midnight is … away".

## 1. Blind set (`blind-lookbacks.json`)

160 rows. A subagent wrote them without reading the code or the cue list. Every row is labelled
`pointsBack` true or false, and the false rows are lookalikes on purpose. The cues were not tuned on this
set.

| | caught (of 48 true) | false fires (of 48 false) |
|---|---|---|
| master | 11 | 1 |
| this branch | **19** | 1 (the same row) |

- **English only.** The non-English rows score 0 on both, by design. The challenger argued against a
  cue list nobody native has read, and that case is left to the clock guard, which covers every
  shipped Latin-script language.
- **The one false fire** is "how do you say good night in irish". It comes from master's own "do you say"
  cue, and answering it as plain chat is harmless.
- **A miss costs nothing new.** The override acts only with history and only on a tools verdict below 0.8,
  so a missed look-back keeps today's route.

## 2. The soak replayed on the Mac (`replay-*.json`)

The phone drill's 35 turns run through `ChatCurveStage`:
`M1K3_SELFTEST_CHATCURVE=pocket`, `_SCRIPT=soak`, `_CLOCK=real` (the app's DateTimeTool) and
`_ROUTER=dispatch`, so Pocket runs in Pocket's window. Every other tool is the eval stub.

The two arms:
- master's routing at 96bc5c11, which is 0efbf117 plus the rig fix.
- this branch at d40ae087.

Both are Debug builds, verified clean by `build_eval_app.py`. One run each, so a difference on a turn
that routed the same way in both arms can be sampling.

| # | turn | master | this branch |
|---|---|---|---|
| 2, 3 | "What time is it?" / "today's date" | datetime; "Until midnight there's a three-hour window left" on both | datetime; "20:58 (8:58 pm)", no midnight |
| 10 | "What did I ask you first in this chat?" | **recent_activity** → "hash map" | **no tool** → "hash map" (the literal first was "Hi, how are you?") |
| 19 | "Which of those needs the least preparation?" | **datetime** → opens with the train sum, then a pick | **no tool** → the list, then story time ✓ |
| 9 | "Traduis la première phrase" | translates a sentence it made up | translates the story's real first line ✓ (same route: may be sampling) |
| 21 | "Now explain it to a biology student" | repeats the ten-year-old version | the biology paragraph ✓ (same route: may be sampling) |
| 28 | "Remind me what the fox did in the story" | lookup_fact, invents a fable | the same. Left alone on purpose: "remind" stays an action, and the story is 22 turns back, past the trace |
| 32 | "Make it shorter and warmer" (after the email) | rewrites the haiku | the same. The email is in the history (checked), so this is the model's miss, as on the phone |
| 8 | "¿Puedes resumir esa historia…?" | recent_activity, a garbled summary | recent_activity, a good summary. The non-English look-back is still routed to a tool (a follow-up) |

What the change accounts for:
- #2 and #3: the wording.
- #10 and #19: the routing.

No turn routed worse. #30 ("Which one would a video call use?") took the same web route in both arms and hedged
more on this branch; that is sampling on the stub's canned result.

**The rig's first run is void.** It appended the raw stream to the history, `<think>` and all. From
message 13 Pocket answered the message before: the apples on the privacy ask, UDP on "make it shorter".
The stage now keeps the answer only, as ChatSession does (commit d40ae087). Both arms were rebuilt and
re-run.

**Not measured here.**
- **The privacy turn (#13).** The curve stage wires no egress clause, so it is wrong in both arms and says
  nothing about the app.
- **The phone itself.** The next TestFlight build carries the device check: re-run the soak drill on a
  6 GB+ iPhone and read the clock and look-back turns.

## 3. Tests

- `swift test --parallel --disable-xctest`: 35 bundles pass.
- Pinned:
  - every soak case.
  - every lookalike the challenger and the pre-push review named ("Is milk on the list?", "What's the code
    for the Wi-Fi?", "Remind me what the plan is at 5pm", "Do the clocks go back?", "Is it lunchtime?"…).
  - every eval fixture that must call datetime (it keeps its clock).
  - the trace's first-message pin and its char bound.
