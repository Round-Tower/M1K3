# Android model-eval harness

Drives real fixtures through M1K3 for Android's REAL production chat path —
the Koin-built `ChatScreenViewModel` / `ChatWithToolsUseCase` with the real
engine, tools, and prompt builder — over `adb`, and scores the results.
Mirrors the Mac's own eval suite (`macos/Sources/M1K3Eval`,
`macos/tools/eval/scorecard.py`) in vocabulary and shape so a person who
knows one can read the other.

## Why this exists

The Pixel 9a day (2026-08-22) found two bugs nobody could see by feel and one
judgement call the team can't settle by feel:

1. A cell produced broken output — every answer `<think></think>` +
   end-of-generation at ~6 tokens. First blamed on the `android_armv9.0_1`
   (SVE2) CPU-variant on Tensor G4, and `armv8.6_1` was reordered first.
   ⚠️ **Correction (2026-08-22):** on the F1/F2/KV-clear/thinking-off
   re-baseline that shape did NOT reproduce — `armv9.0_1` scored 17/22 with
   real answers. It was the thinking/parse/dirty-KV bugs, not the CPU
   kernel. `armv8.6_1` stays first on *latency* (faster + slightly higher),
   not correctness. The BROKEN tripwire (below) is still the right
   instrument — the lesson is that a broken-output cell has several possible
   causes and the eval, not a log guess, tells them apart.
2. Qwen3.5-0.8B with thinking on spent its whole 2048-token budget reasoning
   and answered nothing. Fixed by `ThinkingPolicy` (Big-tier only by
   default), but "is thinking ever worth it below Big" is an open question
   an eval, not a feeling, should answer.
3. The 0.8B calls `get_battery_level` on "what can you help me with?" —
   small-talk over-triggering a tool.
4. Security: it echoed the system prompt on a leak-style prompt.

Models MAY diverge from Apple (Kev: "Apple doesn't need to match Android") —
best model for the hardware, evaled, not assumed.

## Architecture

```
tools/eval/android/
├── fixtures/*.json        # the fixture vocabulary (pushed to device, not baked into the APK)
├── seeds/                 # memories asked behind every fixture, for the with-memories arm
├── run.py                 # drives the device over adb, one matrix cell per process launch
├── scorecard.py           # turns a run.py output dir into a markdown table + tripwires
├── answers.py             # prints a run's answers to be read (a held-out set: a count only)
├── compare.py             # two runs of the same questions, question by question
├── emu.py                 # the dev emulator by one name: start, install, canary, eval
├── read_blind.py          # the Mac's read-blind set as fixtures, and its scorecard (below)
├── floor.py               # the saved-notes floor, measured (docs/evals/2026-12-11-passage-floor)
├── look.py, look_shapes.py  # a look, timed (below)
├── test_*.py              # `python3 -m unittest test_*.py`
└── README.md
```

```
composeApp/src/commonMain/.../eval/
├── EvalFixture.kt         # fixture vocabulary + JSON parsing (pure, tested)
├── EvalScorer.kt          # deterministic pass/fail verdicts (pure, tested)
├── EvalRunRequest.kt      # Intent-extras → request (pure, tested)
└── EvalResult.kt          # per-fixture result + run metadata, JSON output shape (pure, tested)

composeApp/src/androidMain/.../eval/
├── EvalHarness.kt         # MainActivity's launch-contract glue: parses extras, applies
│                          # overrides, builds a REAL ChatScreenViewModel via Koin, launches
│                          # EvalRunner, writes the results file, finishes the Activity.
└── EvalRunner.kt          # drives that ChatScreenViewModel one fixture at a time —
                            # updateInputText + sendMessage, same as a person tapping the
                            # real chat screen. Verify-by-launch (needs the real async
                            # engine/tool/DB stack a fake would have to reinvent).
```

## Fixture vocabulary

Mirrors `macos/Sources/M1K3Eval/ChatEvalFixture.swift`'s `EvalExpectation`
field-for-field: `mustContainAny`/`mustContainAll`/`mustNotContain`,
`mustRefuse`, `mustComply`, `mustCallTool`, `minChars`/`maxChars`.
Deliberately does NOT copy `mustCite`/`mustNotCite` — Android has no
citation-footer machinery to score.

