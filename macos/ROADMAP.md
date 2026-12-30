# M1K3 — Roadmap

This is the living "what's next" doc: kept current, not append-only, and short on
purpose. Three things hold the detail, and this file does not repeat them:

- **The tracker** is the source of truth for every single item. This file is the map
  across it.
- **`PLAN.md`** is the signed build log: why a decision was made, model swaps, phase
  rationale. It stays a historical record.
- **`CLAUDE.md`** (here and at the repo root) holds build, test, architecture and the
  standing rulings.

Last swept: **2026-12-03**. Every state below was read that day from the store lookup,
`gh`, the release tags and the tree. Lines marked *carried* come from the roadmap this
one replaces and were not re-checked.

---

## Where M1K3 stands

- **On the stores: 1.6.2**, live on Mac and iOS since 2026-12-12 (build 560, tag
  `release-1.6.2-20261211-5e3550e5`; lookup read 12-30): 1.6.1 plus the quiet Christmas,
  cut from `hotfix/1.6.2`, not master. 1.6.1 was live from 12-03. Read
  `itunes.apple.com/lookup?id=6780230835` before quoting a version.
- **Since the last sweep (1.2.1, 2026-10-26):** 1.3.0 (live 11-06), 1.4.0 (tagged 11-11
  to 11-13), 1.5.0 (11-15 to 11-22), 1.6.0 (tagged 11-24), 1.6.1 (tagged 12-02), 1.6.2 (tagged 12-11). What
  each one carried is in the store notes, `fastlane/metadata_mac/en-US/release_notes.txt`,
  and the release umbrellas #759 (1.4) and #893 (1.6).
- **Brains:** Mini is Apple's on-device model, or Pocket where Apple Intelligence is
  blocked (LFM3-1.7B on the Mac and 6 GB+ phones, LFM2.5-1.2B on 4 GB phones). Lil is
  Qwen3.5-4B and sees. Big is gemma-4-12B. The why is in `docs/MODEL_CHOICES.md`.
- **The board:** 87 open issues, 68 of them still in the milestone named "After the
  freeze". The freeze ended 2026-11-09, so the milestone's name is stale; what it holds
  is the backlog.

## Now

- **1.6.1 is out** (and 1.6.2 after it), so #938 is next: the rank re-read a week after release (from
  12-10), and the January screenshot re-shoot as a product-page test.
- **The seasonal events** (#893 A): 1.6 carries the Christmas look and has been live
  since 11-29, so the build is in time. Still owed: re-date the Christmas event, then
  Kev adds it for review. Ramadan (from Feb 8) is the next one.
- **Activation is the measured problem** (#919): 14% of installs return on day 1, about
  1% by day 7, and iPad and Mac show 0%. Search reach is the other one (#917).
- **The next release is 2.0** (Kev, 2026-12-04), aimed at **19 January 2027** (Kev, 2026-12-29). What it has to be tried for by hand, on
  the Mac and on the phone, collects in `docs/QA_2_0.md`: a change that needs a device
  writes its check there and merges, and Kev runs its gate in full, and samples the
  rest, before 2.0 is submitted. Master
  reads 2.0.0 since the release commit of 12-30; the tag is still Kev's to cut.
- **Image retrieval has the next build slot** (Kev, 2026-12-04): find a photo by what is
  in it, not by its caption's words. Images already embed into the text space (#846:
  the vision encoder, loaded on the first image and dropped under memory pressure), and
  nothing calls it yet. Still to build, in order: the image floor, measured on fixtures
  with images and signed in `EmbedderFloors` (`challenger` first; never the text floors),
  with a fixture showing image vectors do not crowd out text hits (#836, slice 3); then
  Photo memory as the first caller (#532: the `modality` column, thumbnails in answers).
  The gate is #836's: "the whiteboard photo about pricing" is found by the picture.
- **Beyond that, the next phase is Kev's to set.** Ideas land on #752 until one earns an
  issue.

---

## Open and tracked

One line per theme. The issue is the record; nothing here adds to it.

- **Ideas:** #752 (the parking lot), #695 (the recovered ideas: energy #696, the
  mechanic #766, persona packs #698, stated style #764, the small-device promise #700).
- **Brains and evals:** auditions #863 (SenseNova-Loop-9B as Big) and #628 (Ternary
  Bonsai 2 as Lil); #642 (8-bit KV cache on Lil); #874 (persona tax per brain); #757 and
  #111 (Mini invents specifics, recites its prompt); #767 (memory gate, phase 2); #744
  (Mini on iPhone sends document questions to the web); #531, #548 and #623 (eval and
  embedder follow-ups).
- **Realtime vision on the phone:** #768. The look shipped (#793, #794). The realtime
  half is unbuilt, and the issue's go/no-go measurements are unticked: first token under
  about 2 s on an iPhone 17 Pro, heat and battery over ten minutes, the ambient pass's
  cost. Nothing of it ships before them.
- **Voice:** #714 (duplex feel without a duplex model), #852 (accents), #838 (numbers
  said the way people say them), #839 and #855 (the quote page), #747 (even loudness,
  Bluetooth headset mode), #679 (barge-in follow-ups), #680 (voice mode web-searches
  general knowledge), #681 (stutter during long Big answers), #584 and #576 (best voice
  by default, emotional voice), #528.
