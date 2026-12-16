# The clock tool's gate, on a blind set (2026-12-15)

Found reading the first multi-turn eval: "What colour is the sky on a clear day?" was answered
"Blue" and then "Current time: 6:03 PM". The time tool was offered on its description's words
("date", "day", "time") beside any "what".

`blind-set.json` is 120 messages written by a fresh agent that was told not to read the code: 40
that need the phone's clock or calendar, 80 that only hold a time-ish word.

| | clock asks missed (of 40) | clock offered wrongly (of 80) |
| --- | --- | --- |
| before | 16 | 20 |
| after (`ClockAsk`) | 6 | 0 |

Before, the misses were asks with no "what" or no clock word ("how many days until Christmas",
"is it the weekend yet", "date?", "tiem pls"), and the wrong offers were "time complexity of
quicksort", "what a time to be alive", "take your time, no rush" and the like.

The 6 still missed are sums on the calendar, not questions about now: "what's the date next
Friday", "what was the date yesterday", "what will the date be in two weeks", "what day of the week
does the 25th fall on this month", "what's the date on Monday", and "quick, what time have you
got". The prompt already carries today's date, so the brain answers those without the tool; how
well it does the sum is not measured here.

`ClockGateBlindSetTest` holds 6 and 0 as floors. The set has now been read: a later change to
`ClockAsk` wants a new one.
