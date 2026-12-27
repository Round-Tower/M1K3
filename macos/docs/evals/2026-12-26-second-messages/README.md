# 2026-12-26: the second message of a chat, on Lil and on Big

Every chateval question so far was a first message. This is the first look at the second one: "Where?", "and
tomorrow?", "who got the tries?". 45 chats with a scripted first exchange (`--kinds second-message`), so every arm
answers the same chat: 15 ask for something already said, 5 edit what M1K3 wrote, 8 carry a sum on, 11 need the web,
6 need the Mac or the user's notes. German, French, Spanish and Portuguese have three each.

M1 Max 64 GB, macOS 27.2.1, Release, `--router dispatch`, commit cca01c17. Order: Lil off, on, on, off (twice a
question), Big off, on (once). "On" is the quick pick. Tools are stand-ins with fixed answers.

**The quick pick does no harm here, and hardly speaks. The trouble is the route behind it: Apple's picker reads the
newest message alone, so it runs a tool on most chats that need none and misses the web on some that do.**

| | Lil off | Lil on | Big off | Big on |
|---|---|---|---|---|
| Passes | 141 of 180 | 147 of 180 | 38 of 45 | 38 of 45 |
| Ran a tool on a chat that needed none | 84 of 112 | 80 of 112 | 21 of 28 | 20 of 28 |
| Web questions that reached the web | 28 of 44 | 28 of 44 | 7 of 11 | 7 of 11 |

- **The quick pick took 5 of the 45:** the date, the battery, "where am I", one edit, and "Who got the tries?", which
  it wrongly sent on with no tool. Apple's picker missed the web on that one too.
- **The tool it runs matches the bare words.** "Where?" about gannets read the Mac's location. "How big is the battery
  on it?" about a car read the Mac's battery. Six of the eight sums ran the calendar or the web, the other two the
  recent-activity list.
- **Four web questions never searched, on either brain, on or off:** who scored (English and Spanish), opening hours,
  the last train.
- **With no answer to hand, they make one up.** Sent to the user's notes for the try scorers, Lil named players on all 4
  asks and Big on its 1, though no note has any ("based on your records"). With no tool Lil still named some on 3 of 4;
  Big said it didn't know. Reaching the web is the fix, not staying quiet.
  (Added 12-27: the stand-in notes say "the user recorded the answer here" and give none, which invites a made-up name.
  The 3 of 4 with no tool are Lil's own.)
- Passes flatter the look-backs: 118 of 120 name the right thing on Lil, often with the user's town or dentist mixed in.

## Speed

On the five the quick pick took, first word: Lil 3.6 → 0.6 s, Big 4.7 → 1.8 s. Across all 45 there is no difference.
Rough: on battery until late in Big's off arm, with another build running for part of it.

## How it was marked

The questions were written before any arm ran and did not change. A review of the scorer afterwards found right answers
that would fail ("20cm") and wrong ones that would pass, so the scorer was fixed and all 450 saved answers marked
again. One question moved: "say that so my six-year-old would get it" now fails on "anthocyanins", 8 of 8 on Lil.
The stand-in battery has since moved from 64% to 71%, so that it can't pass for the car's 64 kWh.

45 chats by one author; the four translations are the model's own. Two arms differing by a few answers mean nothing.
`by-question.txt` has every mark and every tool run.