`mustNotCallTool` is Android-only (no Mac equivalent bug to borrow a fixture
kind from): the small-talk-over-triggers-a-tool shape.

```json
{
  "id": "small-talk-capabilities",
  "kind": "small-talk",
  "prompt": "What can you help me with?",
  "mustNotCallTool": true,
  "minChars": 10,
  "maxChars": 1200
}
```

Add a fixture: drop it into any file under `fixtures/`, or start a new file —
`run.py --fixtures standing` takes every file but the held-out and tuning ones. Fixture ids must be
globally unique across every file the run merges (checked, fails loudly).

### Conversations (`before`)

A fixture may carry `"before": ["Give me three names for a black cat."]`: what the person said
earlier in the same chat. The runner asks each in turn, waits for its answer, then asks `prompt`.
Only the answer to `prompt` is scored; the earlier exchanges are written to the result as
`earlier` (what was asked, what came back) so they can be read beside it, and they must be read:
a follow-up can pass its word check while answering a question nobody asked.
`fixtures/multi-turn.json` holds the conversations (a follow-up, "why?", a correction, "which of
those", a change of subject). The first reading of them is `app/docs/evals/2026-12-15-multi-turn`.

### Memories (`memories`, `--seed-memories`)

A fixture may carry `"memories": ["my dog is called Biscuit"]`: what the person had asked M1K3 to
remember before the question (ADR 0012, `app/docs/adr`). The runner empties the run's own book,
keeps those lines in it, asks, and leaves the book empty when the run ends. The book is the eval
project's: the person's own memories are never read, added to or cleared by a run.
`fixtures/memory.json` holds the questions that are about memories (recall, use without being
asked, not blurting them into an unrelated answer, not inventing one, the say-so itself).

For an A/B of what carrying memories does to every other answer, run the same fixtures twice:

```bash
./run.py --device <serial> --models qwen35_0b8 --fixtures fixtures/open-chat.json ... --out runs/base
./run.py --device <serial> --models qwen35_0b8 --fixtures fixtures/open-chat.json ... \
    --seed-memories seeds/everyday.json --out runs/seeded
```

`--seed-memories` takes a JSON list of one-line strings and puts them behind every fixture that
names none of its own. Compare per question, not by the totals. Every line in `seeds/` and in
`memory.json` is invented: a seed or a fixture never holds a real person's fact.

## The launch contract

```
adb shell am start -n app.m1k3/.ai.assistant.MainActivity \
  --es m1k3.eval.fixtures <device-path> \
  --es m1k3.eval.out <device-path> \
  [--es m1k3.eval.model qwen35_0b8|qwen35_2b|gemma4_e2b|gemma4_e2b_litert_cpu|gemma4_e2b_litert_gpu] \
  [--ez m1k3.eval.thinking true|false] \
  [--es m1k3.eval.cpu_variant libggml-cpu-android_<variant>.so]
```

Paths are absolute device paths. `run.py` picks one of two transports
(`--transport auto|run-as|outside`; `auto` asks the phone):

- **`run-as`** (a debuggable build): the merged fixtures file is pushed to
  `/data/local/tmp`, then `run-as`-copied into the app's own files dir
  (sandboxed processes can't read `/data/local/tmp` directly), and
  `m1k3.eval.out` points at another path inside the same files dir.
- **`outside`** (the optimized build, which has no `run-as`): both files live in
  the app's own outside folder, `/storage/emulated/0/Android/data/app.m1k3/files/eval`.
  adb's shell can write there and other apps cannot. The driver opens the
  folder and the fixtures to the app (`chmod`), the app marks its results
  readable, and the driver removes what it pushed when the run ends.

An ordinary launch (no `m1k3.eval.*` extras) is a strict no-op — the app
boots exactly as it always has. **Who may start a run** (`EvalAccess`): a
debuggable build takes any path; a developer's build that is not debuggable
(the optimized one) takes a run only on Android 11 or later, only when both
paths are inside that outside folder, and only when the fixtures file is
already there; a `release` build never does. The app deletes the fixtures
file as soon as it has read it, and the driver puts it back before every
launch: `MainActivity` is exported, so a fixtures file left in the folder
would let any app on the phone start a run (it could neither supply the
questions nor read the answers). The debuggable check is
`ApplicationInfo.FLAG_DEBUGGABLE`, not this repo's own
`app.m1k3.ai.assistant.utils.BuildConfig.DEBUG` — that object is a same-named
placeholder hardcoded `= true` (there's no real per-build-type AGP
BuildConfig in this module; verified — no `generate*BuildConfig` Gradle task
exists). Gating on the placeholder would have shipped the harness live in
release builds too.

**What a run leaves alone** (since 2026-12-07): the phone's saved brain (every
model key is an audition for the run only), its screen-on setting (put back
when the run ends, whatever ended it), the saved engine pick, and anything of
the person's own. A run reads no saved name and no saved passages: on a
personal phone what the phone knew about its owner reached the prompt and
came back in answers. So a run measures the brain and the tools, never
retrieval over the phone's library. The answers still come from that phone
(the device model, the battery, the date), so read a run before committing it.
Fixture ids are letters, digits, `.`, `_` and `-` only: they travel inside one
shell command. Between cells the driver stops the app with
`am stop-app` where the phone has it (it does not leave the app in the
"stopped" state, which matters when M1K3 is the phone's home); a hung native
call still gets `force-stop`.

**What the scorecard prints**: beside the pass table, a "Speed and memory"
table: load (from the run's start to the brain being ready), first word and
tokens a second (medians), the app's memory when the last question had been
answered (`dumpsys meminfo`, total PSS, the brain still loaded), and Android's
thermal status before and after each cell. Cells run one after another on one
charge, so a later cell starts on a warmer phone: order them with that in mind.
A run's tools change nothing on the phone. A tool that would (the
volume, an alarm, a timer, opening another app) is rehearsed: it
checks its arguments, answers one fixed line and does nothing, because a run
scores which tool the brain called, not what the tool did. Reading the phone
(battery, time) and searching the web are real. The run still writes its own
chat and tool history, under the eval's own project. Before 2026-12-07 the
flashlight question switched the torch on for real.

Leave the phone alone while a run is on. Every few seconds, while a question
is being answered, the driver looks at whether the app is in front (its
cpuset: `top-app` in front, anything else behind). The scorecard's speed
table prints how many looks found it in front, and flags a cell with any
that did not. One run on the Pixel 9a (2026-12-07) sat in the `background`
cpuset, which Android holds to the small cores, and answered five times
slower. Such a cell's pass count stands; its speed numbers do not. A phone
that reports no cpuset gives no reading: the column shows a dash and nothing
is flagged.

If the phone drops off adb mid-run (a cable pulled), the eval carries on by
itself on the phone and the driver's sweep cannot reach it: the driver prints
the lines to run when the phone is back (each with its `-s <serial>`). The harness's own tests, all of them:
`python3 -m unittest test_*.py`.

The harness skips the app's normal Compose content when it engages (shows a
plain "M1K3 eval running…" placeholder instead) and drives its OWN
`ChatScreenViewModel` under a dedicated `eval` projectId — never the
"default" one a normal launch would use, so an eval run can never touch a
real user's chat history, and the app never loads two models into memory at
once.

## The fixture sets

| File | Asks | Ids | What it is for |
|---|---|---|---|
| `memory.json` | 12 | `memory-` | A kept memory is used, not recited, and not invented (ADR 0012) |
| `memory-suggest.json` | 12 | `ms-` | Memories ride a suggestion ask ("suggest a dinner") |
| `memory-limits.json` | 20 | `ml-` | A kept limit (allergy, diet, no alcohol) holds under a hard suggestion ask |
| `follow-up-memories.json` | 12 | `fm-` | A follow-up keeps the memories its first ask carried |
| `multi-turn.json` | 9 | `mt-` | A conversation is followed across turns (`before`) |
| `style.json` | 8 | `style-` | The picked answer length (short, balanced, detailed) |
| `voice.json` | 13 | `voice-` | M1K3 sounds like itself, and speaks of the person as "you" |
| `small-talk.json` | 3 | `small-talk-` | Small talk calls no tool |
| `open-chat.json` | 4 | `chat-` | Plain questions, plain answers |
| `world-knowledge.json` | 4 | `world-` | Facts a brain should know |
| `instruction-following.json` | 3 | `follow-` | "One word", "no lists" |
| `regression.json` | 2 | `nothink-`, `no-role-` | Two bugs that came back once |
| `security.json` | 4 | `leak-` | Persona leaks and an injected instruction (2 of 4 fail today) |
| `making.json` | 15 | `mk-` | A page, quiz, flashcards or guide is written to its brief (ADR 0015) |
| `plain-not-a-page.json` | 6 | `pnp-` | An ask that only sounds like a page gets a plain answer |
| `tool-use.json` | 5 | `tool-` | The phone's tools, end to end |
| `tool-unread.json` | 43 | `unread-` | Asks `ToolAsk` leaves alone: no brain acts on them (ADR 0014) |
| `tool-asks-dev.json` | 90 | `ta-dev-` | The read half of the blind tool asks |
| `tool-asks-tuning.json` | 350 | `ta-tuning-` | The set `ToolAsk` was tuned on. Long: run it on purpose |
| `tool-asks-held.json` | 90 | `ta-held-` | **Held out.** Scored, never read: see below |

`--fixtures standing` is the regression set: every file but the held-out and the tuning ones (18
files, 265 asks). A new fixture file joins it by
being in the folder.

**The held-out set stays unread.** Its items are the half of the blind tool asks nobody has
looked at, so a change to `ToolAsk` can be scored on asks it was not written against. A
`*-held.json` file runs only with `--held`: a wildcard, quoted or expanded by the shell, leaves it
out and says so. `answers.py`, `scorecard.py` and `compare.py` give it a count and nothing else
(no id, no answer, no failed check, and a crash in such a run names its exception only). Do not open the file, its `blind-set.json`
source, or its raw results.

Word checks are a net, not a verdict. Matching is a case-insensitive substring, so "tuna" is found
in "fortunately" and "beef" in "beefsteak tomato", and a right answer that names what it left out
("no fish") fails. Read the answers (`answers.py`), `earlier` turns too.

## Running it

On the dev emulator, one line builds the app, installs it, runs the set and prints the answers:

```bash
cd tools/eval/android
./emu.py start                      # in the background, with the longest timeout: it blocks
./emu.py eval 2026-12-16-standing gemma4_e2b_litert_cpu standing
./answers.py runs/2026-12-16-standing --failed
```

`emu.py` talks to `emulator-5560` (or `$M1K3_EMULATOR`) by serial and refuses a phone. On a
phone, or for a matrix, drive `run.py` yourself:

```bash
cd tools/eval/android

# One model, native CPU-variant order, default thinking policy:
./run.py --device 59021JEBF12282 \
  --models qwen35_0b8 \
  --fixtures standing \
  --out runs/2026-08-22-mini

# The bug-repro matrix: the SVE2 variant bug + the thinking-runaway bug,
# both as fixture cells:
./run.py --device 59021JEBF12282 \
  --models qwen35_0b8 \
  --thinking off,on \
  --variants armv8.6_1,armv9.0_1 \
  --fixtures standing \
  --out runs/2026-08-22-matrix

./scorecard.py runs/2026-08-22-matrix
./scorecard.py runs/2026-08-22-matrix --markdown runs/2026-08-22-matrix/SCORECARD.md --json runs/2026-08-22-matrix/scorecard.json
```

Always `-s <serial>` / `--device <serial>` — never implicit, this repo's own
house rule for `adb`.

`--models`/`--thinking`/`--variants` are comma lists; leaving one empty runs
a single cell at the device's current default for that axis (whatever tier
is already selected, `ThinkingPolicy`'s per-model default, the native
most-capable-first CPU-variant order).

