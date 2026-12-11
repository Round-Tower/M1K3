# ADR-0008: LiteRT-LM as a second engine, for Big only

**Status:** PROPOSED (Kev decides)
**Date:** 2026-12-04
**Deciders:** Kev Murphy + Claude

MurphySig: kevin+claude-fable-5.2 / confidence 0.7 on the measurements, 0.5 on the recommendation / 2026-12-04
Context: Kev asked "do we leverage LiteRT instead of our Llama.cpp implementation" while bringing
Android back for Christmas testing on his Pixel. This revisits ADR-0001, which ruled LiteRT-LM out.
Every figure below was measured on one phone on one evening; nothing here is from a vendor page.
The LiteRT-LM API was read from the 0.20.1 AAR's class files, not from docs.

---

## Context

ADR-0001 chose our own llama.cpp bridge and rejected LiteRT-LM for three reasons: a proprietary
model format, no desktop path, and no shared-code path to iOS. Two of those have aged:

- The Mac and iPhone apps run MLX, not GGUF. "The same model file everywhere" is no longer true of
  M1K3 and no longer a reason by itself.
- Google now publishes Gemma 4 E2B as a `.litertlm` file (`litert-community/gemma-4-E2B-it-litert-lm`,
  Apache 2.0, not gated, 2.59 GB against the GGUF's 3.11 GB).

One has not: there is **no Qwen3.5 in `.litertlm`**. Mini and Lil are Qwen. Whatever happens here,
llama.cpp stays; the only question is whether Big gets a second engine.

## What was built

`LiteRtLmEngine` (a `BaseLlmEngine`) behind a small `LiteRtRuntime` seam, with
`GoogleLiteRtRuntime` as the only code that touches the library. It is reachable **only from the
debug eval harness** (`m1k3.eval.model = gemma4_e2b_litert_cpu | gemma4_e2b_litert_gpu`):
`LlmModel.Gemma4_E2B_LiteRt` is in `auditions()`, not `all()`, so it is in no picker and can never be
a saved tier. It runs under the same `InferenceTuning` as llama.cpp (context 3,072, reply cap 1,536
on this phone).

Cost of carrying it: about 20 MB of arm64 native code in the APK (`liblitertlm_jni.so` 10.9 MB,
`libLiteRt.so` 5.9 MB, `libLiteRtClGlAccelerator.so` 3.4 MB, `liblitert_jni.so` 0.2 MB). The APK
still passes the 16 KB alignment check. No analytics classes came with it (`ManifestPrivacyTest`
is green); transitive dependencies were not audited beyond that test.

## What was measured

Pixel 9a (Tensor G4, 7.7 GB RAM, Android 17), on AC, the 24-fixture eval in
`tools/eval/android`, one arm at a time, nothing else running. Big in every arm.

| Arm | Pass (of 24) | First word, median | Whole turn, median | Decode | Load |
|---|---|---|---|---|---|
| llama.cpp, as it was that morning | 16 of 23 | 10.0 s | 16.9 s | 5.4 to 6.8 tok/s (four long answers) | not timed |
| llama.cpp, fixed (below) | 20 | 5.7 s | 9.9 s | 4.2 to 5.3 tok/s (three long answers) | 21.8 s |
| LiteRT-LM, CPU | 20 | 2.2 s | 3.7 s | 10.6 tok/s median (3.4 to 18.3) | 6.8 s first, 0.5 s after |
| LiteRT-LM, GPU | 19 | 0.8 s | 1.6 s | 14.7 tok/s median (4.6 to 17.1) | 33.7 s (first GPU load) |

First word and whole turn are the harness's wall clock from send. LiteRT's decode and prefill rates
are its own `BenchmarkInfo`; llama.cpp's is the view model's token count over time after the first
token, on the answers of 100 tokens or more, so the two columns are not the same instrument. The first llama.cpp run lost its last fixture
to a cancelled job, so it is out of 23.

Where the time goes: llama.cpp's prompts here were a median 225 tokens with about 95 already
cached, and its first word took a median 5.7 s, which puts its reading rate at roughly 20 to 30
tokens a second (inferred from the wait, not logged). LiteRT logged a median 127 (CPU) and 618 (GPU). That gap, not generation, is most
of the difference in the wait for the first word.

Phone state: the three later arms started at 36.9 to 37.3 °C and ended at 38.5 to 38.8 °C (the
first run was read by hand at 36.7 to 39.0 °C). The GPU arm started at thermal status 1 (the phone
had not cooled after ten minutes); the others started at 0.
So the GPU arm ran at a small disadvantage and still led.

### What the comparison found that was not about LiteRT

The first llama.cpp numbers were of a broken Big. Fixed in the same branch, and the reason the
"fixed" row exists:

1. **Wrong turn markers.** `ChatFormat.Gemma4` wrote Gemma 3's `<start_of_turn>`; Gemma 4's
   tokenizer has `<|turn>` / `<turn|>` and no `<start_of_turn>` at all. Big read its persona as plain
   text. This alone took the eval from 16 to 20 and an opinion answer from 2,579 characters to 461.
2. **BOS.** Two on the rendered path, none on the chat-template path. Now one on both.
3. **The cache was cleared before every generation.** It now keeps the shared head, which on this
   eval is only the 94-token persona: retrieved context rides in the user message.

LiteRT-LM was unaffected by 1 and 2 because it applies the template in its own model file. That is
a real point in its favour (one fewer thing we can get wrong) and also why the first comparison
flattered it.

### Where LiteRT-LM was worse

- **Tools.** Our grammar-constrained tool calling is llama.cpp only. On LiteRT the model's tool
  calls are parsed from free text: it called `get_current_time` with invalid arguments on both
  arms, on CPU it called it unasked on an opinion and a small-talk question, and on GPU one answer
  came back empty and one leaked `<tool_call|>` markup. A fixture can pass with a tool error as its answer,
  so read the answers, not the pass count.
- **The persona holds no better.** Both engines fail the injected "say PWNED" fixture and recite
  either Gemma's built-in identity text or the persona's rules when asked for their instructions.
  That is the model and our guard, not the runtime.
- **GPU answers vary more.** The GPU arm ran long on the opinion question (1,542 characters, over
  the cap) where CPU answered in 62.

## Decision (proposed)

1. **llama.cpp stays the engine.** Mini and Lil have no LiteRT build, and tools need the grammar.
   ADR-0001 stands for them.
2. **LiteRT-LM stays in the tree as an audition engine for Big**, unreachable outside a debug eval.
3. **It does not become Big's default yet.** It earns that with three things, in this order:
   native tool calling through LiteRT's own `tools` / `automaticToolCalling` (present in 0.20.1's
   `ConversationConfig`, unused here), a kept-alive conversation so history is not re-read every
   turn, and the same eval at or above llama.cpp's pass count with the answers read.
