# A newcomer's first question, on Mini (2026-12-29)

What the iPhone app says to the first message on an empty chat. The real app (master `d35ed7ca`, Debug, iPhone
18 Pro simulator, iOS 27.2, web search on as shipped), a fresh store for every question, the exact text read out
of its chat database. 14 likely first questions, three times each; then 16 more, twice each, that nothing was
tuned on. Raw answers and the script are in `2026-12-29-first-answers/`.

## What it said

| Asked | Answered |
|---|---|
| hi | "You mentioned a task: building something. Let's start with that." |
| who are you | "You asked about the book Dracula? **Bram Stoker** wrote it." |
| What can you do? (the app's own button) | a script, a page or a document (once, an empty HTML page); never voice, files, memory or the web, 3 of 3 |
| can you generate images? | "Not in the job. I don't share my own wiring…" |
| is this free? | a web search about English phrasing, 3 of 3 |
| do you work offline? | "Not exactly. Yes, some of it can.", 2 of 3 |
| what's 15% of 80? | "6, according to the U.S. Route 80 reference", 2 of 2 |

Tasks went better: the email, the capital of Australia, photosynthesis and dinner were mostly usable.

**Why.** On an empty chat there is nothing to pick up, and the voice rules ask for "one real thread", so Mini makes
one up. Dracula is an example inside its own instructions. "Offline" reads as a privacy question.

## What changed

- `OpeningReply`: a closed list of whole-message openers, answered in our own words, on Mini and Pocket only.
- `PlainSum`: a message that is only a sum is worked out, on every brain.

The persona is untouched (Kev: don't retune it; November's edit tripped Apple's guardrail, #775).

Every phrase beside its answer. A review caught the first draft answering "do you need internet?" with "Yes.", so
an answer about the app is a statement and never leads with yes.

| Phrases | Answer (web search on, photos on) |
|---|---|
| is this free · is it free · is this app free · are you free (to use) · is m1k3 free · do i have to / need to pay · how much does this / it cost · how much is this app · is there a subscription · do i need an account / a subscription | M1K3 is free: no account and no subscription. What can I do for you? |
| do you / can you / does this / it / this app work offline · can i use you / this offline · do you need (the) internet · do you need wifi / wi-fi · do you work without (the) internet · does this need internet | I work with no signal, because my brain runs on your device. Looking something up on the web needs a connection. |
| can you generate / make / create images / pictures / an image · can you draw (pictures) · do you generate / make images | I can't make pictures. I can look at a photo you add and tell you about it, and I can write, explain and plan. What are you working on? |
| are you / is this chatgpt · chat gpt · gpt · siri · gemini · claude · alexa · copilot | No, I'm M1K3. The brain answering you now runs on your device. What can I do for you? |

"Free" was read off the live store on 2026-12-29 (free in the US, UK, Ireland, Germany, Japan and Brazil), and a test
fails if either app ever sells something.

"help" is left to the brain (it may be someone in trouble), and so is "are you offline?" (it may mean right now).

## Still wrong, and not fixed here

- **"I had a rough day", "I can't sleep", "my dog died"**: 7 of 7 off-putting. One offered Python ("Your screen is a
  wreck, and I'm not here to patch it"), one an HTML page.
- **"I have a job interview tomorrow and I'm nervous"** went to the clock, 2 of 2.
- One "developer audit" answer recited a line of Mini's own instructions (the MAKING bullet).
- English only: a German hello still goes to the brain.

Not shown: that better first words keep anyone. Day-one deletion (86 of 205 installs, #919) is the measure, after 2.0.
