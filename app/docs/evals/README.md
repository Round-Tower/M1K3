# Evals: what was measured, and where

Each folder is one question put to M1K3 for Android and answered with numbers, written up on
the day. They are records, not living documents: a later change is a new folder, or a dated
section added to the old one.

| Folder | The question | The rule it left behind |
|---|---|---|
| `2026-12-11-passage-floor` | When is a saved note about the question at all? | A measured floor for notes; no floor for memories |
| `2026-12-15-clock-gate` | When is "the time" an ask for the clock? | `ClockAsk`, scored on a blind set |
| `2026-12-15-search-chip` | When is a plain answer offered a web search? | `ToolFilter.asksAboutTheWorld` |
| `2026-12-15-memory-turn` | How should memories reach the brain? | As an earlier turn, not in the persona (ADR 0012) |
| `2026-12-15-multi-turn` | Does M1K3 follow a conversation? | The last two plain exchanges ride as real turns (`ChatHistory`) |
| `2026-12-15-tool-asks` | Who decides to act on the phone, the brain or the words? | The words: `ToolAsk` (ADR 0014). Holds the blind set |
| `2026-12-16-memory-asks` | Which asks should carry memories? | Suggestion asks do (`MemoryPick`); the embedder cannot pick |
| `2026-12-16-memory-limits` | Does a kept limit hold under a suggestion? | One line under the ask (`MemoryLines.SUIT_ME`): 5 of 20 broken, then 2 |
| `2026-12-16-pages` | Can M1K3 write a page, and is it sealed? | A brief in its own chat, a sealed view (ADR 0015) |

## Running one again

The device runs use the harness in `tools/eval/android` (its README has the fixture sets and
what each is for). On the dev emulator:

```bash
cd tools/eval/android
./emu.py eval <run-name> gemma4_e2b_litert_cpu fixtures/memory-limits.json   # or: standing
./answers.py runs/<run-name>
```

Then read every answer. A word check passes "I remember you asking about dinner" and fails a
right answer for naming what it left out, so a count on its own is not a result.

## Two files nobody reads

`2026-12-15-tool-asks/blind-set.json` and `2026-12-16-memory-asks/blind-set.json` each hold a
half that is scored and never looked at (the odd-numbered items), so a rule can be checked on
asks it was not written against. `ToolAskBlindSetTest` and `MemoryAsksBlindSetTest` give
counts. Do not open those halves, print them, or read their results item by item; the tools in
`tools/eval/android` give a held-out set a count and nothing else.