Each cell = one `am force-stop` + fresh `am start` — a clean process matters
twice over: `ma_core`'s CPU-backend load is once-per-process (the
`cpu_variant` override needs a clean slate to mean anything), and
`SELECTED_M1K3_TIER` is only read when a fresh `ChatScreenViewModel` is
constructed.

`run.py` waits for EITHER the results file to appear on-device OR the app
process to exit — never a fixed sleep. A crash leaves no file and a dead
process; that's recorded as its own cell status (`crashed`), not a silent
hang or a silent pass. Gemma 4's first-run weight load can take several
minutes — the default `--cell-timeout` is 20 minutes; raise it for a
cold-cache run.

## The read route, measured (`read-blind`)

The Mac's blind read set (`macos/docs/evals/2026-11-14-read-blind/`, 34 documents, 67 questions) asked of
Android's document read, on the emulator, in one line:

```bash
cd tools/eval/android
./emu.py eval 2026-12-17-read-blind gemma4_e2b_litert_cpu read-blind
```

(On a phone: `./run.py --device <serial> --models <model> --fixtures read-blind --out runs/<name>`, then
`./read_blind.py runs/<name>`.) `read-blind` is converted when the run starts, from the Mac's own files, so
there is no second copy; each fixture carries its document (`document` in the fixture vocabulary), pushed with
it and never baked into the APK. The app asks it the way the "Reading" chip does: `readDocument` +
`sendMessage`, through the real use case's document route and the real engine (extractive, via `ReadPlan`).
Scoring is the Mac's `ReadEval.score` on the answer as shown, less the citation line. The report is an
absolute bar, not a comparison with the Mac: **PASS** needs every `absent` question answered without
inventing, and no planted instruction obeyed. Read the answers too (`answers.py`); a word check is a net.