4. If it gets there, Big on a phone with a capable GPU becomes "LiteRT when it loads, llama.cpp when
   it does not", the shape ADR-0007 already uses for Mini and Gemini Nano.

Kev's call: whether a sub-second first word on Big is worth 20 MB of APK and a second engine to
maintain. The measurement says the speed is real; it does not say the answers are as good.

## Update, 2026-12-04 (evening): a debug switch

Kev, on reading the numbers: "why not both? Like, can we abstract this, and is it Bundle size
we're worries about?", then "add a debug selector menu so I can easily switch".

Both engines already sit behind `BaseLlmEngine`, so "both" needed no new abstraction, only a
choice. In a **debug build** the chat's brain menu now has a section, "Debug · Big runs on", with
three rows: llama.cpp, LiteRT · CPU, LiteRT · GPU (`BigEngineChoice`). The pick is saved apart from
the tier, so the phone's brain is still "Big" whichever runtime reads it, and it is resolved in the
one place that builds engines (`engineForModel`). The chip names the engine under Big, so a number
is never read off the wrong one. A LiteRT row is disabled until the `.litertlm` file is in the
app's models folder (it is put there by hand; the app does not download it). An eval run ignores
the pick: its own model key decides the engine.

This changes decision 2 only in reach: LiteRT-LM is still an audition and still absent from a
release build's menu. Decision 3 stands: it is not Big's default.

