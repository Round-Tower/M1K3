# Root CLAUDE.md — signature and review history

Moved out of `CLAUDE.md` on 2026-12-13: these 141 lines (~3k tokens) loaded on every turn.
Newest at the bottom. Read before changing a standing fact; add new reviews here.

<!--
Signed: Kev + claude-fable-5.1, 2026-09-24, Confidence 0.8, Prior: Unknown (the
file carried no signature). Rewritten as the imported standing-facts page:
dropped the `@.claude/project-memory.md` import (~14k tokens of chronicle on <!-- claims: skip (the import this entry removed) -->
every turn of every session), the graphify section (its graph file has not
existed since June) and the 2026-08-13 orientation banner; distilled the
carry-forwards that recent session blocks kept repeating.
Closed (2026-10-04, see below): which carry-forwards go stale first — prune at the next /retro.
Review: Kev + claude-fable-5.1, 2026-09-25 — the two landing rules the
macos/CLAUDE.md trim dropped (never merge master in; a test-only unblock
rides the PR) live here now, and "every push builds all three" says
Swift-touching, which is what ci.yml's `swift` filter has always meant.
Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-09-26 (/debrief) — two standing facts
from #411: summon at once on the first head (folding before summoning
doubled that PR's CI round) + land.sh's never-waits trap; and the one iOS
MLX gate (an A12 iPad trapped warming Kokoro). Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-09-27 (/debrief) — three standing facts
from the perf sweep (#415/#416/#422): argv not `defaults` for in-app
overrides (+ the zsh `log` and quit-by-bundle-id traps); speculative
decoding is measured dead on M1; Mini's window is the device's.
Confidence 0.85.
Review: Kev + claude-fable-5.1, 2026-09-30 — PR granularity + push/land standing
permission, after Kev asked "are we hurting our zen?": the review loop caught
four real bugs that day and stays; the per-PR ceremony and the human relay
were the cost. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-01 (/debrief) — store-copy carry-forward
from #463: name/subtitle are record-wide (two metadata folders, one value), the
review notes have one home, and precheck runs after every deliver push (a stale
review_information/notes.txt overwrote the live Mac notes). Confidence 0.9.
Review: Kev + claude-opus-5-5, 2026-10-04 — the landing loop goes from size
tiers (two passes on anything substantive) to one pass by default, two only
for a risk surface or a logic-changing fold; `pr_watch.py --passes` now
defaults to 1. Kev: dev here had slowed under the two-pass loop. Kept from
2026-09-30: two rounds per PR, then carry. Confidence 0.75 — the 09-30 entry
says the loop caught four real bugs in a day, and nobody has measured how
many of those only the second pass found.
Review: Kev + claude-opus-5-5, 2026-10-04 (2) — the Open above is closed. The
audit of 132 merged PRs (#287–#480, final pass vs earlier passes, classified by
an offload model and spot-checked by hand) found 33 real catches only a later
pass made: 28 came after a fold (re-reviewed by that head's auto pass anyway),
17 sit on risk surfaces, and 2 would be lost outright (#292 marquee offset,
#320 latent persona hazard). So pr_watch now infers the passes from the diff
(47% of history would get 2, down from 89%), and a downgrade needs `--why`.
The challenger caught that migrations hide in *Store.swift. Confidence 0.8.
Review: Kev + claude-opus-5-5, 2026-10-01 (/debrief, #462) — the Debug-launch
recipe (an exec'd binary isn't foreground: the age sheet dismissed itself) and
the entitlement + PCC-consent seams. Confidence 0.85. Fold 2026-10-05: PCC is
in the Mac store lane only; the check requires only Declared Age Range there.
Review: Kev + claude-opus-5-5, 2026-10-05 (/debrief) — the release carry-forward:
the asc runbook from #490, verify before cancel, and relaunch until #491. 1.0.0 went to
review on build 453. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-07 (/debrief) — store-creative carry-forward
from #506: where the header/search generator and the Asset Library uploader live,
and that a placement waits for an editable surface. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-09 — entitlements by lane after #518: the Developer ID
lane embeds a profile (macOS 27's keychain), so Declared Age Range is in all three lanes and
PCC stays MAS-only. Confidence 0.85 (keychain verified by launch; the age sheet owed by Kev).
Review: Kev + claude-fable-5.1, 2026-10-10 (/debrief) — the one-embedder ruling (#547: Gemma 2
default, every cosine bar through EmbedderFloors for the vectors' space, the dedupe gap) and the
verify-by-launch limits that cost an afternoon (#544: the harness leaves UserDefaults live; AX press
does not fire SwiftUI buttons). Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-10 — the landing carry-forward after #550. A bare `--passes 0`
now exits 5 on any diff; pr_watch's own Review (5) flagged "bare `--passes 0` otherwise" as stale.
The owed passes must also end `VERDICT: APPROVE @ <full 40-char head sha>`: Kev's full-sha call,
since a 7-char prefix can be ground to match a new head. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-11 (/debrief) — three standing facts from the Lil thinking
runaway (#553/#555): one thinking decision per turn via `InferenceIntent.thinking`; evals of the chat
path run the app's router; the gate-vs-ruleset trap until #558. Confidence 0.85 (measured paired arms;
the #558 line retires with its fix).
Review: Kev + claude-opus-5.5, 2026-10-11 — #559 review fold: the router fact cites the code switch, not
just the ADR; the measured figure points at its eval file; the #558 bullet says when to delete it.
Review: Kev + claude-opus-5-5, 2026-10-13 — the #558 bullet retires with its fix: the gate now waits on
every check master's ruleset requires, read live. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-13 — two standing facts on top of the carry-forwards: act fast
with the measured house tooling (tdd.sh, --disable-xctest, the Debug compilation cache, land.sh,
parallel watches), and no brain auditions for now. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-14 (/debrief) — the release carry-forward gains the in-app event
path: a deep link is required, and the event's UI draft submission (platform null) is invisible to
`submit --platform ALL` until #605. Both hit live on the 1.1 release. Confidence 0.85.
Review: Kev + claude-opus-5-5, 2026-10-14 — #605 lands: `submit` adopts the event's platform-less draft;
the carry-forward keeps the UI fallback until an API run proves it. Confidence 0.7.
Review: Kev + claude-opus-5-5, 2026-10-17 — Xcode Cloud builds only `release*` tags (`release_tag.py cut`):
the compute hours ran out on per-merge archives. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-21 — the same line names the local route (`release-local.sh`,
`upload-local.zsh`, `testflight.py notes`): 537–539 each shipped from hand-typed scratch scripts. Confidence 0.8.
Review: Kev + claude-fable-5.1, 2026-10-26 — two carry-forwards from the perf stream (#690, #691): "wire like the app"
now includes the responder's injected closures (the chat-curve ran `Budget.default` until #690) and how to count tail
hits; and an appended test can land in a trailing helper type past the suite's closing brace.
Review: Kev + claude-opus-5.5, 2026-10-28 — the header says what is live (both stores since 10-11 / 10-21), and the
auditions line carries Kev's two standing audition rulings (vision for Lil and Big; MoE Big closed on M1), which
lived only in session memory. Confidence 0.85.
Review: Kev + claude-opus-5.5, 2026-10-28 (later) — Kev took the 10-28 audit's recommendations: try device work on
the devices before the PR loop (#655) with owed device checks riding the TestFlight notes; same-day PRs that clash
only on Review lines land in turn; score a heuristic on a blind set. Drift fixed: the classifier wants one "land" from
Kev per batch, runs 537–541, the search head ships on as the stub. Confidence 0.8.
Review: Kev + claude-opus-5.5, 2026-11-04 (overnight dream cycle, Kev: "clean up & align") — the freeze gets
its line (it lived only in memory); PCC is both store lanes since #585; the cancel-signature line says
"suspect", not "means", and that the hours are back; no `develop` branch; #609 and #728 cited over their
issues; precheck in the release chain; Info.plist joins the no-auto-pass list; repo-root paths; three
duplicate clauses cut. Every claim was checked on master 8b60c771. Confidence 0.85.
Closed (2026-12-13, freeze lifted 2026-11-09): auditions (10-18) vs the freeze (10-28) — does an audition run as measurement during the freeze? Kev's call.
Review: Kev + claude-opus-5.5, 2026-11-05 (Kev: "close off the open stuff") — the 11-05 dream cycle's audit, folded:
a CLAUDE.md/SECURITY.md/.claude docs PR needs two summons (`RISK_PROSE`, checked in pr_watch.py); the full list
outside the auto pass; `#if compiler` + `@available` stays right for newer FoundationModels API; the dropped-tag
signature and its -r2 re-trigger (build 544). Confidence 0.85.
Review: Kev + claude-fable-5.1, 2026-11-05 (debrief after #780 / TestFlight 545) — two release traps join the
Releasing line (uv-script shebangs; the Mac build left out of the TestFlight group), and a new carry-forward:
read a phone symptom from the phone's chat store, not a Mac replay. Confidence 0.85: each bit once today.
Review: same day (#782 fold) — both summoned passes read the phone-symptom bullet spliced inside Releasing;
it now follows Releasing's last line. No fact changed.
-->
Review: Kev + claude-fable-5.1, 2026-11-07 (Kev: "the PR flow does need some leaning out", on a reviewer's note that a
new contributor cannot parse the ceremony) — the Landing / granularity / CI-on-a-PR / never-merge-master / stacked-PR /
same-day-clash bullets (about 60 lines) moved VERBATIM to `macos/tools/ci/LANDING.md`, the runbook beside the scripts
that enforce them; this file keeps a short PR-loop bullet that paraphrases every ruling (both passes on cc42d2ce read
the first draft against the runbook and named the five it had dropped: the master-merge exception, stack retargeting,
`challenger` before heuristics, the two-pass mechanics, batching; all restored). No ruling changed. Confidence 0.85: the rules are unchanged and
`pr_watch.py` enforces the ones that matter; what a cold session loses is the long form, which the runbook link restores.

Review: Kev + claude-fable-5.1, 2026-11-09 (Kev: "Lift the freeze pal") — the freeze bullet becomes the record of the
freeze (10-28 → 11-09) and names the first 1.4 stream (#768, spike first). No other ruling changed. The 11-04 Open
(auditions vs the freeze) is moot now the freeze is over; the "Auditions are open again" bullet stands. Confidence 0.9:
the lift is Kev's word in-session; the stream pick was my recommendation, taken.

Review: Kev + claude-fable-5.2, 2026-12-03 (Kev: "make it easier to press on with the next local phase") — the freeze
bullet named the first 1.4 stream and a launch week that ended in November, four releases back. It now points at
`macos/ROADMAP.md`, re-swept the same day, and keeps the rulings still in force: ratings are the measure, #768 ships
nothing before its go/no-go, Kev posts, ideas go on #752, a store review jumps the queue. Dropped: "first 1.4 stream"
(1.4 shipped), the November post dates, and the #759 pointer (the roadmap has it). No ruling added.
Confidence 0.85: an independent read of this bullet against the old one found the #768 line missing from the first
draft, now restored; whether a cold session reads the roadmap first is unmeasured.

Review: Kev + claude-opus-5-5, 2026-12-03 (the 1.6.1 release debrief) — the store-copy bullet gains two traps from the
1.6.1 submit: a new version inherits the old What's New (precheck passes it because it isn't empty), and translated store
copy must not promise English-only matchers or ship unread privacy lines. No ruling changed. Confidence 0.85: both bit
today and were caught by hand; the precheck version-string check that would enforce the first is a follow-up.

Review: Kev + claude-fable-5.2, 2026-12-04 (Kev: "let's start working on version 2.0 with a QA run list of what I need
to test on Mac & iOS. That'll allow us to get code merged, and continue working") — the PR-loop bullet gains the 2.0
exception to device-before-PR: the check is written into `macos/docs/QA_2_0.md` in the same PR and run before the tag.
The words are Kev's; "in the same PR" and "before it is tagged" are my reading of how the list does that job. The #655
rule itself is unchanged and comes back when 2.0 ships unless Kev says otherwise. Confidence 0.8.

Review: Kev + claude-opus-5.5, 2026-12-13 (Kev: repo hygiene, "Please pal") — the signature and 33 reviews
moved here from CLAUDE.md, which keeps one pointer line. Two Opens closed: "prune at the next /retro" was
already closed by the 2026-10-04 (2) review above; "auditions vs the freeze" is moot since the freeze was
lifted on 2026-11-09. CLAUDE.md's standing text is unchanged. Confidence 0.9.

Review: Kev + claude-fable-5.2, 2026-12-28 — the PR-loop bullet's last sentence: Kev runs the QA list's gate in
full and samples the rest, before 2.0 is submitted (it said "runs that list … before it is tagged", the
2026-12-04 session's reading, not Kev's words). Kev asked for the split ("go with your recommendations"); the first-run checks
need the TestFlight build a tag makes, so "before it is tagged" could not hold for them. Confidence 0.7.

Review: Kev + claude-opus-5-6, 2026-12-30 — the store line: 1.6.2 live since 12-12 (store lookup read this day) and master
at 2.0.0; it still said 1.6.1. Confidence 0.9.