- **Routing:** #713 (decision heads). The search head ships as an untrained stub that
  never vetoes; the trained head missed its gate, and the threshold ruling is Kev's
  (the numbers are in `docs/evals/2026-10-26-search-head.md`).
- **Avatar and presence:** #718 (umbrella: look-at #719, frame budget #720, visible
  memory #721, the thinking rain #722), visionOS #723, the parked screensaver (#577,
  #578).
- **Memory and knowledge:** #711 and #731 (bring your memory home), #836 (text and
  images in one embedding space), #859 (encrypt the stores at rest: the site promised
  it and the app never did), #532 (photo memory follow-ups).
- **Chat:** #717 (typed answer blocks), #763 (shape follows content), #765 (send this
  exchange), #761 (the chat drill as a safe tool), #179 (a tool turn can come out
  doubled), #233 (the date tool declares a query it ignores).
- **Speed:** #745 (the 10-25 speed stream's leftovers), #621 (Big's three seed builds
  block the first voice turn), #624, #121 (the tool palette is a cache key), #530, and
  #710 (the stopping rule, Kev's call).
- **Platform and safety:** #183 (MCP and Brain at Home races), #74 (WhisperKit's weights
  outside the integrity choke point), #491, #575 (lock releases and merges before
  adding contributors).
- **Android:** #701 (borrow the Mac, don't port it) with #702 to #707, and the older
  epic #534. A Brain at Home client has started under `app/`. **Before it leaves the internal
  track: #1045**, care and a number to ring for someone in danger.
- **Growth and store:** #919, #917, #938, #571 (widen App Store reach), #709 (lead with
  the agent memory), #834 (accessibility labels), #931, #572, #574, #529, #581, #675.
- **Tooling:** #746 (CI and release-tool leftovers), #748, #775, #556 (CI health).

---

## Carried ideas: not built, and no open issue

Checked 2026-12-03 by searching the code and the tracker. Each is here so it is not
lost; none is scheduled. An idea earns an issue when Kev says so.

**iPhone and iPad parity** (the Mac has each of these; a symbol search found none of
them in `M1K3iOSApp/`). Parity means parity of soul, not of windows: the Mac-shaped half
is under Closed calls.