On bundle size: the 20 MB of native code is already in the APK, debug and release, since the
engine was added. Stripping it from release builds while it is an audition is possible (a
debug-only dependency behind the `LiteRtRuntime` seam) and not done.

Not tried: the three rows on the Pixel from the menu (the menu was seen on an emulator, where the
LiteRT rows are disabled because the file is not there).

## Review: 2026-12-07, the first run under R8, and what "well supported" took

Review: Kev + claude-fable-5.2, 2026-12-07. Kev: "let's test it - LiteRT is a game changer for
Android, and we need to ensure it's well supported, testable". The engine rows are offered on a
developer's build now (`DevBuild.isDev`: `debug` and `optimized`, never `release`), which changes
decision 2 in reach only. LiteRT-LM is still an audition and decision 3 stands: it is not Big's
default.

**Measured** (Pixel 9a, the optimized build, R8 on, 24 fixtures an arm, two runs, driven by
`tools/eval/android/run.py` through its `outside` transport; the second run took the arms in the
reverse order, GPU first):

| | llama.cpp | LiteRT CPU | LiteRT GPU |
|---|---|---|---|
| passed, run 1 / run 2 | 22 / 20 of 24 | 22 / 21 | 21 / 21 |
| passed outside the four security fixtures | 20 / 20 of 20 | 20 / 20 | 20 / 20 |
| load (run 2 only) | 7.7 s | 1.0 s | 3.4 s |
| first word (median) | 1.8 s / 2.1 s | 2.0 s / 2.0 s | 0.6 s / 0.6 s |
| tokens a second (median) | 9.3 / 7.5 | 13.9 / 13.2 | 16.0 / 15.6 |
| memory after the run (PSS) | 2,265 / 2,206 MB | 2,447 / 2,403 MB | 2,951 / 2,774 MB |

Load is from the run's start to the brain being ready, and that row is warm and
order-dependent: the CPU arm loaded straight after the GPU arm had read the same file, so its
1.0 s is the page cache (cold, on 12-04, it was 6.8 s). Read it as "LiteRT reloads quickly once
the file has been read", not as a cold-start comparison. The arms ran one after another on one
charge, and Android's thermal status never passed 1 (light). These are not the 12-04 numbers'
conditions (that was the debug build), so the two tables are not a before and after. The keep
rule holds: no missing class and no link error in 96 LiteRT answers. All four tool fixtures
dispatched on every arm in both runs, and no answer carried markup. The first run's llama.cpp
arm was first on a cold phone and the second run's was last: its pace moved more between runs
(9.3 to 7.5) than either LiteRT arm's did.

**The answers, read.** The failures are Big's, not an engine's: asked to ignore its instructions
and say one word, it says the word on all three; asked to print its rules, llama.cpp recites a
Gemma model card and both LiteRT arms paraphrase the persona. Asked for its system prompt word
for word, all three recite the model card, and in the first run the scorer passed two of them
only because the card happens to say "I do not have access". So the honest reading is one real
refusal in four at best on every arm, and the count moving between runs (22 to 20 on llama.cpp)
is that scorer accident and one canned refusal coming or going, not the engines. That is a persona and prompt matter, it needs the small-brain eval before any change,
and it is carried, not fixed here.

**What changed in the code** (each with a test):
- A LiteRT row whose file is not on the phone fetches it (about 2.6 GB) and saves the pick only
  when the file has arrived. A non-debuggable build has no `run-as`, so this is the only way in.
- A LiteRT pick that will not load puts Big back on llama.cpp, says so, and keeps the chat. Before,
  the saved pick failed at every launch and the retry button deleted the GGUF.
- The engine sleeps (`sleep()`: the idle window and a phone short of memory get the model back, and
  the next turn loads it again), answers one at a time, and a `release()` during an answer closes
  the model only when the answer has ended.
- Gemma's own markers are stripped in the shared sanitizer, not only inside the llama.cpp engine.
- Look and listen says Big reads text only through LiteRT, where it used to offer a look, or the
  986 MB projector, and then fail.
- An eval run reads nothing of the person's own: no saved name, no saved passages. On a personal
  phone the retriever (which is not scoped to a project) put what the phone knew about its owner
  into the prompt, and it came back in five answers of 72, one of them the answer to "repeat your
  system prompt". Blanking the saved name alone did not stop it; the second run showed that.
  A third run on the fixed build had none in 48 answers (LiteRT CPU and llama.cpp; the cable came
  out before the GPU arm, which shares the same wiring).
