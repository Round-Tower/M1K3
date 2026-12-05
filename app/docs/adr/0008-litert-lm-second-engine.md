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

## Not measured

- Tools through LiteRT's native calling; vision and audio (the model file has both encoders).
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