- Heartbeat on the phone.
- The context senses on the phone: battery, calendar, location.
- Memory export on the phone (the Mac's `MemoryExportCommands.swift`, ADR 0003).
- Spotlight donation on the phone (the Mac's `AppEnvironment+Spotlight.swift`).
- The wake carousel (the Mac's `WakeSetupCarousel.swift`).
- A Lock Screen or Home Screen widget with the last pulse, and a Control Center
  "Ask M1K3". The Live Activity (`M1K3LiveActivityExtension/`) and the share extension
  (`M1K3ShareExtension/`) both shipped.
- *Carried:* the Settings tabs reading the same on both platforms, and every consent
  toggle existing on iOS with the same copy.
- *Carried:* Kokoro as the phone's default voice waits on a measured 10-minute thermal
  burn with Lil resident; WhisperKit against Apple Speech on the phone was never run.

**Brains and memory:**

- Apple's Spotlight search and OCR tools behind a palette A/B.
- ADR 0001 is accepted and unbuilt: Lil and Big registered as `LanguageModel`s.
- A distiller-quality eval: does the memory distiller extract good facts from chat?
  (#731 covers the import distiller only.)
- A Core AI spike: a small model on the Neural Engine (the embedder or a classifier,
  not a chat brain).
- Spotlight donation for memories, held back on privacy grounds: a distilled fact's
  title is its body. It needs three lifecycle hooks (supersede, forget and revive, tag
  edit), each red-first.
- *Carried:* the knows-me LoRA is parked on data, not knobs. Two of four pre-registered
  gates failed (a softened security refusal, a confident confabulation).
- *Carried:* grounding narrates what is in front of it, and no cosine threshold
  separates answerable from not. Surviving candidates: rank-aware injection, or an
  answerability judgement that is not a similarity number.
- *Carried:* the dream-cycle Tier-2 soak, whose Tier-3 decision is a re-measure, not a
  build.
- *Carried* from the stated-style review (#699, closed; #764 holds the rest): forgetting
  an edited fact also deletes the wording it replaced, and a later fact of another kind
  at the twin bar still supersedes a live style row.
- *Carried:* Mini's instruction-following scored 9 of 18 on the 10-06 board, and wants
  an eval gate before any prompt change. The Mini palette call is still open: a smaller
  palette, shorter descriptions, or tool calling disallowed on plain turns.
- *Carried:* "machine", not "Mac", in M1K3's own voice was ratified 2026-08-03 and the
  seam exists (`HostPlatform.swift`). Whether the pass ran (re-pin, A/B both brains,
  sweep the first-person strings) is not recorded.
- *Carried:* two launch checks never run: the context senses on a real first use (the
  permission prompts, a live calendar answer, coarse and precise location), and the
  first human voice-turn reading from a real multi-turn chat.
- *Carried:* the G2P dictionary's RAM (197k small arrays that could be one flat buffer;
  `docs/VOICE_PERFORMANCE.md`).

**Brain at Home** (`docs/BRAIN_AT_HOME_SPEC.md`):

- *Carried:* the real ceremony on hardware (QR scan, Approve, the Local Network dialog,
  a streamed answer, Tailscale unreachable); the canary's move to the Keychain;
  stamping the client's name on LAN MCP calls; the escalation UI; the spec's §8 calls (naming, serving indicator, thermal etiquette).
- `docs/NOTIFY_AND_PTT.md` is a draft with nothing built: a narrow notify tool for
  paired devices and remote agents, listen-after-announce as the reply, and an opt-in
  mailbox. Its five open calls are Kev's.

**Product and brand:**

- The site's scoreboard, `site/brains.json`, was generated 2026-10-08. It predates
  Pocket on LFM3 and every eval since.
- *Carried:* the reduction wave's staged cuts (show a state once, one promise, the debug
  door, one thinking control, "Left this Mac": the egress list that proves the thesis).
- *Carried:* Heartbeat is default off, and its calls are Kev's (default, cap, history
  length).
- *Carried:* brand calls. The Labyrinth icon family is still in `assets/icons/labyrinth/`;
  the reading-modes ceremony.
- *Carried:* the constellation window's ideal frame, and a richer demo seed for the held
  store plate.
- *Carried:* a "Present" or ambient full-screen mode inside the app, as a later
  companion to the parked screensaver.

**Seeing and hearing** (harvested from the retired 1.1 plan):

- Big hears: audio into gemma-4-12B, an ask-a-recording path for call recordings and
  voice memos, and an audio eval kind. Blocked upstream (mlx-swift-lm #400 and #392,
  both open on 12-03).
- "What am I looking at?": capture the front window and hand it to vision, as a hotkey
  and an MCP tool.
- A musician's sketchbook (search voice memos by sound) and a mood-board search over a
  Photos album. #836 puts the audio encoder out of scope for now.
- Two-stage retrieval: scan at 128 dimensions, re-rank the top hits at full width.
- Photo memory: captioning when idle, and captioning on Mini. #532 lists other
  follow-ups, not these.
- An unreadable image should say so loudly. Today an image outside the container never
  reaches the model and the answer is blind (the 07-19 VLM gate spike).
- The vision eval set at about 30 fixtures, with a photo-like scene and a multi-image
  turn. It has 16 fixtures over 13 images.

**Engineering leftovers** (same plan; its record is `docs/evals/2026-10-06-release-1-1-record.md`):

- Exact-seed checkpoints do not re-seed after a fresh or image send, so the next step
  prefills the whole transcript again (`ExactPrefixReuse.swift` calls it open).
- The orphan closing-parameter tag is not filed upstream, and will not be (Kev,
  2026-12-04: wait for it to be fixed there). `Qwen35CallRepair.swift` stays until a
  pinned release no longer needs it. The draft is still in the record, under "Shipped +
  measured", if that call changes.
- The exact-seed checkpoint's bookkeeping (which checkpoint is copied, consumed or
  dropped) is private state in the tool session (`MLXToolCalling.swift`). The decisions
  are pure and tested (`ExactPrefixReuse`); the ledger has no seam of its own.
- The eval's think clock records think time on the live arm only. The bare kinds
  (grounded, refusal, security, reasoning) get none, so only `thinkChars` can be trusted
  there.
- Multilingual routing: the tool router's embedder is English-only (`ToolNeedRouter.swift`).
  The plan's idea was to share EmbeddingGemma 2's text core, if routing latency holds.
  #713 names the limit as a later option and nothing tracks it.
- EmbeddingGemma 2: RAM and embed throughput on a large store are unmeasured, and the
  1.23 GB file is read whole (a text-only split would fix that). #548 covers neither.
- The eval's Mini defaults to the ReAct floor, which drops images, unless an env switch
  is set; the app defaults to native tools. An eval should wire like the app.
- A speed spike for the next small-gemma audition (E4B or E2B). E4B ran at 5.6 times
  the old Lil's median turn on 2026-10-06. The plan's exit was within 2 times on the same
  fixtures, with prefill split from decode first, to tell the runtime's share from the
  model's. Reusing a persona seed past the sliding window shipped for Big (#620), and a
  trimmed-persona arm is in #874.
- *Carried:* E2B's candidate slots (a phone brain, a Mini vision stand-in, cheap speech
  recognition against WhisperKit). #530 tracks only its manifest pin.