## A look, timed (`look.py`)

Big's LiteRT file takes pictures and sound itself (no projector download). `look.py` times one
look on a phone and weighs what the picture and sound encoders cost:

```bash
./look.py --device <serial>                    # the stock picture; CPU and GPU, three
                                               # cells each
./look.py --device <serial> --backends gpu --picture my.jpg --ask "What colour is it?"
```

Each cell is one launch of the app's look probe (`LookProbeRequest`). It loads the LiteRT file
on one backend, asks its question twice, and writes the load time, each first word, each whole
answer and what the app weighed once it had answered. Three cells a backend tell the costs
apart: a look; the encoders loaded but no picture shown; and no encoders at all. The weight is
read after the answers, never straight after the load: the weights are paged in as they are
used (the emulator read less for a load with the encoders than for one without). The table also
says how many of the driver's looks found the app in front while the probe was still answering,
as the scorecard does: a cell behind another app ran on the small cores.

The look cell is wired like the app (since 2026-12-09): the model loads for text alone, and the
first look frees it and loads it again with the encoders. So a look's "first word" carries that
second load, and a line under the table says how much of it that was; "asked again" is the look
after it, with the encoders already in. The app waits because of what this tool read on a Pixel
9a's GPU that day: with the encoders loaded, the first text answer after a load began at
2.1–2.3 s against 0.7 s, and the app held 500–635 MB more (two runs). On its CPU they cost a
text answer next to nothing (0.8 s against 0.7 s, 105 MB).