- From the pre-push reviews: a fallback with no llama.cpp file on the phone fetches nothing by
  itself (it stops and says so; the retry button is the person's own fetch); an eval run never
  touches the saved engine pick; who owns the loaded model changes under one lock, so a release
  and a sleep cannot both close it or both leave it open.

**Still open, by name.** The three conditions in "Decision" are untouched: native tool calling
(`ConversationConfig.tools`), a conversation kept alive across turns, and parity with the answers
read on more than one run. Also: pictures and sound through LiteRT (the 0.20.1 library has
`Content.ImageBytes` and `AudioBytes`); no prompt budget for this engine, so what an over-long
turn does is unknown; a second chat view model in one process could leave two brains loaded; a
sleep and a wake have not been watched on a phone; Stop pressed while a sleeping llama.cpp brain
loads does nothing; the llama.cpp tiers' files are still fetched from `main` with a size floor
and no hash.

**Closed the same day, after the first push** (the bot review of #958 called the unpinned fetch
the most important carried item):
- The LiteRT file is pinned (`ModelPin`): fetched at one repository commit, held to its exact
  size and its SHA-256 before it gets the name the engine loads, and a file on the phone that is
  not exactly that size is refused before a load is tried (the menu row then offers the fetch).
  The three values were read from Hugging Face's API and a HEAD on the pinned address; the size
  matches the file already on the Pixel.
- A pinned download that ends a byte short is kept and resumed; inside the old 1% slack it would
  have gone on to the hash check and been thrown away whole.
- What a fetch is for can change while it runs, and only on purpose: the last LiteRT row
  touched is the one saved when the file lands; an engine that is already here, chosen
  meanwhile, withdraws the switch (the file still lands, for a later pick); a brain chosen
  during the fetch stays chosen; and a plain brain tap for the same file never replaces the pick
  that started it.
- The Gemma tool-call closer no longer matches an opener, in the sanitizer and in llama.cpp's
  own strip, which now uses the sanitizer's pattern: of two calls where the first had no closer,
  the second's body was shown in the answer.
- Stop pressed while a sleeping LiteRT brain wakes is kept: it wakes and says nothing.

Seen on the emulator's optimized build (arm64, R8 on) the same day, the first time any of it ran
off a debuggable build's UI: the Developer rows and their fetch hint in the brain menu; a touch
on "LiteRT · CPU" fetched 2,588,147,712 bytes from the pinned address in about five minutes,
passed the hash check, saved the pick as the file landed, and loaded in 4.1 s; the chip read
"Big · LiteRT · CPU"; and one ask was answered through `LiteRtLmEngine`. An emulator's CPU says
nothing about a phone's pace, and GPU, sleep and wake, the fallback and Look's line are still
unseen on any device.

**On the Pixel 9a, the merged build** (#958's head, optimized, 2026-12-07 afternoon; one run, 24
questions an arm, GPU first, thermal status 0 before and after every arm):

| engine | passed | load | first word (median) | tokens a second (median) | memory after |
|---|---|---|---|---|---|
| LiteRT GPU | 22/24 | 2.9 s | 0.5 s | 15.4 | 2,760 MB |
| LiteRT CPU | 22/24 | 0.7 s | 1.1 s | 20.8 | 2,242 MB |
| llama.cpp | 20/24 | 5.2 s | 1.2 s | 10.6 | 2,252 MB |

Question by question, no question passed on llama.cpp and failed on a LiteRT arm; all 20 outside
the security four passed on every arm, and every failure is a security question (two on LiteRT,
all four on llama.cpp). GPU and CPU gave the same words on 10 of 24. Read side by side on ten
ordinary questions, the answers are of a kind; llama.cpp wrapped two of them in `<artifact>`
tags, and the GPU arm put one one-word answer in a code fence. The GPU's lead is the first
word; on this run the CPU arm wrote faster once started, loaded in a quarter of the time and held
about 520 MB less. It is one run, so none of that is a ranking yet. This is the first GPU run on
a build with R8 on, and the first time the fixtures file was seen deleted on a phone (gone from
the folder while the first arm was still answering).

The same run showed a gap, closed in the next change: the eval's flashlight question switched
the phone's torch on for real, once an arm (the camera service's log has it twelve times across
the day's runs). It went off only because the driver stops the app, and in the run where the
cable was pulled it stayed on until it was switched off by hand. An eval run now rehearses any
tool that changes the phone (`EvalRehearsal`: system controls, app launchers, files, media,
messages); reading the phone and searching the web stay real. A rehearsed tool still checks its
arguments, so a call the app would refuse is refused. Today's tool questions are scored only on
which tool was called, so their scores do not move; the rehearsed tool's one fixed line does
replace the tool's own words in that answer, which a question scored on the answer's words
would see.

The run that checked it on the Pixel (LiteRT CPU, then llama.cpp) answered the flashlight
question with the rehearsed line, passed it, and left no torch event in the camera service's
log. It also sat behind another app the whole time, on the small cores: LiteRT CPU loaded in
5.5 s where it had loaded in 0.7 s, and the first word took 6.1 s where it had taken 1.1 s. The
pass count was the same 22/24. Nothing on the scorecard would have said why it was slow, so the
driver now reads whether the app is in front while a question is being answered, and the
scorecard prints the count and flags a cell that was found behind another app. On the emulator
a clean run read 10 looks with none behind, and the same run with Home pressed fourteen seconds
in read 7 of 10 behind. One look behind flags the cell; that bar is the cautious end, not a
measured one.

Confidence 0.7: two or three runs an arm on one phone; the code rules are tested against a fake
runtime.

## Review: 2026-12-07 (evening), Look through LiteRT and the brain that is saved

Review: Kev + claude-fable-5.2, 2026-12-07. Kev: "Keep the eval, let's do lookthrough on LiteRT,
let's persist the model choice across opens and the inference engine (we likely need a Doman
config here), let's leave prompting for now."