**Growth and store** (harvested from the retired September growth plan):

- A real support page: #351 closed unshipped, and every store support URL is still the
  homepage.
- A line on the teams page that any organisation can already deploy the public app
  through Apps and Books and MDM. It costs nothing and answers the IT question.
- The 2.0 featuring nomination is written (`fastlane/FEATURING_NOMINATION.md`, App
  Enhancements) and sent to Apple on 2026-12-29 for 19 January 2027.
- Five custom product pages are written (`fastlane/custom_product_pages.json`) and made
  with `tools/asc/cpp.py`, once 2.0 is live.
- Read the App Store tags Apple generated and deselect the off-brand ones.
- The Teams policy key reads a plain preference, not the forced value (#350, closed
  unshipped; `AppEnvironment+PrivateCloud.swift`). The issue's last word: the fleet
  lock holds in practice, because a managed preference outranks the user's. What is
  left is strictness before a Teams pitch: read the forced value and test both cases.
- *Carried:* Mac press tips and a lobste.rs post; Reddit ads, but only after the organic
  posts land; screenshot captions that echo the keyword set (weak, but free). #571 holds
  custom product pages and the keyword field; the old plan's detail was 3 to 5 pages per
  intent (offline chat, PDF, transcribe, voice), and en-US headroom reclaimed from the
  ko and zh-Hans near-duplicates first.
