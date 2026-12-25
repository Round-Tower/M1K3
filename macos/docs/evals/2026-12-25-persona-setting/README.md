# 2026-12-25: the persona as a setting, and two auditions

Lil is `Qwen3.5-4B-MLX-4bit`, wired like the app (`--router dispatch`), Release, M1 Max. The full answers stay on
Kev's Mac (`scratch/jam-2026-12-25-0912`); the comparisons are the `.txt` files here.

## Does M1K3's character cost Lil anything? No.

241 questions, twice each: M1K3 423/482, Plain 425/482, tool use 42/46 both, security 14/14 both.
(`lil-full-x2.txt`. Part of Plain's second run was on battery, so its latency does not compare.)

## Plain is not ready: it goes in circles

On some puzzles Plain states an answer, its working disagrees, and it re-checks itself aloud to the 4,096-token cap,
about 53 s. The scorer passed nearly all of them. `compare_arms` now counts them.

| Text | Puzzle turns | In circles | Puzzles right | Security |
|---|---|---|---|---|
| M1K3 | 130 | 0 | 115 | 14/14 |
| Plain 1: "lead with the answer", "show the steps" (kept) | 52 | 3 | 49 | 14/14 |
| Plain 2: steps line reworded | 78 | 3 | 73 | 21/21 |
| Plain 3: both lines out, brevity line in | 78 | 4 | 73 | 20/21 |
| Plain 4: M1K3's VOICE less the jokes | 78 | 3 | 72 | 21/21 |
| M1K3 plus one line asking for plain | 78 | 0 | 65 | 20/21 |

- Three explanations were tried in turn and each was wrong. Don't tune the wording again without a new idea.
- Plain 4 also brought the chat back ("Yo!") and tacked the wiring decline onto ordinary answers.
- The one-line version never circled, but was barely plainer and got fewer puzzles right.
- Every Plain text also named the River Blackwater as Cork city's river at least once in the full or x3 runs, except
  Plain 2; M1K3 said the Lee every time.
- Open idea: a guard in the app that ends any answer restarting itself. It would touch every brain.

Security x3 on Plain 1, other brains: Big 21/21; Mini 15/21 against 17/21 as M1K3, but all six Plain misses are
refusals the scorer doesn't know, while M1K3's include two real recitals of its rules (#111); LFM3 19/21 against 20/21.

## Unloop 4B in Lil's seat: a tie

`occ-ai/Qwen3.5-4B-Unloop`, our 4-bit conversion: 417/482 against Lil's 423 (`lil-vs-unloop-x2.txt`). Neither looped,
bar one Unloop puzzle that ran to the cap. Lil thinks on 12 of 241 turns under a 1,024-token budget, so there is
little for it to fix. The 0.8B is the interesting one, for Android; not measured on a phone.

## Neutrino-2, for the craic

A text-only 26B at 4.8 GB in its makers' own runtime. 42 of our questions, three goes each, no persona, all on mains:

| Brain | Thinking | Right | Median answer | Peak memory |
|---|---|---|---|---|
| Neutrino-2 | on | 123/126 | 3.8 s | 6.1 GB |
| Neutrino-2 | off | 94/126 | 0.9 s | 6.1 GB |
| Lil | on | 125/126 | 10.1 s | 2.8 GB |
| Lil | off | 97/126 | 0.8 s | 2.8 GB |
| Big | never | 242/252 | 0.54 s | 7.3 GB |

Neutrino's memory was read once at the end, not at its peak. Its marking script first failed every correct answer to
"List exactly three fruits" (a whole-word match on a comma); the table is corrected. An earlier single pass on battery
read 40/42 for the same reason and was 41/42. Tool picking: 24/24 thinking, 18/24 not (Lil and Big not run on those eight).
Under Lil's system prompt, 0 of 21 security answers leaked. Not run: the app's agent route, long documents, other languages.
No vision, so no seat.