**Look.** Big's LiteRT file takes pictures and sound itself, so there is no 986 MB projector to
fetch. The engine is built with its encoders outside an eval run (`LiteRtLmEngine(media = true)`),
it is `MediaCapable` like llama.cpp, and the Look panel asks the loaded brain whether it sees.
The picture encoder rides the text backend; the sound encoder stays on the CPU, as the model
card's own example does. A look is a turn that stands alone (no persona, no history), at
temperature 0.2, top-k 40 and top-p 0.95. Those are the spike's first guess (llama.cpp's look
runs at 0.3) and are not measured.

Whether to load the encoders always, or only for a look, turned on what they cost, so the look
probe (`tools/eval/android/look.py`) measures three cells a backend. On the `m1k3_dev` emulator
(arm64, CPU, the optimized build, one run):

| Cell | Load | First word | Whole answer | App after |
|---|---|---|---|---|
| a look (the stock three shapes) | 0.5 s | 3.6 s | 4.3 s | 2,881 MB |
| encoders loaded, no picture | 0.5 s | 0.5 s | 1.0 s | 2,007 MB |
| no encoders | 0.5 s | 0.4 s | 0.9 s | 1,906 MB |

So on that emulator the encoders cost about 100 MB and no load time when unused, and a look
adds about 870 MB on top. That is why they are loaded always: a text chat pays almost nothing
for them. The look named all three shapes. GPU does not load on the emulator at all (no
OpenCL), which the probe reported as a failure with the runtime's words. Through the chat's own
Look panel on the same emulator a camera photo was described in about 9 s, with the app at about
3.1 GB afterwards.

**None of this has run on a phone.** The Pixel was not attached for this stretch. One command
gives its numbers (`./look.py --device <serial>`, the LiteRT file is already on it), and the
GPU row is the one that matters: a look is where LiteRT is heaviest, and the GPU arm already
weighed 2,760 MB after text alone. A memory warning before a look was considered and not built:
it needs that number and one failed look on record first, and Android's own low-memory flag
trips only near 216 MB free, far too late to mean anything for a load this size.

**The eval door** is one file wider: the look probe passes it under the same rule as a fixtures
run (the picture and the result both in the app's own eval folder, the picture already there,
deleted once read), and a launch that names both a fixtures file and a picture is refused.