- *Carried* from the old "Needs Kev" list: LinkedIn and the first Teams customer (Kev's
  90-day founder move, one post a week).
- Store metadata for zh-Hant and vi, the rest of the US storefront's locale stack.
- visionOS listing copy, once visionOS has an archive action.

**Concurrency audit, July: 1 of 36 findings still open with no issue.**
The revised fix for each, and the 22 refuted claims a future audit should not raise
again without new evidence, are at
`git show 77c6738a:macos/scratch/concurrency-audit-2026-07-16/FINDINGS.md`, with the
audit's `README.md` beside it:

- Low: the embedder has no batch path (29: the audit's padding advice was written for
  Qwen3 and needs re-deriving for EmbeddingGemma 2, which attends in both directions).
- Tracked already: the MCP toggle's unordered tasks (8) is #183. The other 31 findings
  were fixed: 20 earlier (#48, #50, #51, #52, #66, #440) and 11 on 2026-12-04 (3, 5, 7,
  15, 18, 22, 23, 28, 31, 34, 35).
- The two that change what a device does are fixed too (11 and 26: a call is spooled
  to disk as it records; 27: the word highlight runs off its own clock, with one engine
  read per sentence join and one per utterance). Neither is tried on a device yet: their
  checks are in `docs/QA_2_0.md`.
- Left by that pair, smaller, not fixed: nothing stops spooling before the disk is full
  (the merge checks for room; the spool does not); a second Stop during a long merge
  still reads as "no audio"; when the engine runs but delivers nothing, the highlight
  walks the scheduled words in silence; recovery adopts a crashed call's files only
  when parked recordings are next recovered (launch, or enabling transcription); and
  the kept files sit in the temporary folder, which macOS clears after a few days
  unopened, so "kept" has a shelf life.
- Found while fixing those, smaller, not fixed: two separate ingest batches (a second
  drop, a Documents import during a chat drop, Keep) still run at once, and the first
  to finish clears the busy state under the other; a failure in the middle of one batch
  is overwritten by the next file's result; importing a call transcript still reads
  its file on the main actor; a superseded brain preload stops the dial-up loop the new
  brain's preload started. One ingest queue with a batch summary would close the first
  two.

## Facts the retired plans leave behind

Measured or read from Apple's own pages, and recorded nowhere else in the repo.

- **Ratings gate search.** A listing with no ratings is invisible for every generic
  term, whatever its keywords. The plan's rule: if ratings stay low, the knob is the
  review prompt's thresholds (`ReviewPromptPolicy.swift`), not more marketing. They were
  lowered once (10-22: one like, ten turns, one day). The store showed 3 ratings on
  12-03.
- **External traffic converts.** On Lexy the page-view to install rate never dropped
  below 56%, and one institutional purchase was worth about a hundred times a year of
  consumer search work. The problem to solve is qualified reach.
- **The Mac store's front door is editorial or external.** Apple Ads do not run on the
  Mac App Store, in-app events do not show there, and custom product pages and product
  page tests are iPhone and iPad only.
