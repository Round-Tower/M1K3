# Day two: what three spikes taught us

2026-12-28. The question was why anyone would open M1K3 again tomorrow (#919). Three
ideas were tried in one evening. None of them was judged to be the answer.

| Idea | Where | Verdict |
|---|---|---|
| A living face on the Home Screen | this branch (`FaceWidget.swift`) | Built and tested. Kev: "cool, but not sure it's on brand". Not in 2.0. |
| M1K3 speaks first when you come back | `spike/opening-message` | Worked on the phone in 1.5 s. Kev: "felt wrong". The app already reopens on the last chat, so the line repeats what is on screen. |
| The first widget spike | `spike/widget-face` | Superseded by the face above, except for its background-GPU test. |

## Found on a phone (iPhone 17 Pro, iOS 27.2)

- **A widget tap can wake the app with GPU work allowed**: 6 of 6 tries, five times over.
  From the plain background it was 0 of 6 ("not permitted"). Running an MLX brain that way
  has not been tried.
- **A widget extension can call Apple's on-device model itself**, in about 0.4 s.
- **The Simulator freezes widget timers.** Judge anything that moves on a phone.

## Found on a Mac, with Apple's on-device model

- **Let it decide or pick, never write unsupervised.** Asked whether a chat was left
  unfinished, it never said yes to a finished one (0 of 18) and caught 10 of 15 unfinished
  ones. Asked to write the line, it parroted, gushed and invented times
  (`2026-12-28-face-widget-lines.md`, 288 samples).
- When it wrote the offer to carry on, it got the direction wrong ("Shall I ask your mum?").
  Quoting M1K3's own last question back, picked by number, cannot be invented.

## Before turning one of these into a feature

All three assume the person already found M1K3 useful. The first session is about 99
seconds long, so ask first whether that is the better place to spend the time.