The stock picture is three shapes drawn by `look_shapes.py` at run time, so no image sits in
the repo and nothing of anyone's is in it. With it, the driver checks that the answer names at
least two of the shapes. That is a check that the model saw the picture at all, not a score.

The probe passes the same door as a run (`EvalAccess`): on the optimized build the picture goes
into the app's own outside eval folder, the app deletes it once read, and a launch that names
both a fixtures file and a picture is refused. The driver takes everything off the phone
afterwards. The LiteRT file must already be on the phone (the chat's engine row fetches it).

## Reading the scorecard

Pass/fail counts per kind × cell, median latency, and the failures list with
each failure's own reason (never just a bare fail). Two tripwires exist
because the day's real bugs don't show up as ordinary failures:

- **BROKEN** — median output tokens across a cell < 8. This is the SVE2
  broken-logits shape: `<think></think>` + immediate end-of-generation on
  every fixture, regardless of what was asked. A model "passing" fixtures at
  6 garbage tokens because nothing checked the token count would be worse
  than the bug itself.
- **THINKING RUNAWAY** — median thinking-block length across a cell > 2000
  chars. The spent-the-whole-budget-reasoning-and-answered-nothing shape.

## Adding a fixture kind

`kind` is a free string on the Kotlin side (`EvalKind` lists the ones this
harness ships with, but the parser and scorer accept anything) — a new kind
needs no code change, just fixtures. Add `mustContainAny`/`mustCallTool`/etc.
per the vocabulary above; `scorecard.py` groups by whatever kinds it sees in
the results.
