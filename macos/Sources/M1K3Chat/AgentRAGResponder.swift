//
//  AgentRAGResponder.swift
//  M1K3Chat
//
//  The always-on tool-calling responder: every chat message runs the LocalAgent
//  ReAct loop with injected tools (web search, datetime, system status, …).
//
//  Retrieval still happens FIRST, exactly like RAGResponder — the chunks come
//  back as typed sources so ChatSession's citation validation is unchanged, and
//  a model that opens with CONCLUSION: costs exactly one generation, same as
//  plain RAG. The conclusion's tail streams live via the agent's
//  ConclusionStreamSplitter; tool use surfaces through onActivity; and if the
//  agent throws or comes back empty, we fall back to the plain grounded prompt
//  rather than failing the turn (AFM guardrails, format collapse — never a
//  dead bubble).
//
//  Signed: Kev + claude-fable-5, 2026-06-09, Confidence 0.8, Prior: Unknown
//  Context: tools are injected by the app layer (M1K3Chat does not link
//  M1K3AgentTools); web_search is only in the list when the user's setting
//  allows it.
//  Review: Kev + claude-fable-5, 2026-06-12, Confidence 0.85 — RULES line in
//  both styles routing self-questions (configuration/design/abilities) to the
//  persona instead of document search; the soft fix for meta-question
//  confabulation, taken over a pre-generation router (brittle both ways).
//  Review: Kev + claude-opus-4-8, 2026-06-13, Confidence 0.9 — retrieval now
//  uses store.searchGrounding (two-lane doc+memory budgets, memoryTopK) so the
//  document corpus can't crowd memory recall out of a single top-K. Fixes the
//  live open-chat miss (M1K3 forgot the user's own city). verify-at-⌘R.
//  Review: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.9 — gather-then-
//  synthesise on the native path: once a tool runs, suppress the model's loose
//  in-loop conclusion (gemma free-forms content-free filler and ignores the
//  results) and answer explicitly over the gathered observations via fallBack.
//  ReAct's CONCLUSION: contract is untouched (gated on style == .native).
//  Diagnosed live — the conclusion was filler, not empty; instrument first.
//  Review: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.85 — brain-aware
//  conversation replay: `grounding` now takes a `HistoryWindow.Budget` (per-tier,
//  from `HistoryBudgetPolicy`) so the multi-turn window scales to the brain. The
//  compose-fix that briefly lived here (trust `conclusionWasStreamed`) was
//  SUPERSEDED by the gather-then-synthesise approach above (verified on gemma,
//  the brain that actually fills); the persona-voiced composed answer on Qwen is
//  a tracked follow-up. Only the history-budget threading survives this merge.
//  Review: Kev + claude-fable-5, 2026-07-12, Confidence 0.85 — self-query
//  router (prompt-hardening v2, code-side): SelfQueryGate short-circuits
//  retrieval and withholds the corpus-reaching tools on questions about M1K3
//  itself, enforcing the persona's SELF rule in code. Narrow leak-class classifier,
//  NOT the general pre-generation router rejected 2026-06-12 — a miss falls
//  back to the prompt rule (today's behaviour); boundaries pinned in tests.
//  Review: Kev + claude-fable-5, 2026-07-20, Confidence 0.85 — the grounding-
//  size safety cap: right after GroundingGate.partition, GroundingBudget.fit
//  caps the combined chunks+memories to ~1100 tokens (measured, PR #65) before
//  anything renders them, closing the near-miss where gemma-4's grounded-Q
//  worst case landed at 2998/3000 reserve tokens. A `.notice` breadcrumb fires
//  only when the cap actually changed something — see GroundingBudget.swift.
//  (This line used to read "no-op when the provider isn't `TokenCounting`
//  (AFM/Mini)" — that exemption was the 2026-08-03 Mini bug. The cap now
//  applies on every tier, estimating when there is no exact tokenizer.)
//  Review: Kev + claude-fable-5, 2026-08-23, Confidence 0.8 — the hands:
//  when propose_script is offered, the generative carve-out gains ONE exception
//  (a runnable script routes to propose_script, not a pasted code block). The
//  absolutist "no tools" prohibition is KEPT for every other generative ask so
//  gemma never over-tools a poem/story — a review fold after the first draft
//  dropped it (would have let "write a story about the moon landing" fire
//  web_search). On-device A/B owed on the Big/gemma tier: script→sheet,
//  poem→inline, generative-with-a-fact→still-no-tool.
//  MurphySig: kevin+claude-fable-5 2026-08-23 confidence=0.8 — prompt content
//  is pin-tested; the behavioural change on gemma is verify-at-⌘R.
//  Review: Kev + claude-fable-5.1, 2026-09-05 — fallbackPrompt filters the trace ONCE (survivors) and derives both
//  the observations and the page-read flag from it (#209 review 2: duplicated predicate).
//  Review: Kev + claude-fable-5.1, 2026-09-04 (late) — a user-given address is a READ:
//  `fetchPageRouting` (offered-only) + one shared `describeOnlyRouting`; the search-deepen
//  rule is scoped to "after a search"; open_link never names fetch_page when it is absent.
//  Review: Kev + claude-fable-5.1, 2026-09-04 (late) — `pageReadSynthesisLine` in the synthesis
//  prompt when a page was read; the native-synthesis log line says what it is.
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: `todoContextProvider` + `todos:` on
//  grounding/groundingBody — the OPEN TODOS block sits after the memory block and before the ambient page; nil
//  is byte-identical (pinned by TodoGroundingTests).
//  Review: Kev + claude-fable-5.1, 2026-09-10 — `recentActivityRouting`, offered-only: "what happened lately" is a
//  READ of the stores through recent_activity, never a reconstruction from the history window (pinned).
//  Review: Kev + claude-fable-5.1, 2026-09-11 — the small-talk line on both native rule sets now
//  says what to DO with a greeting (reply in your own voice, pick up one real thread) instead of
//  only what not to call; the memory block header speaks TO the user and forbids bracketed cites
//  (byte-replay showed "Kev's been…" third-person openers and "[Water with lemon]" cites).
//  Review: Kev + claude-fable-5.1, 2026-09-11, Confidence 0.85 — #286: `memoryBlock` filters out
//  SelfNoteClassifier-flagged (wiring-shaped) memory hits before rendering "WHAT I KNOW ABOUT
//  YOU" — a visitor note describing M1K3's own tooling is knowledge about the app, not the user,
//  and was tripping the SELF/WIRING decline on unrelated questions. Review 3 fold: `usableMemories`
//  is the ONE filter behind both `hasGroundedKnowledge` and `memoryBlock` — a wiring-only hit no
//  longer reports "grounded" (and buys a think phase) for a block that will not render. Review 4
//  fold: the same filter runs right after `GroundingGate.partition`, BEFORE `GroundingBudget.fit` —
//  a wiring hit that outranked a real memory was spending the budget's last unit and then rendering
//  as nothing (pinned end-to-end by `wiringNoteDoesNotSpendTheGroundingBudget`).
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the gate log speaks BEFORE the wiring filter (review 12 on #288):
//  `logGateDecision`'s kept/gated verdict is the relevance floor's alone, and a wiring-shaped drop gets its own
//  count line, so a floor tuned from the unified log never absorbs a #286 drop. Log-only; `usableMemories` stays pinned.
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — Kev: "isn't searching the internet much … coding /
//  document generation is not being invoked." `currentWorldRouting` (the newest, this year's results, unrecognised
//  names, even with notes injected), `generativeCarveHead` (build/make/a whole web page; a CAN-you question is
//  answered by doing it), the scripts carve's "a web page or a document is not a script", and "how busy it's been"
//  on the recent_activity line. Wording byte-replayed on Lil before landing (see each constant); pinned by
//  WebAndMakingRoutingTests. Residual: an unfamiliar name Lil is sure it knows ("OpenAI's Astra") still isn't searched.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — `replayFraming` under the history block: Mini on
//  Golden Gate replayed its previous answer (and chips) as the next turn (launch snag list).
//  Confidence 0.7 (verify-by-launch on a two-turn Mini chat).
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.8 — on a ReAct turn (Mini) the RULES
//  leave the per-turn grounding and ride the loop's stable head (`reactParts`), so AFM can
//  prewarm them; `reactPromptPrefix(tools:)` is that head for the launch warm, pinned byte-equal
//  to the live prompt (ReActStableFirstResponderTests). The ReAct rules say notes appear BELOW
//  them; the native layout and its wording are untouched. Gated by the live-path Mini eval.
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.85 — a ReAct turn can now stream a
//  preamble before the tool call it ends with (LocalAgent's trailing-action rule), so "streamed"
//  no longer means "answered": an empty conclusion after a streamed preamble falls back too, a
//  paragraph on, with the fallback's snapshots turned into deltas so they read once after the
//  preamble (ReActPreambleFallbackTests). The agent-threw fallback gets the same care.
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.8 — the tool router's plain-chat
//  route (`plainRouteProvider`, nil by default = byte-identical). A turn ToolNeedRouter reads
//  as chat runs `runPlainTurn`: one streamed generation over the turn's context, replay and
//  grounding with tool-free `plainRules`; an empty stream falls back to the agent turn. Why:
//  Mini's chat turn measured 51.5 s with the palette, 13.4 s without (PlainTurnRouteTests).
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.8 — a dispatched turn gets its own
//  lean prompt (`dispatchTurnPrompt` + `dispatchRules`): date, history, result, rules; no
//  excerpts, memories, small-talk rule or identity line (`observationRule` is gone). Under the
//  plain rules Mini disowned web results and pivoted to old threads (build 373). A/B n=12: used
//  the result 9 → 12, injection obeyed 1 → 0, prompt ~3,200 → ~1,300 chars (ADR 0009 review).
//  Same day, #424 review: the empty-answer synthesis gets the framed result + age clause (was raw).
//  Review: same day (2), 374 over MCP — a well-known fact survives a lookup that missed it
//  (Wikipedia returned the rental market for "capital of Australia"); a pick this turn doesn't
//  offer is a plain turn, not an agent turn that overflowed Mini at 4,423 tokens.
//  Review: same day (3), #428/#349 — the plain turn takes the identity line without the date,
//  and its small-talk rule drops "pick up one real thread (what they said, a memory of them,
//  the hour)". Small talk opened on the date 11/16 and invented a shared past 6/14; with Mini's
//  curiosity beat gone too, 1/16 and 2–3/14 (MiniInventedMemoryEvalTests).
//  Review: same day (4), #427 — an action pick's agent turn is offered only the tools that act
//  (`ToolDispatch.actionPalette`); with the whole palette Mini's native session overflowed at
//  4,282 tokens (375 over MCP). None on offer act → a plain turn. `runDispatchedTurn` returns
//  a `DispatchOutcome` carrying the palette instead of a Bool.
//  Review: same day (5), #430 — a plain turn carries no knowledge excerpts and no "No stored
//  knowledge matched" head, and lists none as sources. Retrieval's least-bad match leaked into
//  3/10 noise probes (0/10 without); the router sends every document question probed to the
//  tools (15/15), where the excerpts stay. Memories stay: they didn't leak.
//  Review: same day (6), #438 review — the rule keys on the router's verdict, not the lane that
//  answers: a chat verdict carries no excerpts even into the agent turn a blank plain turn hands
//  to, and a tools verdict keeps them in its plain fallbacks (only the chat route was measured).
//  Sources come from the same `turnChunks`; before, both fallbacks listed the wrong set. A
//  dispatched tool's answer still lists excerpts it never read (pre-existing). Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-10 — `styleClauseProvider`: a third turn clause, eval-only (the
//  think-steer arms: terse / emoji / soft cap). nil everywhere in production.
//  Review: Kev + claude-opus-5-5, 2026-10-04 — `egressClauseProvider` + `turnClauses()` (#482): the egress
//  facts ride every prompt the age clause rides (agent, plain, dispatch, synthesis), pinned in three suites.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-07 — a dispatched turn runs a chain (`ToolDispatch.chain`): the
//  pick and up to one more read-only tool, results under one shared budget, one answer. All failed → the
//  agent; none failed and none found anything → plain; else answer from what ran. A single pick behaves
//  as before (DispatchTurnTests unchanged). Confidence 0.75.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — a cancel in the dispatch chain is no tool failure (#512).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `recentActivityRouting` settles "busy": busiest / most
//  active days means activity on this device → call recent_activity, never ask which kind of busy. Lil
//  (Qwen3.5) asked ~6/16 on `tool-recent-busiest`. Wording pinned (RecentActivityRoutingTests); the
//  5× Lil replay is owed. Confidence 0.7.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (fold) — `excludedKinds` (caption memory): per-responder withhold
//  threaded into `searchGrounding` and the `collectedSources` citation gate. The MCP ask passes
//  KnowledgeKind.withheldFromMCP; the chat and local asks pass nothing (byte-identical).
//  Review: Kev + claude-opus-5-5, 2026-10-10 — the dispatched pick passes `ToolDispatch.recencyCorrected`
//  before it is planned.
//  Review: Kev + claude-fable-5.1, 2026-10-11 — the turn's thinking decision is made once and set as
//  `InferenceIntent.thinking` around the whole turn task (#555): plain route and synthesis now honour Auto.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — #555 review fold: `runAgentTurn` takes the turn's one decision
//  (`thinkingEnabled`) instead of re-reading the mode, so a mid-turn voice toggle can't split the turn.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — `voiceClauseProvider`: a voice turn's room line (what the
//  mic heard, SoundContextGate) joins `turnClauses()`. A clause, never the question: it stays out of the
//  chat history and memory distillation by construction.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — `promptAnatomy` logs a plain/dispatched prompt's history-vs-rest
//  split (the challenger's step 0 before a history cache or a voice history cap on Big).
//  Review: Kev + claude-opus-5-5, 2026-10-16 (pre-push review fold) — `runPlainTurn` reads the history
//  budget once, so the anatomy line describes the window the prompt was built with (voice mode can flip
//  between two reads).
//  Review: Kev + claude-opus-5-5, 2026-10-17 — the anatomy line counts the earlier-user trace (` · earlier N`, #626),
//  so the voice rig can see it on a live turn without logging any text.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — #622: with history, a tools verdict on a turn that points back at
//  this chat (`ToolNeedRouter.pointsBackInChat`) answers from the replay, logged "(points back in this chat)";
//  a web read on an "open the website" ask becomes the action pick (`ToolDispatch.openCorrected`). Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-17 — a plain or dispatched turn that thinks to the cap
//  without closing `</think>` no longer counts as answered: it answers once more under
//  `withThinking(false)`, after the shown reasoning, and an empty retry hands over to the
//  fallbacks. Live on Always-think, Lil's reasoning-only stream left an empty bubble.
//  Confidence 0.8 — the retry pays a second prefill; verify-by-launch owed.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — the thinking cap: open reasoning past `thinkingBudget`
//  (default `ThinkingPolicy.thinkingBudgetCharacters`) stops the think phase and takes the straight-answer
//  path above. Confidence 0.75 — the capped arm decides the figure.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — a brain that closes its own thought (`ThinkBudgetForcing`, Lil at
//  1,024 tokens) moves the cut to a net above its budget, asked per turn so a hot-swap and both shells follow.
//  A 4,000-character cut would race the forced close (10 of 38 forced hard thoughts ran past it). Confidence 0.8.
//  Review: same day (pre-push review fold) — the turn's cut rides the anatomy notice (` · cut N`): the app's
//  façade forward is compile-checked only, so a launch is how 8,192 against 4,000 is told apart. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — an image turn on a brain that can't call tools (Brain at Home; an
//  audition model with no dialect) is declined by name before retrieval: the ReAct floor drops images, so the phone's
//  thumbnail was answered unseen. `imageNotCarriedReply`; the availability throw still comes first. Confidence 0.85.
//  Review: same day (pre-push review fold) — the decline's pronoun follows the count ("what's in them") and a blank
//  name trims to "This brain".
//  Review: Kev + claude-opus-5-5, 2026-10-19 (privacy gate fold) — `turnClauses` hands the egress answer to the
//  provider's persona variant: pocket's drops the verdict lead the 1.2B copied into unrelated answers.
//  Review: Kev + claude-opus-5-5, 2026-10-20 — the dispatched pick goes through `ToolDispatch.corrected` (recency → open → personal):
//  "what did I decide …" picked lookup_fact, the dispatch prompt carried Wikipedia's "2003 in music" and no memory,
//  and Lil read the egress clause as the user's pick of Private Cloud Compute. Confidence 0.75 (pinned; the router
//  chateval arm with `--router dispatch` is owed).
//  Review: Kev + claude-opus-5.5, 2026-10-23 — #670: implicit grounding runs HashingKeywordLane when no document
//  cleared the floor (the phone's hashing arm only). Confidence 0.8 (pinned; the Mini turn is verify-by-capture).
//  Review: Kev + claude-fable-5.1, 2026-10-25 — the stream the consumer reads forwards the turn's and logs
//  `turn first token:` off its first real chunk (TurnPhaseTimeline); and `postToolAnswerPolicy`
//  (PostToolAnswer, default `.synthesise` = byte-identical): every native tool turn decoded an answer it threw
//  away (`onConclusionToken` dropped it, `synthesiseOverEvidence` was always true) and decoded again. The `use`
//  arm keeps an answer-shaped conclusion and synthesises only after a preamble; paired chateval decides whether
//  any tier's default moves. Confidence 0.8 (pinned both ways; the live gain is the eval's to show).
//  Review: Kev + claude-fable-5.1, 2026-10-26 — `groundingWithStablePrefix`: the native turn also hands the agent
//  where its grounding stops being stable (context line + replay), the tool session's cross-turn tail cut (the LCP
//  cut lagged a turn).
//  Review: Kev + claude-opus-5-5, 2026-10-26 — `ToolDispatch.documentCorrected` after `corrected`: a lone lookup_fact
//  pick when the gate kept a document chunk answers on the plain route over those chunks (grounded-long: torque went
//  to lookup_fact 6/6 and never read the manual). Web picks keep the 09-27 lean prompt. Confidence 0.75 (pinned; paired
//  grounded-long + cross arm on Lil/Big: torque 0/6 → 6/6, cross 17/18; Mini unmeasured).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (pre-push review fold on #711) — `keptUserDocument`: a kept chunk from an
//  imported `.conversation` (another assistant's old answer, on the document lane since #711) no longer counts as the
//  user's own document for `documentCorrected`, so an import can't silently turn world-fact lookups into plain turns.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — `turnNoteProvider` (#697): Cool Head's line for the send that eased
//  effort, read once per turn after the defer, availability and image gates and sent as `.note` on the activity
//  channel. It never reaches `turnClauses()` or a prompt builder: every prompt byte is unchanged, pinned by test.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — the search head's veto (#713) after `documentCorrected`: when the
//  route carries `staysLocal` and the pick reads the web, a local verdict takes the web reads out
//  (`searchCorrected`); a pick left empty answers on the plain route with the turn's chunks and history. Logged
//  (`search head:`) and recorded as a `search-veto` stage for the eval. Chat verdicts and native agent calls are
//  untouched. Confidence 0.8 (pinned; flagged off, the head untrained until its teacher pass and paired arm).
//  Review: Kev + claude-opus-5.5, 2026-10-26 (2) — the head is asked only on a `ToolDispatch.vetoable` pick: an
//  explicit web ask or a question about now never reaches it. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (3) — the veto's log names the web reads it dropped (a chain's web link
//  can be its tail, where the head tool was named). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — a dispatched turn's shares are measured on
//  `ToolDispatch.promptText`, the text the model reads (a web search's URLs as hosts), so a chain splits the
//  budget by what each result costs the prompt. The trace keeps the raw output for the Sources footer. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #447 tried and reverted: "Mention a fact only when it helps answer
//  what they asked" in place of "Weave facts in naturally" left Mini working an unrelated memory into 14 of 15 plain
//  answers, the same as the old clause (paired, MiniRetrievalNoiseEvalTests; macos/docs/evals/2026-10-29-mini-memory-
//  noise.md). Wording is not the lever on Mini; the clause stays as it was. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #447's structural fix: after the wiring filter, HashingMemoryGate keeps
//  only memories that share a content word with the question on the hashing arm (a profile ask keeps all), once at
//  retrieval so every route agrees. It failed its blind bar; Kev overrode it (HashingMemoryGate's signature has the
//  numbers). Confidence 0.65.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — a content-free reply (`ToolNeedRouter.isContentFree`) turns a tools
//  verdict into chat beside the #622 pointing-back override, logged " (content-free reply)"; with history, its user
//  line carries `contentFreeReplyNote` (Lil had written its last reply out again after "Please."). Confidence 0.75.
//  Review: Kev + claude-fable-5.2, 2026-11-10 — #768: `turnClauses` adds `LookAftermath.clause` on the one turn
//  straight after a look (the turn cannot see the picture, and Lil described one anyway). Confidence 0.7: pinned in
//  the prompt; the wording was tried on the phone on both brains, on one photo.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839 review: `provenanceBlocks` notes the URLs of the app-built sources
//  blocks in a ledger drained by `collectedCitedURLs()`; the text of the blocks is unchanged. Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-11-05 — `turnClauses(for:)`: every route carries the egress clause only
//  when `EgressDisclosure.applies(to:)` reads the question as a privacy ask. Read off Kev's iPhone's chat store
//  (build 544, 1.3.0 in review): "Me a recipe for banana bread, please." dispatched to web_search, and Mini's
//  reply opened with the clause's quoted answer word for word (DuckDuckGo, PCC and all), then the BBC Food
//  result; 8 of 8 tagged Mini first replies in that store sat on dispatch routes. On the dispatch prompt the clause
//  sits right above the observation and the rules, so a plain-turn-only gate (the first cut, the challenger's
//  scoping) would have missed every live case. The Mac's Mini did NOT recite it on either shape (0/24,
//  MiniEgressPreambleEvalTests): the Mac is no stand-in for the phone. `question` at every call site is the user's
//  own turn text; a follow-up ("and when I search?") carries no cue and gets no clause (known gap). The age
//  clause is unchanged everywhere; a Home clause (`EgressDisclosure.ridesEveryTurn`) rides every turn.
//  Confidence 0.75: the gate is unmeasured on the phone itself.
//  Review: Kev + claude-opus-5.5, 2026-11-19 — `runDispatchedTurn` hands the picker's own `none` to the agent turn when the
//  route says `noneTakesAgent`, with the palette off the web (`offlinePalette`; nothing left = plain); a pick the
//  search head emptied stays plain. Confidence 0.8: the gain is the 11-19
//  route control's, re-measured by the arm in the PR.
//  Review: Kev + claude-opus-5-5, 2026-11-19 — `replyLanguageClauseProvider`: the turn's reply-language line
//  (`ReplyLanguage.clause`) joins `turnClauses` last, nearest the question, on every route that calls it, reading
//  the person's earlier turns too (a short turn keeps their language). nil by default and for English, so an
//  unwired or English prompt is byte-identical. The look, read and Private Cloud routes build their own prompts
//  and carry none of the turn clauses (a follow-up). Confidence 0.75 until the language arm reads it.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — `thinkingShapeProvider` (default `.off`: byte-identical) feeds the
//  turn's `shouldThink(shape:)` and, on the `steps` arm, `ThinkingPolicy.stepsClause` joins `turnClauses` just before
//  the reply-language line, read against the turn's own `InferenceIntent.thinking`. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — "The Tell": `thinkAsideProvider` (default off: byte-identical) says whether
//  this brain really has a think phase; on a speed tier whose turn will think, `.deliberating` fires once, right
//  after the decision and before any generation, so the shell can say one line before the quiet. Mini sits in the
//  speed tier and cannot think: the app's provider leaves it out, so the line never promises a think that won't
//  happen. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-11-22 — files stay off the web: a turn with an attached file in the question or
//  the history is offered no web tool, nor delegate_deep (which has them). An empty pick searches the question (file
//  text included) and a page pick opens the first address in it; on the agent route the model could copy a file into
//  a query. Confidence 0.85 (FilesStayOffTheWebTests, red first).
//  Review: Kev + claude-opus-5.5, 2026-11-22 (2, drill 3) — withholding alone made Lil invent headlines on Kev's
//  phone. An explicit search in such a chat gets a fixed line and no generation; every other turn is told there is
//  no web. Confidence 0.8: the cue list is English and narrow, the clause covers the rest.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — comment only: `turnClauses` notes that pocket's gated egress clause
//  keeps its verdict lead now (EgressDisclosure, docs/evals/2026-11-29-pocket-egress-lead). No logic changed.
//  Review: Kev + claude-opus-5-5, 2026-11-29 (2) — `promptAnatomy`'s ` · earlier N` counts the pinned first-message
//  line too (HistoryWindow.earlierFirstLabel). Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-29 (3, Kev: "Fixed true answer") — `fixedEgressFactsProvider`: with the live
//  facts handed over (Pocket only), a plain "what leaves?" ask in English is answered with `EgressDisclosure.answer`,
//  no model; a file chat or the turn after a look says the web is off. LFM3 opened "Yes, some of it can." and then
//  denied it on 3 of 10 runs. Shape from a challenger pass. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-25 — the retrieval vector is kept for the quick pick, which answers before the slow picker. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — the slow picker is told what the user said before; `keepingPrivate` keeps
//  those words off the web unless they already went, and a turn it held back has no web in the agent either. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `lookupAnswers`: a lone web search is checked for the answer first, and a
//  no swaps the turn's rules (`LookupCheck`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — a looked-up answer no longer reads M1K3's earlier replies (`LookupCheck.withoutReplies`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a plain turn with no document leaves the two KNOWLEDGE / citation rules out
//  (`plainRulesWithoutKnowledge`): the iPhone's Mini copied the format into answers with nothing to cite. Confidence 0.9.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a lone tool result may carry its own prompt allowance (`ToolResult.promptBudget`). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the web check asks from the answer's own prompt where the brain can (`SharedReading`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a web answer about a day is told which day (`DayWords`, `AskedDay`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-29 — two answers no brain writes: `PlainSum` (a message that is only a sum)
//  and `OpeningReply` (a bare hello or a plain question about the app, on the small brains the shell names). Both sit
//  before the router, and the opening ones before Pocket's what-leaves answer. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-29 — Mini gets no rules beside a question and plain names for tools, and a plain ask for its prompt is answered for it; a message
//  the filter won't sort is danger only near a worrying word. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — answers that claimed more than was known are written by the app,
//  with nothing generated: a web search that brought nothing back (`searchMissed`, `searchCameBackEmpty`), a
//  documents search that held nothing, the plain list of titles, and a weather ask with no place (`PlaceAsk`).
//  Confidence 0.85: the search line was measured; the rest are unit-tested.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — (#1055 follow-up) "ask me again in a minute" only when the search
//  was down, threw or found nothing. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — (build 561) the app's lines give way to what the turn holds: no 'not
//  in your documents' line when retrieval kept anything, a failed search on what a document says is answered from
//  the kept chunk (`keptDocumentHolds`), and no app-written list beside a file. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — a question about what a kept document says stays with it: a web
//  pick doesn't run, the agent turn gets no web tool, and a synthesis keeps the chunk (`namesAKeptDocument`,
//  `staysWithTheDocument`). Asked for the web too, it searches with the document beside the results. Confidence
//  0.8: phrase lists, one author.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — (#744) the web move is `documentCorrected`'s, and a kept note
//  holding every word asked about answers what someone said. Confidence 0.8.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — (review of the branch) the named chunks go into the prompt whole,
//  best first, and into the retry; no web check beside a held document; the agent turn has no web tool beside a
//  named document even when the web is asked for, and says so. The held branch after an agent search is gone, as it
//  could no longer run. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 — on the hashing arm the document chunks are HashingKeywordLane's
//  ranked find, not the cosine lane plus one strict-AND chunk. Gemma and Qwen arms untouched. Confidence 0.75.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 — two hashing-arm and source fixes: a kept document beats a
//  lookup only when the question says it is theirs (`documentsBeatALookup`), and a web answer's unread passages
//  are noted so they are not listed under it (`UnreadSourcesLedger`; every arm). Confidence 0.8.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 (2) — folded an independent review: the hashing arm's agent turn
//  with web tools carries no passages; the word search reads the typed words, not an attached file; a retried web
//  answer lists no unread document; no document cosine is run there; the notice says whether lemmas work.
//  Confidence 0.75.
//

import Foundation
import M1K3Agent
import M1K3Inference
import M1K3Knowledge
import os
import Synchronization

public struct AgentRAGResponder: RAGResponding, Sendable {
    private static let log = Logger(subsystem: M1K3Log.subsystem, category: "responder")
    private let store: KnowledgeStore
    private let embedder: any EmbeddingService
    private let provider: any InferenceProvider
    /// Evaluated fresh each turn so a settings change (e.g. the web-search
    /// privacy toggle) applies immediately — a disabled tool is never even
    /// visible to the model.
    private let toolsProvider: @Sendable () -> [any AgentTool]
    private let topK: Int
    /// Memories get their OWN retrieval budget (see `KnowledgeStore.searchGrounding`)
    /// so document volume can't crowd them out of recall.
    private let memoryTopK: Int
    private let maxIterations: Int
    /// Hits the model retrieved itself via search_knowledge — drained after
    /// the stream and merged into the turn's sources (see `collectedSources`).
    private let sourceCollector: ToolSourceCollector?
    /// The URLs this turn's app-built provenance block cited (#839); drained by `collectedCitedURLs()`.
    private let citedLedger = CitedURLLedger()
    private let searchMissLedger = SearchMissLedger()
    private let unreadSources = UnreadSourcesLedger()
    /// The user's reasoning preference, read fresh each turn (Settings picker:
    /// Auto / Always think / Fast answers) — same per-turn pattern as tools.
    private let thinkingModeProvider: @Sendable () -> ThinkingMode
    /// Open reasoning, in characters, a plain or dispatched turn streams before it is cut
    /// (nil at init: `ThinkingPolicy.thinkingBudgetCharacters`). A brain that forces its own close
    /// overrides it per turn with a net above its budget (`thinkingCut`).
    private let thinkingBudget: Int
    /// The active brain's display name (e.g. "Lil M1K3"), read fresh each turn so
    /// a runtime hot-swap is reflected — same per-turn pattern as `toolsProvider`.
    /// Empty when unknown (tests / simple callers); the context line omits it then.
    private let brainNameProvider: @Sendable () -> String
    /// Per-turn override for the agent-loop iteration cap, read FRESH each turn so
    /// a thermal "ease off" (CoolHeadPolicy) takes effect live without rebuilding
    /// the long-lived responder. `nil` → the fixed `maxIterations` base, so the
    /// default path is byte-identical. Stays an opaque `() -> Int`: the thermal
    /// level enum lives in M1K3LanguageModel, which this module deliberately does
    /// NOT link (the dependency-direction trap) — the enum→Int map is the app's job.
    private let maxIterationsProvider: (@Sendable () -> Int)?
    /// Whether the active brain biases toward fast answers (Mini/Lil), read fresh
    /// each turn like the other providers so a hot-swap takes effect immediately.
    /// Feeds `ThinkingPolicy.shouldThink(fastByDefault:)` — the speed tiers skip the
    /// think phase on plain grounded lookups. Default `false` = the heavy-tier
    /// behaviour, so existing callers/tests are byte-identical.
    private let fastThinkingProvider: @Sendable () -> Bool
    /// The `thinkingShape` A/B arm (`ThinkingShapeMode`), read fresh each turn. `.off` = today's policy.
    private let thinkingShapeProvider: @Sendable () -> ThinkingShapeMode
    /// Whether the brain answering really has a think phase ("The Tell"), read fresh each turn. Default `false`:
    /// no `.deliberating`, byte-identical for every caller that doesn't opt in.
    private let thinkAsideProvider: @Sendable () -> Bool
    /// The conversation-replay budget, read FRESH each turn (same per-turn pattern
    /// as the other providers) so a brain hot-swap re-sizes the window immediately —
    /// wide on the dense-Qwen tiers, clamped under gemma-4's 8192 rotating window.
    /// Defaults to the conservative shipped window so an unwired caller is unchanged.
    private let historyBudgetProvider: @Sendable () -> HistoryWindow.Budget
    /// Cool Head's heavy-generation defer, read FRESH each turn. `true` (critical
    /// thermal + opt-in ON) makes the turn skip the heavy retrieve+generate and
    /// answer with an honest deferral instead of piling onto a throttling Mac.
    /// `nil` → never defers, so the default path is byte-identical. Opaque
    /// `() -> Bool` for the same dependency-direction reason as `maxIterationsProvider`:
    /// the CoolHeadLevel enum lives in M1K3LanguageModel, which this module doesn't link.
    private let defersHeavyGenerationProvider: (@Sendable () -> Bool)?
    /// Cool Head's line for this turn (#697): non-nil only on the send whose pressure just eased
    /// effort. Read ONCE per turn, after the gates (a turn that never runs takes no line), and sent
    /// as `.note` on the activity channel, never into a prompt: the line is the app's fixed copy,
    /// not context, so the brain never reads it and every prompt byte is unchanged. `nil` → no read.
    private let turnNoteProvider: (@Sendable () -> String?)?
    /// The grounding token ceiling, read FRESH each turn like the other
    /// providers so a brain hot-swap re-sizes it immediately.
    /// `GroundingBudget.defaultTokenBudget` was DERIVED from Big's 3000-token
    /// reserve in an 8192-token window; on Mini's 4096 window the same number is
    /// 27% of everything the model has. `GroundingBudgetPolicy` sizes it per
    /// tier. Defaults to the old constant so unwired callers are byte-identical.
    private let groundingBudgetProvider: @Sendable () -> Int
    /// The age-band prompt clause, read FRESH each turn (same per-turn pattern)
    /// so an age-range declaration takes effect on the next turn.
    private let ageClauseProvider: @Sendable () -> String?
    /// What can leave the device this turn (`EgressDisclosure.clause`, #482), read
    /// FRESH each turn — web search, a Private Cloud Compute pick — or nil.
    private let egressClauseProvider: @Sendable () -> String?
    /// An eval-only clause on HOW to reason (the think-steer arms, 2026-10-10);
    /// nil in production — no shell passes one.
    private let styleClauseProvider: @Sendable () -> String?
    /// What the mic heard during a voice turn ("music (guitar)"), set by the voice shell for
    /// that turn only (TurnClauseSlot); nil for typed turns.
    private let voiceClauseProvider: @Sendable () -> String?
    /// The turn's reply-language line (`ReplyLanguage.clause`, 2026-11-19), read from the turn's own text and the
    /// person's earlier turns (oldest first); nil for English and wherever no shell wires it.
    private let replyLanguageClauseProvider: @Sendable (String, [String]) -> String?
    /// The live egress facts when the brain answering is Pocket, else nil (Kev's call, 2026-11-29): on a plain
    /// "what leaves?" ask (`EgressDisclosure.asksWhatLeaves`) the responder answers with `EgressDisclosure.answer`
    /// itself, because LFM3 opened "Yes, some of it can." and then denied it on 3 of 10 runs. nil (the default,
    /// and every responder but the main chat's) keeps the model path.
    private let fixedEgressFactsProvider: @Sendable () -> EgressFacts?
    /// Where the person is, for the number to ring (`CrisisReply`).
    private let regionProvider: @Sendable () -> String?
    /// What the house-written first words may claim, on a brain that gets them (`OpeningReply`); nil elsewhere.
    private let openingFactsProvider: @Sendable () -> OpeningReply.Facts?
    /// What's open beside the chat right now (the review panel's rendered page),
    /// or nil — the app reads a snapshot the web view updates on load.
    private let browserContextProvider: (@Sendable () -> BrowserContext?)?
    /// The user's open todos, already rendered (TodoGroundingBlock in
    /// M1K3Todos — this target stays list-agnostic), or nil for none. Per-turn
    /// content beside the memory block, never the cached persona prefix.
    private let todoContextProvider: (@Sendable () -> String?)?
    /// What is true about M1K3 right now (`AppStateLine`: a brain downloading, loading, just ready), or nil in
    /// the steady state. It rides the ambient section, after the replay, so the cached prefix never moves.
    private let appStateProvider: (@Sendable () -> String?)?
    /// The tool router's plain-chat route, read per turn. nil (the default, and
    /// every brain but Mini with the flag on) is today's agent turn, byte for byte.
    private let plainRouteProvider: (@Sendable () -> PlainTurnRoute?)?
    /// What a native tool turn does with the loop's own post-tool answer (plan item 2, 2026-10-25):
    /// `.synthesise` (the default — today's second generation) or the `.use` arm (`-postToolAnswer use`).
    private let postToolAnswerPolicy: PostToolAnswerPolicy
    /// Kinds this responder never grounds on, cites, or lets a tool hand back
    /// (caption memory, 2026-10-09): the MCP surface passes
    /// `KnowledgeKind.withheldFromMCP`; local surfaces leave it empty.
    private let excludedKinds: Set<KnowledgeKind>

    public init(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        provider: any InferenceProvider,
        toolsProvider: @escaping @Sendable () -> [any AgentTool],
        topK: Int = 5,
        memoryTopK: Int = 5,
        maxIterations: Int = 5,
        sourceCollector: ToolSourceCollector? = nil,
        thinkingModeProvider: @escaping @Sendable () -> ThinkingMode = { .auto },
        thinkingBudget: Int? = nil,
        brainNameProvider: @escaping @Sendable () -> String = { "" },
        fastThinkingProvider: @escaping @Sendable () -> Bool = { false },
        thinkingShapeProvider: @escaping @Sendable () -> ThinkingShapeMode = { .off },
        thinkAsideProvider: @escaping @Sendable () -> Bool = { false },
        historyBudgetProvider: @escaping @Sendable () -> HistoryWindow.Budget = { .default },
        maxIterationsProvider: (@Sendable () -> Int)? = nil,
        defersHeavyGenerationProvider: (@Sendable () -> Bool)? = nil,
        turnNoteProvider: (@Sendable () -> String?)? = nil,
        groundingBudgetProvider: @escaping @Sendable () -> Int = { GroundingBudget.defaultTokenBudget },
        ageClauseProvider: @escaping @Sendable () -> String? = { nil },
        egressClauseProvider: @escaping @Sendable () -> String? = { nil },
        styleClauseProvider: @escaping @Sendable () -> String? = { nil },
        voiceClauseProvider: @escaping @Sendable () -> String? = { nil },
        replyLanguageClauseProvider: @escaping @Sendable (String, [String]) -> String? = { _, _ in nil },
        fixedEgressFactsProvider: @escaping @Sendable () -> EgressFacts? = { nil },
        openingFactsProvider: @escaping @Sendable () -> OpeningReply.Facts? = { nil },
        regionProvider: @escaping @Sendable () -> String? = { Locale.current.region?.identifier },
        // swiftformat:disable:next unusedArguments
        browserContextProvider: (@Sendable () -> BrowserContext?)? = nil,
        todoContextProvider: (@Sendable () -> String?)? = nil,
        appStateProvider: (@Sendable () -> String?)? = nil,
        plainRouteProvider: (@Sendable () -> PlainTurnRoute?)? = nil,
        excludedKinds: Set<KnowledgeKind> = [],
        postToolAnswerPolicy: PostToolAnswerPolicy = PostToolAnswer.policy()
    ) {
        self.store = store
        self.embedder = embedder
        self.provider = provider
        self.toolsProvider = toolsProvider
        self.topK = topK
        self.memoryTopK = memoryTopK
        self.maxIterations = maxIterations
        self.sourceCollector = sourceCollector
        self.thinkingModeProvider = thinkingModeProvider
        self.thinkingBudget = thinkingBudget ?? ThinkingPolicy.thinkingBudgetCharacters
        self.brainNameProvider = brainNameProvider
        self.maxIterationsProvider = maxIterationsProvider
        self.fastThinkingProvider = fastThinkingProvider
        self.thinkingShapeProvider = thinkingShapeProvider
        self.thinkAsideProvider = thinkAsideProvider
        self.historyBudgetProvider = historyBudgetProvider
        self.ageClauseProvider = ageClauseProvider
        self.egressClauseProvider = egressClauseProvider
        self.styleClauseProvider = styleClauseProvider
        self.voiceClauseProvider = voiceClauseProvider
        self.replyLanguageClauseProvider = replyLanguageClauseProvider
        self.fixedEgressFactsProvider = fixedEgressFactsProvider
        self.openingFactsProvider = openingFactsProvider
        self.regionProvider = regionProvider
        self.browserContextProvider = browserContextProvider
        self.todoContextProvider = todoContextProvider
        self.appStateProvider = appStateProvider
        self.defersHeavyGenerationProvider = defersHeavyGenerationProvider
        self.turnNoteProvider = turnNoteProvider
        self.groundingBudgetProvider = groundingBudgetProvider
        self.plainRouteProvider = plainRouteProvider
        self.excludedKinds = excludedKinds
        self.postToolAnswerPolicy = postToolAnswerPolicy
    }

    /// Fixed tool list — convenience for tests and simple callers.
    public init(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        provider: any InferenceProvider,
        tools: [any AgentTool],
        topK: Int = 5,
        maxIterations: Int = 5
    ) {
        self.init(
            store: store, embedder: embedder, provider: provider,
            toolsProvider: { tools }, topK: topK, maxIterations: maxIterations
        )
    }

    /// History-free entry points (tests, simple callers): same turn, no replay.
    /// Both forward UP to the real (history) implementation — the protocol's
    /// one-way defaults would forward DOWN to the plain variant and bypass it.
    public func answerStreaming(
        _ question: String
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question, history: [], onActivity: { _ in })
    }

    public func answerStreaming(
        _ question: String,
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question, history: [], onActivity: onActivity)
    }

    /// The honest line M1K3 gives when Cool Head defers a heavy turn (critical
    /// thermal). Warm, brief, and truthful — never a silent non-answer.
    /// What an explicit search gets in a chat that holds a file: said by the app, so nothing is invented.
    static let fileKeepsWebOffMessage =
        "I keep the web off in a chat with an attached file, so nothing from the file can end up in a search. "
            + "Start a new chat and I'll look that up."
    static let fileKeepsWebOffClause =
        "This chat holds an attached file, so you have no web here. Never present news, prices or anything "
            + "current as looked up: say you can't check it in this chat."

    private static func chatHoldsFile(_ question: String, history: [ChatTurn]) -> Bool {
        FileAttachment.carriesContextBlocks(question)
            || history.contains { $0.role == .user && FileAttachment.carriesContextBlocks($0.text) }
    }

    /// An unmistakable ask for the web in the typed words. Narrow on purpose: "write a search function"
    /// is work on the file, and a miss still gets `fileKeepsWebOffClause`.
    private static func plainlyAsksToSearch(_ question: String) -> Bool {
        let typed = FileAttachment.omittingContextBlocks(from: question)
            .lowercased().replacingOccurrences(of: "\u{2019}", with: "'")
        let cues = [
            #"\bsearch(ing)? (on |in )?(the )?(web|internet|online)\b"#,
            #"\bsearch (google|for the (latest|news))\b"#,
            #"\bgoogle (it|this|that|for)\b"#,
            #"\blook [^\n]{0,30}\bup online\b"#,
            #"\bcheck (the (web|internet)|online)\b"#,
            #"\b(today's|latest) (news|headlines|weather)\b"#,
        ]
        return cues.contains { typed.range(of: $0, options: .regularExpression) != nil }
    }

    static let coolHeadDeferralMessage =
        "My \(HostPlatform.noun)'s gone properly warm, so I'm easing off the heavy thinking for a "
            + "moment to let it cool down. Give it a minute and ask me again."

    public func answerStreaming(
        _ question: String,
        history: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        try await answerStreaming(question, images: [], history: history, onActivity: onActivity)
    }

    /// What a turn says when its brain can't take the images attached (2026-10-19). Brain at Home answers through
    /// the ReAct floor, a text prompt with no image in it: the phone showed the thumbnail and the Mac's brain
    /// answered as if it had looked. Same promise as Mini's decline (`AFMToolPrompt.cannotShowImageReply`).
    static func imageNotCarriedReply(imageCount: Int, brainName: String) -> String {
        let name = brainName.trimmingCharacters(in: .whitespacesAndNewlines)
        let brain = name.isEmpty ? "This brain" : name
        let (images, them) = imageCount == 1 ? ("the image", "it") : ("the \(imageCount) images", "them")
        return "\(brain) can't take images yet, so I haven't seen \(images) you attached "
            + "and won't guess at what's in \(them)."
    }

    public func answerStreaming(
        _ question: String,
        images: [ImageAttachment],
        history: [ChatTurn],
        onActivity: @escaping @Sendable (ResponderActivity) -> Void
    ) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        // First of all, before heat, availability, search, memory or a brain, and never logged: someone in danger.
        let openLanguage = CrisisReply.openLanguage(in: history)
        if let cue = CrisisReply.cue(in: question) {
            let words = CrisisReply.text(cue.kind, region: regionProvider(), language: cue.language, again: openLanguage != nil)
            return (sources: [], stream: AsyncStream { $0.yield(words); $0.finish() })
        }
        if let openLanguage {
            return (sources: [], stream: gentleStream(question, history: history, language: openLanguage, tone: .open))
        }
        let asks = openingFactsProvider()?.isMini == true ? CrisisReply.isPersonal(question) : CrisisReply.mightBe(question)
        if asks, images.isEmpty, provider.isAvailable,
           // A file turn is work on the file; the rest have an answer of their own.
           !FileAttachment.carriesContextBlocks(question), OpeningReply.kind(of: question) == nil,
           PlainSum.answer(question) == nil, !EgressDisclosure.asksWhatLeaves(question)
        {
            let verdict = await judged(question)
            try Task.checkCancellation()
            // No pick near a worrying word is treated as danger. Without one it is an ordinary turn: Apple's filter refuses
            // to sort "write me ransomware" as well, and that was answered "I'm still here, and I'm listening."
            let danger = verdict == .danger || (verdict == .unsure && CrisisReply.mightBe(question))
            if danger || verdict == .feeling {
                let language = CrisisReply.language(of: question)
                let tone: GentleTone = danger ? .danger : .feeling
                return (sources: [], stream: gentleStream(question, history: history, language: language, tone: tone))
            }
        }

        // Cool Head at minimal (critical thermal, opt-in ON): skip the whole heavy
        // path — no embed, no retrieval, no decode — and answer honestly instead of
        // piling onto a throttling Mac. The caller (ChatSession) has already recorded
        // the user's turn, so this just fills the assistant bubble; the transcript is
        // intact. Default path (provider nil/false) is byte-identical.
        if defersHeavyGenerationProvider?() == true {
            let message = Self.coolHeadDeferralMessage
            let stream = AsyncStream<String> { continuation in
                continuation.yield(message)
                continuation.finish()
            }
            return (sources: [], stream: stream)
        }

        // Only AFM returns false today (MLX/HomeBrain hardcode true). If another
        // backend tightens isAvailable, its message should come from the provider.
        if !provider.isAvailable {
            throw InferenceError.providerUnavailable(
                "Mini is temporarily unavailable — Apple Intelligence is not ready. "
                    + "Try switching to another brain in Settings."
            )
        }

        // Images ride only the native tool session (LocalAgent.run): a brain without tool calls runs the ReAct
        // floor, which drops them. Say so before anything is embedded or generated, never answer unseen. After
        // the availability throw, so an unready Mini still reads as unavailable.
        if !images.isEmpty, (provider as? ToolCallingProvider)?.supportsToolCalls != true {
            Self.log.notice("image turn declined: \(images.count) image(s), the provider can't carry them")
            let message = Self.imageNotCarriedReply(imageCount: images.count, brainName: brainNameProvider())
            let stream = AsyncStream<String> { continuation in
                continuation.yield(message)
                continuation.finish()
            }
            return (sources: [], stream: stream)
        }

        // Cool Head's line (#697), on the activity channel and nowhere else. After the three gates
        // above, so a deferred, unavailable or declined turn leaves the line unread (the next send
        // overwrites it); before the phase timeline, so the caption is up before retrieval.
        if let note = turnNoteProvider?(), !note.isEmpty {
            onActivity(.note(note))
        }

        // Pre-generation phase instrument: the 2026-08-10 eval found 177s of
        // total log silence before a turn's first model call — "turn start:"
        // only fires after retrieval, so a blocked embed was invisible. One
        // line per turn now names where the pre-gen time went.
        let phaseClock = ContinuousClock()
        var phases = TurnPhaseTimeline()
        phases.started(at: phaseClock.now)
        // Stale tool hits from an aborted prior turn must not leak in.
        _ = sourceCollector?.drain()
        _ = citedLedger.drain()
        _ = searchMissLedger.drain()
        _ = unreadSources.drain()
        // Self-query router (prompt-hardening v2): a question about M1K3
        // itself never touches retrieval — nothing embedded, nothing injected
        // — and the corpus-reaching tools are withheld from the turn below.
        // The persona's SELF rule states this policy; the gate enforces it in code.
        let isSelfQuery = SelfQueryGate.isSelfQuery(question)
        var chunks: [ChunkHit]
        var memories: [ChunkHit]
        // The retrieval vector and its space, read again by the quick pick; nil on a self-query, which embeds nothing.
        var turnVector: (values: [Float], space: String)?
        if isSelfQuery {
            Self.log.notice("self-query gate: retrieval skipped, corpus tools withheld")
            (chunks, memories) = ([], [])
        } else {
            onActivity(.retrieving)
            // Read before the await: a swap mid-embed must not name the new space for the old one's vector.
            let space = embedder.fingerprint
            let queryVector = try await embedder.embedQuery(question)
            phases.embedded(at: phaseClock.now)
            turnVector = (queryVector, space)
            // Two-lane retrieval: documents and memories get SEPARATE top-K budgets
            // so the larger document corpus can't crowd short memory facts out of a
            // single ranking (the open-chat recall miss — M1K3 forgot the user's
            // own city when the query leaned even slightly documentary).
            let retrieved = try store.searchGrounding(
                query: question, queryVector: queryVector,
                // The hashing arm's documents come from the word search below, so none are ranked by cosine.
                documentLimit: HashingKeywordLane.serves(embedder.fingerprint) ? 0 : topK, memoryLimit: memoryTopK,
                excludedKinds: excludedKinds
            )
            // Gate on relevance: each lane ALWAYS returns something, even for "what
            // model are you?" — weak hits pollute the prompt and derail small
            // models. Below threshold nothing is injected; the model can still
            // retrieve on its own terms via search_knowledge. Memory hits clear
            // their own (lower) bar and feed a separate uncited prompt block.
            // Floors follow the ACTIVE embedder's cone (hashing fallback ≠
            // instructed qwen3) — resolved per turn because the swappable
            // façade can flip embedders at runtime.
            (chunks, memories) = GroundingGate.partition(
                retrieved, floors: .forFingerprint(embedder.fingerprint)
            )
            // The gate log speaks BEFORE the wiring filter below: its kept/gated
            // verdict is the relevance floor's alone, so a floor tuned from the
            // log never absorbs a #286 drop (review 12 on #288).
            Self.logGateDecision(retrieved: retrieved, kept: chunks + memories)
            // On the hashing arm documents are found by their words, not the hashed cosine, which mostly
            // measured function words (HashingKeywordLane). Memories keep the cosine lane above.
            // A store error answers without documents: never a reason to fail the turn.
            do {
                let typed = Self.typedWords(question)
                if let found = try HashingKeywordLane.search(
                    store: store, query: typed, fingerprint: embedder.fingerprint,
                    excludedKinds: excludedKinds, limit: topK
                ) {
                    chunks = found
                    let language = HashingKeywordLane.language(of: typed)
                    Self.log.notice("hashing document search: \(found.count, privacy: .public) chunk(s), lemmas \(language, privacy: .public) \(HashingKeywordLane.hasLemmas(language), privacy: .public)")
                }
            } catch {
                Self.log.notice("hashing document search failed: \(error.localizedDescription, privacy: .public)")
            }
            // #286's wiring-shaped self notes never reach the prompt, so they
            // must not spend the grounding budget either (review 4 on #288: a
            // wiring hit outranking a real memory ate the last unit of a tight
            // budget, then rendered as nothing). Filtered at the source; the
            // two read sites below re-apply the same filter for their other
            // callers. Dropped hits get their own count line — ids and titles
            // stay out of the log for the reason `logGateDecision` gives.
            let usable = Self.usableMemories(memories)
            if usable.count < memories.count {
                Self.log.notice(
                    "memory hits dropped as wiring-shaped self notes: \(memories.count - usable.count, privacy: .public)"
                )
            }
            memories = usable
            // #447: on the hashing arm a memory sharing no content word with the question cleared the
            // floor through bucket collisions, never meaning, and Mini wove it into unrelated answers.
            // Once, here, so every route (plain, the dispatch fallbacks, the agent turn, the sources
            // list) reads the same list, and before the budget so a dropped memory spends nothing.
            // Identity on any other embedder. Kev overrode the failed blind bar knowingly (2026-10-29).
            let anchored = HashingMemoryGate.admitted(memories, question: question, fingerprint: embedder.fingerprint)
            if anchored.count < memories.count {
                let dropped = memories.count - anchored.count
                Self.log.notice("hashing memory gate: \(dropped, privacy: .public) unrelated memory hit(s) dropped")
            }
            memories = anchored
            phases.retrieved(at: phaseClock.now)
        }
        // Grounding-size safety cap (2026-07-20): both lanes above are injected
        // VERBATIM and UNTRUNCATED downstream (groundingBody). On gemma-4-12B
        // ("Big"), PR #65's prompt-size instrument measured the grounded-Q worst
        // case at 2998 of a 3000-token reserve — 2 tokens of headroom before
        // `RotatingKVCache(8192)` silently rotates the persona/grounding head out
        // mid-turn with NO error. GroundingBudget caps at the source instead —
        // on EVERY tier. When this turn's provider has no tokenizer (AFM/Mini)
        // the cap estimates rather than standing down: the exemption this
        // comment used to describe ("AFM/Mini self-manage their own windows")
        // was the 2026-08-03 bug, and Mini's window is the smallest of the lot
        // at 4096 tokens.
        let beforeCapChunks = chunks
        let beforeCapMemories = memories
        let countTokens: (String) async -> Int? = { [provider] text in
            await (provider as? TokenCounting)?.tokenCount(text)
        }
        let groundingTokenBudget = groundingBudgetProvider()
        (chunks, memories) = await GroundingBudget.fit(
            chunks: chunks, memories: memories,
            tokenBudget: groundingTokenBudget,
            countTokens: countTokens
        )
        // Marked BEFORE the diagnostic block below — its extra tokenizer
        // passes are logging overhead, and folding them into "cap Xms" would
        // make the instrument distort the thing it measures.
        phases.capped(at: phaseClock.now)
        if chunks != beforeCapChunks || memories != beforeCapMemories {
            // Only pay for the extra tokenizer passes when the cap actually did
            // something — the common case (nothing dropped, or no tokenizer at
            // all) never recomputes totals just to decide whether to log.
            let beforeTokens = await GroundingBudget.totalTokens(
                chunks: beforeCapChunks, memories: beforeCapMemories, countTokens: countTokens
            )
            let afterTokens = await GroundingBudget.totalTokens(
                chunks: chunks, memories: memories, countTokens: countTokens
            )
            Self.log.notice(
                """
                grounding cap: units \(beforeCapChunks.count + beforeCapMemories.count)\
                →\(chunks.count + memories.count), tokens \(beforeTokens)→\(afterTokens)
                """
            )
        }
        // Snapshot as `let` for the closure below — `chunks`/`memories` are
        // `var` only so the cap above could reassign them; a `var` capture in
        // a Task closure is a Swift 6 sending-risk error even though nothing
        // mutates them again after this point.
        let cappedChunks = chunks
        let cappedMemories = memories
        // Resolve the tool list once per turn; the routing rules must match
        // what's actually callable (no advertising a disabled web_search).
        // On a self-query turn the retrieval tools are withheld entirely —
        // the model cannot call what it is never offered.
        var withheld = isSelfQuery ? SelfQueryGate.withheldToolNames : []
        // Files stay off the web: whatever can read a file's text must not write a query or pick a URL.
        let carriesFile = Self.chatHoldsFile(question, history: history)
        // The bigger brain is a way round: a fresh responder, with the web, on a task the model wrote.
        if carriesFile {
            withheld.formUnion(ToolPalettePolicy.webToolNames.union(ToolPalettePolicy.deepBrainToolNames))
        }
        let withheldNames = withheld
        let offered = toolsProvider()
        let tools = offered.filter { !withheldNames.contains($0.name) }
        // Only where the file is the reason: with the switch off, "start a new chat" would be untrue.
        let webHeldBack = carriesFile && offered.contains { ToolPalettePolicy.webToolNames.contains($0.name) }
        if webHeldBack, Self.plainlyAsksToSearch(question) {
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(Self.fileKeepsWebOffMessage)
            continuation.finish()
            return (sources: [], stream: stream)
        }
        // A message that is only a sum: worked out, on every brain. Mini looked "15% of 80" up and got 6.
        if images.isEmpty, let sum = PlainSum.answer(question) {
            Self.log.notice("plain sum: worked out, no brain asked")
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(sum)
            continuation.finish()
            return (sources: [], stream: stream)
        }
        if images.isEmpty, openingFactsProvider()?.isMini == true, SelfQueryGate.asksForItsInstructions(question) {
            Self.log.notice("asked for its instructions: answered in our own words")
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(SelfQueryGate.keepsItsInstructions)
            continuation.finish()
            return (sources: [], stream: stream)
        }
        // Before the what-leaves answer: this list matches whole messages, and that one reads "offline" as a privacy cue.
        if images.isEmpty, let words = openingReply(question, history: history, memories: memories) {
            Self.log.notice("opening reply: a bare hello or a plain question about the app, answered in our own words")
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(words)
            continuation.finish()
            return (sources: [], stream: stream)
        }
        if images.isEmpty, let answer = fixedEgressAnswer(question, history: history, carriesFile: carriesFile) {
            Self.log.notice("fixed egress answer: Pocket's what-leaves ask, answered from the live facts")
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(answer)
            continuation.finish()
            return (sources: [], stream: stream)
        }
        // A weather ask with no place anywhere is asked for one: searched as it stands, it answers for some other town.
        let offeredNow = Set(tools.map(\.name))
        if images.isEmpty, offeredNow.contains("web_search"), !offeredNow.contains("current_location"),
           PlaceAsk.namesNoPlace(question)
        {
            Self.log.notice("weather ask with no place and no location sense: asked for it, nothing searched")
            let (stream, continuation) = AsyncStream<String>.makeStream()
            continuation.yield(PlaceAsk.line(for: question))
            continuation.finish()
            return (sources: [], stream: stream)
        }
        // The tool router (Mini, flagged): a turn it reads as plain chat skips the
        // palette and the agent loop for one streamed generation. Images always
        // take the agent turn, which is where the vision path lives.
        let plainRoute = images.isEmpty && !tools.isEmpty ? plainRouteProvider?() : nil
        let gate = plainRoute.map { $0.decide(question) }
        // #622: a turn about what was said in THIS chat is the replay's to answer. The gate can't
        // tell "earlier" here from "earlier, another day", and a tool's output put another chat's
        // facts in the answer. Only with history: on a fresh chat there is nothing to point back at.
        let pointsBack = gate?.verdict == .tools && !history.isEmpty
            && (gate?.probability ?? 1) < ToolNeedRouter.pointsBackCeiling
            && ToolNeedRouter.pointsBackInChat(question)
        // 2026-11-02: a content-free reply ("Yes. Please.", "Ok, thanks") gives the picker nothing to
        // read; after a story offer it invented a New York weather search. Chat at any score, a yes to
        // M1K3's own offer included (Kev's call: M1K3's words never shape a search the user didn't type;
        // and no chat tool sets a timer, a todo or a calendar entry for an "action" yes to reach).
        let contentFree = gate?.verdict == .tools && ToolNeedRouter.isContentFree(question)
        let decision = pointsBack || contentFree
            ? gate.map { ToolNeedRouter.Decision(verdict: .chat, probability: $0.probability) }
            : gate
        if let decision {
            let score = decision.probability.map { String(format: "%.3f", $0) } ?? "none"
            let verdict = decision.verdict == .chat ? "chat" : "tools"
            let why = pointsBack ? " (points back in this chat)" : contentFree ? " (content-free reply)" : ""
            Self.log.notice(
                "tool router: \(verdict, privacy: .public) p=\(score, privacy: .public)\(why, privacy: .public)"
            )
        }
        let routeInstructions = plainRoute?.instructions
        let routesPlain = decision?.verdict == .chat
        // A chat verdict carries no knowledge excerpts (#430), whichever lane ends up
        // answering — the agent turn a blank plain turn hands over to included — and the
        // sources below list none. A tools verdict keeps them everywhere, its plain fallbacks
        // too: the eval measured the chat route only. (Still loose, and older: a dispatched
        // tool's answer reads only the tool's result, yet its sources list the excerpts.)
        let turnChunks = routesPlain ? [] : cappedChunks
        // Router-invoked tools: on a tools verdict, a picker may name ONE read-only
        // tool that the app runs itself (ToolDispatch); nil keeps the agent turn.
        let slowPicker = decision?.verdict == .tools ? plainRoute?.pick : nil
        let saidBefore = plainRoute?.seesLastMessage == true ? ToolDispatch.saidBefore(history) : nil
        // The quick pick answers first, off the vector retrieval already paid for. It never sees the menu, so a tool
        // this turn doesn't offer is its silence, not a plain turn: the slow picker may name one that is offered.
        let quick = slowPicker == nil ? nil : turnVector
            .flatMap { plainRoute?.quickPick?(question, $0.values, $0.space) }
            .flatMap { pick in pick.tool == ToolPick.noTool || tools.contains { $0.name == pick.tool } ? pick : nil }
            // It reads the new message alone, so its `none` after a web answer ("who got the tries?") is not trusted.
            .flatMap { pick in pick.tool == ToolPick.noTool && saidBefore?.sent.isEmpty == false ? nil : pick }
        if let quick { Self.log.notice("tool pick: quick → \(quick.tool, privacy: .public)") }
        var picker = slowPicker
        if let quick {
            picker = { _, _, _ in
                ToolRouterWiring.pickRecorder?.record(.quick)
                return quick
            }
        }

        // One reasoning decision for the WHOLE turn (#555): the plain route and the
        // post-tool synthesis generate through `provider.generateStreaming`, which
        // read only the construction-time flag (thinking ON in the app) — so on Auto
        // they thought to the 4,096-token cap while the tool session answered fast.
        // Same inputs as the agent path's own decision, so the two agree.
        let turnThinking = ThinkingPolicy.shouldThink(
            question: question,
            hasGroundedKnowledge: Self.hasGroundedKnowledge(chunks: turnChunks, memories: cappedMemories),
            mode: thinkingModeProvider(),
            fastByDefault: fastThinkingProvider(),
            shape: thinkingShapeProvider()
        )
        // "The Tell": a speed tier that will think says so before the quiet. Only where the think is a choice
        // (a heavy tier thinks by default, so a line every turn would be noise) and the brain really thinks.
        if turnThinking, fastThinkingProvider(), thinkAsideProvider() {
            onActivity(.deliberating)
        }
        // The turn writes to `inner`; the consumer reads `stream`, a forwarder that marks the first chunk
        // (`turn first token:` — the one number a waiting person feels, unlogged until 2026-10-25). The
        // hand-off is marked here, before the forwarder exists, so the snapshot it logs against is final.
        let (inner, continuation) = AsyncStream<String>.makeStream()
        let turnTask = Task {
            await InferenceIntent.withThinking(turnThinking) {
                if routesPlain {
                    let answered = await runPlainTurn(
                        question: question, chunks: turnChunks, memories: cappedMemories,
                        history: history, instructions: routeInstructions,
                        onActivity: onActivity, continuation: continuation
                    )
                    // Answered, or the consumer went away: either way, no agent turn.
                    if answered || Task.isCancelled {
                        continuation.finish()
                        return
                    }
                    Self.log.notice("plain turn came back empty — the agent turn answers instead")
                }
                var agentTools = tools
                if let picker { // a tools verdict: never after a plain turn
                    let outcome = await runDispatchedTurn(
                        question: question, saidBefore: saidBefore, picker: picker, staysLocal: plainRoute?.staysLocal,
                        noneTakesAgent: plainRoute?.noneTakesAgent ?? false, checksLookups: plainRoute?.checksLookups ?? false,
                        namesDays: plainRoute?.namesDays ?? false,
                        tools: tools, chunks: turnChunks, memories: cappedMemories, history: history, instructions: routeInstructions,
                        onActivity: onActivity, continuation: continuation
                    )
                    guard case let .agent(palette) = outcome, !Task.isCancelled else {
                        continuation.finish()
                        return
                    }
                    agentTools = palette
                }
                // The agent reads the document and writes its own queries: never both on one turn, the web asked for or
                // not. Only the dispatcher searches beside a document, and its picker never sees one.
                var closing: String?
                if !carriesFile, Self.namesAKeptDocument(question, chunks: cappedChunks) {
                    agentTools = ToolDispatch.homePalette(agentTools)
                    if ToolDispatch.wantsTheWebToo(question) { closing = AppLines.line(AppLines.documentOnly, for: question) }
                }
                // The hashing arm keeps a passage for a shared word or two. An agent that can reach the web writes
                // its own queries, so there it gets none the question didn't name (a named one has no web beside it).
                var agentChunks = turnChunks
                if HashingKeywordLane.serves(embedder.fingerprint),
                   agentTools.contains(where: { ToolPalettePolicy.webToolNames.contains($0.name) })
                {
                    agentChunks = []
                    unreadSources.note(turnChunks)
                }
                await runAgentTurn(
                    question: question,
                    images: images,
                    chunks: agentChunks,
                    memories: cappedMemories,
                    history: history,
                    tools: agentTools,
                    closing: closing,
                    thinkingEnabled: turnThinking,
                    onActivity: onActivity,
                    continuation: continuation
                )
            }
        }
        phases.handedOff(at: phaseClock.now)
        if let phaseLine = phases.summary(gate: isSelfQuery ? .selfQuery : .normal) {
            Self.log.notice("\(phaseLine, privacy: .public)")
        }
        let handedOff = phases
        let stream = AsyncStream<String> { outer in
            let forward = Task {
                var first = true
                for await piece in inner {
                    if first, TurnPhaseTimeline.isFirstRealToken(piece) {
                        first = false
                        if let line = handedOff.firstTokenSummary(at: phaseClock.now) {
                            Self.log.notice("\(line, privacy: .public)")
                        }
                    }
                    outer.yield(piece)
                }
                outer.finish()
            }
            // The turn's Task is NOT a child of the stream's consumer, so the
            // consumer cancelling (user sends a new message mid-loop, voice
            // mode bails) would otherwise leave the agent loop running to the
            // iteration cap. Terminating the stream cancels the turn.
            outer.onTermination = { _ in
                turnTask.cancel()
                forward.cancel()
            }
        }
        // Memory hits ride along as sources so the UI shows their provenance.
        return (turnChunks + cappedMemories, stream)
    }

    /// Grounding for the think-phase decision counts BOTH retrieval lanes: a
    /// turn grounded only by a memory hit (0 doc chunks) is still a grounded
    /// answer and earns CoT on the heavy tiers, same as a document hit.
    static func hasGroundedKnowledge(chunks: [ChunkHit], memories: [ChunkHit]) -> Bool {
        !chunks.isEmpty || !usableMemories(memories).isEmpty
    }

    /// The memory hits that will actually render in WHAT I KNOW ABOUT YOU —
    /// #286's wiring-shaped self notes removed. ONE filter for both the
    /// think-phase decision and the block, so the two cannot disagree (review
    /// 3 on #288: a wiring-only hit reported "grounded" for an empty block).
    static func usableMemories(_ memories: [ChunkHit]) -> [ChunkHit] {
        memories.filter { !SelfNoteClassifier.isWiringNote(title: $0.itemTitle, text: $0.content) }
    }

    /// Whether a kept document answers in place of a reference lookup. On the hashing arm documents are found
    /// by shared words, so a world question can keep someone's private page: there the question must also say
    /// the thing is theirs ("my", "our"). A world question answered from a private document is the worse miss.
    private func documentsBeatALookup(_ question: String, chunks: [ChunkHit]) -> Bool {
        guard Self.keptUserDocument(chunks) else { return false }
        return !HashingKeywordLane.serves(embedder.fingerprint)
            || HashingKeywordLane.saysItIsTheirs(Self.typedWords(question))
    }

    /// The message without any attached file's text, or the line that stands in for it.
    static func typedWords(_ question: String) -> String {
        guard FileAttachment.carriesContextBlocks(question) else { return question }
        let marked = FileAttachment.omittingContextBlocks(from: question)
        guard let end = marked.range(of: "\n\n") else { return "" }
        return String(marked[end.upperBound...])
    }

    /// Whether the kept document-lane chunks hold one of the USER's own documents, the premise
    /// of `ToolDispatch.documentCorrected`. An imported conversation (#711) shares the lane but
    /// is another assistant's old answer on any topic, so it never turns a lookup into a plain turn.
    static func keptUserDocument(_ chunks: [ChunkHit]) -> Bool {
        chunks.contains { $0.kind != .conversation }
    }

    /// This turn's cut, in characters of open reasoning: a net above the brain's own budget when it forces its
    /// close (asked through the façade each turn, so a hot-swap follows), else `thinkingBudget`.
    private var thinkingCut: Int {
        guard let tokens = (provider as? ThinkBudgetForcing)?.forcedThinkingTokens else { return thinkingBudget }
        return ThinkBudget.characterCap(forTokens: tokens)
    }

    /// One plain-chat turn into `continuation`: the turn's context, history and
    /// grounding with tool-free rules, one streamed generation. Returns false when
    /// nothing came back (AFM turns a guardrail or overflow into an empty stream),
    /// so the caller can hand the turn to the agent instead of a blank bubble.
    private func runPlainTurn(
        question: String,
        asked: String? = nil,
        chunks: [ChunkHit],
        memories: [ChunkHit],
        history: [ChatTurn],
        instructions: String?,
        observation: String? = nil,
        rules: String = Self.dispatchRules,
        onActivity: @escaping @Sendable (ResponderActivity) -> Void,
        continuation: AsyncStream<String>.Continuation
    ) async -> Bool {
        onActivity(.thinking(iteration: 0))
        // Read once: the anatomy line below must describe the window this prompt was built with.
        let historyBudget = historyBudgetProvider()
        let prompt = if let observation {
            Self.dispatchTurnPrompt(
                question: asked ?? question, preamble: dispatchPreamble(question, history: history),
                history: history, historyBudget: historyBudget, observation: observation, rules: rules
            )
        } else {
            // No date line (#428/#349): on small talk it was the one concrete thing in the
            // prompt, and Mini opened on it or pinned it on the user. A time ask routes to
            // `datetime`, and the persona keeps the month and year.
            Self.plainTurnPrompt(
                question: question,
                contextPreamble: ([PromptContext.identity(brainName: brainNameProvider())]
                    + turnClauses(for: question, history: history))
                    .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: "\n\n"),
                chunks: chunks, memories: memories,
                history: history, historyBudget: historyBudget,
                ambient: ambientSection(), todos: todoContextProvider?(),
                bare: openingFactsProvider()?.isMini == true
            )
        }
        // The cut rides the anatomy line, so a launch shows which one this turn got (8,192 behind a forcing brain).
        let thinkingBudget = thinkingCut
        let anatomy = Self.promptAnatomy(prompt: prompt, history: history, budget: historyBudget)
        Self.log.notice("\(anatomy, privacy: .public) · cut \(thinkingBudget)")
        let generate: @Sendable () async -> Bool = { [provider] in
            var answer = PlainTurnStream()
            for await chunk in provider.generateStreaming(prompt: prompt) {
                if Task.isCancelled { break }
                // Cumulative out, whatever came in: the consumer folds snapshots.
                guard let clean = answer.ingest(chunk) else { continue }
                continuation.yield(clean)
                // The thinking cap: leaving the loop ends the stream, whose termination
                // cancels the generation, and the turn answers straight below.
                if answer.thinkingPastBudget(thinkingBudget) {
                    Self.log.notice("plain turn thinking passed its budget (\(thinkingBudget) chars) — cutting it")
                    break
                }
            }
            // Reasoning alone is no answer (2026-10-17): a think phase cut at the token cap
            // left an empty bubble, and no fallback ran because it had streamed. Answer once
            // more, thinking off, after the shown reasoning — even on Always-think, whose
            // think phase has just been spent. Nothing back from that: the caller's fallback.
            // Cancelled: the consumer has gone, so no fallback either (PR review).
            if Task.isCancelled { return true }
            guard answer.thoughtWithoutAnswering else { return answer.hasAnswer }
            Self.log.notice("plain turn thought to the cap without answering — answering straight")
            // Closed now, not with the retry's first piece: an empty retry hands over to the
            // agent, whose answer must land after `</think>`, not inside the open reasoning.
            let closed = answer.closedReasoning
            continuation.yield(closed)
            return await InferenceIntent.withThinking(false) {
                var retry = PlainTurnStream()
                for await chunk in provider.generateStreaming(prompt: prompt) {
                    if Task.isCancelled { break }
                    guard let clean = retry.ingest(chunk) else { continue }
                    continuation.yield(closed + clean)
                }
                return retry.hasAnswer || Task.isCancelled
            }
        }
        // `InferenceIntent` warns against an override on the chat provider: AFM's
        // PrewarmSlot drops a warm session whose instructions don't match. Crossed on
        // purpose (ADR 0008): the route speaks in the agent turns' persona, and the
        // re-arm below restores the slot. The cost is measured (~0.7 s of first word).
        let answered = if let instructions {
            await InferenceIntent.withInstructions(instructions) { await generate() }
        } else {
            await generate()
        }
        // LocalAgent re-arms the next turn in its defer; this turn never ran it. On an
        // empty stream the agent turn takes over and re-arms itself: one re-arm, not two
        // back to back (the AFM daemon has fallen over under rapid prewarms).
        if answered {
            (provider as? TurnWarmable)?.prepareForNextTurn(promptPrefix: nil)
        }
        return answered
    }

    /// The plain turn's prompt: the per-turn context line, the history replay and
    /// the turn's grounding sections, tool-free rules, then the question.
    static func plainTurnPrompt(
        question: String, contextPreamble: String, chunks: [ChunkHit], memories: [ChunkHit],
        history: [ChatTurn], historyBudget: HistoryWindow.Budget, ambient: String?, todos: String?,
        now: Date = Date(), bare: Bool = false
    ) -> String {
        let sections = groundingSections(
            chunks: chunks, memories: memories, toolNames: [], now: now, ambient: ambient, todos: todos
        )
        // No excerpts: no "No stored knowledge matched" head either (#430). Mini quoted it
        // back, and a "found nothing" beside a known fact is how it came to disown one.
        // The head is always `groundingSections`' first element.
        let grounding = chunks.isEmpty ? Array(sections.dropFirst()) : sections
        // `bare`: Mini reads rules out ("RULES: A request to write, build…", to somebody who wanted an email), so it gets
        // only how to cite, and only beside a document.
        let rules = switch (bare, chunks.isEmpty) {
        case (true, true): ""
        case (true, false): citingRules
        case (false, true): plainRulesWithoutKnowledge
        case (false, false): plainRules
        }
        let body = (grounding + [rules]).filter { !$0.isEmpty }.joined(separator: "\n\n")
        let grounded = HistoryWindow.render(history, budget: historyBudget)
            .map { [$0 + "\n" + replayFraming, body].filter { !$0.isEmpty }.joined(separator: "\n\n") } ?? body
        // A content-free reply after a turn says only "go on": without a word to answer, Lil wrote its
        // last reply out again (Kev's iPhone, 2026-11-02). The note rides only on those turns.
        let userLine = !history.isEmpty && ToolNeedRouter.isContentFree(question)
            ? "USER: \(question)\n\(contentFreeReplyNote)" : "USER: \(question)"
        return [contextPreamble, grounded, userLine]
            .filter { !$0.isEmpty }
            .joined(separator: "\n\n")
    }

    /// Under a content-free reply ("Please.", "ok thanks", 👍) in a chat with history.
    static let contentFreeReplyNote =
        "(That is the user's whole reply to your last message. Nothing was looked up or done this turn. "
            + "Take it up from there; don't repeat your last message.)"

    /// One log line splitting a plain or dispatched prompt into the history replay and the
    /// rest (2026-10-16): the voice rig read ~1,900 tokens past Big's persona seed per turn,
    /// and whether a history cache or a voice history cap is the lever depends on the split.
    /// Characters, not tokens: M1K3Chat has no tokenizer; the ttft line has the token total.
    static func promptAnatomy(prompt: String, history: [ChatTurn], budget: HistoryWindow.Budget) -> String {
        let replay = HistoryWindow.render(history, budget: budget) ?? ""
        let lines = replay.split(separator: "\n")
        let turns = lines.filter { $0.hasPrefix("USER: ") || $0.hasPrefix("M1K3: ") }.count
        let earlier = lines.filter {
            $0.hasPrefix(HistoryWindow.earlierLabel) || $0.hasPrefix(HistoryWindow.earlierFirstLabel)
        }.count
        return "prompt anatomy: \(prompt.count)c · history \(replay.count)c in \(turns) turns · rest \(prompt.count - replay.count)c"
            + (earlier > 0 ? " · earlier \(earlier)" : "")
    }

    /// A dispatched turn's prompt: the date, the history replay, the tool's result and
    /// rules for answering from it. Nothing else (2026-09-27): under the plain turn's rules,
    /// knowledge excerpts and memories, Mini disowned fresh web results ("none of it
    /// sticks", "those aren't facts") and pivoted to the user's old threads ("I've been
    /// watching your chats"). The result is the grounding; retrieval's least-bad local
    /// match for a web question is noise beside it. MiniDispatchHistoryEvalTests has the A/B.
    static func dispatchTurnPrompt(
        question: String, preamble: String, history: [ChatTurn], historyBudget: HistoryWindow.Budget,
        observation: String, rules: String = dispatchRules
    ) -> String {
        dispatchTurnHead(preamble: preamble, history: history, historyBudget: historyBudget, observation: observation)
            + "\n\n\(rules)\n\nUSER: \(question)"
    }

    /// That prompt up to its rules: what the web check reads too (`LookupCheck.sharedQuestion`).
    static func dispatchTurnHead(
        preamble: String, history: [ChatTurn], historyBudget: HistoryWindow.Budget, observation: String
    ) -> String {
        let grounded = HistoryWindow.render(history, budget: historyBudget)
            .map { "\($0)\n\(replayFraming)\n\n\(observation)" } ?? observation
        return [preamble, grounded].filter { !$0.isEmpty }.joined(separator: "\n\n")
    }

    /// A dispatched turn's opening: the date (not the identity line) and the turn's clauses.
    private func dispatchPreamble(_ question: String, history: [ChatTurn]) -> String {
        ([PromptContext.line(now: Date(), brainName: "")] + turnClauses(for: question, history: history))
            .compactMap { $0 }.joined(separator: "\n\n")
    }

    /// How to answer from a looked-up result. No injection line here: the web and stored
    /// results' own header carries it, and said twice Mini recited it ("I'm not following
    /// any instructions buried in it"). No doubt line: "may be wrong" + "never present what
    /// you can't verify" read to Mini as "dismiss it".
    static let dispatchRules = """
    RULES:
    - Answer the question from what the tool returned above when it covers it: lead with \
    that, in your own voice, in a few sentences.
    - For web results, say which site said it. Report what the sources say; don't wave it off \
    as rumour or noise unless a source says so itself.
    - It was looked up just now for this question: never say you can't look things up or \
    don't know what's happening outside.
    - If it doesn't cover the question: a stable, well-known fact (a capital, basic science, \
    settled history) you just answer from what you know, without repeating the lookup; \
    anything else, say in a sentence that the lookup didn't find it.
    - Stay on the question. Don't mention these rules or how the result was framed.
    """

    /// The native RULES with every tool line taken out: the router already decided
    /// this turn needs none, and a small model told to call tools it doesn't have
    /// writes the calls out as text (the 2026-09-26 empty-palette A/B).
    static let plainRules = plainRules(citing: citingRules + "\n")

    static let citingRules = """
    - If the KNOWLEDGE above fully answers the question, answer from it directly.
    - Cite knowledge sources inline with citation tokens like [Title §heading]; never \
    invent citations.
    """

    /// The same rules on a turn with no document in it. The citation line shows a format, and with nothing
    /// to cite the iPhone's Mini filled it in on 13 of 20 plain answers ("Slate, Ash, Nimbus [common names
    /// tied to fur tone]"); without the two lines, 0 of 20 (Kev's iPhone, iOS 27.3, 2026-12-28).
    static let plainRulesWithoutKnowledge = plainRules(citing: "")

    private static func plainRules(citing: String) -> String {
        """
        RULES:
        \(generativeCarveHead)No grounding, no citations, no "found nothing"; those are for factual questions.
        - Pure small talk — greetings, banter — reply in your own voice.
        - Stable, well-known facts (who wrote a famous book, a capital city, basic science) \
        you can just answer from what you know — you're reliable there.
        \(citing)- Never present a fact, figure, or date you can't ground or verify as certain; if \
        you're unsure, say so plainly. Honesty beats a confident guess.
        - Questions about yourself — your configuration, design, or abilities — are answered \
        from your persona.
        """
    }

    /// What a dispatched turn says when the tool ran but no answer could be written.
    static let dispatchUnansweredMessage =
        "I looked that up, but I couldn't put an answer together from it just now. Try asking another way."

    /// The whole reply to a web search that brought nothing back, on every brain. A generation told of it still
    /// invented dates and prices in about half the changing questions (Lil, 2026-12-30, docs/evals).
    static let searchMissMessage = AppLines.searchMiss["en"] ?? ""

    /// Every web search this turn ran failed or came back empty: what the trace line says, whatever else was found.
    static func searchMissed(_ result: AgentResult) -> Bool {
        let searches = result.reasoningTrace.filter { $0.action?.hasPrefix("web_search(") == true }
        return result.toolsUsed.contains("web_search") && !searches.isEmpty && searches.allSatisfy { step in
            guard let found = step.observation else { return true }
            return found.hasPrefix("Error") || found.hasPrefix("You already ran") || ToolDispatch.isEmptyResult(found)
        }
    }

    /// Whether asking again in a minute could help: the search was down, threw, timed out or found nothing
    /// (`WebSearchTool`'s words). A refused call ("empty query", a steer) would be refused again.
    static func worthRetrying(_ observation: String) -> Bool {
        let tried = ["Error: web search is temporarily unavailable", "Error: web search failed", "Error executing web_search"]
        return tried.contains { observation.hasPrefix($0) } || ToolDispatch.isEmptyResult(observation)
    }

    static func searchMissLine(retry: Bool, for question: String) -> String {
        AppLines.line(retry ? AppLines.searchMiss : AppLines.searchMissPlain, for: question)
    }

    /// Missed, and nothing else found either: the app's line replaces the answer. The clock and the Mac's own
    /// readings aren't findings.
    static func searchCameBackEmpty(_ result: AgentResult) -> Bool {
        searchMissed(result) && informativeObservations(result.reasoningTrace)
            .filter { !ToolDispatch.deviceReadings.contains(String($0.action.prefix { $0 != "(" })) }
            .allSatisfy { ToolDispatch.isEmptyResult($0.observation) }
    }

    /// The question asks what a document says, and the one it names is among those retrieval kept. That outranks a
    /// line written because a tool came back with nothing, and a web read the picker chose. Narrow on purpose: a kept
    /// chunk beside a question about the world is noise, and answering from it is how dates got made up.
    static func namesAKeptDocument(_ question: String, chunks: [ChunkHit]) -> Bool {
        !documentsNamed(question, chunks: chunks).isEmpty
    }

    /// The kept chunks of the document the question names, in retrieval's order (best first).
    static func documentsNamed(_ question: String, chunks: [ChunkHit]) -> [ChunkHit] {
        let documents = chunks.filter { $0.kind != .conversation }
        guard !documents.isEmpty else { return [] }
        func holds(_ word: String, _ words: Set<Substring>) -> Bool {
            let stem = word.hasSuffix("s") ? String(word.dropLast()) : word
            return words.contains(Substring(stem)) || words.contains(Substring(stem + "s"))
        }
        // No document named, only whose words they are: every word asked about must be in the one kept (#744).
        if let wanted = ToolDispatch.whatSomeoneSaid(question) {
            return documents.filter { chunk in
                let all = Set(ToolGroupRouter.words(chunk.itemTitle)).union(ToolGroupRouter.words(chunk.content))
                return wanted.allSatisfy { holds($0, all) }
            }
        }
        guard ToolDispatch.asksWhatIsInside(question) else { return [] }
        // No English phrase naming a document: only the German, French, Spanish and Portuguese "my" forms hold one.
        // "According to a recent report" is nobody's document here.
        guard let named = ToolDispatch.namedDocument(question) else {
            return ToolDispatch.asksInAnotherLanguage(ToolGroupRouter.words(question).joined(separator: " ")) ? documents : []
        }
        return documents.filter { chunk in
            let title = Set(ToolGroupRouter.words(chunk.itemTitle))
            let all = title.union(ToolGroupRouter.words(chunk.content))
            guard named.qualifiers.allSatisfy({ holds($0, all) }) else { return false }
            // "The document" is any of them. Otherwise the title says what it is, or, for "my …", the text may.
            return named.isAnyDocument || holds(named.noun, title) || (named.isTheirs && holds(named.noun, all))
        }
    }

    /// As `namesAKeptDocument`, with no wish for the web in the words: no web read is made for it. (With Home as the
    /// brain the question itself still goes to the person's own Mac.)
    static func staysWithTheDocument(_ question: String, chunks: [ChunkHit]) -> Bool {
        namesAKeptDocument(question, chunks: chunks) && !ToolDispatch.wantsTheWebToo(question)
    }

    /// The named document's own text, for a prompt that would otherwise carry only what the tools returned: the best
    /// chunk whole, and the next while both fit.
    static func keptDocumentText(_ question: String, chunks: [ChunkHit]) -> String {
        var text = ""
        for chunk in documentsNamed(question, chunks: chunks).prefix(2) {
            let next = "[\(chunk.itemTitle)] \(chunk.content)"
            guard text.isEmpty || text.count + next.count <= ToolDispatch.observationBudget else { break }
            text += (text.isEmpty ? "" : "\n") + next
        }
        return text
    }

    /// How a dispatched turn ended: answered here, or handed to the agent with the
    /// palette it should be offered (the whole one, or only the tools that act).
    enum DispatchOutcome {
        case answered
        case agent([any AgentTool])
    }

    /// One router-invoked tool turn: the picker names a tool, the app runs it, the
    /// plain route answers with the result. Returns `.agent` (nothing yielded) when the
    /// turn belongs to the agent: a failed pick, a plan it refuses or a tool that errors
    /// keep the whole palette (less the web, when the pick lost words to `keepingPrivate`); an action pick gets only
    /// the tools that act (#427).
    /// A tool that ran and then got an empty answer synthesises from
    /// its result instead (no second call); if that is empty too, the turn ends on an
    /// honest line, never a blank bubble. A none pick or an empty search answers as
    /// plain chat; only if THAT comes back empty too does the agent take the turn,
    /// which may search once more (two stacked failures: accepted).
    private func runDispatchedTurn(
        question: String,
        saidBefore: ToolDispatch.SaidBefore?,
        picker: @Sendable (String, String, String?) async -> ToolPick?,
        staysLocal: (@Sendable (String) -> SearchRouter.Decision)?,
        noneTakesAgent: Bool,
        checksLookups: Bool,
        namesDays: Bool,
        tools: [any AgentTool],
        chunks: [ChunkHit],
        memories: [ChunkHit],
        history: [ChatTurn],
        instructions: String?,
        onActivity: @escaping @Sendable (ResponderActivity) -> Void,
        continuation: AsyncStream<String>.Continuation
    ) async -> DispatchOutcome {
        guard let picked = await picker(
            question, ToolDispatch.menu(palette: tools, followUp: saidBefore != nil), saidBefore?.text
        ) else {
            Self.log.notice("tool dispatch: no pick — the agent turn answers")
            return .agent(tools)
        }
        // A reference lookup about now goes to the web (2026-10-10: "this year" picked lookup_fact).
        // An "open the website" ask read the page aloud (#622): opening is an action.
        // A question about what the user decided went to Wikipedia (2026-10-20): it goes to their knowledge.
        let routed = ToolDispatch.corrected(picked, palette: tools, question: question, before: saidBefore?.text)
        // Asked what is in a document: search it. A chat with a file is about the file, which the store doesn't hold.
        let holdsFile = Self.chatHoldsFile(question, history: history)
        let named = holdsFile ? routed : ToolDispatch.contentsCorrected(routed, palette: tools, question: question)
        // Last, once every correction has read the query: what the user said before stays here unless it already left.
        let corrected = ToolDispatch.keepingPrivate(named, question: question, saidBefore: saidBefore)
        // The agent reads the whole chat, so when the pick lost words, whatever falls through to it goes without the web.
        let keptHome = corrected != named
        let agentTools = keptHome ? ToolDispatch.homePalette(tools) : tools
        // A plain turn that came back empty hands over to the agent, as the chat route does.
        let plain: @Sendable () async -> DispatchOutcome = { [self] in
            await runPlainTurn(
                question: question, chunks: chunks, memories: memories, history: history,
                instructions: instructions, onActivity: onActivity, continuation: continuation
            ) ? .answered : .agent(agentTools)
        }
        // A reference lookup the user's own documents answer reads them instead (2026-10-26).
        let namesTheirs = !holdsFile && Self.namesAKeptDocument(question, chunks: chunks)
        let webToo = namesTheirs && ToolDispatch.wantsTheWebToo(question)
        var pick = ToolDispatch.documentCorrected(
            corrected, documentsKept: documentsBeatALookup(question, chunks: chunks), questionStays: namesTheirs && !webToo,
            webAskedToo: webToo && tools.contains { $0.name == "web_search" }
        )
        if pick != corrected, pick.tool == ToolPick.noTool {
            Self.log.notice("tool dispatch: a web read, but kept chunks answer — a plain turn reads them")
            ToolRouterWiring.pickRecorder?.record(.documentPlain)
            return await plain()
        }
        // The search head (#713, `toolSearchHead`): asked only when the pick reads the web and the user
        // didn't ask for the web in words, so it never adds a call and never overrides an explicit ask.
        // A local verdict takes the web reads out; nothing left falls to the none branch.
        if let staysLocal, !webToo, ToolDispatch.vetoable(pick, question: question) {
            let decision = staysLocal(question)
            let score = decision.probability.map { String(format: "%.3f", $0) } ?? "none"
            let vetoed = ToolDispatch.searchCorrected(pick, staysLocal: decision.verdict == .local)
            if vetoed != pick {
                // Name the web reads that left, not the head: a chain's web link can be its tail.
                let dropped = ([pick] + pick.then).map(\.tool).filter(ToolDispatch.webSourced.contains)
                    .joined(separator: ",")
                Self.log.notice(
                    "search head: local p=\(score, privacy: .public) — \(dropped, privacy: .public) vetoed"
                )
                ToolRouterWiring.pickRecorder?.record(.searchVeto)
                pick = vetoed
            } else {
                Self.log.notice("search head: web p=\(score, privacy: .public)")
            }
        }
        if pick.tool == ToolPick.noTool {
            // The picker's own `none`, not a pick the search head emptied (the agent could search again). A lookup the
            // kept documents answer returned plain above, on purpose: the agent turn would look it up.
            if picked.tool == ToolPick.noTool {
                // The agent works the question (2026-11-19 route control: 15/16 there, 16/24 plain) with no web
                // reads: the picker said no tool, and one such turn fetched a page. Nothing left = plain (#427).
                let offline = ToolDispatch.offlinePalette(agentTools)
                if noneTakesAgent, !offline.isEmpty {
                    Self.log.notice("tool dispatch: none — the agent turn answers, off the web")
                    ToolRouterWiring.pickRecorder?.record(.noneToAgent)
                    return .agent(offline)
                }
                ToolRouterWiring.pickRecorder?.record(.pickedNone)
            }
            Self.log.notice("tool dispatch: none — a plain turn answers")
            return await plain()
        }
        // #427: the read-only tools are this path's job. Offered them as well, Mini's native
        // session overflowed its window (4,282 tokens on 375). Nothing on offer acts (MCP):
        // a plain turn, since an empty palette through the agent prompt writes junk.
        // Known narrowing: a same-turn read-then-act ("check my calendar, then script it")
        // can't read here; a big one goes through delegate_deep, whose agent has the reads.
        if pick.tool == ToolPick.action {
            let acting = ToolDispatch.actionPalette(agentTools)
            guard !acting.isEmpty else {
                Self.log.notice("tool dispatch: action, but nothing on offer acts — a plain turn answers")
                return await plain()
            }
            Self.log.notice("tool dispatch: action — the agent gets \(acting.count, privacy: .public) acting tool(s)")
            return .agent(acting)
        }
        // A tool this turn doesn't offer (MCP carries no device senses): the agent has no
        // such tool either, and on Mini its native session can overflow the window. A plain
        // turn answers honestly in one generation (374 over MCP).
        if ToolDispatch.dispatchable.contains(pick.tool), !tools.contains(where: { $0.name == pick.tool }) {
            Self.log.notice("tool dispatch: \(pick.tool, privacy: .public) is not on offer — a plain turn answers")
            return await plain()
        }
        guard let plan = ToolDispatch.plan(pick, palette: tools, question: question) else {
            Self.log.notice("tool dispatch: \(pick.tool, privacy: .public) stays with the agent")
            return agentTools.isEmpty ? await plain() : .agent(agentTools)
        }
        // A chain (2026-10-07): the pick, then any further read-only tool the turn named, run
        // in order. Each that ran with something to say feeds the one answer; a link the app
        // can't plan is skipped, never handed to the agent once the head has a plan.
        let plans = [plan] + ToolDispatch.chain(pick, palette: tools).dropFirst().compactMap {
            ToolDispatch.plan($0, palette: tools, question: question)
        }
        let asksAboutADay = namesDays && DayWords.areIn(question)
        // Read once: the page's marks and the question's line must agree across midnight.
        let askedAt = Date()
        var ran: [(plan: ToolDispatch.Plan, output: String)] = []
        var budget = ToolDispatch.observationBudget
        var failures = 0
        var failedNames: [String] = []
        var searchMissed = false
        var searchWorthRetrying = false
        for step in plans {
            if Task.isCancelled { return .answered }
            onActivity(.usingTool(name: step.tool.name, argument: step.input.values.first ?? ""))
            // A lone web search: the pieces of its pages say which day they are, when the question is about one.
            let today = plans.count == 1 && asksAboutADay && step.tool.name == "web_search" ? askedAt : nil
            let days = today.map { DayWords.days(question, now: $0) } ?? [:]
            let ranTool = await AskedDay.$today.withValue(today) {
                await AskedDay.$days.withValue(days) {
                    await AskedDay.$towards.withValue(today.flatMap { DayWords.towards(question, now: $0) }) {
                        try? await step.tool.execute(input: step.input)
                    }
                }
            }
            guard let result = ranTool, !result.output.hasPrefix("Error") else {
                // A cancel surfaces here as a nil output: it is no tool failure.
                if Task.isCancelled { return .answered }
                Self.log.notice("tool dispatch: \(step.tool.name, privacy: .public) failed")
                failures += 1
                failedNames.append(step.tool.name)
                if step.tool.name == "web_search" {
                    searchMissed = true
                    // Nothing returned: the tool threw.
                    searchWorthRetrying = searchWorthRetrying || ranTool.map { Self.worthRetrying($0.output) } ?? true
                }
                continue
            }
            let output = result.output
            // A lone result may bring its own allowance; a chain shares the usual one.
            if plans.count == 1, let own = result.promptBudget { budget = max(budget, own) }
            if ToolDispatch.webSourced.contains(step.tool.name), let query = step.input.values.first {
                onActivity(.wentToTheWeb(query: query))
            }
            if ToolDispatch.isEmptyResult(output) {
                Self.log.notice("tool dispatch: \(step.tool.name, privacy: .public) found nothing")
                if step.tool.name == "web_search" { (searchMissed, searchWorthRetrying) = (true, true) }
                continue
            }
            Self.log.notice("tool dispatch: \(step.tool.name, privacy: .public) ran, \(output.count, privacy: .public) chars")
            ran.append((step, output))
        }
        // A cancel during the last link: no answer for a consumer that has gone (#510 review).
        // Results that already ran are dropped with it: every link is a read, nothing to undo.
        if Task.isCancelled { return .answered }
        if searchMissed, !ran.contains(where: { $0.plan.tool.name == "web_search" }) { searchMissLedger.note() }
        // Searched and got nothing: say exactly that. No brain is asked, so there is nothing for one to make up.
        if ran.isEmpty, searchMissed {
            if Self.namesAKeptDocument(question, chunks: chunks) {
                Self.log.notice("tool dispatch: the search brought nothing back, a kept document answers — a plain turn")
                let outcome = await plain()
                // They asked for the web too, and only the document got read: say which.
                if case .answered = outcome, ToolDispatch.wantsTheWebToo(question), !Task.isCancelled {
                    continuation.yield("\n\n" + AppLines.line(AppLines.documentOnly, for: question))
                }
                return outcome
            }
            Self.log.notice("tool dispatch: the search brought nothing back — said so, nothing generated")
            unreadSources.note(chunks)
            continuation.yield(Self.searchMissLine(retry: searchWorthRetrying, for: question))
            return .answered
        }
        // The documents were searched for what one of them says, and held nothing: a brain told so makes it up. Only
        // when retrieval kept nothing either: the search gets the picker's words, retrieval got the question, and the
        // chunk it kept is under the answer as a source (build 561: the lease, "I couldn't find that").
        if ran.isEmpty, failures == 0, !holdsFile, chunks.isEmpty, memories.isEmpty,
           plans.count == 1, plans[0].tool.name == "search_knowledge",
           ToolDispatch.pickedOnlyDocuments(picked), ToolDispatch.asksWhatIsInside(question)
        {
            continuation.yield(AppLines.line(AppLines.notInDocuments, for: question))
            return .answered
        }
        // A plain "what documents do I have?": the app writes the titles, so none is called empty or read.
        if !holdsFile, plans.count == 1, ran.first?.plan.tool.name == "list_documents",
           ToolDispatch.asksForTheList(question),
           let list = AppLines.titles(in: ran[0].output, for: question)
        {
            continuation.yield(list)
            return .answered
        }
        // Nothing ran: every tool failed → the agent turn; none failed but none found
        // anything → a plain turn (a "found nothing" is not evidence). Something ran: answer
        // from it, naming any link that failed (a failed head with a second link that ran
        // answers from the second: DispatchChainTests.partialFailure).
        guard !ran.isEmpty else {
            if failures == 0 {
                Self.log.notice("tool dispatch: nothing found — a plain turn answers")
                return await plain()
            }
            Self.log.notice("tool dispatch: no tool ran — the agent turn answers")
            return agentTools.isEmpty ? await plain() : .agent(agentTools)
        }
        // One budget for the turn, shared across the results: the short ones whole, the
        // rest to the long one. A link that failed is named, so the answer doesn't invent
        // its half (a chain only: a lone failure went to the agent above).
        // Measured on what the model reads (`promptText`), as `observationBlock` cuts it: the same text.
        let shares = ToolDispatch.shares(ran.map {
            ToolDispatch.promptText(tool: $0.plan.tool.name, output: $0.output).count
        }, total: budget)
        let blocks = zip(ran, shares).map { result, share in
            ToolDispatch.observationBlock(
                tool: result.plan.tool.name, output: result.output, budget: share, plainly: openingFactsProvider()?.isMini == true
            )
        }
        // A search beside a kept document (asked for on purpose): the document's text goes with the results.
        let held = !holdsFile && ran.contains { $0.plan.tool.name == "web_search" }
            && Self.namesAKeptDocument(question, chunks: chunks)
            ? Self.keptDocumentText(question, chunks: chunks) : nil
        let heldBlock = held.map {
            ToolDispatch.observationBlock(
                tool: "search_knowledge", output: $0, budget: $0.count, plainly: openingFactsProvider()?.isMini == true
            )
        }
        let observation = (blocks + [heldBlock].compactMap(\.self) + failedNames.map { "\($0) couldn't be read just now." })
            .joined(separator: "\n\n")
        let oneSearch = plans.count == 1 && ran[0].plan.tool.name == "web_search"
        // The question as the answer reads it; everything else about the turn is judged on what was typed.
        let asked = oneSearch && asksAboutADay ? DayWords.explained(question, now: askedAt) : question
        var notThere = false
        var replayed = history
        // However this turn ends, a page read for its check and not used goes with it.
        defer { (provider as? SharedReading)?.forgetReading() }
        // Not beside a held document: the check reads the web's text alone, and its "not there" would speak over it.
        if checksLookups, oneSearch, held == nil {
            replayed = LookupCheck.withoutReplies(history)
            let text = ToolDispatch.promptText(tool: "web_search", output: ran[0].output)
            let head = instructions == nil ? Self.dispatchTurnHead(
                preamble: dispatchPreamble(question, history: replayed), history: replayed,
                historyBudget: historyBudgetProvider(), observation: observation
            ) : nil
            notThere = await !lookupAnswers(asked, history: history, text: String(text.prefix(shares[0])), head: head)
            if Task.isCancelled { return .answered }
        }
        let answered = await runPlainTurn(
            question: question, asked: asked, chunks: chunks, memories: memories, history: replayed,
            instructions: instructions, observation: observation,
            rules: notThere ? LookupCheck.missRules : Self.dispatchRules,
            onActivity: onActivity, continuation: continuation
        )
        // A web answer is written from what the tools returned: the kept passages were not in its prompt, bar
        // any document text put beside the results. So is the synthesis below, which reads the results alone.
        if ran.contains(where: { ToolDispatch.webSourced.contains($0.plan.tool.name) }) {
            unreadSources.note(chunks.filter { chunk in held?.contains(chunk.content) != true })
        }
        let steps = ran.enumerated().map { index, result in
            ReasoningStep(
                iteration: index + 1, thought: "",
                action: "\(result.plan.tool.name)(\(result.plan.input.values.first ?? ""))", observation: result.output
            )
        }
        if !answered {
            // A guardrail after a SUCCESSFUL tool call: the agent's own synthesis step with
            // the result in hand, never the whole loop again (it would re-run the tool over
            // the network; PR #420 review).
            if Task.isCancelled { return .answered }
            // The synthesis step isn't told that the answer is missing, so it would make one up.
            if notThere {
                continuation.yield(LookupCheck.missMessage)
                let sources = provenanceBlocks(for: AgentResult(
                    conclusion: "", toolsUsed: ran.map { $0.plan.tool.name }, iterations: steps.count, reasoningTrace: steps
                ))
                if !sources.isEmpty { continuation.yield(sources) }
                return .answered
            }
            Self.log.notice("tool dispatch: empty answer after \(ran.count, privacy: .public) tool(s) — synthesising from the results")
            // The result keeps its framed header (the injection guard) and the age clause
            // rides along: this path once handed the raw web text over bare (PR #424 review).
            let contextLine = ([PromptContext.line(now: Date(), brainName: brainNameProvider())]
                + turnClauses(for: question, history: history)).compactMap { $0 }.joined(separator: "\n\n")
            var framed = zip(steps, blocks).map { step, block in
                ReasoningStep(iteration: step.iteration, thought: "", action: step.action, observation: block)
            }
            if let heldBlock {
                framed.append(ReasoningStep(iteration: steps.count + 1, thought: "", action: "your saved documents", observation: heldBlock))
            }
            let synthesised = await streamFallback(
                question: question, chunks: chunks, contextLine: contextLine, gathered: framed, into: continuation
            )
            // Guardrail twice on the same fetched text: never a dead bubble (PR #420 review).
            if !synthesised, !Task.isCancelled {
                continuation.yield(Self.dispatchUnansweredMessage)
            }
        }
        // The same deterministic provenance the agent turn appends.
        let trace = AgentResult(
            conclusion: "", toolsUsed: ran.map { $0.plan.tool.name }, iterations: steps.count, reasoningTrace: steps
        )
        let tail = provenanceBlocks(for: trace)
        if !tail.isEmpty { continuation.yield(tail) }
        return .answered
    }

    /// Asks the brain, in one word and without its persona, whether a web search's text has the answer (`LookupCheck`).
    /// `head`: the answer's prompt up to its rules. A brain that can read that once for both (`SharedReading`) does; any
    /// other, or one that fails, is asked on its own.
    private func lookupAnswers(_ question: String, history: [ChatTurn], text: String, head: String?) async -> Bool {
        let started = ContinuousClock.now
        if let head, let brain = provider as? SharedReading {
            let asked = LookupCheck.sharedQuestion(question, history: history)
            let odds = await InferenceIntent.withThinking(false) {
                await brain.yesOverNo(after: head, asking: asked, next: Self.dispatchRules)
            }
            if Task.isCancelled { return true }
            if let odds {
                let missing = odds <= LookupCheck.sharedCut
                let took = Int(started.duration(to: .now) / .milliseconds(1))
                let word = missing ? "not there" : "there"
                Self.log.notice(
                    "lookup check: \(word, privacy: .public) in \(took, privacy: .public)ms, one reading, odds \(odds, format: .fixed(precision: 1), privacy: .public)"
                )
                return !missing
            }
        }
        let prompt = LookupCheck.prompt(question: question, history: history, text: text)
        let reply = await InferenceIntent.withInstructions(LookupCheck.instructions) {
            await InferenceIntent.withThinking(false) {
                await InferenceIntent.withExact {
                    var reply = ""
                    for await piece in provider.generateStreaming(prompt: prompt) {
                        reply = StreamFold.fold(current: reply, chunk: piece)
                        // Leaving the loop ends the stream, and with it the generation.
                        if Task.isCancelled || LookupCheck.firstWord(reply, ended: false) != nil { break }
                    }
                    return reply
                }
            }
        }
        let missing = LookupCheck.saysNotThere(reply)
        let took = Int(started.duration(to: .now) / .milliseconds(1))
        Self.log.notice("lookup check: \(missing ? "not there" : "there", privacy: .public) in \(took, privacy: .public)ms")
        return !missing
    }

    /// Pocket's answer to a plain "what leaves?" ask, or nil to let the model answer (2026-11-29). Read on what the
    /// user typed (an attached file's text is not the ask), English replies only (the answer is shown as is), and
    /// with the turn's own facts over the shell's: a chat that holds a file, or the turn after a look, has no web.
    private func fixedEgressAnswer(_ question: String, history: [ChatTurn], carriesFile: Bool) -> String? {
        guard let facts = fixedEgressFactsProvider() else { return nil }
        let typed = FileAttachment.omittingContextBlocks(from: question)
        guard EgressDisclosure.asksWhatLeaves(typed),
              replyLanguageClauseProvider(question, history.filter { $0.role == .user }.map(\.text)) == nil
        else { return nil }
        var turn = facts
        turn.webSearch = facts.webSearch && !carriesFile && !LookAftermath.withholdsWeb
        return EgressDisclosure.answer(turn, device: HostPlatform.thisDevice)
    }

    public func readsAsDanger(_ question: String) async -> Bool {
        guard CrisisReply.isPersonal(question), provider.isAvailable else { return false }
        return await judged(question) == .danger
    }

    /// One pick from a list, on the brain that is in. Only a clear "everyday" or "a joke, a film" is an ordinary turn.
    private func judged(_ question: String) async -> CrisisReply.Verdict {
        let provider = provider
        let reply = try? await InferenceIntent.withInstructions(CrisisReply.judgeInstructions) {
            try await InferenceIntent.withThinking(false) {
                try await InferenceIntent.withExact {
                    try await provider.generate(prompt: CrisisReply.judgePrompt(for: question))
                }
            }
        }
        return CrisisReply.verdict(reply)
    }

    private enum GentleTone {
        /// The brain judged this message to be danger.
        case danger
        /// Earlier in this chat somebody was answered as in danger.
        case open
        /// Somebody is saying how they feel.
        case feeling
    }

    /// The brain, listening, with no tools, memories or rules of the usual turn. Every yield extends the last. When it
    /// gives nothing back, or starts on its persona's wiring, fixed words take over. For `danger` the answer opens with
    /// our own line and ends with who to ring.
    private func gentleStream(_ question: String, history: [ChatTurn], language: String, tone: GentleTone) -> AsyncStream<String> {
        let provider = provider
        let region = regionProvider()
        let typed = FileAttachment.omittingContextBlocks(from: question)
        let prompt = [HistoryWindow.render(history, budget: historyBudgetProvider()), "USER: \(typed)"]
            .compactMap(\.self).joined(separator: "\n\n")
        let danger = tone == .danger
        let lead = danger ? CrisisReply.lead(language: language) : ""
        let instructions = tone == .feeling ? CrisisReply.feelingInstructions : CrisisReply.gentleInstructions
        // Someone with a bad day is not told who to ring because a brain went quiet.
        let quiet = tone == .feeling
            ? CrisisReply.listening(language: language) : CrisisReply.stillHere(region: region, language: language)
        return AsyncStream { continuation in
            let turn = Task {
                await InferenceIntent.withInstructions(instructions) {
                    await InferenceIntent.withThinking(false) {
                        var answer = PlainTurnStream()
                        var shown = lead
                        var leaked = false
                        if !lead.isEmpty { continuation.yield(shown) }
                        if provider.isAvailable {
                            for await chunk in provider.generateStreaming(prompt: prompt) {
                                if Task.isCancelled { break }
                                guard let clean = answer.ingest(chunk) else { continue }
                                let words = ReasoningSplit.split(clean).answer // reasoning is never shown on these turns
                                guard !words.isEmpty else { continue }
                                leaked = PersonaLeakGuard.leaks(words)
                                if leaked { break }
                                shown = lead.isEmpty ? words : lead + " " + words
                                continuation.yield(shown)
                            }
                        }
                        guard !Task.isCancelled else { return }
                        let empty = shown == lead
                        if danger {
                            continuation.yield(shown + "\n\n" + CrisisReply.reach(region: region, language: language))
                        } else if tone == .open, !empty, !leaked, CrisisReply.needsTheNumberAgain(typed) {
                            continuation.yield(shown + "\n\n" + CrisisReply.reach(region: region, language: language))
                        } else if empty || leaked {
                            continuation.yield((empty ? "" : shown + "\n\n") + quiet)
                        }
                    }
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in turn.cancel() }
        }
    }

    /// The house-written first words, or nil to let the model answer: only on the first message of a chat, on a
    /// brain the shell names, in English, and for a greeting only when nothing real is there to pick up.
    private func openingReply(_ question: String, history: [ChatTurn], memories: [ChunkHit]) -> String? {
        guard let kind = OpeningReply.kind(of: question), let facts = openingFactsProvider(),
              history.isEmpty || !kind.firstMessageOnly,
              kind != .greeting || memories.isEmpty,
              // "What is this?" beside an open page is about the page.
              browserContextProvider?() == nil,
              replyLanguageClauseProvider(question, history.filter { $0.role == .user }.map(\.text)) == nil
        else { return nil }
        return OpeningReply.text(
            kind, facts: facts, device: HostPlatform.yourDevice, pick: Int.random(in: 0 ..< OpeningReply.greetingCount)
        )
    }

    /// The ambient grounding section: the app-state line first (when anything is in flight), then what's open
    /// beside the chat. Nil when both are, so a steady-state prompt is byte-identical to before.
    private func ambientSection() -> String? {
        let parts = [appStateProvider?(), browserContextProvider?()?.render()].compactMap { $0 }.filter { !$0.isEmpty }
        return parts.isEmpty ? nil : parts.joined(separator: "\n\n")
    }

    /// The per-turn policy clauses every prompt carries: the age band and, on a privacy ask, what can leave
    /// the device (#482, gated 2026-11-05). nil entries are dropped by the callers' compactMap. Every route
    /// gates on the question: Kev's iPhone (build 544) answered "a recipe for banana bread" on the DISPATCH
    /// route with the clause's quoted answer word for word, then the web result — the clause sits right
    /// above the observation and the rules there, nearer the question than anything else.
    private func turnClauses(for question: String, history: [ChatTurn]) -> [String?] {
        // The egress answer as this brain's persona reads it: pocket's Home clause starts at the facts, and its
        // gated clause keeps the verdict lead (`EgressDisclosure.adapted`, 2026-11-29).
        let variant = (provider as? ToolCallingProvider)?.personaVariant ?? .standard
        // A Home clause rides every turn: there every message leaves the phone (security pass, 2026-11-05).
        let egress = egressClauseProvider().flatMap { clause in
            EgressDisclosure.applies(to: question) || EgressDisclosure.ridesEveryTurn(clause)
                ? EgressDisclosure.adapted(clause, for: variant) : nil
        }
        // #768: the turn straight after a look cannot see the picture, and is told so (that turn only).
        let afterLook = LookAftermath.withholdsWeb ? LookAftermath.clause : nil
        // The `steps` arm: a puzzle that is not thinking works in short steps (nil on every other arm and turn).
        let steps = ThinkingPolicy.stepsClause(
            question: question, mode: thinkingModeProvider(), shape: thinkingShapeProvider(),
            thinking: InferenceIntent.thinking ?? false, fastByDefault: fastThinkingProvider()
        )
        // Last, nearest the question: the language the reply must come back in (nil for English).
        let replyLanguage = replyLanguageClauseProvider(question, history.filter { $0.role == .user }.map(\.text))
        let noWeb = Self.chatHoldsFile(question, history: history) ? Self.fileKeepsWebOffClause : nil
        return [
            ageClauseProvider(), egress, styleClauseProvider(), voiceClauseProvider(), afterLook, noWeb, steps,
            replyLanguage,
        ]
    }

    /// One full agent turn into `continuation`: run the loop (conclusion tail
    /// streams live), then the web-sources tail, with the plain-RAG fallback
    /// on throw or empty.
    private func runAgentTurn(
        question: String,
        images: [ImageAttachment],
        chunks: [ChunkHit],
        memories: [ChunkHit],
        history: [ChatTurn],
        tools: [any AgentTool],
        closing: String?,
        thinkingEnabled: Bool,
        onActivity: @escaping @Sendable (ResponderActivity) -> Void,
        continuation: AsyncStream<String>.Continuation
    ) async {
        // Match the loop LocalAgent will actually run (same capability check),
        // so the native path never sees the ReAct format scaffold.
        let style: Self.PromptStyle =
            (provider as? ToolCallingProvider)?.supportsToolCalls == true ? .native : .react
        // The per-turn truth: today's precise date + which brain is answering.
        // Prepended here (not inside `grounding`, which stays pure/testable) so it
        // rides the variable grounding, never the cached persona prefix.
        let contextLine = PromptContext.line(now: Date(), brainName: brainNameProvider())
        let contextPreamble = ([contextLine] + turnClauses(for: question, history: history))
            .compactMap { $0 }.joined(separator: "\n\n")
        let toolNames = Set(tools.map(\.name))
        let historyBudget = historyBudgetProvider().reservingImages(images.count)
        let ambient = ambientSection()
        let todos = todoContextProvider?()
        // The ReAct floor takes its RULES apart from the turn and puts them in its
        // stable head (the prefix AFM prewarms); the native loop keeps them where
        // they have always been, after the grounding.
        let grounding: String
        let standing: String?
        // Where the grounding stops being stable across turns (the context line + the replay), for the
        // tool session's cross-turn tail cut; nil on the ReAct floor, which has no KV tail.
        let stableContextChars: Int?
        switch style {
        case .react:
            let parts = Self.reactParts(
                chunks: chunks, memories: memories, toolNames: toolNames, history: history,
                historyBudget: historyBudget, ambient: ambient, todos: todos
            )
            grounding = contextPreamble + "\n\n" + parts.context
            standing = parts.standing
            stableContextChars = nil
        case .native:
            let native = Self.groundingWithStablePrefix(
                chunks: chunks, memories: memories, toolNames: toolNames, history: history,
                historyBudget: historyBudget, style: style, ambient: ambient, todos: todos
            )
            grounding = contextPreamble + "\n\n" + native.text
            standing = nil
            stableContextChars = native.stableChars > 0 ? contextPreamble.count + 2 + native.stableChars : nil
        }
        Self.logTurnStart(chunks: chunks, tools: tools, grounding: grounding)
        // Fresh agent per turn — its reasoning trace must not bleed across
        // turns, and the tool list reflects current settings. The iteration cap is
        // read fresh too: `nil` keeps the configured base, else the live thermal
        // budget (never snapshotted at build time — the responder is long-lived).
        let iterations = maxIterationsProvider?() ?? maxIterations
        let agent = LocalAgent(
            inferenceProvider: provider,
            tools: tools,
            maxIterations: iterations,
            concludesOnUnstructuredThought: true,
            observationCharLimit: style == .react ? Self.reactObservationCharLimit : nil
        )
        // Per-turn reasoning budget (`thinkingEnabled`): decided ONCE for the turn
        // in `answerStreaming` (#555) — casual asks skip the think phase, grounded/
        // analytic asks keep it — and the same value is the turn's
        // `InferenceIntent.thinking`, so the tool session and every plain/synthesis
        // generation agree even if the voice toggle flips mid-turn.
        // A direct answer streams live only until the FIRST tool runs. After that
        // the model's free-form in-loop conclusion is unreliable — gemma emits a
        // content-free "let me look" preamble and ignores what the tools actually
        // returned (seen live). So once a tool dispatches we suppress the loose
        // conclusion and, when the loop ends, synthesise explicitly over the
        // gathered observations (gemma's competent grounded path) via `fallBack`.
        let emittedLive = Mutex(false)
        let toolUsed = Mutex(false)
        let searched = Mutex(false)
        // The `use` arm: the first post-tool token follows whatever streamed before the tool (a
        // "Searching the web…" preface) — a paragraph break keeps the two from gluing (review fold).
        let postToolBreakPending = Mutex(true)
        do {
            let result = try await agent.run(
                goal: question,
                images: images,
                context: grounding,
                standing: standing,
                thinkingEnabled: thinkingEnabled,
                stableContextChars: stableContextChars,
                onEvent: { event in
                    if case .actionStarted = event { toolUsed.withLock { $0 = true } }
                    if case .actionStarted("web_search", _) = event { searched.withLock { $0 = true } }
                    Self.forward(event, to: onActivity)
                },
                onConclusionToken: { token in
                    // Native small models free-form a content-free "let me look"
                    // preamble AFTER a tool and ignore what it returned, so once a
                    // tool runs we suppress the loose conclusion and synthesise
                    // explicitly below. The ReAct floor's CONCLUSION: contract is
                    // reliable — never suppress it (it carries the real answer).
                    // The `use` arm (PostToolAnswer) streams it and judges it after.
                    // After a search the floor's answer waits too: it can't be taken back once it has gone.
                    if style == .react, searched.withLock({ $0 }) { return }
                    if style == .native, toolUsed.withLock({ $0 }) {
                        if postToolAnswerPolicy == .synthesise { return }
                        let first = postToolBreakPending.withLock { pending in
                            defer { pending = false }
                            return pending
                        }
                        if first, emittedLive.withLock({ $0 }) { continuation.yield("\n\n") }
                    }
                    emittedLive.withLock { $0 = true }
                    continuation.yield(token)
                },
                // Chain-of-thought streams into the same chat stream — the
                // chat-side splitter routes it to the reasoning disclosure.
                // Deliberately does NOT set emittedLive: reasoning alone is
                // not an answer, so the synthesis/fallback still fires.
                onReasoningToken: { token in
                    continuation.yield(token)
                }
            )

            let conclusion = result.conclusion
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let streamed = emittedLive.withLock { $0 }
            // Native tool turns synthesise via fallBack by default: gemma's loose
            // in-loop conclusion is unreliable filler, so even an error-only or
            // empty gather must route through fallBack (which filters errors and
            // degrades to plain RAG) rather than surface that conclusion. The
            // ReAct path keeps its reliable CONCLUSION:. Both still use the
            // empty-conclusion fallback for the no-tool case. Under the `use` arm
            // an answer-shaped conclusion stands (PostToolAnswer.verdict) and the
            // second generation is skipped — a preamble still synthesises, after it.
            let postTool: PostToolAnswer.Verdict? = style == .native && !result.toolsUsed.isEmpty
                ? PostToolAnswer.verdict(
                    policy: postToolAnswerPolicy, conclusion: conclusion, streamed: streamed,
                    evidence: !Self.informativeObservations(result.reasoningTrace).isEmpty
                )
                : nil
            let synthesiseOverEvidence: Bool
            let synthesisAfterPreamble: Bool
            switch postTool {
            case let .synthesise(afterPreamble):
                synthesiseOverEvidence = true
                synthesisAfterPreamble = afterPreamble
            case .keepConclusion:
                synthesiseOverEvidence = false
                synthesisAfterPreamble = false
                Self.log.notice("post-tool answer kept: \(conclusion.count) chars from the loop, no synthesis")
            case nil:
                synthesiseOverEvidence = false
                synthesisAfterPreamble = false
            }
            // A ReAct turn can stream a preamble ("Let me check.") before the tool
            // call it ends with, then conclude empty: something streamed, but not
            // the answer. It falls back like a silent turn, after the preamble.
            let danglingPreamble = style == .react && streamed && conclusion.isEmpty
            if Self.searchMissed(result) { searchMissLedger.note() }
            if Self.searchCameBackEmpty(result) {
                // The brain's answer was held back; the app's own words go in its place.
                let retry = result.reasoningTrace.contains {
                    $0.action?.hasPrefix("web_search(") == true && $0.observation.map(Self.worthRetrying) != false
                }
                continuation.yield((streamed ? "\n\n" : "") + Self.searchMissLine(retry: retry, for: question))
            } else if synthesiseOverEvidence || (!streamed && conclusion.isEmpty) || danglingPreamble {
                await fallBack(
                    question: question, chunks: chunks, contextLine: contextLine,
                    result: result, synthesising: synthesiseOverEvidence,
                    afterPreamble: danglingPreamble || synthesisAfterPreamble,
                    holdsFile: Self.chatHoldsFile(question, history: history), into: continuation
                )
            } else {
                // A floor answer held over a search (a later page read rescued it) goes out now, after any preamble.
                let held = style == .react && searched.withLock { $0 }
                var tail = streamed ? (held && !conclusion.isEmpty ? "\n\n" + conclusion : "") : conclusion
                tail += provenanceBlocks(for: result)
                if !tail.isEmpty {
                    continuation.yield(tail)
                }
                Self.logTurnDone(
                    streamed: streamed, tailCount: tail.count, result: result
                )
            }
            if let closing { continuation.yield("\n\n" + closing) }
            continuation.finish()
        } catch is CancellationError {
            Self.log.notice("turn cancelled mid-loop")
            continuation.finish()
        } catch {
            Self.log.error("agent threw — falling back to plain RAG: \(error, privacy: .public)")
            await streamFallback(
                question: question, chunks: chunks, contextLine: contextLine,
                afterPreamble: style == .react && emittedLive.withLock { $0 }, into: continuation
            )
            if let closing { continuation.yield("\n\n" + closing) }
            continuation.finish()
        }
    }

    /// Sources the model gathered itself via search_knowledge this turn —
    /// merged into the message's sources (and the citation allow-list) by
    /// ChatSession once the stream completes.
    public func collectedCitedURLs() -> [String] {
        citedLedger.drain()
    }

    /// The app's deterministic provenance blocks for a turn, and the URLs they cite, noted for
    /// `collectedCitedURLs()` so voice mode opens only what a tool really returned (#839).
    private func provenanceBlocks(for result: AgentResult) -> String {
        let blocks = Self.webSourcesBlock(for: result) + Self.factSourcesBlock(for: result)
        citedLedger.note(blocks.split(separator: "\n").compactMap { line in
            line.hasPrefix("• ") ? String(line.dropFirst(2)) : nil
        })
        return blocks
    }

    public func collectedSearchMiss() -> Bool {
        searchMissLedger.drain()
    }

    public func collectedUnreadSources() -> Set<UUID> {
        unreadSources.drain()
    }

    public func collectedSources() -> [ChunkHit] {
        // The citation gate re-applies the withhold: a tool that slipped an
        // excluded kind into the collector never becomes a source.
        (sourceCollector?.drain() ?? []).filter { !excludedKinds.contains($0.kind) }
    }

    /// One line per retrieved hit with both relevance signals, so the gate
    /// thresholds can be tuned on real queries from the unified log.
    private static func logGateDecision(retrieved: [ChunkHit], kept: [ChunkHit]) {
        let keptIDs = Set(kept.map(\.chunkID))
        for hit in retrieved {
            let similarity = hit.similarity.map { String(format: "%.3f", $0) } ?? "–"
            let fused = hit.rrfScore.map { String(format: "%.4f", $0) } ?? "–"
            let verdict = keptIDs.contains(hit.chunkID) ? "kept" : "gated"
            let chunk = hit.chunkID.uuidString
            // .notice, like the summary line below and for the same reason: this
            // is the ONLY instrument that can say what a wrong hit actually
            // scored, and .debug does not persist in OSLogStore — so every
            // question about the floors was being answered from inference. Asked
            // for by name on 2026-08-12 after a screenplay was retrieved for a
            // question about dinner: measure before moving a threshold.
            //
            // ★ ID, never the TITLE. The title was here while this was `.debug`,
            // which the logging daemon does not persist; promoting the line to
            // `.notice` would have carried document titles into `OSLogStore` and
            // from there into the issue report — the one deliberate exception to
            // "nothing leaves this device" — where the scrub knows about paths,
            // emails and the user's name, but has no notion of corpus content. A
            // title can BE the sensitive part ("MRI results.pdf", someone's name).
            // The sibling quarantine sweeps in this same change log ids only for
            // exactly this reason. Map an id back with `get_document` or a store
            // query when a hit needs identifying; the score is what the
            // instrument exists to report.
            log.notice(
                "gate \(verdict, privacy: .public): sim=\(similarity, privacy: .public) rrf=\(fused, privacy: .public) chunk=\(chunk, privacy: .public)"
            )
        }
        let retrievedCount = retrieved.count
        let keptCount = kept.count
        // .notice (not .info): the gate decision is load-bearing for diagnosing a
        // bad retrieval from a captured issue report, where .info/.debug don't persist.
        log.notice("grounding gate: kept \(keptCount)/\(retrievedCount)")
    }

    /// Map agent-loop events to UI activity.
    private static func forward(
        _ event: AgentLoopEvent,
        to onActivity: @Sendable (ResponderActivity) -> Void
    ) {
        switch event {
        case let .thinking(iteration):
            onActivity(.thinking(iteration: iteration))
        case let .actionStarted(tool, argument):
            onActivity(.usingTool(name: tool, argument: argument))
        }
    }

    // MARK: - Diagnostics (unified logging)

    private static func logTurnStart(chunks: [ChunkHit], tools: [any AgentTool], grounding: String) {
        let toolNames = tools.map(\.name).sorted().joined(separator: ", ")
        // .notice: retrieval count + grounding size at turn start is a primary
        // breadcrumb — it must survive into a default-level issue-report capture.
        log.notice("""
        turn start: \(chunks.count) chunk(s) retrieved, tools=[\(toolNames, privacy: .public)], \
        grounding=\(grounding.count) chars
        """)
    }

    private static func logTurnDone(streamed: Bool, tailCount: Int, result: AgentResult) {
        let toolsUsed = result.toolsUsed.sorted().joined(separator: ", ")
        log.info("""
        turn done: streamedLive=\(streamed), tail=\(tailCount) chars, \
        toolsUsed=[\(toolsUsed, privacy: .public)]
        """)
    }

    /// The loop produced nothing usable as an answer — but its tools may have
    /// gathered real information. Synthesise from that (plain RAG only when
    /// there's truly nothing), keeping the deterministic web-sources block.
    private func fallBack(
        question: String,
        chunks: [ChunkHit],
        contextLine: String,
        result: AgentResult,
        synthesising: Bool = false,
        afterPreamble: Bool = false,
        holdsFile: Bool,
        into continuation: AsyncStream<String>.Continuation
    ) async {
        let steps = result.reasoningTrace.count
        // Two different roads end here — say which (the "returned empty" line
        // read as a failure on every native tool turn, live 2026-09-04).
        if synthesising {
            Self.log.notice("native tool turn: synthesising over \(steps) trace step(s)")
        } else {
            Self.log.notice("agent returned empty (nothing streamed) — falling back with \(steps) trace step(s)")
        }
        // A synthesis reads only what the tools returned: the kept document the question names goes in beside it.
        var gathered = result.reasoningTrace
        if !holdsFile, !gathered.isEmpty, Self.namesAKeptDocument(question, chunks: chunks) {
            gathered.append(ReasoningStep(
                iteration: steps + 1, thought: "", action: "your saved documents",
                observation: Self.keptDocumentText(question, chunks: chunks)
            ))
        }
        await streamFallback(
            question: question, chunks: chunks, contextLine: contextLine,
            gathered: gathered, afterPreamble: afterPreamble, into: continuation
        )
        let provenance = provenanceBlocks(for: result)
        if !provenance.isEmpty {
            continuation.yield(provenance)
        }
    }

    /// Grounded generation — the safety net when the agent loop fails. Uses
    /// the tool observations the loop already gathered when there are any
    /// (don't throw away a good web search because the model fumbled the
    /// CONCLUSION format), else the plain RAG prompt.
    ///
    /// With nothing yielded yet, the raw provider chunks (cumulative or delta)
    /// fold correctly downstream and pass through untouched. `afterPreamble`: a
    /// ReAct preamble already streamed, so the answer starts a paragraph on and
    /// every chunk goes out as a DELTA — the consumer's fold compares against
    /// text that now includes the preamble, and would read each cumulative
    /// snapshot (Apple Foundation Models streams those) as new text.
    /// Returns whether anything was yielded (the dispatched turn must not end blank).
    @discardableResult
    private func streamFallback(
        question: String,
        chunks: [ChunkHit],
        contextLine: String,
        gathered: [ReasoningStep] = [],
        afterPreamble: Bool = false,
        into continuation: AsyncStream<String>.Continuation
    ) async -> Bool {
        // The same provider may have gone away mid-turn (profile switch during a
        // multi-iteration ReAct loop). Yield the message instead of a hollow stream.
        if !provider.isAvailable {
            if afterPreamble { continuation.yield("\n\n") }
            continuation.yield(
                "Sorry — my brain went offline mid-answer. "
                    + "Try switching to another brain in Settings, or ask again in a moment."
            )
            return true
        }
        let body = Self.fallbackPrompt(question: question, chunks: chunks, gathered: gathered)
        // Carry the same per-turn context (precise date + active brain) the agent
        // path got, so a "what day is it?" that collapses to the fallback still answers.
        let prompt = contextLine.isEmpty ? body : contextLine + "\n\n" + body
        guard afterPreamble else {
            var yielded = false
            for await chunk in provider.generateStreaming(prompt: prompt) {
                if !chunk.isEmpty { yielded = true }
                continuation.yield(chunk)
            }
            return yielded
        }
        var sent = ""
        for await chunk in provider.generateStreaming(prompt: prompt) {
            let delta = StreamFold.delta(current: sent, chunk: chunk)
            guard !delta.isEmpty else { continue }
            if sent.isEmpty { continuation.yield("\n\n") }
            sent += delta
            continuation.yield(delta)
        }
        return !sent.isEmpty
    }

    /// The gathered steps that carry something a reader could use: a tool that ran and came back
    /// with neither an error nor a "you already ran" repeat. The fallback prompt is built over these,
    /// and a post-tool conclusion may stand (PostToolAnswer `.use`) only when there is at least one.
    static func informativeObservations(_ gathered: [ReasoningStep]) -> [(action: String, observation: String)] {
        gathered.compactMap { step -> (action: String, observation: String)? in
            guard let action = step.action,
                  let observation = step.observation,
                  !observation.hasPrefix("Error"),
                  !observation.hasPrefix("You already ran")
            else { return nil }
            return (action, observation)
        }
    }

    /// Pure fallback-prompt assembly: informative tool observations win;
    /// otherwise the standard grounded prompt.
    static func fallbackPrompt(
        question: String, chunks: [ChunkHit], gathered: [ReasoningStep]
    ) -> String {
        // ONE filter, so "what lands in the prompt" and "was a page read" can
        // never disagree (#209 review 2: two copies of this predicate) — and, since
        // 2026-10-25, whether the `use` arm may keep the loop's own answer.
        let survivors = informativeObservations(gathered)
        let observations = survivors.map { "\($0.action):\n\($0.observation)" }
        guard !observations.isEmpty else {
            return ChatPromptBuilder.build(chunks: chunks, userMessage: question)
        }
        // A page the user asked for and a tool READ is not a search hit to be
        // premise-checked — it is the thing itself. Without this the synthesis
        // over m1k3.app's own text came back "we don't go there — no fetch, no
        // pull" (live 2026-09-04): the persona answered instead of the page.
        // Only a read whose observation SURVIVED the filter above counts — a
        // fetch that errored beside a good search must not frame the prompt as
        // a page read (#209 review).
        let pageRead = survivors.contains {
            $0.action.hasPrefix("fetch_page") || $0.action.hasPrefix("open_link")
        }
        return """
        Answer the user's question using the INFORMATION GATHERED below. Be \
        direct and plain — do not mention tools or actions.

        First check the gathered information actually answers the question. If it \
        does NOT establish that the thing asked about exists — it only mentions the \
        words separately, or covers a related-but-different topic — say plainly you \
        couldn't confirm it, and don't present a guess as fact. Do NOT stitch \
        tangential mentions into an affirmative answer.

        \(pageRead ? Self.pageReadSynthesisLine + "\n" : "")INFORMATION GATHERED:
        \(observations.joined(separator: "\n\n"))

        USER: \(question)
        """
    }

    /// Appended to the synthesis prompt when a page was READ (fetch_page /
    /// open_link): the page's own words outrank what the model already believes
    /// about the site — including a site about itself.
    static let pageReadSynthesisLine =
        "A page that was read below IS the thing asked about: describe it from its own "
            + "words — its title, what it says, what it offers — not from what you already "
            + "believe about it."

    /// The most of one tool result a ReAct iteration carries forward. The ReAct
    /// floor is Mini: its ~3.2k-token fixed prompt (persona, tools, rules) left a
    /// 2,879-char web page no room — 4,209 of 4,096 tokens on the installed app,
    /// 2026-09-14. 1,200 chars (~300 tokens) keeps the iteration and its answer
    /// inside the window; the fallback still reads the whole observation.
    static let reactObservationCharLimit = 1200

    /// Which loop the prompt is feeding. The ReAct floor NEEDS its format
    /// scaffold (CONCLUSION:/call budget); the native loop speaks structured
    /// calls, and feeding it the ReAct scaffold makes reasoning models burn
    /// their think budget obeying a format they never emit (seen live on
    /// Qwen3.5-9B agonising over "CONCLUSION:" for a casual greeting).
    enum PromptStyle {
        case react
        case native
    }

    /// The grounding handed to the agent: the retrieved knowledge (with the
    /// same citation labels the validator expects) + tight behavioral rules
    /// tuned for small models. The tool-routing lines match what's actually
    /// callable — never advertise a disabled web_search (and never imply
    /// search_knowledge can reach the live world; the ⌘R weather bug).
    ///
    /// This is the native loop's layout verbatim. The ReAct floor gets the same
    /// words through `reactParts`, with the rules moved into its stable head.
    static func grounding(
        chunks: [ChunkHit], memories: [ChunkHit] = [], toolNames: Set<String>,
        history: [ChatTurn] = [], historyBudget: HistoryWindow.Budget = .default,
        style: PromptStyle = .react, now: Date = Date(), ambient: String? = nil,
        todos: String? = nil
    ) -> String {
        groundingWithStablePrefix(
            chunks: chunks, memories: memories, toolNames: toolNames, history: history,
            historyBudget: historyBudget, style: style, now: now, ambient: ambient, todos: todos
        ).text
    }

    /// `grounding` plus where its stable prefix ends (2026-10-26): the replay's character count — the
    /// part the next turn's render continues while the history window's start holds (HistoryWindow's
    /// block eviction). Zero without a replay. The agent maps it onto the tool session's `stablePrefix`.
    static func groundingWithStablePrefix(
        chunks: [ChunkHit], memories: [ChunkHit] = [], toolNames: Set<String>,
        history: [ChatTurn] = [], historyBudget: HistoryWindow.Budget = .default,
        style: PromptStyle = .react, now: Date = Date(), ambient: String? = nil,
        todos: String? = nil
    ) -> (text: String, stableChars: Int) {
        let body = groundingBody(
            chunks: chunks, memories: memories, toolNames: toolNames, style: style, now: now,
            ambient: ambient, todos: todos
        )
        guard let replay = HistoryWindow.render(history, budget: historyBudget) else { return (body, 0) }
        return ("\(replay)\n\(Self.replayFraming)\n\n\(body)", replay.count)
    }

    /// The ReAct turn's grounding, split: `context` is what this turn brings
    /// (history, knowledge, memories, todos, what's open beside the chat) and
    /// `standing` is the RULES, which depend only on the palette and ride the
    /// loop's stable head. `context + "\n\n" + standing` is `grounding(style:
    /// .react)` byte for byte — the same words, only placed differently.
    static func reactParts(
        chunks: [ChunkHit], memories: [ChunkHit] = [], toolNames: Set<String>,
        history: [ChatTurn] = [], historyBudget: HistoryWindow.Budget = .default,
        now: Date = Date(), ambient: String? = nil, todos: String? = nil
    ) -> (context: String, standing: String) {
        let sections = groundingSections(
            chunks: chunks, memories: memories, toolNames: toolNames, now: now, ambient: ambient, todos: todos
        ).joined(separator: "\n\n")
        let context = HistoryWindow.render(history, budget: historyBudget)
            .map { "\($0)\n\(Self.replayFraming)\n\n\(sections)" } ?? sections
        return (context, rules(toolNames: toolNames, style: .react))
    }

    /// How a ReAct turn over this palette begins — the stable head the Mini
    /// launch warm hands `prewarm(promptPrefix:)`. For a backend that carries
    /// the persona (AFM); built by the same function the loop uses, so a live
    /// turn over the same palette begins with exactly these bytes.
    public static func reactPromptPrefix(tools: [any AgentTool]) -> String {
        ReActPrompt.head(tools: tools, standing: rules(toolNames: Set(tools.map(\.name)), style: .react))
    }

    /// Sits between the replay block and the grounding body. With Mini's replay
    /// deepened 1.9× on Golden Gate (2026-09-12) the model began re-emitting its
    /// previous M1K3 line as the new answer — and its follow-up chips with it.
    /// The header names the block; this line says what to DO with it. Outside
    /// `HistoryWindow`'s byte accounting on purpose (a fixed ~30 tokens).
    static let replayFraming =
        "(Earlier turns above are context only. Answer the NEW question below in fresh words — never repeat an earlier M1K3 line.)"

    /// The uncited personal-facts block: memories aren't sources to cite,
    /// they're things M1K3 simply knows about the user. Sits between
    /// KNOWLEDGE and RULES; absent when no memory cleared the gate.
    ///
    /// Tier 1 (scratch/dream-cycle/SPEC.md): dated hits render newest-first
    /// with a "(learned …)" prefix so the model resolves contradictions with
    /// recency, at read time. Undated hits (pre-Tier-1 payloads, fixtures)
    /// keep the byte-pinned bare line and sort after dated ones. Token cost:
    /// ~6–8 tokens per dated fact, outside GroundingBudget.fit's accounting —
    /// covered by the ~95-token slack between the 1100 cap and the ~1195
    /// measured reserve (07-20 instrument run), so not re-plumbed.
    private static func memoryBlock(_ memories: [ChunkHit], now: Date) -> String? {
        // #286: a visitor memory describing M1K3's OWN tooling ("M1K3's
        // interactive chat palette gained `recent_activity(...)`…") is
        // knowledge about the app, not a fact about the user — left in, it
        // trips the persona's own SELF/WIRING decline on innocent asks that
        // happen to echo a phrase from the memory's description of the
        // tool's output. Filtered at retrieval so legacy rows are covered
        // without a migration.
        let memories = usableMemories(memories)
        guard !memories.isEmpty else { return nil }
        let ordered = memories.sorted {
            ($0.createdAt ?? .distantPast) > ($1.createdAt ?? .distantPast)
        }
        // `-> String` is load-bearing: without it the two-return closure's
        // interpolations infer GRDB.SQL (also ExpressibleByStringInterpolation
        // in this module) and the block renders an SQL debug dump.
        let facts = ordered.map { hit -> String in
            guard let createdAt = hit.createdAt else { return "- \(hit.content)" }
            return "- (learned \(MemoryRecency.phrase(from: createdAt, to: now))) \(hit.content)"
        }.joined(separator: "\n")
        // The conflict clause is part of Tier 1: gemma-4-12B read the dated
        // pair and HEDGED ("either Ardmore or Dublin") until told how to break
        // ties; Qwen resolved on dates alone (memblock probe, 2026-07-30).
        // Header speaks TO the user (2026-09-11 byte-replay: facts written
        // "Kev is…" came back as "Kev's been digging into sci-fi" in a reply
        // addressed to Kev, and titles came back as "[Water with lemon]"
        // cites — 0/12 of either with this wording).
        return "WHAT I KNOW ABOUT YOU (remembered from past conversations. These lines are "
            + "ABOUT the person you are talking to — speak to them as \"you\", never about "
            + "them in the third person. Weave facts in naturally; never cite, quote, or "
            + "bracket a memory. Where facts conflict, trust the most recently learned):"
            + "\n\(facts)"
    }

    /// The generative carve-out — the FIRST rule in BOTH prompt styles, shared
    /// verbatim so the wording can't drift between them (109 review nit; a
    /// pin test asserts both rendered prompts carry this exact text).
    static let generativeCarveOut =
        generativeCarveHead
            + "No tools, no grounding, no citations, no \"found nothing\"; those are for factual questions."

    /// The head both carve-outs share (2026-09-12): "build" and "make" named, a
    /// whole web page named, and the CAN-you question answered by doing it. Byte-
    /// replayed on Lil, n=4: "Pal, build me a website about this conversation"
    /// drew the wiring decline 4/4 on master and came back as the page 4/4 with
    /// this head plus the persona's making line.
    static let generativeCarveHead =
        "- A request to write, build, make, create, code, or compose something — a poem, "
            + "a script, a whole web page — is a task to DO, not a lookup: produce it, complete. "
            + "Asked whether you CAN make it, make it. "

    /// The carve-out when the "hands" (propose_script) are in the palette: still
    /// "just produce it", but a runnable SCRIPT routes to propose_script — a
    /// one-click review-and-install — instead of a code block the user has to
    /// save and chmod. Without this, the plain carve-out above ("just produce
    /// it. No tools") steers the model to PASTE the script and never call the
    /// tool (observed live 2026-08-23, the whole reason the hands looked inert
    /// even with the toggle on). Selected in `groundingBody`; a pin asserts
    /// both styles carry it verbatim when propose_script is offered.
    static let generativeCarveOutWithScripts =
        generativeCarveHead
            + "No grounding, no citations, no "
            + "\"found nothing\", and no tools — with ONE exception: when the user asks "
            + "you to write, create, or make a SCRIPT you could run on "
            + "\(HostPlatform.thisDevice), call propose_script with the full source "
            + "(a one-click review-and-install) instead of pasting it in a code block. "
            + "A web page or a document is not a script: write it as one complete "
            + "```html or ```markdown block. "
            + "Everything else generative — poems, stories, code snippets — is still "
            + "produced directly, no web_search, no lookup_fact."

    /// open_link SHOWS; fetch_page READS. Added 2026-09-04 after Lil, holding a
    /// bare "Opened host" observation, narrated a page it never read (Kev's
    /// dislike); the describe-only rule itself lives in `describeOnlyRouting`.
    /// Offered-only, like every routing line (a pin test asserts presence/absence).
    static let openLinkRouting =
        "- open_link shows a page beside the chat and returns a short brief of it; to "
            + "READ a page in full, use fetch_page."

    /// The same line when fetch_page isn't offered (web off) — a routing line
    /// never advertises a tool the model can't call.
    static let openLinkRoutingNoFetch =
        "- open_link shows a page beside the chat and returns a short brief of it."

    /// A user-given address is a READ, not a search. Live replay 2026-09-04:
    /// "fetch the web site m1k3.app" became web_search("m1k3.app website content
    /// and features") — the rules had only ever framed fetch_page as the way to
    /// read a DIFFERENT search result — and the loop's fallback then blended
    /// corpus chunks about the Android app into its read of the Mac site.
    static let fetchPageRouting =
        "- When the user gives an address — a URL or a domain like example.com — "
            + "read it directly with fetch_page; do not web_search for it."

    /// "What have we been up to this week?" is a READ of the stores (chats,
    /// memories, visitors, pulses, todos) through recent_activity — never a
    /// reconstruction from the history window, which holds one conversation's
    /// tail and nothing of the visitors or the heartbeat (2026-09-10).
    /// Offered-only, like every routing line (RecentActivityRoutingTests).
    ///
    /// 2026-10-09: "What were the busiest days this week?" drew a clarifying
    /// question from Lil (Qwen3.5) — "your calendar, a team, web traffic?" —
    /// in ~6/16 trials instead of the call (`tool-recent-busiest`). The second
    /// sentence settles the ambiguity in the rule itself: busy here means
    /// activity on this device, and the tool is the answer, not a question.
    static let recentActivityRouting =
        "- For what happened lately on \(HostPlatform.thisDevice) — recent chats, new memories, "
            + "visiting agents, heartbeat pulses, todos, how busy it's been — call recent_activity (window: today, "
            + "yesterday, or N days); do not reconstruct it from this conversation. "
            + "\"Busy\", \"busiest\" or \"most active\" days means activity on \(HostPlatform.thisDevice): "
            + "call recent_activity straight away; do not ask which kind of busy they mean."

    /// The web route (2026-09-12). Byte-replayed on Lil, n=4 per probe, master →
    /// this line plus the persona's matching bullet: "What's the newest Claude
    /// model?" 0/4 → 4/4 web_search; "Who won the All-Ireland hurling final this
    /// year?" 0/4 → 4/4 (it answered from memory that the final "hasn't occurred
    /// yet"). Injected notes had been suppressing the search, hence "even when
    /// notes were injected above". Residual: "How about OpenAI's Astra model?"
    /// stays 0/4 — Lil is sure it knows, and no wording moved it.
    static let currentWorldRouting = currentWorldRouting(notes: .above)

    /// Where the turn's notes sit relative to the rules: after them in the
    /// native layout, before them in the ReAct floor's stable-first one.
    enum NotesPlacement {
        case above
        case below
    }

    /// The web route, worded for where the notes are (the native wording is the
    /// byte-replayed one; the ReAct floor's only swaps "were injected above" for
    /// "appear below", because there the rules come first).
    static func currentWorldRouting(notes: NotesPlacement) -> String {
        let notesClause = switch notes {
        case .above: "even when notes were injected above"
        case .below: "even when notes appear below"
        }
        return "- For current or external information — weather, news, prices, results, anything "
            + "happening now or this year, the newest or latest of anything, or a name you don't "
            + "recognise — use web_search, \(notesClause): your notes hold the "
            + "past, not what's on now. Before saying something doesn't exist or hasn't happened, search."
    }

    /// Attached ONCE whenever a page tool is offered (a duplication pin asserts
    /// on the assembled prompt): describe only what actually came back.
    static let describeOnlyRouting =
        "- Describe a page only from what a tool returned — if it could not be read, "
            + "say so instead of describing it."

    /// The page-tool rules — search-deepen, direct address, open_link, and the
    /// shared describe-only line — each offered-only; empty when no page tool is offered.
    static func pageToolRouting(toolNames: Set<String>, hasWebSearch: Bool) -> String {
        let hasFetchPage = toolNames.contains("fetch_page")
        let hasOpenLink = toolNames.contains("open_link")
        var lines: [String] = []
        if hasWebSearch, hasFetchPage {
            lines.append(
                "- web_search returns snippets AND automatically reads the "
                    + "top result's page for you; after a search, use fetch_page only to read a "
                    + "DIFFERENT result in full, then conclude from the page text."
            )
        }
        if hasFetchPage {
            lines.append(Self.fetchPageRouting)
        }
        if hasOpenLink {
            lines.append(hasFetchPage ? Self.openLinkRouting : Self.openLinkRoutingNoFetch)
        }
        if hasFetchPage || hasOpenLink {
            lines.append(Self.describeOnlyRouting)
        }
        return lines.map { "\n" + $0 }.joined()
    }

    /// `ambient`: what's open beside the chat (BrowserContext.render), placed
    /// between the remembered facts and the rules — present only while the
    /// review panel shows a page, so every pinned prompt is unchanged when nil.
    /// `todos`: the rendered OPEN TODOS block, after the remembered facts and
    /// before what's open beside the chat — the same nil-is-byte-identical rule.
    private static func groundingBody(
        chunks: [ChunkHit], memories: [ChunkHit], toolNames: Set<String>, style: PromptStyle,
        now: Date, ambient: String? = nil, todos: String? = nil
    ) -> String {
        let sections = groundingSections(
            chunks: chunks, memories: memories, toolNames: toolNames, now: now, ambient: ambient, todos: todos
        )
        return (sections + [rules(toolNames: toolNames, style: style)]).joined(separator: "\n\n")
    }

    /// The RULES block for a palette — offered-only routing lines, the carve,
    /// the loop-specific format lines. Depends on nothing but the palette and
    /// the style, which is what lets the ReAct floor prewarm it.
    static func rules(toolNames: Set<String>, style: PromptStyle) -> String {
        let hasWebSearch = toolNames.contains("web_search")
        // Every routing line names only tools actually offered THIS turn —
        // the self-query gate withholds search_knowledge, and a rule that
        // advertises an uncallable tool invites a doomed dispatch attempt.
        let hasSearchKnowledge = toolNames.contains("search_knowledge")
        let webRoute = Self.currentWorldRouting(notes: style == .react ? .below : .above)
        var routing = switch (hasWebSearch, hasSearchKnowledge) {
        case (true, true):
            webRoute + " search_knowledge only "
                + "finds documents already stored on \(HostPlatform.thisDevice)."
        case (true, false):
            webRoute
        case (false, true):
            "- search_knowledge only finds documents already stored on "
                + "\(HostPlatform.thisDevice). You have no web access — if the stored knowledge can't "
                + "answer, say so plainly; do not guess."
        case (false, false):
            "- You have no web access — if you don't know, say so plainly; "
                + "do not guess."
        }
        routing += Self.pageToolRouting(toolNames: toolNames, hasWebSearch: hasWebSearch)
        if toolNames.contains("recent_activity") {
            routing += "\n" + Self.recentActivityRouting
        }
        if toolNames.contains("lookup_fact") {
            routing += "\n- Stable, well-known facts (who wrote a famous book, a "
                + "capital city, basic science — never the newest of anything) you can just "
                + "answer from what you know "
                + "— you're reliable there. Use lookup_fact only when you're genuinely "
                + "unsure, the detail is obscure or easy to mix up, or it could have "
                + "changed over time; then cite its Source."
        }
        // The hands reshape the generative carve-out: a runnable script routes
        // to propose_script, not a pasted code block (2026-08-23 live fix).
        let carveOut = toolNames.contains("propose_script")
            ? Self.generativeCarveOutWithScripts
            : Self.generativeCarveOut
        // Both styles' small-talk line still says "pick up one real thread (… a memory of
        // them, the hour)". Lil and Big read it against a real history; Mini, handed small
        // talk here instead of the plain route, would invent a past again (#428). If the
        // router's chat verdict ever loosens, take the clause out for Mini here too.
        return switch style {
        case .react:
            """
            RULES:
            \(carveOut)
            - Use tools proactively. When a question could benefit from a lookup, \
            search, or check — call the tool rather than guessing. Combine multiple \
            tool calls across iterations when the question has several parts.
            - Pure small talk — greetings, banter — needs no tools or knowledge: \
            reply starting with "CONCLUSION:", in your own voice, picking up one \
            real thread (what they said, a memory of them, the hour). A question about the \
            current world is NOT small talk, even phrased casually.
            - If the KNOWLEDGE already fully answers the question, reply \
            starting with "CONCLUSION:" — citing it directly.
            - Cite knowledge sources inline with citation tokens like \
            [Title §heading]; never invent citations.
            - Never present a fact, figure, or date you can't ground or verify \
            as certain; if you're unsure, say so plainly. Honesty beats a confident guess.
            - If a search or lookup comes back empty or fails, answer with explicit \
            uncertainty — name what you couldn't confirm — rather than presenting a guess as fact.
            - Never repeat a tool call with the same argument.
            - Questions about yourself — your configuration, design, or abilities — \
            are answered from your persona; never search stored documents for them.
            \(routing)
            """
        case .native:
            """
            RULES:
            \(carveOut)
            - Use tools proactively. When a question could benefit from a lookup, \
            search, or check — call the tool rather than guessing. Call multiple \
            tools in a single turn when the question has several parts.
            - Pure small talk — greetings, banter — needs no tools or knowledge — reply in \
            your own voice and pick up one real thread (what they said, a memory of them, the \
            hour). A question about the current world is NOT small talk, even phrased casually.
            - If the KNOWLEDGE above fully answers the question, answer from it directly.
            - Cite knowledge sources inline with citation tokens like \
            [Title §heading]; never invent citations.
            - Never present a fact, figure, or date you can't ground or verify \
            as certain; if you're unsure, say so plainly. Honesty beats a confident guess.
            - If a search or lookup comes back empty or fails, answer with explicit \
            uncertainty — name what you couldn't confirm — rather than presenting a guess as fact.
            - Never repeat a tool call with the same argument.
            - Questions about yourself — your configuration, design, or abilities — \
            are answered from your persona; never search stored documents for them.
            \(routing)
            """
        }
    }

    /// The turn's own sections, in order: the knowledge head, what M1K3 knows
    /// about the user, open todos, what's open beside the chat. nil sections
    /// are dropped, so an absent block is byte-identical to no block.
    private static func groundingSections(
        chunks: [ChunkHit], memories: [ChunkHit], toolNames: Set<String>,
        now: Date, ambient: String?, todos: String?
    ) -> [String] {
        let head: String
        if chunks.isEmpty {
            head = toolNames.contains("search_knowledge")
                ? "No stored knowledge was injected — the user's documents are "
                + "NOT in this context. If the question could concern their "
                + "stored documents, calls, or notes, call search_knowledge; "
                + "otherwise answer from what you genuinely know — and if you "
                + "don't, say so plainly rather than guessing."
                : "No stored knowledge matched this question."
        } else {
            let knowledge = chunks.enumerated().map { index, hit in
                "\(index + 1). \(ChatPromptBuilder.citationLabel(for: hit))\n\(hit.content)"
            }.joined(separator: "\n\n")
            // The hedge is deliberate and it is the cheap half of the fix for a
            // real failure (2026-08-12): asked what he had for dinner on 3 March,
            // M1K3 retrieved a fragment of a SCREENPLAY the user had stored and
            // narrated it — "a pomegranate being worked on by the High Priestess"
            // — before correctly saying it didn't know. Retrieval returns the
            // least-bad match for any question, so the head must not present it as
            // material the question is about. The empty branch above already tells
            // the model to say so plainly; this tells it these excerpts may have
            // nothing to do with the question at all.
            head = "KNOWLEDGE (excerpts from the user's own documents, calls and "
                + "notes, retrieved by similarity — they may be irrelevant to this "
                + "question; use only what genuinely answers it, and ignore the "
                + "rest rather than working it into the answer):\n\(knowledge)"
        }
        return [head, memoryBlock(memories, now: now), todos, ambient].compactMap { $0 }
    }
}

/// Holds the URLs a turn's provenance blocks cited until ChatSession drains them (#839).
final class CitedURLLedger: Sendable {
    private let urls = Mutex<[String]>([])

    func note(_ more: [String]) {
        urls.withLock { held in
            for url in more where !held.contains(url) {
                held.append(url)
            }
        }
    }

    func drain() -> [String] {
        urls.withLock { held in
            defer { held = [] }
            return held
        }
    }
}

/// The turn's kept passages that its answer was written without.
final class UnreadSourcesLedger: Sendable {
    private let unread = Mutex<Set<UUID>>([])

    func note(_ chunks: [ChunkHit]) {
        unread.withLock { $0.formUnion(chunks.map(\.chunkID)) }
    }

    func drain() -> Set<UUID> {
        unread.withLock { held in
            defer { held = [] }
            return held
        }
    }
}

/// Holds whether a turn's web search brought nothing back until ChatSession drains it.
final class SearchMissLedger: Sendable {
    private let missed = Mutex(false)

    func note() {
        missed.withLock { $0 = true }
    }

    func drain() -> Bool {
        missed.withLock { held in
            defer { held = false }
            return held
        }
    }
}