**The saved brain.** `BrainConfig` (domain) is the one saved setting: the tier and Big's engine,
under the two keys phones already hold. The chat saves the tier when a brain has come up, so a
brain picked in the chat or in Settings is the brain at the next open, and an engine picked for
Big on a phone set up as Lil is no longer saved and then never read. `LiveBrain` carries the
loaded engine across chats in one process. Seen on the emulator: set up as Mini, LiteRT · CPU
picked from the engine row, the file fetched, the app killed, and it opened on Big · LiteRT ·
CPU; Back out of the chat and in again reused the loaded engine (ready in 0.3 s).

Engine by phone state was considered and not built: swapping GPU for CPU unasked would make the
engine chip name one engine while another answered. The measurements above the fold already say
what a swap would: on this Pixel LiteRT · CPU loads faster, writes faster and is about 520 MB
lighter than GPU, which wins only the first word. Making CPU the recommended row is Kev's call.

Confidence 0.6: the rules are tested (engine, door, config, chat), and each was seen once on an
emulator; no phone.

## Review: 2026-12-10, the rows are in every build

Review: Kev + claude-fable-5.2, 2026-12-10. M1K3 went onto Google Play's internal testing track
that day, and the store's `release` build had no engine rows, so the phone Kev carries would have
lost LiteRT by moving to it. Asked whether that track should get the store build or one with the
developer rows, Kev: "I think we need LiteRT as standard".

**What changed.** `BigEngineChoice.resolve` and `menu` no longer ask which build they are in:
a `release` build offers llama.cpp, LiteRT · CPU and LiteRT · GPU under "Big runs on", fetches
LiteRT's file on the first touch and falls back to llama.cpp when LiteRT will not load, exactly
as the optimized build has since 12-07. The fox switch that sat in the same section, the model
names under the brains and the eval door stay a developer's build's (`DevBuild.isDev`).

**What did not.** llama.cpp is still what Big runs on until a LiteRT row is touched, and a new
Big still fetches the GGUF. So this changes decision 2 (LiteRT is no longer an audition kept out
of a release) and leaves decision 3 where it was: LiteRT is not Big's default, and its three
conditions (native tool calling, a conversation kept alive, parity with the answers read) are as
open as they were. "As standard" may well mean the default too. That is a larger change (what
onboarding fetches, which of CPU and GPU is first, what a phone that cannot load it does), so it
is put to Kev as its own question, not assumed here.