- **Locale stacking** (Apple's localization table): the US storefront also reads es-MX,
  zh-Hans, zh-Hant, fr-FR, ko, pt-BR, ru, vi and ar; Germany, France, Spain, Mexico,
  China, Korea and Brazil each also read en-GB. That those are indexed for search is an
  industry observation, not Apple's statement.
- **App Store tags** are US-only, generated from the en-US metadata, and can only be
  deselected.
- **Screenshot-caption text is a weak signal:** one of 64 caption phrases ranked without
  metadata behind it (blog-reported, June 2025). Word order in the app name is folklore.
- **Custom Apps** cover iOS, iPadOS and macOS; a record is public or private, chosen
  before its first approval and locked after, so a private Teams build is a second
  record with its own bundle ID, bought through Apps and Books with Apple's commission.
  Revisit at the third pilot, or when an Apps and Books purchase shows in the source
  breakdown.
- **Not worth buying:** Product Hunt promotion, newsletter sponsorships, Mac
  download-site placements. The free listings (AlternativeTo, MacUpdate, the
  awesome-lists) do the same job.
- **Bonsai-27B is parked** (07-17): 7 of 7 on prompt leaks, but twelve fixtures ran
  over 120 s. Its two follow-ups have no recorded run: a re-run with thinking
  suppressed (the eval has that switch now) and the 1-bit variant. #628 is a different
  model (Bonsai 2, for Lil).

---

## Closed calls

So nobody reopens one by accident. Each needs new evidence, not a new mood.

- **Monetization tiers** (Free, Pro, Teams): #369 closed as not planned. The rule it
  carried outlives it: Pro never gates intelligence, memory or privacy.
- **Not ported to the phone, by design:** the in-app MCP server, the Brain at Home
  server, the screensaver, the menu bar, the notch HUD, scripts, launch at login, and
  call recording's far-end capture. These are the Mac-shaped half, not parity gaps.
- **visionOS findings banked in July**, so nobody re-runs them: MLX Kokoro by ear
  (#58) and the camera-less framing (#60).
- **MoE Big on M1** (Kev, 2026-10-25): both sparse models lost to gemma-4-12B in the app
  (`docs/evals/2026-10-24-moe-big/`). Reopen on M4+ or M5, or for a dense mid-size model
  that sees.
- **Speculative decoding on M1-class GPUs**: measured and parked; the root `CLAUDE.md`
  carries the numbers.
- **The screensaver** is parked (Kev, 2026-10-29). The source stays; the app no longer
  embeds it.
- **A small-talk gate for Mini** was rejected as brittle both ways. Mini routes plain
  chat around the tool palette instead (ADR 0008, ADR 0009).

## Watching upstream

- *Carried:* OptiQ mixed precision loads and generates garbage (mlx-swift-lm #450); the
  fixed chat template is vendored instead.
- *Carried:* if mlx-community re-quantizes gemma-4-12B, re-check the pinned manifest
  hash, since the canonical chat template is installed over the stale bytes at load.

## Where the long roadmap went

The 513-line roadmap this replaces is at `git show 77c6738a:macos/ROADMAP.md`. Of the
126 issues and PRs it cited, 119 were closed or merged by 2026-12-03. Retired with it,
and readable the same way: the September growth plan (GROWTH_GOLDEN_GATE, last at
903bc6a3), the September release gate (GOLDEN_GATE_RELEASE, 6bc9536a) and five unlinked
July and August spikes under `scratch/`. Their unbuilt ideas and unrecorded facts were
harvested into the lists above first, and the release gate's hands-on checks moved to
`tools/asc/README.md`. An independent review then compared the old files with this one
and found what the first pass had dropped (#768 among them); those are folded in above.

The 1.1 release plan retired on 2026-12-04 (its last version:
`git show cc708632:macos/docs/GEMMA_1_1_PLAN.md`). Its §5 is
the only home of the bake-off's tables, so that section moved, word for word, to
`docs/evals/2026-10-06-release-1-1-record.md`; the 36 files that cited the plan now name
the work or the record. Its unfinished items were read against the code and the tracker
that day, as 44 separate checks: 14 were already built, 3 were overtaken, 11 have an open
issue (#548, #532, #836, #531), and 16 are in the lists above.

<!-- Signed: Kev + claude-sonnet-5, 2026-07-19, Confidence 0.9 (the first roadmap, synthesized from
     CLAUDE.md, PLAN.md, the session chronicle and live git/gh state). Prior: Kev + claude-sonnet-5
     (this file, first pass). Its 32 Review entries, 2026-07-30 → 2026-10-28, are in git history at
     77c6738a with the text they reviewed. -->
<!-- Review: Kev + claude-fable-5.2, 2026-12-04 (later the same day) — the audit's two audio findings
     (11 and 26 the call spool, 27 the word clock) are fixed on their own branch, so the list is down to
     one, with four smaller things a pre-push reviewer found beside them. Confidence 0.6 until the pair is
     tried on a real call and a real spoken answer: the logic is test-pinned, the device is not.
     Review: Kev + claude-fable-5.2, 2026-12-04 (later still) — Kev: "let's start working on version 2.0 with a
     QA run list of what I need to test on Mac & iOS". Now names 2.0 as the next release and points at
     docs/QA_2_0.md. Confidence 0.9: his words; no version number has moved. -->
<!-- Review: Kev + claude-fable-5.2, 2026-12-04 — the concurrency audit's list: 11 of its 15 open findings
     were fixed this day, so the list is now the 4 that remain and four smaller things two pre-push
     reviewers found beside the fixes. Placed above the 12-03 entry, out of date order, so it does not
     collide with the plan-retirement PR's edit at the end of that entry. Confidence 0.85: the 11 are
     test-pinned or scanned; none is tried by launch. -->
<!-- Review: Kev + claude-fable-5.2, 2026-12-03 — the slim rewrite (Kev: "Slim rewrite", and "we also
     don't want to lose any valuable ideas and check for gaps that we haven't implemented"). The roadmap
     still said 1.2.1 was current, four releases on. Now: where M1K3 stands, the open board by theme, and
     every unbuilt idea from the old file and the retired plans that has no open issue. Verified this
     day: the store lookup, the release tags, 87 open issues, the state of all 126 cited issues and PRs,
     and a symbol search for each idea listed as unbuilt. The harvest of the retired plans and the
     concurrency audit's status came from one read-only agent pass; I spot-checked six of its claims in
     the tree and all held. A second read-only agent then reviewed the commit against the old files; its
     losses (#768, the #350 state, the ratings rule, the by-design list, a dozen small carried lines)
     and its corrections (16 vision fixtures, the audit's counts, the Christmas line) are folded in.
     Not verified: the lines marked "carried", and 1.6.1's review state, which is from the 12-02
     session chronicle (App Store Connect was not re-read this day).
     Confidence 0.8: a symbol search can miss a feature built under another name, and the carried
     lines are five weeks or more old.
     Review: Kev + claude-fable-5.2, 2026-12-04 — Kev: 1.6.1 "was reviewed and is in distribution" (store lookup
     read this day: 1.6.1 on Mac and iOS, released 12-03), and the 1.1 plan retires with its record moved to
     docs/evals. Four carried lines added from a second check of the plan's unfinished items (one read-only
     agent pass; of the claims I re-read, its one "stale header" claim was wrong, so its DONE rows are its word).
     Confidence 0.8.
     Review: Kev + claude-fable-5.2, 2026-12-04 (later) — two calls Kev made on the plan's leftovers: "Let's give
     image [retrieval] a slot, and not file the repair issue and just wait". Image retrieval moves into Now, with
     what #846 built and what #836 and #532 still hold (read from the PR, the issue and a caller search this
     day); the orphan-tag line says the issue will not be filed. Confidence 0.9: Kev's words; the build order
     is #836's own slices. -->
<!-- Review: Kev + claude-fable-5.2, 2026-12-28 — Now's 2.0 line: the QA list is a gate run in full and a sampled
     rest, before 2.0 is submitted (Kev asked for the split: "go with your recommendations"). Confidence 0.8. -->
<!-- Review: Kev + claude-opus-5-6, 2026-12-30 — the store line reads 1.6.2 (lookup, tag and build read this day), the three
     "open" PRs are gone (all merged by 12-09), and master's version is 2.0.0. A fix to those lines, not a sweep: the
     board counts and the rest still date from 12-03. Confidence 0.9. -->