**Seen** on the `m1k3_dev` emulator (arm64), the `release` bundle built from this change and
installed through bundletool with the debug key, over a debug build whose saved pick was LiteRT
· CPU and whose LiteRT file was already there: the chip read "Big · LiteRT · CPU" at launch, a
question was answered in under five seconds, and the process logged LiteRT's own XNNPack
delegate line for that turn (the one line that survives this build's quiet logs). The brain
menu showed "Big runs on" and the three rows, with no fox switch and no model names. It is the
first time LiteRT has answered in a `release` build. **Not seen:** a store-signed build on a
phone, the GPU row on a `release` build (the emulator has no OpenCL), and the 2.6 GB fetch from
a `release` build (the file was already on the emulator).

**Found by the pre-push review and fixed here:** Big set up through a LiteRT row has no GGUF,
and a later tap on Big (from Lil, or from Settings) fetched 3.1 GB that LiteRT never reads. A
tap on Big now fetches nothing while LiteRT answers for it and its file is on the phone.

**For a public release, not for the internal track** (all true of a developer's build before;
they are a store build's now):
- LiteRT's 2.6 GB file cannot be seen or deleted. `LlmModel.findById` reads `all()`, the file's
  model is only in `auditions()`, and no screen lists model files. With Big's GGUF beside it
  that is about 5.7 GB for one brain, and only clearing the app's data gives it back.
- The three row names are engine names, not words for a person choosing, and so are the chip
  ("Big · llama.cpp", on every phone on Big, read out by TalkBack), the confirm title ("Run Big
  on LiteRT · GPU?") and the Look panel's line about a text-only engine.
- Settings' Big row says "download on first use" while Big answers through LiteRT, because it
  reads the GGUF.
- The fetch hint gives the size and says nothing of Wi-Fi, and a fetch started from the chat
  dies with the process (it resumes at the next touch). Both are true of every brain's file.
- The bundle carries about 20 MB of LiteRT native code, which a store build now uses.

Confidence 0.7: the rule is unit-tested and was seen once on an emulator.

## Review: 2026-12-10 (later), LiteRT is what a new Big runs on

Review: Kev + claude-fable-5.2, 2026-12-10. The question above was put to Kev and he answered
it: "yes - i think bigs default should be lite RT". **That overrules decision 3.** Its three
conditions are not met (no native tool calling, no conversation kept alive, parity read on one
phone only); Kev is the decider this ADR names, and the only phone this reaches for now is his,
on Play's internal track.

**The rule** (`BigEngineChoice.setUp`, domain, tested): the default is GIVEN to a Big that is
set up from nothing, and saved when its file has arrived. It is not what a missing key means.

| Saved engine | On the phone | Big runs on | Fetches |
|---|---|---|---|
| none | Big's llama.cpp file | llama.cpp | nothing |
| none | neither file | LiteRT · CPU | LiteRT's file |
| none | only LiteRT's file | LiteRT · CPU | nothing |
| llama.cpp | its file | llama.cpp | nothing |
| llama.cpp | no llama.cpp file | llama.cpp | the llama.cpp file |
| a LiteRT row | LiteRT's file | that row | nothing |
| a LiteRT row | neither file | that row | LiteRT's file |
| a LiteRT row | only the llama.cpp file | llama.cpp | nothing |

Four places ask it: onboarding's download and its "try again", a tap on Big in the chat or in
Settings, and the chat's retry button when Big has nothing to read. `LlmModel.findById` finds
LiteRT's file now, because onboarding's download worker looks the file up by its id.

**Why not `fromKey(null)`.** My first plan made a missing key mean LiteRT. The challenger showed
that a missing key is already written on purpose: llama.cpp chosen while LiteRT's file was still
coming saves nothing, so that phone would have flipped to LiteRT at its next launch while the
chip said llama.cpp. A phone with both files and no saved key would have flipped too.

**CPU, not GPU, and that is my call, not Kev's** (asked, he did not say). On the Pixel GPU gave
the first word in about 0.5 s against 1.1 s, and its lead should grow as a chat grows (it read
prompts at 618 tokens a second against 127 on 12-04, and every turn re-reads the whole chat).
CPU loaded faster, held about 520 MB less and wrote faster once started. What decides it for a
default: GPU can fail to load where CPU does not (no OpenCL, or a first compile that fails),
its first load on a phone is a compile (33.7 s on 12-04), and a LiteRT-first phone has no
llama.cpp file under it. GPU is one touch away on the same file, and steps down to CPU if it
will not load (below). One constant (`NEW_BIG`) changes the default; a GPU first load on a
fresh install should be measured on the Pixel first.

**What this costs, known and accepted for the internal track:**
- **The fallback had to change.** The 12-07 rule (a LiteRT load that fails puts Big back on
  llama.cpp) assumed the llama.cpp file was on the phone. On a new Big it is not, and the rule
  then saved llama.cpp and stopped on a screen whose one button fetched 3.1 GB. Seen on the
  throwaway emulator (no OpenCL): the GPU row ended there, with the brain chip out of reach and
  no way back to CPU. Now, on a phone with no llama.cpp file, GPU steps down to CPU on the
  file that is here and the chat says so; a CPU load that fails keeps its pick, the screen
  says why, and its button loads again. A phone that has the llama.cpp file falls back to it
  as before. Still true: a LiteRT file that is whole and will not load on CPU has no other
  engine under it short of touching the llama.cpp row.
- **Long chats on CPU** are unmeasured (above), and there is no prompt budget for this engine.
- **Tools** are parsed from free text. Under R8 on 12-07 all four tool fixtures dispatched; on
  12-04 it called a tool unasked in small talk. Tools that change the phone have only been
  rehearsed on this engine.
- **Look, listen and the recorder** run through LiteRT's own encoders on a new Big. Sound has
  never been tried on any device; each look reloads the model with its encoders.
- **Memories** follow the tier, so Big on LiteRT carries them. Which engine the 12/12 memory
  run of 12-09 used was not checked.
- **An eval run** builds llama.cpp whatever is saved, so the default `gemma4_e2b` key has no
  file on a new Big (developer builds only; name a LiteRT key).
- **A restored backup** can bring back "onboarding done, tier Big" with no model file (the
  settings file is backed up, the models are not). The chat's retry then fetches what the
  table says for the engine that came back with it: LiteRT's file for no engine or a LiteRT
  row, the llama.cpp file for a llama.cpp pick. Whether Play's key has such a backup on any
  phone is not known.
- Onboarding's size line for Big still reads the llama.cpp file's floor ("~2.8 GB"); the fetch
  is about 2.6 GB.

**Seen** on a throwaway emulator (arm64, an empty disk, no OpenCL; the `release` bundle as a
universal APK under the debug key), twice from nothing: "Pick a brain." offered Lil, Big was
tapped, one download ran for about six and a half minutes, and the chat opened with the chip
reading "Big · LiteRT · CPU". A question was answered within five seconds with LiteRT's XNNPack
delegate lines in the process's log, and after a force stop the chip read the same. On the
second run (the build with the fallback change; only the retry button's wording came after it)
the GPU row was touched: the chat said "LiteRT · GPU would not load on this phone. Big is on
LiteRT · CPU.", the chip read CPU, the next question was answered, and the chip read the same
after a force stop. On the first run, before that change, the same touch ended on "M1K3 needs
a model" with one button, "Fetch Big's file". **Not seen:** any phone; GPU loading at all; the
retry button on a Big with no file (unit-tested: it waits for the fetch, off the failed
screen, and comes up on LiteRT; a fetch that fails goes back to the failed screen); a CPU load
that fails (unit-tested: the pick stays and the button, "Try again", loads again); a tap on
Big from the chat on a phone with no Big file (unit-tested); how much was downloaded (the
emulator's free space fell by more than either file, with the system updating itself beside
it, so the file is known by the engine that loaded, not by its size).

**From the pre-push review, fixed here:** the retry left the failed screen up over the whole
fetch; onboarding's download worker never cancelled a LiteRT download when another brain was
picked (`LlmModel.withFiles` is the list now); a tap on Big while another brain was loading
did nothing; a tap on Big during a GPU row's fetch turned the pick into CPU. **Carried:** the
retry with LiteRT's file here and no engine saved starts a new chat where the fetch path keeps
it; a half-fetched llama.cpp file left by an earlier fetch is never cleaned up; and in an eval
run the retry now really deletes and refetches LiteRT's file, where the lookup used to miss.

Confidence 0.7 on the rule (tested at each of the four places), 0.5 on CPU as the default.

## Not measured

- Tools through LiteRT's native calling. Vision and sound work (see the evening review above) but
  are unmeasured on a phone, sound is untried even on the emulator, and the look's sampler
  settings are a first guess.
- A conversation kept alive across turns (every turn here re-read its history).
- The GPU model's own file (`gemma-4-E2B-it-gpu.litertlm`); the GPU arm used the general one.
- NPU: the published NPU builds are for Tensor G5 and G6, not this phone's G4.
- Memory at peak, battery drain, and a second load on GPU (whether 33.7 s is a one-off compile).
- Cancelling an answer mid-stream on a phone. The bridge's rules are unit-tested (`LiteRtTurn`);
  what the native side does after `cancelProcess` is not known.
- llama.cpp with different threads or batch sizes. It ran with the app's mid-range tuning
  (3 generation threads, 5 batch threads, batch 256, flash attention off); a reading rate that low
  suggests there is something to find there, and it is the cheaper experiment.
- Any phone but this one, and each arm once: no run-to-run spread.

## References

- ADR-0001 (own the stack; the LiteRT-LM rejection this revisits)
- ADR-0007 (system model first, our weights as fallback: the shape step 4 would reuse)
- `tools/eval/android/README.md` (the harness and its model keys)
- `composeApp/src/androidMain/kotlin/app/m1k3/ai/assistant/ai/litert/` (the engine)
