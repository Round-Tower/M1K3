//
//  AppCore.swift
//  M1K3iOS / M1K3visionOS — the shared adaptive shell's composition root
//
//  The iOS/visionOS sibling of the macOS `AppEnvironment`: it wires the SAME
//  protocol-seam package graph (`swift test`-covered) into one observable object
//  the SwiftUI screens read. It deliberately does NOT touch the macOS
//  AppEnvironment — that's the shipping product's composition root, AppKit-bound
//  and only tested through the Mac app. Instead this is a fresh, mobile-native
//  root that wires the portable targets (Knowledge, Memory, Inference, MLX, Chat,
//  Agent, AgentTools, Avatar). Everything here is a thin assembly of types the
//  package already tests — no business logic lives in the app target.
//
//  What's wired (Phase A — the spine): KnowledgeStore + hybrid RAG, the temporal
//  MemoryStore, the swappable inference slot (Mini = Apple Foundation Models,
//  Lil = MLX Qwen3-4B), the always-on tool-calling `AgentRAGResponder`, a
//  persisted `ChatSession`, `DocumentIngester`, and the pixel-face avatar.
//  Voice-first mode is wired as of 2026-07-29 (AppCore+Voice: the shared
//  VoiceLoopController over AppleSpeechTranscriber + AVSpeechProvider).
//  NOT wired (Phase B+, device/runtime-gated): the in-app MCP server, call
//  intelligence, WhisperKit. The mobile ladder tops out at Lil
//  (BrainTier.recommended(platform: .mobile)): recommended from 16 GB, offered from the 8 GB class.
//
//  Signed: Kev + claude-opus-4-8, 2026-07-06, Confidence 0.75 (compile-verified
//  for iOS/visionOS; on-device RUN is the Phase-B verify-owed — MLX needs Metal,
//  which the simulator can't run). Prior: Unknown.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — voice output goes behind the Mac's SwappableSpeechProvider façade:
//  Built-in stays the default, M1K3 Voice (Kokoro/MLX) is a Settings pick that downloads once (AppCore+VoiceOutput),
//  restored on launch only when already staged (VoiceTierRestore).
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the tool palette goes through the shared ToolPalettePolicy
//  (availability-gated, same rule as the Mac) so both shells derive it from one rule.
//  Review: Kev + claude-fable-5.1, 2026-09-05 — a device with no local brain fronts the paired Mac on its own
//  (after pairing + at launch, MobileBrainMenu.hasLocalBrain). Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — launch restore chains `easedToOfferedMini(afm:)` BEFORE the memory
//  floor: a persisted Mini on a blocked device becomes pocket (and back when AFM returns); below pocket's floor it
//  eases to Mini and the Home-only path takes over. Verified on the 3 GB iPad: pre-floor build eased to pocket,
//  downloaded 632 MB and warmed ("Mini ready"), then died on the first generation (Metal compiler); the floored
//  build launches without touching MLX. Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-06 (2) — `historyBudgetProvider` + a capped `maxTokens` on both MLX
//  provider sites, the Mac's HistoryBudgetPolicy wiring mirrored: pocket's 8k window gets its clamp on the phone
//  too (PR #234 review 6). Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-06 (3) — the restore runs `BrainRestoreConsent` (#237): an eased pick
//  that would download is offered (`pendingBrainDownloadOffer`), not started; staged-ness via LocalModelInventory.
//  Confidence now 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-07 — the store root routes through `ScreengrabHarness.dataRoot` (a sibling root under
//  M1K3_SCREENGRAB=1) and the demo persona seeds there: history before ChatSession, knowledge as a launch task.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — Brain at Home pairing is harness-aware too (in-memory key store, the
//  restore skipped): review caught the real paired Mac's name + PSK reaching the iOS brain-at-home plate.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `stopResponding()` for the Send button's Stop face. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-09 — `transcriber` is `any TranscriptionProvider` so the screengrab open mic can stand in
//  (the iOS half of the Mac's seam). Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-11 — `recentMemoryTitles` drops wiring-shaped self notes
//  (#286) like the Mac chip gatherer; the mobile twin had been missed (review 5 on #288).
//
//  Review: Kev + claude-fable-5.1, 2026-09-15 — the App Store rating ledger (ReviewPromptLedger); a completed answer counts toward the ask.
//  Review: Kev + claude-fable-5.1, 2026-09-15 (2) — a stopped answer is not a win; voice turns count too (AppCore+Voice) — local review fold.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `thinkingModeProvider` via the shared ThinkingModeResolver (#198):
//  voice turns fast, chat auto.
//  Review: Kev + claude-opus-5-5, 2026-09-25 — `mlxAvailable` also refuses Apple GPU family 5 (MLXRuntimeSupport): an iPad 8th gen
//  trapped warming M1K3 Voice; A12X/A12Z iPad Pros pass the brain memory floor but share that GPU. A stage left behind is
//  discarded at launch. Verify-by-launch on the A12 iPad. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — records the device's AFM window at launch
//  (AppleFoundationModelsProvider.recordDeviceContextWindow), whatever brain is selected.
//  Review: Kev + claude-opus-5-5, 2026-10-04 — egressClauseProvider (#482): web search + the Home brain
//  (a live `homeBrainLive` mirror of `homeBrainActive` — the persisted flag missed a phone with no local
//  brain). Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `photoMemory` (caption memory) + the delete-cascade wiring.
//  Compile-checked; verify-by-launch owed.
//  Review: Kev + claude-opus-4-6, 2026-10-12 — PCC as a brain tier on iOS: `privateCloudBackend` (static,
//  live or echo in DEBUG), `privateCloudStatus`, `privateCloudState`,
//  `refreshPrivateCloudStatus()`, `privateCloudSendAllowed()`, `sendPrivateCloud(_:includeConversation:)`.
//  EgressFacts carries `privateCloudOffered`. Confidence 0.75 (compile-verified; verify-by-launch owed).
//  Review: Kev + claude-opus-4-6, 2026-10-12 — Bug fixes: removed dead `privateCloudEnabledKey` /
//  `privateCloudEnabled()` (the Settings toggle now writes `ChatEgressConsent.defaultsKey`, matching
//  the Mac's PrivacySettingsPane); `privateCloudSendAllowed()` no longer double-gates (the rung
//  already reads `chatEgressAllowed`). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — the PCC pick moved here from ChatScreen's view state
//  (`privateCloudArming`, persisted on every change), so Settings' brain list can pick it and Chat
//  routes on it. `pickPrivateCloud(_:)` is the phone's one control: the yes and the pick together.
//  #585 shipped the sheet with nothing that armed it. Confidence 0.8 (verify-by-device owed).
//  Review: Kev + claude-fable-5.1, 2026-10-13 — `privateCloudSendAllowed` no longer requires `isReady`: PCC
//  needs no brain on this device, and the guard kept sends disabled while Lil warmed. A PCC failure's
//  local fallback still needs the local brain and says so through the rung's notice. Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-13 (pre-push review fold) — the egress key MIRRORS the pick: every
//  turn-off (decline, Home or a phone brain, the rung vanishing) clears the stored yes, not only
//  `pickPrivateCloud(false)` (security-auditor: "Keep it on this iPhone" left `chatEgressAllowed` true).
//  `refreshPrivateCloudStatus` reconciles the pick with the control, so an org switch flipped while the
//  chat screen is unmounted still ends it. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-10-13 — Built-in speaks in the best installed system voice (#584):
//  `BestSystemVoice.pick` once at launch onto `builtinSpeech.defaultVoiceIdentifier`; nil leaves the
//  system default. Logged (.notice, the identifier only) so a device read says which voice won.
//  Confidence 0.8 (which voices a phone lists is verify-by-device).
//  Review: Kev + claude-opus-5-5, 2026-10-13 — doc only: the reviewLedger note now counts the bubble's thumbs-up
//  (the phone has one since this date). Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-13 (#597 follow-up) — `chat.residentBrainName` stamps each answer with
//  `answeringBrainName` ("Brain at Home" when Home fronts), as the Mac does: ratings named the brain selected at
//  tap time, so Home answers read as Lil/Mini and a later switch re-labelled earlier answers. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — TestFlight 505, "Lil Waking seems to hang at 0%": `brainStall` (a
//  DownloadStallWatch fed by the warm's progress, reset per warm) lets the chat row name a stalled download, and
//  `isDownloadingBrain` drives the root's keep-awake. Confidence 0.75 (verify on the phone).
//  Review: Kev + claude-opus-5.5, 2026-10-12 — earcons on the iPhone (Kev's list: "Sound effects & earcons"): the shared
//  player with the Mac's key and volume; outside voice mode each one plays under an AMBIENT session (mixes with the
//  user's music, honours the silent switch), where the default solo-ambient would stop their music for a click; a
//  typed answer lands with `.answerLanded`, a failure with `.error`. Confidence 0.7 (the sound is verify-on-device).
//  Review: Kev + claude-opus-5.5, 2026-10-12 — a launch breadcrumb: `background resources: gpu=` (the iPhone 17 Pro says
//  false, so background Lil turns are off the table on iPhone today). Confidence 0.95.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — Live Activities slice 1 (Kev: Apple's progress UI): a brain download is
//  its own step, to disk via BrainWeightsFetcher and carried by iOS when the person leaves (ContinuedDownloadTask);
//  the weights load only in the foreground (MLX traps on background Metal), so one finished in the background loads
//  on return. A cancel from the system UI is a .failed "Download stopped", never retried by a foreground bounce.
//  Confidence 0.6 (the background run is verify-on-device).
//  Review: Kev + claude-opus-5.5, 2026-10-12 — chat auto-speak (AppCore+AutoSpeak; Kev: "voice on with Kokoro"): a session
//  begins before each send, Stop also stops the voice (`isSpeakingAnswer` keeps Stop showing while it talks), and an
//  earcon never flips the session mid-answer. Voice mode's first listen defers to its chime. Confidence 0.65.
//  Review: Kev + claude-opus-5.5, 2026-10-15 — `downloadWeights`' progress closure captures `self` weakly itself, the
//  house pattern (AppEnvironment+Downloads): the inner `[weak self]` alone left the outer closure holding it strongly,
//  and the compiler warned. Same behaviour. Confidence 0.9 (the iOS build's warning is gone).
//  Review: Kev + claude-opus-5.5, 2026-10-15 (pre-push review fold) — `autoSpeakGeneration` and `answerAudioHeld`: an
//  auto-speak session's end touches only what it still owns, and the answer's duck is held from its first sentence
//  (AppCore+AutoSpeak). Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-15 (pre-push review fold) — a Private Cloud turn gets the local send's
//  on-device hooks: an auto-speak session (after the gate, before the send) and the turn earcon (`playTurnEarcon`,
//  shared with `send`). Speak answers was silent on PCC, and a half-read answer talked over it. Nothing new leaves:
//  the consent gate and the request are untouched. Confidence 0.75 (verify on an iOS 27 phone with PCC).
//  Review: Kev + claude-opus-5.5, 2026-10-15 (pre-push review fold) — `downloadWeights` checks the disk
//  (`LocalModelInventory.requireComplete`) before telling iOS the continued download succeeded: offline, the fetcher
//  returns instead of throwing, and the Lock Screen said done with no weights. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-15 (pre-push review fold) — `brainDownloadContinues` follows the task
//  (ContinuedDownloadTask's `onCarry`), not the submission: after a foreground expiry the screen stays awake again and
//  the row stops promising the download survives leaving. Confidence 0.7 (verify on the phone).
//  Review: Kev + claude-opus-5-5, 2026-10-16 — the responder reads the voice turn's room line (`voiceClauseProvider`).
//  Confidence 0.7 (verify on the phone).
//  Review: Kev + claude-opus-5-5, 2026-10-16 — the history provider passes `spoken`, mirroring the Mac. It only bites
//  on Big, which mobile excludes, so phone behaviour is unchanged.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — `liveHistoryBudget()` mirrors the Mac's, feeding the replay and
//  ChatSession's rolling distillation trigger (#629). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — Brain at Home carries no image (its route is a text prompt), so a
//  photo sent there was answered unseen: `imagesAccepted` offers none while Home answers, photo memory declines by
//  name (`declineReason`), and the responder's brain name is blank on Home (the identity line said "thinking with
//  your Mini brain — running entirely on this iPhone"). Confidence 0.7 (verify on the phone).
//  Review: same day (privacy wording, review fold) — the egress clause's "Private Cloud Compute is offered" follows
//  the brain-list row (`PrivateCloudRung.pickerControl`), so the org policy switch hides it as the Mac's does.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #750: `snag` beside the rating ledger (AppCore+Snag); the
//  SessionGuard itself lives in the app struct, which marks before this class builds. Confidence unchanged.
//  Review: Kev + claude-fable-5.2, 2026-11-09 — #768, the look: `lookCamera`, the `looker` accessor (the on-device
//  slot, never the cloud or Home), the shared `attachmentStore`, and `settleTypedTurn`, `send`'s tail lifted out
//  unchanged so a look lands on the avatar, the earcon and the rating ledger the same way (AppCore+Look).
//  Confidence 0.7 (verify on the phone).
//  Review: Kev + claude-fable-5.2, 2026-11-09 (review fold) — `isLooking`: one look at a time, from either door.
//  Review: Kev + claude-fable-5.2, 2026-11-10 (#768 follow-ups) — the tool palette leaves the web trio out for the
//  turn straight after a look (`LookAftermath.withholdsWeb`, set by ChatSession.send). Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-10 — `chat.adopt(attachmentStore:)`: every attached photo went blank on
//  Kev's phone after a reinstall (the files were there; the saved absolute paths were not). Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — `stopForBackground`: an on-device answer in flight is stopped at the
//  background exit so the shed really frees the brain (BackgroundExitPolicy). Confidence 0.8.
//  Review fold: the shed keeps a weak hold, and the return takes a still-loaded brain back instead of loading again,
//  whoever kept it (a turn cut before its first token, a title, a distillation).
//  Review: Kev + claude-opus-5.5, 2026-11-14 — `keep(_:)`: "Keep this" files a read's text in Documents with the
//  ingest banner (the read itself is AppCore+Read). Compile-checked; owes a try in the hand.
//  Review: Kev + claude-opus-5.5, 2026-11-16 (#858) — `stopTurnForInactive` stops an on-device answer at .inactive; `releaseForBackground` waits (bounded) for the turn to exit before `shedBrain` releases memory. Confidence 0.7; owes a phone check (see BackgroundExitPolicy).
//  Review: Kev + claude-opus-5.5, 2026-11-16 (merge of #858 with the Live Activity) — `stopTurnForInactive` tells the
//  Live Activity "Paused" before it stops the turn; the paused notice waits for the true background.
//  Review: Kev + claude-opus-5.5, 2026-11-14 (the summoned pass on #833) — Keep's banner comes from
//  `ReadSource.keptStatus`, which names the part kept when the cap cut the text. Compile-checked.
//  Review: Kev + claude-opus-5.5, 2026-11-15 — `voicePage` + `pageControl` (#839): the page voice mode can open
//  beside the face, the handle its spoken scroll / back commands drive (AppCore+VoicePage), and the cited-source cache.
//  Compile-checked.
//  Review: Kev + claude-opus-5.5, 2026-11-16 — `turnActivity` + the begin/end hooks in `send` and `sendPrivateCloud`, and
//  `stopForBackground` tells the Live Activity first (Paused for a stopped turn, a background-task grace for one that
//  runs elsewhere). Compile-checked; owes a try on a phone.
//  Review: Kev + claude-opus-5.5, 2026-11-17 (#862) — `releaseForBackground` also waits on `MLXBrainProvider.evaluating`
//  (a title or a distillation the exit does not stop). Phone check owed.
//  Review: Kev + claude-opus-5.5, 2026-11-17 — the exit's stops ask `turnUsesThisDevicesGPU` (the route, read off the
//  session's streaming answer), so a Private Cloud answer with Lil loaded runs on in the background instead of being
//  stopped and shown Paused, while a failed one's local fallback is still stopped like any Lil turn.
//  Review: Kev + claude-opus-5.5, 2026-11-17 — `warmPersonaPrefix`: after every ready brain (launch, pick, the return
//  after a shed) the plain persona prefix is built in front, when cool, waiting while someone is answered; the shed
//  cancels it. The phone never warmed, so every first turn after a return built it (first word 6.8 s that evening).
//  Compile-checked; the gain is owed on the phone (the `persona prefix warmed` line after `brain warm: Lil ready`,
//  and no `persona prefix built` inside the next turn).
//  Review fold: a look counts as busy too, and a pick or Home cancels the outgoing brain's warm. Open: a look or a
//  palette turn started while the build is already on the GPU waits up to ~4 s behind it; a build caught by
//  `.inactive` is refused and lost (caught, logged). Both owed on the phone; neither is worse than a cold first turn.
//  Review: Kev + claude-opus-5.5, 2026-11-18 (#864 review fold) — a Private Cloud turn left running in the
//  background can fail there; its local fallback starts only in front or off this GPU
//  (BackgroundExitPolicy.mayRunLocalFallback, ChatSession.mayRunLocalFallback), else the notice says Lil can't
//  answer in the background and asks again on return.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — every tier-to-folder site (restore consent, the launch slot, the
//  re-pick guard, the warm, the return's take-back) goes through the WeightsRefresh resolver; the warm's ready
//  refreshes the update row.
//  Review: Kev + claude-opus-5.5, 2026-11-18 (pre-push review fold) — selectBrain clears the update row; a shed
//  brain on the old weights is released before the new ones load; the warm's download check reads .complete.
//  Review: Kev + claude-opus-5.5, 2026-11-18 (Kev: remove the chat's splash-screen questions, they come out odd and
//  M1K3 quotes them oddly) — recentMemoryTitles (the chips' only reader) is gone.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: brainNote and the Documents ingest status lines are
//  String(localized:) (the ingest line as whole sentences, not a joined fragment). English unchanged. The brainLoad
//  .failed message and "Brain at Home" stay English: AppStateLine renders them into the model's prompt.
//  Review: claude-opus-5-5, 2026-11-19 — build stage: Int arguments go in as String, because a localized Int
//  interpolation groups digits ("3,060") where the old plain String did not.
//  Review: Kev + claude-opus-5-5, 2026-11-19 — `replyLanguageClauseProvider`, the Mac's wiring mirrored: the reply
//  comes back in the turn's language, else the device's. Confidence 0.7 until the language arm reads it.
//  Review: claude-opus-5-5, 2026-11-20 — localisation wave one: the AppleSpeechTranscriber listens in `SpeechLocalePolicy.forThisApp`, English
//  whatever the interface language (a translated app turns `Locale.current` German; voice stays English until
//  Phase 2). English locales unchanged. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — the reply-language clause takes `voiceLanguage` on a voice turn
//  (voice mode active): a short spoken turn falls back to the voice's language, not the device's. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — a non-English answer is spoken by the best installed on-device voice, not Kokoro's English G2P: the language is decided once per answer (SpokenAnswerLanguage) and rides the utterance. English is byte-identical. Confidence 0.7; verify-by-launch owed.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — `thinkingShapeProvider`, the Mac's `-thinkingShape` arm mirrored
//  (unset = off). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-20 — Lil reasons in steps here too (Kev: "the same everywhere"); the
//  A/B was Mac-only, so the phone's read is owed in the TestFlight notes. Confidence 0.75.
//  Review: claude-opus-5-5, 2026-11-20 — the chat-history and memory-graph opens log WHY they failed (`ErrorChain`
//  domains and codes) instead of `try?`: a failed open made chat non-persistent or the graph go quiet, unseen.
//  Review: claude-opus-5-5, 2026-11-21 — `MLXGuardedEvaluation.installRecordingHandler()` at launch, beside the
//  memory budget: an MLX error outside every scope writes its message to the ledger before it traps. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-22 — the age band reaches this responder, as on the Mac: under 16 the palette
//  and the privacy facts have no web, and minors get the age clause. The review notes promised both; this shell read
//  neither. Confidence 0.8 (IOSAgeWiringScanTests; device try owed).
//  Review: Kev + claude-opus-5-5, 2026-11-23 — 1.6 code beside the chat: `artifact` (what ChatScreen shows) and the
//  landed-answer hook after a typed send (AppCore+Artifact). Device try owed. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-11-26 — voice behind the lock (AppCore+VoiceBehindLock): the slot points at
//  the brain that answers there (`pointSlotBehindLock`, after the shed, never persisted) and comes back on the
//  return (`restoreSlotAfterLock`). `chosenBrainRunsOnThisGPU` reads the choice, not the load. A warm that lands
//  behind the lock is let go like a shed (no GPU work there, its persona prefix included), and the background stop
//  lets the system voice finish its sentence when a conversation stays. Confidence 0.75: the phone run is the proof.
//  Review: Kev + claude-opus-5-5, 2026-11-29 (Kev: "Fixed true answer") — `fixedEgressFactsProvider`: Pocket answers a
//  plain "what leaves?" ask with the live facts (`liveEgressFacts`, now one builder for the clause and the answer),
//  only when Pocket really answers (the key, MLX on this GPU, no Home). `mlxSupport`/`mlxAvailable` are
//  nonisolated (an immutable read) so the responder's closure can ask. Confidence 0.8: voice reading it is owed.
//  Review: Kev + claude-opus-5.5, 2026-11-30 — first-run download UX (#919): `retryBrainDownload` (Try again = a
//  re-tap in Settings; `warmForForeground` still never retries a `.failed` brain), `brainETA` + `isFetchingBrainBytes`
//  (size and time left in chat), and `readyNudge` (an opt-in local notice when the download lands with the app not in
//  front, including a download iOS carried). Device try owed. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-12-02 — the brain-arrival beat (`applyBrainArrival`, `BrainArrivalTracker`): the
//  avatar walks while a brain loads and a downloaded one lands with a beat; moved here from ChatScreen on review.
//  Review: Kev + claude-opus-5.5, 2026-12-01 (#929) — warms run one at a time through `BrainWarmQueue`: an MLX load
//  can't be cancelled, so re-picking Lil mid-load used to build a second 2.9 GB provider beside the first (4.7 GB on
//  Kev's 17 Pro) and a third pick got the app killed. Each warm now waits for the previous one to end; a superseded
//  warm bails at its generation check. Confidence 0.8: rapid picks on the phone are owed.
//  Review: Kev + claude-opus-5.5, 2026-12-02 (#929) — Kev's rapid Lil picks on the 17 Pro survived. The progress hop
//  inside the load drops a weak capture that changed nothing (the queued warm already holds `self`). Review fold: the
//  foreground gate now guards every load (a queued warm whose turn comes in the background, weights on disk, waits for
//  the return), and Stop in the system's progress UI cancels only the warm its download belongs to. Confidence now 0.85.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 31) — `ingest(url:)` hands the URL to the
//  ingester, which reads the file off the main actor; the read used to block the UI for a large file. Confidence
//  0.8, not tried on a device.
//  Review: claude-opus-5-6, 2026-12-26 — a cold launch with Lil never loaded it: the warm ran before the scene was
//  active, was put off, and the return took the empty provider for a loaded brain (`loadOwedInFront`). In 1.6.1 and
//  1.6.2 (#934). Also `readout`: which answer is being read, for its Stop. Confidence 0.85.
//  Review: Kev + antigravity, 2026-12-27 — #721 forwards distillation titles, PhotoMemory `onRemember`,
//  and BrainServe/remember beats to `avatar` on iOS/visionOS. Confidence 0.8 (mobile CI build + verify-on-device).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — Lil on 8 GB devices: the restore starts on Mini after a session that
//  ended with Lil at work, the warm checks memory before loading it, and the floor's note states box figures
//  (AppCore+LilSafety). Confidence 0.6: Simulator-built only; a load, a refusal and a kill on a device are owed.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 (review fold) — one load at a time, followed until it ends (`loads`);
//  the app is looked at again after the memory check; the launch follows `LilLaunch`; the M1K3 voice waits for
//  Lil on 8 GB. Confidence 0.65: device-owed.

import AVFoundation
#if os(iOS)
    import BackgroundTasks
#endif
import Foundation
import M1K3Agent
import M1K3AgentTools
import M1K3Avatar
import M1K3BrainLink
import M1K3Chat
import M1K3Diagnostics
import M1K3Inference
import M1K3Knowledge
import M1K3KnowledgeTools
import M1K3Kokoro
import M1K3LanguageModel
import M1K3LogCore
import M1K3Memory
import M1K3MemoryChatBridge
import M1K3MLX
import M1K3Preview
import M1K3Screengrab
import M1K3Voice
import Metal
import Observation
import os
import SwiftUI
import Synchronization

@MainActor
@Observable
final class AppCore {
    // MARK: - Stores & pipeline (all portable package types)

    let store: KnowledgeStore
    /// The temporal memory graph — atomic facts + typed edges, SEPARATE from the
    /// RAG corpus. Best-effort: a hiccup opening it leaves memory read/recall inert.
    let memoryStore: MemoryStore?
    /// Hashing embeddings for v1 (offline, instant, self-consistent vector space).
    /// Semantic MLX embeddings — a ~600 MB download — are a Phase-B follow behind
    /// the same `EmbeddingService` seam. The runtime swap façade
    /// (`SwappableEmbeddingService`) now lives in M1K3Knowledge (shared with the
    /// Mac app), so wiring it here when the MLX embedder lands is a one-liner.
    let embedder: any EmbeddingService
    let ingester: DocumentIngester
    let chat: ChatSession
    /// The Live Activity for a long answer or read (iOS; an inert shell elsewhere). TurnActivityPolicy decides.
    let turnActivity = TurnActivityDriver.live()
    /// "Remember this photo" (caption memory): the same shared model as the Mac. Lazy because its
    /// closures read `self`; the provider is the swappable slot (it forwards ImageCaptioning).
    @ObservationIgnored lazy var photoMemory = PhotoMemory(
        provider: { [unowned self] in activeProvider },
        tier: { [unowned self] in selectedBrain },
        ingester: ImageCaptionIngester(store: store, embedder: embedder),
        // The Mac's brain can't caption over Brain at Home: say so instead of the slot's generic throw.
        declineReason: { [unowned self] in
            homeBrainActive
                ? String(
                    localized: "Brain at Home can't remember photos yet.",
                    comment: "Shown when 'Remember this photo' is tapped while the paired Mac's brain answers"
                )
                : nil
        }
    )
    /// The pixel-cube companion, shared verbatim with the Mac app (AvatarView).
    let avatar = AvatarController()
    /// The App Store rating ledger (ReviewPromptPolicy's facts). Completed turns
    /// and, since 2026-10-13, a liked answer (the bubble's thumbs-up) carry the
    /// signal; ChatScreen alone consumes a due prompt. Silent under the screengrab harness.
    let reviewLedger = ReviewPromptLedger(
        storage: UserDefaults.standard,
        version: ReviewPromptLedger.marketingVersion(),
        suppressed: { ScreengrabHarness.current.isActive }
    )
    /// The last session didn't close cleanly (#750; the app struct's SessionGuard says so): the
    /// one-time offer on the chat screen (SnagNoteHost).
    var snag: SnagNote?

    // MARK: - Voice-first mode (system providers; wiring in AppCore+Voice)

    /// Voice OUTPUT, behind the swap façade the Mac uses: Built-in
    /// (AVSpeechSynthesizer) is the first-run default and the swap-back target;
    /// M1K3 Voice (Kokoro on pure MLX) downloads once on pick — see
    /// AppCore+VoiceOutput. The loop and the karaoke callbacks only ever see the
    /// façade, so a tier switch never re-wires them.
    let speech: SwappableSpeechProvider
    let builtinSpeech = AVSpeechProvider()
    let kokoro: KokoroSpeechProvider
    /// A voice conversation's life behind the lock (AppCore+VoiceBehindLock).
    let voiceBehindLock = VoiceBehindLock()
    /// Live on-device dictation (SFSpeechRecognizer + AVAudioEngine). On-device
    /// recognition is REQUIRED by the provider — no server fallback, by design.
    /// Under the screengrab harness the voice plates get the open mic instead
    /// (AppCore+Screengrab) — no TCC, the hero question as a live partial.
    let transcriber: any TranscriptionProvider = AppCore.screengrabTranscriber() ?? AppleSpeechTranscriber(locale: SpeechLocalePolicy.forThisApp)
    /// The live voice-first loop — non-nil while the mode is active (drives the
    /// full-screen VoiceScreen cover). Internal-set: AppCore+Voice owns entry/exit.
    var voiceLoop: VoiceLoopController?
    /// The code the chat opened beside itself, with the conversation it was opened in (a sheet or a side column —
    /// ChatScreen decides). Read it through `artifact`. AppCore+Artifact.
    var artifactScope: ScopedArtifact?
    /// Word-highlight state for the karaoke line in voice mode — the Mac's
    /// SpeechHighlight, cherry-picked verbatim; fed by AVSpeechProvider's live
    /// word ranges (AppCore+Voice.wireSpeechCallbacks).
    let speechHighlight = SpeechHighlight()
    /// The voice loop's current answer's spoken language (decided once per answer; see `SpokenAnswerLanguage`).
    let spokenAnswerLanguage = SpokenAnswerLanguage()
    /// The page voice mode shows beside the face (#839): opened only by a tap or a spoken request.
    let voicePage = VoicePageSession()
    /// The handle the spoken "scroll down" / "go back" commands drive on that page's web view.
    let pageControl = VoicePageControl()
    /// Memoises the last answer's cited source per finished message, so the chip's body pass is cheap.
    let citedCache = CitedSourceCache()
    /// Why the loop is parked after an audio interruption (a call, headphones
    /// pulled) — shown in place of the idle caption; cleared on tap-to-talk.
    var voicePauseNote: String?
    /// Bumped per audio-session activation; a result from an older one is stale (#301).
    var voiceActivationGeneration = 0
    /// The chosen TTS tier — restored on launch only when its weights are already
    /// staged (VoiceTierRestore), persisted on pick.
    /// Set only by AppCore+VoiceOutput (cross-file, so not `private(set)`).
    var selectedVoiceTier: VoiceTier = .builtin
    /// M1K3 Voice download/stage state — the Settings progress bar. Set only by
    /// AppCore+VoiceOutput.
    var voiceLoad: ModelLoadState = .idle
    /// The in-flight M1K3 Voice download (AppCore+VoiceOutput) — held so a
    /// Built-in pick mid-download can cancel it; generation-stamped like
    /// `warmGeneration` so a cancel-then-repick can't clear the newer handle.
    var voicePrepareTask: Task<Void, Never>?
    var voicePrepareGeneration = 0
    /// The serialized speak dependency's waiter (AppCore+Voice.speakAndWait).
    var pendingSpeechEnd: CheckedContinuation<Void, Never>?
    /// The enqueue for the chunk being spoken, held so a stop that lands before
    /// it has run can cancel the speak itself (see AppCore+Voice.speakAndWait).
    var pendingSpeak: Task<Void, Never>?
    /// AVAudioSession interruption / route-change / reset observers, installed
    /// for the life of a voice session.
    var audioSessionObservers: [any NSObjectProtocol] = []

    /// The single inference slot the responder holds. Re-pointed on brain switch
    /// (Mini = AFM, Lil = MLX) so the transcript is preserved across a swap.
    let activeProvider: SwappableInferenceProvider
    /// Who a look asks (#768): the on-device slot. Brain at Home answers through this slot too, but it does not
    /// conform to `ImageLooking`, so a frame handed here cannot leave the phone (LookEgressTests).
    var looker: any ImageLooking {
        activeProvider
    }

    /// The read seam on the active brain (AppCore+Read). Only the on-device brains conform, so a text
    /// handed here cannot leave the phone: Brain at Home and Private Cloud fail it on the device.
    var reader: any TextReading {
        activeProvider
    }

    /// M1K3's eyes: on only while the Look screen or voice mode's eye is open (LookCamera).
    let lookCamera = LookCamera()
    /// A look is taking its frame or being answered (AppCore+Look): one at a time.
    var isLooking = false
    /// Where an attached image or a looked-at frame is kept: the app's own container, the screengrab root under
    /// the harness.
    static let attachmentStore = AttachmentStore(
        directory: ScreengrabHarness.current.dataRoot(
            live: FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        ).appendingPathComponent("attachments")
    )
    let afm = AppleFoundationModelsProvider()
    var currentMLX: MLXBrainProvider?
    /// The brain the background shed let go of, held WEAKLY: still there on the return means something kept it
    /// loaded (a turn that had not unwound, a title or a distillation in flight), so the return takes it back
    /// instead of loading a second copy (`BackgroundExitPolicy.onReturn`).
    @ObservationIgnored private weak var shedMLX: MLXBrainProvider?
    private var warmTask: Task<Void, Never>?
    /// Warms run one at a time (#929): an MLX load runs to the end once started, so the next waits for it.
    @ObservationIgnored private let warmQueue = BrainWarmQueue()
    /// A background shed waiting (at most `BackgroundExitPolicy.shedWaitLimit`) for the stopped turn to exit.
    /// The return cancels it: the brain was never let go of.
    private var shedWaitTask: Task<Void, Never>?
    /// The plain persona prefix built after a ready brain (`warmPersonaPrefix`). The shed and the next warm cancel it;
    /// a build already on the GPU finishes (the shed waits for it like any evaluation).
    private var prefixWarmTask: Task<Void, Never>?
    /// Monotonic token: a late-arriving warm progress hop only applies if it still
    /// matches the current generation, so a brain switch mid-warm can't be clobbered
    /// by the abandoned download's callbacks (the Mac AppEnvironment's stale-hop guard).
    var warmGeneration = 0

    // MARK: - Observable UI state

    private(set) var selectedBrain: BrainTier {
        didSet { publishAppState() }
    }

    /// Warm-up state for the MLX brain (Lil). Stays `.idle` for Mini (AFM).
    private(set) var brainLoad: ModelLoadState = .idle {
        didSet {
            stampReadyAfterDownload(from: oldValue, to: brainLoad)
            publishAppState()
            applyBrainArrival(from: oldValue, to: brainLoad)
        }
    }

    /// The avatar walks while a brain loads and a downloaded brain lands with a beat (`BrainArrivalTracker`). Driven
    /// here, not by the chat view, so a view that mounts mid-download or is gone when it ends can't strand the walk.
    @ObservationIgnored private var brainArrivalTracker = BrainArrivalTracker()
    /// The brain that just arrived after a download, for `BrainArrival.arrivalHold`: the row's "Lil is ready" beat.
    private(set) var arrivedBrain: String?
    /// Bumped on each arrival: the chat's success tap.
    private(set) var brainArrivals = 0

    private func applyBrainArrival(from old: ModelLoadState, to new: ModelLoadState) {
        for effect in brainArrivalTracker.loadChanged(from: old, to: new) {
            switch effect {
            case .fetching:
                arrivedBrain = nil
                if avatar.state.activity == .idle { avatar.setActivity(.fetching) }
            case .settled:
                if avatar.state.activity == .fetching { avatar.resetToIdle() }
            case .arrived:
                let name = selectedBrain.displayName
                arrivedBrain = name
                brainArrivals += 1
                if avatar.state.activity == .idle { avatar.setEmotion(.excited) } // the companion's react beat
                if let line = BrainArrival.lines(for: .arrived, name: name, sees: false).first {
                    AccessibilityNotification.Announcement(line).post()
                }
                Task { [weak self] in
                    try? await Task.sleep(for: BrainArrival.arrivalHold)
                    guard let self, arrivedBrain == name else { return }
                    arrivedBrain = nil
                    if avatar.state.emotion == .excited { avatar.clearEmotion() }
                }
            }
        }
    }

    /// Moves only when the download's fraction does, so the chat row can say a transfer has stalled.
    private(set) var brainStall = DownloadStallWatch() {
        didSet { publishAppState() }
    }

    /// Time left for the bytes still coming (#919); fed by the download's own progress, never by the load after it.
    private(set) var brainETA = DownloadETAEstimator()
    /// The weights are on the wire right now (not the load from disk after them): the chat's size, ETA and nudge
    /// show only then.
    private(set) var isFetchingBrainBytes = false
    /// "Nudge me when it's ready" (#919): the opt-in for the download in flight, and the notice that follows it.
    let readyNudge = BrainReadyNudge()

    /// When `brainLoad` last became ready: the app-state line says "finished getting ready" for a while.
    @ObservationIgnored private var brainReadySince: Date?
    /// The current warm downloaded bytes: only then is "finished getting ready" news. A warm from disk at
    /// launch is the steady state, and its prompts stay byte-identical.
    @ObservationIgnored private var warmDownloaded = false

    private func stampReadyAfterDownload(from old: ModelLoadState, to new: ModelLoadState) {
        if case let .downloading(fraction) = new, fraction < 1 { warmDownloaded = true }
        guard new == .ready, old != .ready else { return }
        brainReadySince = warmDownloaded ? Date() : nil
        warmDownloaded = false
    }

    /// What the chat showed for a brain that failed, for the report it offers. Nil for a stop, which is the
    /// person's own act.
    private(set) var brainFailureShown: String?
    /// The chat auto-speak session (AppCore+AutoSpeak); nil when idle.
    @ObservationIgnored var autoSpeakTask: Task<Void, Never>?
    /// Bumped per auto-speak session: a session's end touches only state it still owns.
    @ObservationIgnored var autoSpeakGeneration = 0
    /// An auto-spoken answer holds the ducking speech session (taken at its first sentence, released at its end).
    @ObservationIgnored var answerAudioHeld = false
    /// The answer being auto-spoken (AppCore+AutoSpeak); nil when none is.
    var autoSpokenMessage: UUID?
    /// An answer is being auto-spoken: the Send button shows Stop until it's done.
    var isSpeakingAnswer: Bool {
        autoSpokenMessage != nil
    }

    /// The answer whose speaker button was tapped, until its reading ends (AppCore+VoiceOutput).
    var readout = ReadoutState()
    /// The last hand-back of the speech session. The next reading waits for it, so it can't land underneath.
    @ObservationIgnored var speechRelease: Task<Void, Never>?
    /// Set when voice mode opens on its chime: the first listen then skips its tick (VoiceModeEarcons).
    @ObservationIgnored var voiceFirstListenPending = false
    /// iOS is carrying the brain download (a continued-processing task): the person may leave the app, the screen may
    /// sleep, and the system shows the progress.
    private(set) var brainDownloadContinues = false
    /// Bytes still coming for the chosen brain (not the load after them): the root keeps the screen on meanwhile.
    var isDownloadingBrain: Bool {
        brainLoad.fraction.map { $0 < 1 } ?? false
    }

    /// UI earcons: the Mac's catalogue and synth recipes (M1K3Avatar), its Settings key and its volume, muted while
    /// M1K3 speaks. Lazy so `isSpeaking` can read the avatar; not observed (nothing in the UI reacts to the player).
    @ObservationIgnored private(set) lazy var soundEffects: SoundEffectPlayer = .bundled(
        isEnabled: Self.soundEffectsEnabledDefault,
        volume: 0.3,
        isSpeaking: { [weak self] in
            guard let self else { return false }
            if case .speaking = avatar.state.activity { return true }
            return false
        },
        beforePlay: { [weak self] in self?.prepareEarconSession() }
    )

    private(set) var libraryItemCount = 0
    private(set) var lastIngestStatus: String?
    /// The import being read right now: a scan's progress lines apply only while it is (a token per call).
    private var ingestingToken: UUID?
    /// A transient note about the brain choice (e.g. "Lil runs on a real device"
    /// on the Simulator). Surfaced in Settings under the picker.
    var brainNote: String?
    /// What is remembered about a held Lil: wanted for the next launch, and the card on show (AppCore+LilSafety).
    var lilState = LilHoldState() {
        didSet { lilState.save(to: .standard) }
    }

    /// The brain whose weights are going into memory right now. Written to the session note at once.
    var loadingTier: BrainTier? {
        didSet { writeSessionMoment?() }
    }

    /// The app struct's way to write the note synchronously, before a load that may end the process.
    @ObservationIgnored var writeSessionMoment: (() -> Void)?
    /// The one brain load at a time, followed until it really ends, and the last one that succeeded.
    @ObservationIgnored let loads = LocalBrainLoads<MLXBrainProvider>()
    /// An evaluation is running: the per-answer memory line's edge (AppCore+LilSafety).
    @ObservationIgnored var evaluationLogged = false
    /// A brain's weights update (WeightsRefresh), for Settings ▸ Brain: offered, fetching (`weightsUpdateFraction`),
    /// ready to switch, or the old weights left to remove (`leftoverWeights`). Refreshed on transitions.
    var weightsUpdate: WeightsUpdate?
    var weightsUpdateFraction: Double?
    var weightsUpdateFailure: String?
    var leftoverWeights: InstalledWeights?
    @ObservationIgnored var weightsUpdateTask: Task<Void, Never>?
    @ObservationIgnored var weightsUpdateRefreshGeneration = 0
    /// The repo the local MLX brain has loaded (nil when none): what the update row compares against.
    var servingMLXModelID: String? {
        currentMLX?.modelIdentifier
    }

    /// #237: the tier the launch restore held back because it needs a download
    /// nobody tapped for. The chat hint offers it; accepting is a normal pick.
    var pendingBrainDownloadOffer: BrainTier?

    // MARK: - Brain at Home (Phase C — the paired Mac's brain over the LAN)

    /// The paired Mac, if any. Metadata only — the PSK lives in the Keychain
    /// (PairedBrainStore's split, mirroring the Mac side).
    private(set) var homeBrain: PairedBrain?
    /// Who answers a local send right now: the paired Mac when Home fronts, else the
    /// phone's selected brain. The label an answer (and so its rating) carries.
    var answeringBrainName: String {
        homeBrainActive ? "Brain at Home" : selectedBrain.displayName
    }

    /// Whether the composer offers images: a brain that sees, answering on the phone. Brain at Home's route
    /// is a text prompt, so a photo sent there was answered unseen (2026-10-19).
    var imagesAccepted: Bool {
        AttachmentRouting.imagesAccepted(
            brainSees: selectedBrain.supportsImageInput, homeBrainActive: homeBrainActive
        )
    }

    /// True while the inference slot points at the paired Mac's brain. The
    /// local `selectedBrain` is kept untouched as the tier to return to.
    private(set) var homeBrainActive = false {
        // Mirrored for the responder's nonisolated per-turn read (#482): the persisted
        // `homeBrainActiveKey` misses a phone with no local brain, which fronts Home anyway.
        didSet {
            Self.homeBrainLive.withLock { $0 = homeBrainActive }
            publishAppState()
        }
    }

    /// What a turn needs to say what's true about M1K3 right now (the first App Store review asked "is it ready
    /// now?" and got a ramble), readable off the main actor. The stall is judged when the turn reads it.
    nonisolated static let appStateLive = Mutex<
        (snapshot: AppStateSnapshot, stall: DownloadStallWatch, appleIntelligence: Bool)?
    >(nil)

    private func publishAppState() {
        let snapshot = AppStateSnapshot(
            brain: selectedBrain.displayName, load: brainLoad,
            answeringBrain: homeBrainActive ? "Brain at Home" : nil, readySince: brainReadySince
        )
        let appleIntelligence = selectedBrain.backing == .appleFoundationModels
        Self.appStateLive.withLock { $0 = (snapshot, brainStall, appleIntelligence) }
    }

    /// The app-state line for this turn, or nil in the steady state. Mini's readiness is Apple's, read live.
    nonisolated static func appStateLine(afm: AppleFoundationModelsProvider, now: Date = Date()) -> String? {
        guard let (published, stall, appleIntelligence) = appStateLive.withLock({ $0 }) else { return nil }
        var snapshot = published
        snapshot.downloadStalled = stall.isStalled(at: now)
        if appleIntelligence, snapshot.answeringBrain == nil {
            snapshot.appleIntelligenceGettingReady = afm.availabilityState == .notReady
        }
        return AppStateLine.render(snapshot, now: now)
    }

    /// `homeBrainActive`, readable off the main actor (the egress clause, per turn).
    nonisolated static let homeBrainLive = Mutex(false)

    // MARK: - Private Cloud Compute (the brain list's row)

    /// The PCC pick and the sheet's answer (ADR 0010). One owner, so Settings' brain
    /// list picks it and Chat routes on it; persisted on every change.
    var privateCloudArming = PrivateCloudArming(
        isOn: UserDefaults.standard.bool(forKey: PrivateCloudArming.selectedDefaultsKey),
        consent: UserDefaults.standard.object(forKey: PrivateCloudArming.consentDefaultsKey) as? Bool
    ) {
        didSet {
            let defaults = UserDefaults.standard
            defaults.set(privateCloudArming.isOn, forKey: PrivateCloudArming.selectedDefaultsKey)
            // One control: the chat-egress yes lives and dies with the pick.
            defaults.set(privateCloudArming.isOn, forKey: ChatEgressConsent.defaultsKey)
            if let consent = privateCloudArming.consent {
                defaults.set(consent, forKey: PrivateCloudArming.consentDefaultsKey)
            } else {
                defaults.removeObject(forKey: PrivateCloudArming.consentDefaultsKey)
            }
        }
    }

    /// The phone's one control: the brain list's row is the chat-egress yes AND the pick,
    /// and choosing any other brain takes both back. The sheet still asks before the
    /// first message leaves.
    func pickPrivateCloud(_ on: Bool) {
        privateCloudArming.select(on)
    }

    /// The rung's own say: a backend or policy that no longer allows PCC ends the pick.
    func reconcilePrivateCloudPick() {
        privateCloudArming.controlChanged(
            PrivateCloudRung.control(privateCloudState(consent: privateCloudConsentPersisted))
        )
    }

    nonisolated static let privateCloudBackend: (any PrivateCloudAnswering)? = {
        if let live = PrivateCloudBackends.live() { return live }
        #if DEBUG
            return PrivateCloudEchoBackend.fromEnvironment(ProcessInfo.processInfo.environment)
        #else
            return nil
        #endif
    }()

    var privateCloudStatus: PrivateCloudStatus?

    func privateCloudState(consent: Bool?) -> PrivateCloudState {
        PrivateCloudState(
            backendPresent: Self.privateCloudBackend != nil,
            available: privateCloudStatus?.available ?? true,
            consent: consent,
            managedOff: UserDefaults.standard.bool(forKey: PrivateCloudRung.managedOffDefaultsKey),
            quota: privateCloudStatus?.quota ?? .unknown
        )
    }

    var privateCloudConsentPersisted: Bool? {
        ChatEgressConsent.persisted(in: .standard)
    }

    func refreshPrivateCloudStatus() async {
        guard let backend = Self.privateCloudBackend else { reconcilePrivateCloudPick(); return }
        privateCloudStatus = await backend.status()
        reconcilePrivateCloudPick()
    }

    func privateCloudSendAllowed() -> Bool {
        guard Self.privateCloudBackend != nil else { return false }
        let gate = privateCloudState(consent: privateCloudConsentPersisted)
        guard PrivateCloudRung.escalation(armed: true, gate) == .privateCloud else { return false }
        return true
    }

    @discardableResult
    func sendPrivateCloud(_ consent: PrivateCloudTurn.Consent, includeConversation: Bool) async -> Bool {
        guard privateCloudSendAllowed(), let backend = Self.privateCloudBackend else { return false }
        let gate = privateCloudState(consent: privateCloudConsentPersisted)
        avatar.setActivity(.thinking)
        // The local send's hooks, which are all on-device (speech, highlight, earcon): Speak answers reads this
        // answer too, and the session supersedes a half-read earlier one. Before the send: it pins this turn.
        beginAutoSpeakSession()
        let activity = beginTurnActivity(.answer)
        await chat.sendPrivateCloud(
            consent, includeConversation: includeConversation, backend: backend,
            gate: gate, localBrainName: selectedBrain.displayName
        )
        endTurnActivity(activity)
        playTurnEarcon(chat.messages.last.flatMap { $0.role == .assistant ? $0 : nil })
        if case .speaking = avatar.state.activity {} else { avatar.resetToIdle() }
        await refreshPrivateCloudStatus()
        return true
    }

    /// The Settings web toggle — absent means allowed (the shipped default). One reader for
    /// the palette and the egress clause, so the two can't disagree (#485 review).
    nonisolated static func webSearchAllowed() -> Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: webSearchEnabledKey) == nil || defaults.bool(forKey: webSearchEnabledKey)
    }

    /// The age band's policy, read per turn from what Content Controls persisted.
    nonisolated static func agePolicy() -> AgeAppropriateness {
        AgeAppropriateness.policy(for: PersistedAgeBandProvider().currentBand())
    }

    /// The switch AND the age band: the Mac's rule (the review notes' code gate under 16).
    nonisolated static func webToolsAllowedNow() -> Bool {
        webSearchAllowed() && agePolicy().webToolsAllowed
    }

    /// Device-side pairing persistence (defaults metadata + Keychain PSK).
    let brainLinkStore = AppCore.makeBrainLinkStore()

    // MARK: - Persistence keys (shared spelling with the Mac app so a brain

    // choice reads back consistently in the responder's brain-name provider).

    /// `nonisolated` (like the Mac AppEnvironment's keys) so the responder's
    /// @Sendable per-turn closures can read them off the main actor.
    nonisolated static let selectedBrainKey = "selectedBrain"
    /// What can leave the phone this turn (#482): one builder for the egress clause and Pocket's fixed answer.
    /// Offered = the phone's brain-list row exists (`pickerControl`): it honours the org policy switch, which
    /// `privateCloudBackend != nil` alone did not (review fold, 2026-10-19).
    nonisolated static func liveEgressFacts() -> EgressFacts {
        let pcc = PrivateCloudState(
            backendPresent: Self.privateCloudBackend != nil, available: true, consent: true,
            managedOff: UserDefaults.standard.bool(forKey: PrivateCloudRung.managedOffDefaultsKey),
            quota: .unknown
        )
        return EgressFacts(
            webSearch: Self.webToolsAllowedNow(),
            privateCloudOffered: PrivateCloudRung.pickerControl(pcc) != .hidden,
            brainIsHome: Self.homeBrainLive.withLock { $0 }
        )
    }

    /// The Mac's brain-aware replay window, mirrored (PR #234 review 6): pocket's 8k window is a
    /// HARD budget on a 4 GB phone — the tier-blind default (8000 chars) plus an uncapped decode
    /// could ask its unbounded KV cache for more than the window the 3.5 GB floor was measured
    /// against. Mini uses exact token counts when measured (the [SPIKE] resolved). `spoken` mirrors
    /// the Mac; it only bites on Big, which mobile excludes. One home for the responder's replay
    /// and ChatSession's rolling distillation trigger (#629).
    nonisolated static func liveHistoryBudget() -> HistoryWindow.Budget {
        let defaults = UserDefaults.standard
        let raw = defaults.string(forKey: selectedBrainKey) ?? ""
        return HistoryBudgetPolicy.budget(
            for: BrainTier(persisted: raw),
            reservedTokens: historyReserveTokens,
            generationTokens: historyGenerationReserveTokens,
            measuredMiniReserveTokens: measuredMiniReserve.withLock { $0 },
            spoken: defaults.bool(forKey: VoiceModeDefaults.activeKey) && HistoryBudgetPolicy.spokenCapEnabled(),
            // No cross-turn tail checkpoint on mobile (`conversationTailCheckpointsEnabled` is false there),
            // so a block would cost replayed context for nothing: the sliding window stays.
            evictionBlockTurns: 1
        )
    }

    /// The history window's reserves — the policy's own figures, shared with the
    /// Mac shell so the two cannot drift.
    nonisolated static let historyReserveTokens = HistoryBudgetPolicy.liveReserveTokens
    nonisolated static let historyGenerationReserveTokens = HistoryBudgetPolicy.liveGenerationReserveTokens
    /// Exact Mini reserve — measured on the Mac, shared via the policy's
    /// `measuredMiniReserveTokens` parameter. Nil on iOS until/unless Mini runs.
    nonisolated static let measuredMiniReserve = Mutex<Int?>(nil)
    nonisolated static let hasChosenBrainKey = "hasChosenBrain"
    /// Whether the Home (paired Mac) brain fronts the slot — device-local,
    /// deliberately NOT shared spelling with the Mac (it has no Home tier).
    nonisolated static let homeBrainActiveKey = "brainLink.homeActive"
    nonisolated static let webSearchEnabledKey = "webSearchEnabled"
    /// Shared spelling with the Mac (AppEnvironment.selectedVoiceTierKey).
    nonisolated static let selectedVoiceTierKey = "selectedVoiceTier"
    /// The full-bleed reactive avatar behind chat — default ON; the Settings
    /// toggle is the opt-out (the Mac's avatarDisplay panel/background choice,
    /// collapsed to a switch). Reduce Transparency also disables it, unstored.
    /// The Mac's key (`AppEnvironment.soundEffectsEnabledKey`): earcons on unless the user turned them off.
    nonisolated static let soundEffectsEnabledKey = "soundEffects.enabled"
    nonisolated static var soundEffectsEnabledDefault: Bool {
        UserDefaults.standard.object(forKey: soundEffectsEnabledKey) == nil
            || UserDefaults.standard.bool(forKey: soundEffectsEnabledKey)
    }

    /// Before an earcon: outside voice mode, an AMBIENT session, which mixes with the user's music and honours the silent
    /// switch (the default solo-ambient would stop their music for a click). Voice mode keeps its own echo-cancelled
    /// session. Only a change is an IPC, so a repeat costs a property read.
    private func prepareEarconSession() {
        guard voiceLoop == nil, autoSpeakTask == nil else { return }
        let session = AVAudioSession.sharedInstance()
        guard session.category != .ambient else { return }
        try? session.setCategory(.ambient, mode: .default, options: [.mixWithOthers])
    }

    nonisolated static let avatarBackdropKey = "avatarBackdrop"
    /// Memory auto-capture toggle — default ON (matches the Mac). Off = M1K3
    /// never distils durable facts from your chat.
    nonisolated static let memoryAutoCaptureKey = "memoryAutoCapture"
    nonisolated static func memoryAutoCaptureEnabled() -> Bool {
        let defaults = UserDefaults.standard
        return defaults.object(forKey: memoryAutoCaptureKey) == nil
            || defaults.bool(forKey: memoryAutoCaptureKey)
    }

    private static let log = M1K3Log.logger(.iosCore)

    var hasChosenBrain: Bool {
        UserDefaults.standard.bool(forKey: Self.hasChosenBrainKey)
    }

    /// Ready to answer? Mini (AFM) manages its own availability at generate-time;
    /// an MLX brain is ready only once its weights are warm. The Home brain is
    /// always "ready" — the Mac speaks its own availability per turn (etiquette
    /// refusals render as words in the answer, never a blocked send button).
    var isReady: Bool {
        if homeBrainActive { return true }
        switch selectedBrain.backing {
        case .appleFoundationModels: return afmAvailability == .available
        case .mlx: return brainLoad == .ready
        }
    }

    /// Physical RAM in GB; the memory floors compare against this.
    static var physicalMemoryGB: Double {
        Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824
    }

    /// Whether this device can offer the tier at all (mobile floors: Lil the 8 GB class, read as 7 GiB).
    static func isSelectableOnThisDevice(_ tier: BrainTier) -> Bool {
        tier.isSelectable(forPhysicalMemoryGB: physicalMemoryGB, platform: .mobile)
    }

    /// MLX needs a real Metal GPU. The iOS/visionOS **Simulator has none**, and
    /// merely SETTING MLX's cache limit force-initialises the Metal device, which
    /// aborts (`mlx::core::metal::Device` → `std::__libcpp_verbose_abort`). So on
    /// the Simulator we never touch MLX at all: Mini (Apple Foundation Models) is
    /// the only brain, and the memory budget is skipped. A real device (proven on
    /// iPhone 17 Pro) runs the full Mini + Lil ladder. Verified: the crash stack
    /// bottomed out at `MLXMemoryBudget.applyOnce()` from `AppCore.init`.
    ///
    /// A real device can still be refused: Apple GPU family 5 (A12 / A12X / A12Z)
    /// cannot compile MLX's kernels, and mlx-swift traps rather than throws —
    /// M1K3 Voice killed an iPad 8th gen warming Kokoro (2026-09-25), LFM2 did
    /// the same (#236). `MLXRuntimeSupport` owns the rule and the notes.
    nonisolated static let mlxSupport: MLXRuntimeSupport = {
        #if targetEnvironment(simulator)
            return MLXRuntimeSupport.resolve(isSimulator: true, gpuSupportsApple6: false)
        #else
            let apple6 = MTLCreateSystemDefaultDevice()?.supportsFamily(.apple6) ?? false
            return MLXRuntimeSupport.resolve(isSimulator: false, gpuSupportsApple6: apple6)
        #endif
    }()

    nonisolated static var mlxAvailable: Bool {
        mlxSupport.isAvailable
    }

    /// - Parameter lastSession: the note of a session that never closed (`SessionGuard.unclosedSession()`).
    init(lastSession: SessionNote? = nil) throws {
        #if os(iOS)
            // Whether a continued-processing task may use the GPU on THIS device (the Live Activities plan: background
            // Lil needs it, and forum reports say iPhones answer no). A breadcrumb, read once per launch.
            Self.log.notice(
                "background resources: gpu=\(BGTaskScheduler.supportedResources.contains(.gpu), privacy: .public)"
            )
        #endif
        // Voice output starts on Built-in; M1K3 Voice is restored below only
        // when it was chosen AND is already on disk. Constructing the Kokoro
        // provider touches no MLX (safe on the Simulator) — prepare() does.
        speech = SwappableSpeechProvider(builtinSpeech)
        kokoro = KokoroSpeechProvider()
        // Built-in is the best installed voice for this locale, never the compact
        // default when a better one exists (#584). nil = leave the system default.
        // Off the main actor: the voice catalogue read is a launch-path cost, and
        // the providers' setters are lock-guarded; a line spoken before it lands
        // (well under onboarding's first words) uses the default.
        Task.detached(priority: .userInitiated) { [builtinSpeech] in
            let builtinVoice = BestSystemVoice.pick(voices: SystemVoices.installed(), locale: .current)
            builtinSpeech.defaultVoiceIdentifier = builtinVoice
            Logger(subsystem: "app.m1k3", category: "voice")
                .notice("built-in voice: \(builtinVoice ?? "system default", privacy: .public)")
        }

        // Same launch hygiene the Mac shell does, through the same shared call
        // (issue #85 makes a mid-conversation kill a real scenario here).
        VoiceModeDefaults.resetAtLaunch()

        // Bound the process-global MLX Metal cache before ANY MLX work (4 GB mobile
        // ceiling). Skipped on the Simulator — see `mlxAvailable`; touching MLX there
        // aborts the process.
        if Self.mlxAvailable {
            MLXMemoryBudget.applyOnce()
            // An MLX error outside every guarded scope still traps, but writes MLX's message down first, so the
            // next launch's "didn't close cleanly" report says what failed (2026-11-21: 15 crash logs, none did).
            MLXGuardedEvaluation.installRecordingHandler()
        }

        let base = try Self.appSupportDirectory()
        store = try KnowledgeStore(path: base.appendingPathComponent("knowledge.sqlite").path)
        do {
            memoryStore = try MemoryStore(path: base.appendingPathComponent("memory.sqlite").path)
        } catch {
            // Without this line a failed open only shows as the graph going quiet (no mirror, no style refresh).
            let reason = ErrorChain.summary(error)
            M1K3Log.logger(.memoryGraph).error("memory graph unavailable: \(reason, privacy: .public)")
            memoryStore = nil
        }

        // Hashing embeddings by default — no ~600 MB embedder download on the
        // first-run critical path.
        let baseEmbedder = HashingEmbeddingService()
        embedder = baseEmbedder
        // The memory graph's edge / recall bars follow the embedder's cone: the
        // hashing floors (memory 0.10), measured — the Qwen default this store
        // carried before 2026-10-10 kept 6 of 22 true recalls on this arm.
        // Set once: this shell has no embedder switch (hashing only), so they never go stale.
        memoryStore?.floors = EmbedderFloors.forFingerprint(baseEmbedder.fingerprint)
        // #730: the stated answer style ("shorter answers, please") survives a relaunch, as on the Mac.
        Self.refreshUserStyle(from: memoryStore)
        ingester = DocumentIngester(store: store, embedder: baseEmbedder)

        // Restore the chosen brain (default Mini). Decode via init(persisted:) so a
        // stale "huge" migrates to Big — though the mobile ladder never offers Big.
        // On the Simulator, an MLX pick falls back to Mini for this launch (the
        // persisted choice is untouched, so a real device honours it).
        // A persisted pick below its mobile memory floor eases to Mini — the
        // crash-loop breaker (#227): Lil on a 3 GB iPad was killed mid-load and
        // every relaunch walked straight back into the same wall.
        let storedBrainRaw = UserDefaults.standard.string(forKey: Self.selectedBrainKey)
        // Order matters: first the Mini this device can run (a blocked device's
        // Mini is pocket — LFM2 — and back once Apple Intelligence returns), THEN
        // the memory floor, so a pocket below its 4 GB floor eases to Mini and
        // the Home-only path above takes over (#230) instead of a doomed load.
        // #237: an eased pick that would download waits for a tap — the chat's
        // readiness hint carries the offer; accepting goes through selectBrain.
        // Consent runs on the Apple-Intelligence axis only, BEFORE the memory
        // floor (same order as the Mac; a pocket below its floor still eases to Mini).
        let chosen = storedBrainRaw.flatMap(BrainTier.init(persisted:)) ?? .mini
        // The crash-loop breaker: the app stopped with Lil loading or working, so this launch starts on Mini
        // and says why. Before any restore, so nothing walks Lil back in.
        // A Lil held for memory is tried again here. All of it is for the 8 GB class and below (`LilLaunch`).
        let lilClosedTheApp = LocalBrainCrashBreaker.trips(
            lastSession, tier: BrainTier.lil.rawValue, stamp: Self.buildStamp
        )
        let inventory = LocalModelInventory()
        let lilPlan = LilLaunch.plan(
            stored: chosen, state: LilHoldState(defaults: .standard), closedWithLilAtWork: lilClosedTheApp,
            physicalMemoryGB: Self.physicalMemoryGB,
            lilOnDisk: Self.weightsResolution(for: .lil, inventory: inventory)?.isOnDisk ?? false
        )
        let persisted = lilPlan.brain
        let afmEased: BrainTier
        switch BrainRestoreConsent.resolve(
            persisted: persisted,
            eased: persisted.easedToOfferedMini(afm: afm.availabilityState),
            // On disk = loadable without a download, the predecessor included (WeightsRefresh).
            staged: { tier in Self.weightsResolution(for: tier, inventory: inventory)?.isOnDisk ?? false }
        ) {
        case let .warm(tier):
            afmEased = tier
        case let .askFirst(offer, keep):
            afmEased = keep
            // The OFFER must clear the mobile floor too — a 3 GB A12 must never be
            // invited to download a pocket it can't load (PR #239 review); it stays
            // on Mini and the Home-only path (#230/#231) takes over as before.
            if BrainTier.selectableOrEased(offer, forPhysicalMemoryGB: Self.physicalMemoryGB, platform: .mobile) == offer {
                pendingBrainDownloadOffer = offer
                Self.log.notice("restore: \(offer.rawValue, privacy: .public) needs a download — offered, not started (#237)")
            }
        }
        let restored = BrainTier.selectableOrEased(
            afmEased, forPhysicalMemoryGB: Self.physicalMemoryGB, platform: .mobile
        )
        // Persist the eased pick (the Mac's restore does the same): makeResponder's
        // brain-name / thinking / grounding-budget closures read the KEY, not
        // `selectedBrain` — without this they would size prompts for Lil while
        // Mini answers (#228 review).
        // A first launch has nothing stored and is written too (`recording`).
        if let raw = BrainRestoreConsent.recording(stored: storedBrainRaw, restored: restored) {
            UserDefaults.standard.set(raw, forKey: Self.selectedBrainKey)
        }
        let brain = (restored.mlxModelID != nil && !Self.mlxAvailable) ? .mini : restored
        selectedBrain = brain

        // Build the inference slot on the chosen brain's backend. Mini uses AFM
        // directly; an MLX brain starts on a provider that's warmed below.
        let initialBackend: any InferenceProvider
        if let modelID = Self.weightsResolution(for: brain, inventory: inventory)?.loadID, Self.mlxAvailable {
            let mlx = MLXBrainProvider(modelID: modelID, maxTokens: Self.generationCap(for: brain))
            currentMLX = mlx
            initialBackend = mlx
        } else {
            initialBackend = afm
        }
        let slot = SwappableInferenceProvider(initialBackend)
        activeProvider = slot

        let responder = Self.makeResponder(store: store, embedder: baseEmbedder, provider: slot)
        let history: GRDBChatHistoryStore?
        do {
            history = try GRDBChatHistoryStore(path: base.appendingPathComponent("chat-history.sqlite").path)
        } catch {
            // The one line that says why chat stopped saving (a full disk, a lock, a migration that threw).
            let reason = ErrorChain.summary(error)
            M1K3Log.logger(.chatSession)
                .error("chat history unavailable, this session won't be saved: \(reason, privacy: .public)")
            history = nil
        }
        // Screengrab harness: the hero conversation must exist BEFORE the
        // session's resume-most-recent read below (AppCore+Screengrab).
        Self.seedScreengrabHistory(into: history, root: base)
        // Memory auto-capture: distil durable facts from chat into the corpus AND
        // mirror them into the temporal graph (via the shared M1K3MemoryChatBridge
        // adapter). Reuses the SAME baseEmbedder recall queries with, so dedup +
        // graph-node vectors stay in one space (hashing for now; the MLX embedder
        // swap in Phase B must be passed here too). Off if the user opts out.
        let onDistillWrite = OSAllocatedUnfairLock<(@Sendable ([String]) -> Void)?>(initialState: nil)
        chat = ChatSession(
            responder: responder,
            history: history,
            titler: ProviderConversationTitler(provider: slot),
            distillation: Self.makeMemoryDistillation(
                store: store,
                embedder: baseEmbedder,
                ingester: ingester,
                fallback: slot,
                graph: memoryStore.map { DistilledFactGraphAdapter(store: $0) as any DistilledFactGraphWriting },
                // #730: a slice that wrote facts may have changed the stated style; the next prompt carries it.
                didWrite: { [memoryStore] _ in Self.refreshUserStyle(from: memoryStore) },
                onWriteTitles: { titles in
                    onDistillWrite.withLock { $0 }?(titles)
                }
            ),
            autoCaptureEnabled: { Self.memoryAutoCaptureEnabled() },
            // The rolling distillation trigger follows the replay window in effect (#629).
            replayTurns: { Self.liveHistoryBudget().minimumKeptTurns }
        )

        // A reinstall or update moves the data container: saved photo paths are re-anchored to where the
        // files are now, for the restored chat and every chat opened after it.
        chat.adopt(attachmentStore: Self.attachmentStore)

        // Caption memory: a deleted chat forgets its Photo memories; pocketing plays .save across all write paths.
        avatar.onPocket = { [weak self] in self?.soundEffects.play(.save) }
        let avatarRef = avatar
        let distillHandler: @Sendable ([String]) -> Void = { [weak avatarRef] titles in
            Task { @MainActor in avatarRef?.noteOwnMemoryPocketed(title: titles.first) }
        }
        onDistillWrite.withLock { $0 = distillHandler }
        photoMemory.onChange = { [weak self] in self?.refreshCounts() }
        photoMemory.onRemember = { [weak self] caption in
            self?.avatar.noteOwnMemoryPocketed(title: caption)
        }
        chat.onAttachmentsDiscarded = { [weak self] in self?.photoMemory.forget($0) }
        // Someone said they want to die: no "Enjoying M1K3?" for the same quiet days a crash gets.
        chat.onHardMoment = { [reviewLedger] in reviewLedger.recordCrash(at: Date()) }
        // Stamp each answer with the brain that rendered it, read at finalization (the Mac's
        // AppEnvironment rule), so a rating made later still names who answered. PCC answers
        // stamp themselves in ChatSession.
        chat.residentBrainName = { [weak self] in self?.answeringBrainName }
        // A Private Cloud turn left running in the background can fail there; its fallback must not start Lil on a
        // GPU iOS refuses (#864 review).
        chat.mayRunLocalFallback = { [weak self] in
            BackgroundExitPolicy.mayRunLocalFallback(appActive: Self.appIsActive, localBrainLoaded: self?.currentMLX != nil)
        }

        refreshCounts()
        // Brain at Home: restore a paired Mac, and re-point the slot at it if
        // Home was fronting when the app last ran.
        // Never under the screengrab harness: a real paired Mac's name would
        // land in the brain-at-home plate and its PSK would route the capture's
        // turns to that Mac.
        if !ScreengrabHarness.current.isActive {
            homeBrain = brainLinkStore.load()
        }
        // Home fronts when it was chosen — or when nothing local CAN front (#230's
        // Home-only half: a persisted Mini on an AFM-ineligible device would sit
        // unready forever).
        if homeBrain != nil, UserDefaults.standard.bool(forKey: Self.homeBrainActiveKey) || !brainMenu.hasLocalBrain {
            activateHomeBrain()
        }
        // Cheap + synchronous (registration only) — see AppCore+MetricKit.swift.
        startMetricKitCollection()
        // Speech lifecycle → avatar speaking state + the voice loop's completion
        // signal (speechDidEnd). One-time wiring, like the Mac's.
        wireSpeechCallbacks()
        // Restore M1K3 Voice only if it was chosen AND already staged — never a
        // silent ~192 MB re-download on launch (VoiceTierRestore, pinned). A
        // chosen-but-purged voice shows as Built-in until picked again. Never
        // without MLX: Kokoro's preload aborts on the Simulator and traps on an
        // A12-family GPU — where a stage left by an older build is reclaimed.
        if Self.mlxSupport == .gpuTooOld, kokoro.isModelStaged {
            kokoro.discardStagedModel()
        }
        let persistedVoice = VoiceTierRestore.restoredTier(
            persisted: UserDefaults.standard.string(forKey: Self.selectedVoiceTierKey)
        )
        if Self.neuralVoiceAvailable,
           VoiceTierRestore.shouldRestore(selected: persistedVoice, modelStaged: kokoro.isModelStaged)
        {
            selectedVoiceTier = .m1k3Voice
            // On an 8 GB device Kokoro waits for Lil, so the two don't load together (as on the Mac).
            if Self.physicalMemoryGB < LilMemoryGate.enforcedBelowPhysicalGB {
                restoreM1K3VoiceWhenBrainSettles()
            } else {
                prepareM1K3Voice()
            }
        }
        // Warm a restored MLX brain so it's ready to answer (Mini needs nothing;
        // never on the Simulator, where MLX aborts). Not when Home is fronting —
        // the slot is already pointed at the paired Mac; warming local MLX would
        // swap it away right after activateHomeBrain() above set it.
        // Screengrab harness: memories + documents (no-op without the env).
        seedScreengrabKnowledgeIfActive(root: base)
        // Mini's window is this device's, not a constant (MiniContextWindow) —
        // recorded whatever brain is selected; nil (no AFM) keeps the floor.
        AppleFoundationModelsProvider.recordDeviceContextWindow()
        publishAppState() // init's own assignments fire no didSet
        refreshMiniAvailability()
        if brain.mlxModelID != nil, Self.mlxAvailable, !homeBrainActive {
            warmSelectedBrain()
        } else if brain.backing == .appleFoundationModels, !homeBrainActive {
            measureMiniTokenBudgetIfSupported()
        }
        // Last: activating Home above clears the note. (No didSet inside init: saved by hand.)
        lilState = lilPlan.state
        lilState.save(to: .standard)
        if let card = lilState.card {
            brainNote = card.message
            Self.log.notice("lil put aside: \(card.rawValue, privacy: .public)")
        }
    }

    // MARK: - Brain selection

    /// Choose a brain. Mini re-points the slot at AFM instantly; an MLX brain
    /// warms its weights (streaming download progress into `brainLoad`) and swaps
    /// in when ready. The chat transcript is preserved (the slot is swapped, not
    /// the responder rebuilt).
    /// Accept the launch offer (#237): the tap this download was waiting for.
    func acceptPendingBrainDownloadOffer() {
        guard let offer = pendingBrainDownloadOffer else { return }
        let held = lilState.takingStandIn()
        selectBrain(offer)
        lilState = held // after the pick, which clears it
    }

    /// Try again after a failed brain download (#919): exactly what re-tapping the brain in Settings does, so
    /// the space check, the download and the load all run afresh. A failed brain is never retried on its own
    /// (`warmForForeground`): this is the person's tap.
    func retryBrainDownload() {
        guard BrainRetryPolicy.offersRetry(tier: selectedBrain, load: brainLoad) else { return }
        pickPrivateCloud(false)
        selectBrain(selectedBrain)
    }

    /// The download ended with the app out of front (or the brain is ready and the app is not in front): one
    /// notice, if the person asked for it for this download. Consumes the opt-in either way.
    /// Awaited, so a caller that holds a background task can keep it until the notice is handed to the system.
    private func postReadyNudgeIfWanted(brainName: String) async {
        let optedIn = readyNudge.takeOptIn()
        guard ReadyNudgePolicy.shouldPostNow(optedIn: optedIn, appActive: Self.appIsActive) else { return }
        await readyNudge.postReady(brainName: brainName)
    }

    func selectBrain(_ tier: BrainTier) {
        // An explicit pick always wins over a restore-time offer (#237), and answers Lil's card.
        pendingBrainDownloadOffer = nil
        lilState = LilHoldState()
        // No MLX here (the Simulator, or an A12-family GPU — MLXRuntimeSupport).
        // Record the note and stay on Mini so chat still works.
        // Both refusals fall back to Mini THROUGH this same function, whose
        // first act is `brainNote = nil` — so the note is written AFTER the
        // recursive call returns, or it is wiped before SwiftUI ever sees it
        // (#228 review; the Simulator branch had the same dead note).
        if tier.mlxModelID != nil, !Self.mlxAvailable {
            selectBrain(.mini)
            brainNote = Self.mlxSupport.brainFallbackNote(tierName: tier.displayName)
            return
        }
        // Below the tier's memory floor the load cannot succeed — iOS kills it
        // (#227). The rows render locked; this is the belt for a stale tap.
        if !Self.isSelectableOnThisDevice(tier), tier.minimumPhysicalMemoryGB(platform: .mobile) != nil {
            selectBrain(.mini)
            let name = tier.displayName
            // Both figures are the box's: a 6 GB phone reads 5.6 and must not be told it has 5.
            let has = BrainTier.labelledMemoryGB(forReadingGB: Self.physicalMemoryGB)
            brainNote = if let needs = tier.statedMemoryGB(platform: .mobile) {
                String(
                    localized: "\(name) needs \(needs) GB of memory — this device has \(has) GB. Staying on Mini.",
                    comment: "%1$@ is a brain's name (Lil, Big): keep it and Mini untranslated"
                )
            } else {
                String(
                    localized: "\(name) doesn't run on this device. Staying on Mini.",
                    comment: "%@ is a brain's name (Lil, Big): keep it and Mini untranslated"
                )
            }
            return
        }
        brainNote = nil

        // Leaving the Home brain: the slot currently points at the Mac, so the
        // no-op guard below MUST NOT fire even for the same settled local tier —
        // the whole point of this call is re-pointing the slot at local compute.
        let leavingHome = homeBrainActive
        if leavingHome {
            homeBrainActive = false
            UserDefaults.standard.set(false, forKey: Self.homeBrainActiveKey)
        }

        // No-op guard (the Mac AppEnvironment's fix): re-selecting the SAME,
        // already-settled brain would tear down a warm KV/persona cache and repay a
        // multi-GB load for nothing. Re-tapping Mini when already on Mini is also a
        // no-op. A switch that's mid-warm still falls through (lets the user cancel).
        if tier == selectedBrain, !leavingHome {
            switch loadableModelID(for: tier) {
            case nil where brainLoad == .idle:
                return
            case let modelID? where brainLoad == .ready && currentMLX?.modelIdentifier == modelID:
                return
            default:
                break
            }
        }

        // The update row was about the outgoing brain (and a Switch re-picks the same one): stop its fetch, clear it.
        resetWeightsUpdateForSwitch()
        selectedBrain = tier
        UserDefaults.standard.set(tier.rawValue, forKey: Self.selectedBrainKey)
        // The first-run gate (hasChosenBrainKey) is written by the onboarding
        // completion closure (RootView), NOT here: the no-op guard above can
        // early-return before this line (picking Mini — the default AND the
        // recommended tier — while idle), so a gate write here would never fire
        // for the recommended brain and onboarding would repeat on every launch.
        // The onDone closure is the sole gate writer, mirroring the Mac contract.

        warmTask?.cancel()
        prefixWarmTask?.cancel() // the outgoing brain's prefix: its strong hold would keep its weights beside the new
        warmGeneration += 1 // invalidate any in-flight warm's progress hops
        readyNudge.resetOptIn() // a nudge asked for the download we are leaving is not for the next one
        if tier.mlxModelID == nil {
            // Switching to Mini: release the MLX weights we were holding so the
            // Metal-backed persona-KV allocation doesn't fight the mobile budget.
            currentMLX?.releaseMemory()
            currentMLX = nil
            activeProvider.setProvider(afm)
            brainLoad = .idle
            measureMiniTokenBudgetIfSupported()
        } else {
            warmSelectedBrain()
        }
    }

    // MARK: - Brain at Home selection

    /// Point the inference slot at the paired Mac's brain. `selectedBrain`
    /// stays untouched — it is the local tier a later selectBrain returns to.
    func selectHomeBrain() {
        guard homeBrain != nil, !homeBrainActive else { return }
        lilState = LilHoldState() // choosing Home answers Lil's card too
        activateHomeBrain()
        // A capture run fronts a throwaway Mac: the owner's own choice stays as it was.
        if homeBrainActive, !ScreengrabHarness.current.isActive {
            UserDefaults.standard.set(true, forKey: Self.homeBrainActiveKey)
        }
    }

    /// A fresh pairing succeeded: persist it and surface it in the UI.
    /// Returns false when the Keychain write failed (the pairing is not kept).
    func adoptPairedBrain(_ brain: PairedBrain, key: Data) -> Bool {
        do {
            try brainLinkStore.save(brain, key: key)
        } catch {
            Self.log.error("brain link: keychain save failed: \(error.localizedDescription, privacy: .public)")
            return false
        }
        homeBrain = brain
        // A device with no local brain of its own paired for one reason: front the
        // Mac now, don't leave it on an unrunnable Mini behind a "Choose Home" note.
        if !brainMenu.hasLocalBrain { selectHomeBrain() }
        return true // the pairing screen reads homeBrainActive for its copy; a failed activation left brainNote
    }

    /// Forget the paired Mac (client side): key + metadata gone; if Home was
    /// fronting, the slot returns to the local tier. The Mac's own paired-
    /// devices list is cleaned up there (revoke) — pairing is two-sided.
    func forgetHomeBrain() {
        brainLinkStore.forget()
        homeBrain = nil
        if homeBrainActive {
            selectBrain(selectedBrain) // leavingHome path re-points the slot
        }
    }

    private func activateHomeBrain() {
        guard let brain = homeBrain, let credential = brainLinkStore.credential() else {
            // Metadata without a Keychain row (restore/migration edge): honest
            // note, never a half-paired ghost.
            brainNote = String(localized: "This device’s pairing key is missing — pair with your Mac again.")
            return
        }
        warmTask?.cancel()
        prefixWarmTask?.cancel()
        warmGeneration += 1
        // Release local MLX weights — the decode is the Mac's while Home
        // fronts, and holding multi-GB weights idle fights the mobile budget.
        currentMLX?.releaseMemory()
        currentMLX = nil
        brainLoad = .idle
        let store = brainLinkStore
        let provider = HomeBrainProvider(
            brain: brain,
            key: credential.key,
            onBrainUpdate: { [weak self] updated in
                store.update(updated)
                Task { @MainActor [weak self] in self?.homeBrain = updated }
            }
        )
        activeProvider.setProvider(provider)
        homeBrainActive = true
        brainNote = nil
    }

    /// The live decode cap for an MLX tier — 2048 where the window is a hard
    /// budget (pocket; Big never runs here), the provider default elsewhere.
    nonisolated static func generationCap(for tier: BrainTier) -> Int {
        HistoryBudgetPolicy.generationTokenCap(for: tier, defaultCap: MLXBrainProvider.defaultMaxTokens)
    }

    /// The brain's files are on disk and its load was put off because the app wasn't in front (warmForForeground pays).
    @ObservationIgnored private var loadOwedInFront = false

    private func warmSelectedBrain() {
        // The repo the brain loads now (WeightsRefresh): its predecessor until the update is taken. Never the bare
        // id: the load fetches whatever is missing, so it would download the update unasked.
        guard let modelID = loadableModelID(for: selectedBrain) else { return }
        let tierName = selectedBrain.displayName
        loadOwedInFront = false
        warmGeneration += 1
        let generation = warmGeneration
        // Queued behind any warm still running (#929): cancelling that one stops its download but not an MLX load,
        // which would otherwise sit in memory beside this one. A pick superseded while it waited returns here.
        // Show the new pick at once: the outgoing warm's progress hops are generation-guarded, so the row would
        // otherwise sit on its last fraction while the queue waits.
        brainLoad = .preparing
        // A load still running for this very model is this pick's load: never start a second copy of it.
        // Only that one: holding another model's load here kept its weights in memory through this brain's whole warm.
        let carried = loads.inFlight.flatMap { $0.modelIdentifier == modelID ? $0 : nil }
        warmTask = warmQueue.enqueue { [weak self] in
            guard let self, generation == warmGeneration else { return }
            brainLoad = .preparing
            brainStall.reset()
            brainFailureShown = nil
            // Reuse the provider already built for this exact model (cold launch made
            // one as the slot's initial backend); only build fresh on a model change,
            // releasing the outgoing weights first — never leak two Metal instances.
            let mlx: MLXBrainProvider
            if let carried {
                if currentMLX !== carried { currentMLX?.releaseMemory() }
                mlx = carried
            } else if let existing = currentMLX, existing.modelIdentifier == modelID {
                mlx = existing
            } else {
                currentMLX?.releaseMemory()
                mlx = MLXBrainProvider(modelID: modelID, maxTokens: Self.generationCap(for: selectedBrain))
            }
            do {
                // The bytes first, to disk only (no Metal), carried by iOS if the person leaves the app (a continued-
                // processing task). MLX may load only in the foreground, so the download and the load are two steps.
                if LocalModelInventory().installState(modelID: modelID) != .complete {
                    // Room first: a full phone used to fail every attempt, late, in words that blamed the network.
                    if let downloadMB = selectedBrain.approxDownloadMB,
                       let short = DownloadSpacePreflight.shortfallMB(
                           downloadMB: downloadMB, availableBytes: Self.freeDiskBytes()
                       )
                    {
                        throw DownloadSpacePreflight.InsufficientSpace(
                            brain: tierName, downloadMB: downloadMB, shortfallMB: short
                        )
                    }
                    if lilIsRefusedBeforeDownload() {
                        standDownFromLil()
                        return
                    }
                    readyNudge.resetOptIn()
                    brainETA.reset()
                    try await downloadWeights(modelID: modelID, tier: selectedBrain, generation: generation)
                    guard generation == warmGeneration else {
                        if mlx !== currentMLX { mlx.releaseMemory() }
                        return
                    }
                }
                // MLX loads only in the foreground. Checked here, for both paths: a download that finished in the
                // background, and (#929 review) a warm whose queue turn came after the app left, with its weights
                // already on disk. warmForForeground re-warms an idle brain from disk on return.
                guard ContinuedDownload.loadsNow(appIsActive: Self.appIsActive) else {
                    putOffLoad(mlx, tierName: tierName)
                    return
                }
                // An 8 GB device is asked for its memory first; short of it, Mini takes over and says so.
                switch await lilMayLoad(mlx, generation: generation) {
                case .load: break
                case .superseded, .stoodDown: return
                case .owed:
                    putOffLoad(mlx, tierName: tierName)
                    return
                }
                // Looked at again: the check waits, and the person can leave meanwhile.
                guard ContinuedDownload.loadsNow(appIsActive: Self.appIsActive) else {
                    putOffLoad(mlx, tierName: tierName)
                    return
                }
                let tier = selectedBrain
                try await loads.load(mlx) { [self] in
                    loadingTier = tier
                    defer { loadingTier = nil }
                    try await mlx.prepare { fraction in
                        // `self` is already held strongly by the queued warm around this load; a weak capture here
                        // changed nothing and drew a capture-mismatch warning once the warm moved into `warmQueue`.
                        Task { @MainActor in
                            guard generation == self.warmGeneration else { return }
                            self.brainLoad = .progress(fraction)
                            self.brainStall.observe(fraction, at: Date())
                        }
                    }
                }
                guard generation == warmGeneration else {
                    // A switch superseded this warm mid-prepare. Release the freshly
                    // built weights we're abandoning (unless they became the active
                    // provider) so their Metal buffers are reclaimed now, not left
                    // for the next MLX reclaim — the Mac releases oldMLX synchronously.
                    if mlx !== currentMLX { mlx.releaseMemory() }
                    return
                }
                // Landed behind the lock (a download iOS carried, a warm the return started before a re-lock):
                // no GPU work there, its persona prefix included. Let it go the way the shed does; the files are
                // on disk, and the return re-warms (or takes it back, if something still holds it).
                guard !voiceBehindLock.isBehindLock else {
                    mlx.releaseMemory()
                    shedMLX = mlx
                    if currentMLX === mlx { currentMLX = nil }
                    brainLoad = .idle
                    Self.log.notice("brain warm landed behind the lock: released, the return re-warms")
                    return
                }
                currentMLX = mlx
                activeProvider.setProvider(mlx)
                brainLoad = .ready
                if tier == .lil { lilState = LilHoldState() } // it loaded: nothing left to say or retry
                logLocalBrainMemory("after load")
                await postReadyNudgeIfWanted(brainName: tierName) // only when the app is not in front; clears the opt-in either way
                Self.log.notice("brain warm: \(tierName, privacy: .public) ready (\(modelID, privacy: .public))")
                warmPersonaPrefix(mlx)
                refreshWeightsUpdate()
            } catch {
                if mlx !== currentMLX { mlx.releaseMemory() }
                guard generation == warmGeneration else { return }
                readyNudge.resetOptIn() // failed or stopped: the opt-in does not carry to a retry
                if Task.isCancelled || error is CancellationError {
                    // Stopped (the person cancelled it from the system's progress UI). A .failed brain is not retried
                    // by a foreground bounce; picking it again starts the download over.
                    brainLoad = .failed(message: "Download stopped. Pick \(tierName) again in Settings to start it over.")
                    Self.log.notice("brain warm: \(tierName, privacy: .public) download stopped")
                    return
                }
                // The Mac's rule: a known failure in plain words, else the system's own line. It used
                // to be the raw description, so every failed download read "appears to be offline".
                let message = DownloadFailureCopy.knownMessage(for: error) ?? error.localizedDescription
                brainLoad = .failed(message: message)
                brainFailureShown = message
                Self.log.error("brain warm failed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    /// MLX loads only in the foreground: let an unloaded provider go and pay on the return (`warmForForeground`).
    private func putOffLoad(_ mlx: MLXBrainProvider, tierName: String) {
        if mlx !== currentMLX { mlx.releaseMemory() }
        loadOwedInFront = true
        brainLoad = .idle
        Self.log.notice("brain warm: \(tierName, privacy: .public) is on disk but the app is away; loads on return")
    }

    /// A brain's weights to disk (no Metal), carried by iOS if the person leaves the app: the system shows the
    /// progress and keeps the transfer alive (`ContinuedDownloadTask`). Elsewhere, and when iOS declines, an ordinary
    /// foreground download.
    private func downloadWeights(modelID: String, tier: BrainTier, generation: Int) async throws {
        #if os(iOS)
            // "iOS carries it" follows the task, not the submission: true once the system starts it, false again
            // if an expiry in the foreground lets it go (the download then carries on as an ordinary one).
            let continued = ContinuedDownloadTask.begin(
                ContinuedDownload(tier: tier),
                onCarry: { [weak self] carried in self?.brainDownloadContinues = carried },
                // Only the warm this download belongs to (#929 review): a newer pick is the queue's next warm, and
                // the pick already cancelled this one.
                onStop: { [weak self] in
                    guard let self, generation == self.warmGeneration else { return }
                    self.warmTask?.cancel()
                }
            )
            defer { brainDownloadContinues = false }
        #endif
        isFetchingBrainBytes = true
        defer { isFetchingBrainBytes = false }
        do {
            try await BrainWeightsFetcher().fetch(modelID: modelID) { [weak self] fraction in
                Task { @MainActor in
                    guard let self, generation == self.warmGeneration else { return }
                    self.brainLoad = .progress(fraction)
                    self.brainStall.observe(fraction, at: Date())
                    self.brainETA.observe(fraction, at: Date())
                    #if os(iOS)
                        continued?.report(fraction)
                    #endif
                }
            }
            // Believe the disk, not the return: offline, the downloader returns instead of throwing. A short
            // download throws here, so iOS hears it failed and the row says why.
            try LocalModelInventory().requireComplete(modelID: modelID)
            // Landed while the person was away (iOS carried it): the notice goes out BEFORE the continued task is
            // released, so the process is still held while it is posted. Consumes the opt-in either way.
            if generation == warmGeneration { await postReadyNudgeIfWanted(brainName: tier.displayName) }
            #if os(iOS)
                continued?.finish(success: true)
            #endif
        } catch {
            #if os(iOS)
                continued?.finish(success: false)
            #endif
            throw error
        }
    }

    static var appIsActive: Bool {
        UIApplication.shared.applicationState == .active
    }

    /// Someone is being answered, or a look is running: the prefix warm waits rather than build beside them.
    private var warmShouldWait: Bool {
        chat.isResponding || isLooking
    }

    /// Build the plain persona prefix now, so the first plain or dispatched turn doesn't (`PhonePersonaWarm`). Runs
    /// after every ready brain, the return after a shed included. A plain turn sent meanwhile joins the build in
    /// flight (one build per key); a palette turn or a look queues behind it on the container. Before it starts it
    /// waits while someone is being answered or a look is running, as the Mac's does; one already on the GPU finishes.
    private func warmPersonaPrefix(_ mlx: MLXBrainProvider) {
        prefixWarmTask?.cancel()
        let info = ProcessInfo.processInfo
        let cool = CoolHeadPolicy.allowsBackgroundWork(
            CoolHeadPolicy.target(thermal: info.thermalState, lowPower: info.isLowPowerModeEnabled)
        )
        guard PhonePersonaWarm.warms(appActive: Self.appIsActive, backgroundWorkAllowed: cool) else { return }
        prefixWarmTask = Task.detached(priority: .utility) { [weak self, weak mlx] in
            await PersonaWarmRun.run(
                PhonePersonaWarm.palettes,
                beforeEach: {
                    await PersonaWarmYield.untilQuiet(busy: { await self?.warmShouldWait ?? false }).goesOn
                },
                shouldContinue: { !Task.isCancelled },
                warm: { tools in await mlx?.warmPersonaPrefix(tools: tools) }
            )
        }
    }

    /// Measure Mini's fixed instructions using the platform tokenizer. This is
    /// intentionally detached: prompt accounting must not delay launch or a
    /// brain switch, and HistoryBudgetPolicy safely uses its conservative
    /// fallback until the value arrives.
    private func measureMiniTokenBudgetIfSupported() {
        guard #available(macOS 26.4, iOS 26.4, visionOS 26.4, *) else { return }
        let provider = afm
        Task.detached(priority: .utility) {
            await Self.measureMiniTokenBudget(provider: provider)
        }
    }

    /// The iOS/visionOS counterpart to AppEnvironment's Mini accounting probe.
    /// The shared history policy reads this on the next turn. A transient AFM
    /// failure deliberately leaves the conservative fallback in force.
    @available(macOS 26.4, iOS 26.4, visionOS 26.4, *)
    nonisolated static func measureMiniTokenBudget(
        provider: AppleFoundationModelsProvider
    ) async {
        let log = Logger(subsystem: "app.m1k3", category: "afm")
        do {
            let instructionTokens = try await provider.tokenCount(
                forInstructions: M1K3Persona.miniSystemPrompt
            )
            measuredMiniReserve.withLock { $0 = max(instructionTokens, HistoryBudgetPolicy.miniReserveFloor) }
            log.notice("afm token budget: persona=\(instructionTokens, privacy: .public) tokens (measured)")
        } catch {
            log.notice("afm token budget: measurement failed, using conservative fallback")
        }
    }

    // MARK: - Background lifecycle (iOS jetsam hygiene)

    /// Shed the multi-GB MLX weights when backgrounded. Unlike macOS (no per-app
    /// jetsam), iOS aggressively reclaims a backgrounded process sitting on GBs of
    /// Metal buffers — so we release now and re-warm on return, rather than being
    /// killed and cold-booted. Falls back to Mini (AFM) so a brief foreground still
    /// serves chat while Lil re-warms. Cheap when already on Mini (currentMLX nil).
    /// Only call on a true `.background` transition — NOT `.inactive` (a notification
    /// banner / Control Center), which must not churn the model.
    ///
    /// Gated on `.ready`, NOT merely `currentMLX != nil`: at cold launch the slot's
    /// provider is assigned BEFORE its first load finishes, and the underlying
    /// SingleFlightLoader keeps running through Task cancellation (by design). If we
    /// shed mid-load we couldn't actually stop that allocation, and nilling
    /// currentMLX would make warmForForeground build a SECOND provider racing the
    /// first on the same cache (review catch). So mid-load we leave it be — only a
    /// fully-warm brain holds the reclaimable buffers this is here to shed.
    ///
    /// A turn the exit stopped may still be unwinding: its last step is on the GPU. Releasing buffers under a
    /// running evaluation is its own hazard (#858), so with a turn in flight the shed waits for it, bounded by
    /// `BackgroundExitPolicy.shedWaitLimit`, then sheds anyway (a backgrounded 3.5 GB process is jetsam's).
    /// "In flight" is the chat turn OR any MLX evaluation (`MLXBrainProvider.evaluating`): a title or a
    /// distillation the exit does not stop counts too (#862).
    func releaseForBackground() {
        guard brainLoad == .ready, currentMLX != nil else { return }
        shedWaitTask?.cancel()
        let clock = ContinuousClock()
        let began = clock.now
        // A chat answer only holds the shed when it runs on this GPU: a Private Cloud one streams from Apple's servers.
        guard BackgroundExitPolicy.shedPlan(
            chatResponding: chat.isResponding && turnUsesThisDevicesGPU, mlxEvaluating: MLXBrainProvider.evaluating,
            waited: .zero
        ) == .waitForTurn else {
            shedBrain()
            return
        }
        shedWaitTask = Task { [weak self] in
            while let self, !Task.isCancelled {
                let plan = BackgroundExitPolicy.shedPlan(
                    chatResponding: chat.isResponding && turnUsesThisDevicesGPU,
                    mlxEvaluating: MLXBrainProvider.evaluating, waited: clock.now - began
                )
                if plan == .shedNow { break }
                try? await Task.sleep(for: .milliseconds(25))
            }
            guard let self, !Task.isCancelled else { return }
            shedWaitTask = nil
            shedBrain()
        }
    }

    /// The shed itself: drop the caches and the app's own hold on the brain, fall back to Mini.
    func shedBrain() {
        guard brainLoad == .ready, currentMLX != nil else { return }
        warmTask?.cancel()
        prefixWarmTask?.cancel()
        warmGeneration += 1 // invalidate any in-flight warm's progress hops
        currentMLX?.releaseMemory()
        shedMLX = currentMLX
        currentMLX = nil
        activeProvider.setProvider(afm)
        brainLoad = .idle
        Self.log.notice("brain shed for background; will re-warm on foreground")
    }

    /// Re-warm the chosen MLX brain if it was shed while backgrounded. No-op when
    /// Mini is the choice or the brain is already warm/warming.
    ///
    /// The `.idle` guard is deliberate: a brain that FAILED to warm (`.failed` — a
    /// gated repo, a full disk, unavailable weights) is NOT retried by a
    /// background→foreground bounce, only by an explicit shed (`.idle` via
    /// `releaseForBackground`) or a user re-selection. Retrying a persistent failure
    /// on every app-switch would be a retry-storm; the failure surfaces once and stays.
    func warmForForeground() {
        // Back before the shed went through: the brain was never let go of, so there is nothing to re-warm.
        shedWaitTask?.cancel()
        shedWaitTask = nil
        refreshMiniAvailability()
        // Home brain fronting: the slot points at the paired Mac, and
        // `selectedBrain` is only the LOCAL fallback tier. Warming it here would
        // swap the slot to local MLX — silently dropping the user off Home on
        // every app-switch. Leave the slot on Home.
        guard !homeBrainActive else { return }
        // A provider in the slot is not a loaded brain: a cold launch builds one, then puts its load off until now.
        guard selectedBrain.mlxModelID != nil, currentMLX == nil || loadOwedInFront, brainLoad == .idle else { return }
        // Whoever still holds the shed brain kept its weights in memory. Loading again beside it got the app
        // killed in front (two copies of Lil). Take the same one back: the warm below reuses `currentMLX`.
        let loadable = loadableModelID(for: selectedBrain)
        let stillLoaded = shedMLX.flatMap { $0.modelIdentifier == loadable ? $0 : nil }
        if BackgroundExitPolicy.onReturn(shedBrainStillLoaded: stillLoaded != nil) == .takeItBack {
            currentMLX = stillLoaded
            Self.log.notice("the shed brain was still loaded on the return: taking it back, not loading a second")
        } else if let shed = shedMLX, shed.modelIdentifier != loadable {
            // Shed on the old weights, and the update landed meanwhile: free them before the new ones load, or the
            // warm loads beside them (two copies of Lil, the kill above).
            shed.releaseMemory()
        }
        shedMLX = nil
        warmSelectedBrain()
    }

    /// Whether Apple Intelligence (Mini) can serve on this device right now —
    /// drives the onboarding / settings availability hint. Observed: it was read live, so when Apple's model
    /// finished getting ready nothing re-rendered and Send stayed off until something else moved.
    var miniAvailability: AFMAvailability {
        afmAvailability
    }

    private(set) var afmAvailability: AFMAvailability = .notReady
    @ObservationIgnored private var afmWatch: Task<Void, Never>?

    /// Re-read Apple Intelligence's state, and while it is still getting ready, keep re-reading every few
    /// seconds until it settles, for up to ten minutes (each foreground and launch starts it again).
    func refreshMiniAvailability() {
        let now = afm.availabilityState
        if now != afmAvailability { afmAvailability = now }
        guard now == .notReady, afmWatch == nil else { return }
        afmWatch = Task { [weak self] in
            for _ in 0 ..< 120 where !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                guard let self else { return }
                let next = afm.availabilityState
                if next != afmAvailability { afmAvailability = next }
                if next != .notReady { break }
            }
            self?.afmWatch = nil
        }
    }

    /// Free bytes on the volume the weights land on (iOS counts space it will purge for us).
    nonisolated static func freeDiskBytes() -> Int64 {
        let url = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let values = try? url.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        return values?.volumeAvailableCapacityForImportantUsage ?? 0
    }

    /// The brains this device may list (onboarding + Settings): Mini only where
    /// Apple Intelligence can run, Lil only above its mobile floor, Brain at Home
    /// always — the pure table in MobileBrainMenu.
    var brainMenu: MobileBrainMenu {
        MobileBrainMenu.resolve(afm: miniAvailability, physicalMemoryGB: Self.physicalMemoryGB, active: selectedBrain)
    }

    // MARK: - Send (drives the avatar around ChatSession's streaming send)

    /// The app is leaving for the background: the speech stops (there is no background audio), and an answer
    /// being made on a brain loaded on this device stops too (`BackgroundExitPolicy`), before the shed.
    /// Does the turn in flight run on this device's GPU (`BackgroundExitPolicy.turnUsesThisDevicesGPU`)? The route,
    /// not just the loaded brain: a Private Cloud answer streams from Apple's servers with Lil loaded. Read off the
    /// session's streaming answer, so a failed Private Cloud turn's local fallback counts as this GPU.
    var turnUsesThisDevicesGPU: Bool {
        BackgroundExitPolicy.turnUsesThisDevicesGPU(
            localBrainLoaded: currentMLX != nil, privateCloudTurn: chat.answeringOnPrivateCloud
        )
    }

    /// `keepsSpeaking`: a conversation going behind the lock in the system voice, which can finish its sentence
    /// there (Kokoro can't: it is GPU work, so its speech always stops).
    func stopForBackground(keepsSpeaking: Bool = false) {
        if !keepsSpeaking {
            cancelAutoSpeak()
            Task { await stopSpeakingAnswer() }
        }
        // The Live Activity first: it says Paused for the turn about to be stopped, and holds a background
        // task for one that runs elsewhere (BackgroundExitPolicy decides both, from the same inputs).
        turnActivityLeavingForBackground(brainRunsOnThisDevicesGPU: turnUsesThisDevicesGPU)
        if BackgroundExitPolicy.stopsTurn(turnInFlight: chat.isResponding, brainRunsOnThisDevicesGPU: turnUsesThisDevicesGPU) {
            chat.stopResponding()
        }
    }

    /// The scene went `.inactive`, which comes before `.background` on every real exit: stop an answer being
    /// made on this device's GPU now, while the GPU is still allowed, so its loop drains in time
    /// (`BackgroundExitPolicy.stopsTurnAtInactive`, #858). Speech and voice are left to the true background.
    func stopTurnForInactive() {
        // The Live Activity hears about it FIRST: the stopped turn reaches `turnFinished(.stopped)` right after, and
        // the card must already say Paused (and stay quiet on that stop) rather than just end.
        turnActivity.stoppingAtInactive(turnInFlight: chat.isResponding, brainRunsOnThisDevicesGPU: turnUsesThisDevicesGPU)
        if BackgroundExitPolicy.stopsTurnAtInactive(
            turnInFlight: chat.isResponding, brainRunsOnThisDevicesGPU: turnUsesThisDevicesGPU
        ) {
            chat.stopResponding()
        }
    }

    // MARK: - Voice behind the lock (VoiceBehindLockPolicy)

    /// The chosen brain is an on-device MLX tier (Lil, Big): what iOS refuses to run behind the lock. Read off the
    /// choice, not the load, so a brain still warming counts.
    var chosenBrainRunsOnThisGPU: Bool {
        selectedBrain.mlxModelID != nil && !homeBrainActive && !privateCloudArming.isOn
    }

    /// A Mac is paired and its key is in the Keychain (`activateHomeBrain`'s own guard).
    var homeBrainPaired: Bool {
        homeBrain != nil && brainLinkStore.credential() != nil
    }

    var miniAvailableNow: Bool {
        afm.availabilityState == .available
    }

    /// Point the slot at the brain that answers behind the lock. Persists nothing: `restoreSlotAfterLock` undoes it.
    /// Runs after the background shed, which may still be waiting on a stopped turn's last GPU step (#858): Home's
    /// activation releases weights too, so it waits its turn. A warm still in flight is left alone: if it lands
    /// behind the lock, the warm itself lets it go (`warmSelectedBrain`).
    func pointSlotBehindLock(_ brain: VoiceBehindLockPolicy.Brain, epoch: Int) async {
        await shedWaitTask?.value
        // Back in front (or locked again) while the shed waited: that return already ran, and must not be undone.
        guard !Task.isCancelled, voiceBehindLock.epoch == epoch, brain != .asChosen else { return }
        switch brain {
        case .asChosen: break
        case .mini: activeProvider.setProvider(afm)
        case .home: activateHomeBrain()
        }
    }

    /// The return from behind the lock: leave Home if only the lock put it there, then `warmForForeground` (which
    /// runs next) re-warms the chosen MLX tier.
    func restoreSlotAfterLock(_ brain: VoiceBehindLockPolicy.Brain) {
        switch brain {
        case .asChosen, .mini:
            break
        case .home:
            homeBrainActive = false
            activeProvider.setProvider(afm)
        }
    }

    /// The Send button's Stop face: cut the streaming answer short. `send`
    /// returns normally afterwards and settles the avatar itself.
    func stopResponding() {
        // Also the voice: an auto-spoken answer keeps talking after the text is done.
        cancelAutoSpeak()
        Task { await stopSpeakingAnswer() }
        guard chat.isResponding else { return }
        chat.stopResponding()
    }

    func send(_ text: String, images: [ImageAttachment] = []) async {
        guard isReady else { return }
        avatar.setActivity(.thinking)
        beginAutoSpeakSession() // before the send: it pins this turn's answer (AppCore+AutoSpeak)
        let activity = beginTurnActivity(.answer)
        let lastBeforeSend = chat.messages.last?.id
        await chat.send(text, images: images)
        settleTypedTurn()
        surfaceLandedAnswerArtifact(after: lastBeforeSend)
        endTurnActivity(activity)
    }

    /// How a typed turn lands: the earcon, the avatar and the rating ledger. Shared by `send` and a look.
    func settleTypedTurn() {
        // After a stop with nothing streamed, `messages.last` is the user's own
        // question (the assistant bubble is removed) — only an assistant row
        // is an answer.
        let answer = chat.messages.last.flatMap { $0.role == .assistant ? $0 : nil }
        playTurnEarcon(answer)
        if case .failed? = answer?.status {
            avatar.setActivity(.error)
        } else {
            if !chat.isHoldingCrisis { avatar.setEmotion(.happy) } // no bright face after "I want to die"
            // Still reading the answer aloud: the last sentence rests it (`restAfterAnswer`).
            if case .speaking = avatar.state.activity {} else { avatar.resetToIdle() }
            // A real, unstopped answer counts toward the rating ask;
            // ChatScreen consumes it when it's earned.
            if let answer, !chat.isHoldingCrisis, ReviewPromptPolicy.isWin(answerFailed: false, interrupted: answer.interrupted == true) {
                reviewLedger.recordCompletedTurn()
            }
        }
    }

    /// How a typed turn ended (local or Private Cloud), as an earcon: the error tone for a failure, the landing
    /// chime for an answer that's home. A stopped answer earns no chime (the Mac's rule), and nothing landed, none.
    private func playTurnEarcon(_ answer: ChatMessage?) {
        if case .failed? = answer?.status {
            soundEffects.play(.error)
        } else if let answer, answer.interrupted != true, !chat.isHoldingCrisis {
            soundEffects.play(.answerLanded)
        }
    }

    // MARK: - Documents

    /// Ingest a user-picked file (PDF or UTF-8 text) into the RAG store. A scanned PDF's pages are read
    /// on the device (Vision), with progress in the banner; a file with no text anywhere is refused by
    /// name, and that failure stays up until the next import (the first App Store review missed a 6 s one).
    /// The chat's ＋ uses what came of it (`ChatScreen.importDocument`); the Library shows the banner.
    @discardableResult
    func ingest(url: URL) async -> Result<DocumentIngester.IngestResult, any Error> {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let title = url.deletingPathExtension().lastPathComponent
        let token = UUID()
        ingestingToken = token
        defer { if ingestingToken == token { ingestingToken = nil } }
        do {
            // The ingester reads the file itself, off the main actor: a Files or iCloud pick can stall the read.
            try Task.checkCancellation()
            // Known by its contents, not its path: a file saved over since is read again.
            let result = try await ingester.ingest(
                fileURL: url, title: title, sourceRef: DocumentIngester.contentRef(for: url),
                progress: { [weak self] step in
                    Task { @MainActor in
                        guard let self, self.ingestingToken == token else { return }
                        self.lastIngestStatus = IngestStatusCopy.reading(title: title, step)
                    }
                }
            )
            if ingestingToken == token { ingestingToken = nil }
            let scans = IngestStatusCopy.scanNote(result.scans).map { " " + $0 } ?? ""
            // String, not Int: a localized Int interpolation groups digits ("1,234"), the old line did not.
            let chunks = String(result.chunkCount)
            // Whole sentences, not a joined fragment, so each one can be translated; %@ at the end is the scan note.
            lastIngestStatus = result.wasDeduped
                ? String(localized: "Indexed “\(title)” — \(chunks) chunks (already indexed).\(scans)")
                : String(localized: "Indexed “\(title)” — \(chunks) chunks.\(scans)")
            refreshCounts()
            scheduleIngestStatusClear()
            return .success(result)
        } catch {
            if ingestingToken == token { ingestingToken = nil }
            // Taken back by the person who picked it: nothing failed.
            lastIngestStatus = error is CancellationError
                ? nil
                : String(localized: "Couldn’t index “\(title)”: \(error.localizedDescription)")
            return .failure(error)
        }
    }

    /// "Keep this": file a read's text in Documents, where search and grounding can find it. The
    /// user's tap is the consent; a read is never kept on its own.
    @discardableResult
    func keep(_ source: ReadSource) async -> Bool {
        do {
            let result = try await ingester.ingest(title: source.title, text: source.text)
            lastIngestStatus = source.keptStatus(chunkCount: result.chunkCount, deduped: result.wasDeduped)
            refreshCounts()
            scheduleIngestStatusClear()
            return true
        } catch {
            lastIngestStatus = String(localized: "Couldn’t keep “\(source.title)”: \(error.localizedDescription)")
            return false
        }
    }

    /// Auto-dismiss the ingest banner so it isn't a permanent fixture on the
    /// Documents tab — clears only if the status hasn't since been replaced.
    private func scheduleIngestStatusClear() {
        let status = lastIngestStatus
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(6))
            guard let self, lastIngestStatus == status else { return }
            lastIngestStatus = nil
        }
    }

    /// What Settings ▸ Library shelves: every readable item except memories (they live in Memories) and hidden kinds,
    /// withheld in the query so 84 memory twins can never push a file off the page (Kev's phone, 2026-12-02).
    func libraryItems(limit: Int = 5000) -> [KnowledgeItem] {
        (try? store.allItems(excluding: LibraryShelf.excludedKinds, limit: limit)) ?? []
    }

    /// An item's text for the Library's reader, stitched on the chunker's overlaps (`DocumentRenderer.readableBody`)
    /// and read off the main actor: a long PDF is a large read. The user's own corpus, shown to the user.
    func libraryText(for item: KnowledgeItem) async -> String {
        await libraryText(id: item.id, kind: item.kind)
    }

    func libraryText(id: UUID, kind: KnowledgeKind) async -> String {
        let store = store
        return await Task.detached(priority: .userInitiated) {
            let chunks = (try? store.chunks(forItem: id)) ?? []
            return DocumentRenderer.readableBody(chunks, kind: kind)
        }.value
    }

    func deleteDocument(id: UUID) {
        _ = try? store.deleteItem(id: id)
        refreshCounts()
    }

    private func refreshCounts() {
        libraryItemCount = (try? store.itemCount(excluding: LibraryShelf.excludedKinds)) ?? 0
    }

    // MARK: - Responder factory (the iOS mirror of makeAgentResponder — simpler:

    // no CoolHead/voice-mode plumbing (defaults safely); the history budget + decode cap ARE wired (PR #234))

    private static func makeResponder(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        provider: any InferenceProvider
    ) -> any RAGResponding {
        let sourceCollector = ToolSourceCollector()
        let afm = AppleFoundationModelsProvider()
        return AgentRAGResponder(
            store: store,
            embedder: embedder,
            provider: provider,
            toolsProvider: {
                var tools: [any AgentTool] = [
                    DateTimeTool(),
                    SystemStatusTool(appState: { Self.appStateLine(afm: afm) }),
                    SearchKnowledgeTool(
                        store: store,
                        embedder: embedder,
                        onHits: { hits in sourceCollector.record(hits) }
                    ),
                    ListDocumentsTool(store: store),
                    GetDocumentTool(store: store),
                ]
                // The turn straight after a look goes without the web unless its own words asked for a
                // search (LookAftermath, #768): it may be about the picture, and this turn cannot see it.
                let webAllowed = Self.webToolsAllowedNow() && !LookAftermath.withholdsWeb
                if webAllowed {
                    tools.insert(WikipediaTool(), at: 0)
                    tools.insert(FetchPageTool(), at: 0)
                    let deepReader = FetchPageTool(fetcher: URLSessionHTTPFetcher(timeout: 8))
                    tools.insert(WebSearchTool(deepReader: deepReader), at: 0)
                }
                // Same availability rule as the Mac (ToolPalettePolicy): the
                // knowledge tools need a corpus, the web trio needs the toggle.
                // This shell offers no bigger brain and no battery tool.
                return ToolPalettePolicy.filter(tools, availability: .init(
                    corpusHasItems: ToolPalettePolicy.corpusHasItems(count: try? store.itemCount()),
                    webAllowed: webAllowed,
                    deepBrainAvailable: false,
                    // Inert until a battery tool is ever wired into this
                    // palette (none is today); true because the phone has one.
                    hasBattery: true
                ))
            },
            sourceCollector: sourceCollector,
            thinkingModeProvider: {
                // The Mac's resolution, shared (#198). No Reasoning picker on the
                // phone, so the stored value is unset → the shared default (auto);
                // a spoken turn is fast unless voice mode's thinking toggle is on.
                // Read per turn. Lil (Qwen3.5) reads enable_thinking from this.
                let defaults = UserDefaults.standard
                return ThinkingModeResolver.resolve(
                    storedRaw: defaults.string(forKey: ThinkingModeResolver.storedModeKey),
                    forced: nil,
                    voiceModeActive: defaults.bool(forKey: VoiceModeDefaults.activeKey),
                    voiceThinkingEnabled: defaults.bool(forKey: ThinkingModeResolver.voiceThinkingKey)
                )
            },
            brainNameProvider: {
                // On Home no local tier is thinking: the identity line ("thinking with your Mini brain —
                // running entirely on this iPhone") would be false, and the image decline would name a brain
                // that can see. Blank drops the line and reads "This brain" (2026-10-19).
                if Self.homeBrainLive.withLock({ $0 }) { return "" }
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                return BrainTier(persisted: raw)?.displayName ?? ""
            },
            fastThinkingProvider: {
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                return BrainTier(persisted: raw)?.prefersFastThinking ?? false
            },
            // Lil reasons in steps, the same as the Mac (Kev, 2026-11-20); `-thinkingShape` still picks an A/B arm.
            thinkingShapeProvider: {
                let defaults = UserDefaults.standard
                // Brain at Home answers on the host: the phone's Lil shape stays out of that turn.
                let isLil = BrainTier(persisted: defaults.string(forKey: Self.selectedBrainKey) ?? "") == .lil
                    && !Self.homeBrainLive.withLock { $0 }
                return ThinkingShapeMode(
                    argument: defaults.string(forKey: ThinkingShapeMode.defaultsKey),
                    fallback: .shippedDefault(isLil: isLil)
                )
            },
            historyBudgetProvider: {
                // Read fresh each turn (hot-swap).
                Self.liveHistoryBudget()
            },
            groundingBudgetProvider: {
                // This shell had NO budget provider at all until 2026-08-13, so
                // every tier — including Mini, the mobile first-run default —
                // ran the 1100-token figure derived for Big's 8192-token window.
                // That is PR #101's fix, which never crossed to mobile.
                //
                // A spoken turn tightens again: prefill is paid in full before
                // the first token exists, at a measured 1.71 ms per prompt token
                // (Lil, live path), and it lands directly on time-to-first-audio.
                let defaults = UserDefaults.standard
                let raw = defaults.string(forKey: Self.selectedBrainKey) ?? ""
                return GroundingBudgetPolicy.tokens(
                    for: BrainTier(persisted: raw),
                    spoken: defaults.bool(forKey: VoiceModeDefaults.activeKey)
                )
            },
            ageClauseProvider: { Self.agePolicy().promptClause },
            egressClauseProvider: { EgressDisclosure.clause(Self.liveEgressFacts(), device: HostPlatform.thisDevice) },
            // What the mic heard during a voice turn (VoiceTurnPreparer), set for that turn only.
            voiceClauseProvider: { Self.voiceTurnClause.clause },
            // The language the reply comes back in (2026-11-19): the turn's own, else the device's; nil for English.
            replyLanguageClauseProvider: {
                // A voice turn falls back to the voice's language, never the device's (2026-11-20).
                let voice = UserDefaults.standard.bool(forKey: VoiceModeDefaults.activeKey) ? ReplyLanguage.spokenLanguage : nil
                return ReplyLanguage.liveClause(for: $0, earlierTurns: $1, voiceLanguage: voice)
            },
            // Pocket answers "what leaves?" with the facts themselves (Kev, 2026-11-29): LFM3 opened "Yes, some of it
            // can." and then denied it on 3 of 10 runs. Only when Pocket really answers: the key holds the eased pick
            // (the restore writes it back), MLX can run here (an A12 serves Mini), and Home isn't answering.
            fixedEgressFactsProvider: {
                let raw = UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? ""
                guard BrainTier(persisted: raw) == .pocket, Self.mlxAvailable, !Self.homeBrainLive.withLock({ $0 })
                else { return nil }
                return Self.liveEgressFacts()
            },
            // The first hello on Mini (Apple's or our own) is answered in our words: with nothing to pick up, it
            // made up a past (`OpeningReply`). Lil has its own introduction, and Home answers with the Mac's brain.
            openingFactsProvider: {
                let tier = BrainTier(persisted: UserDefaults.standard.string(forKey: Self.selectedBrainKey) ?? "")
                guard let tier, tier == .mini || tier == .pocket, !Self.homeBrainLive.withLock({ $0 }) else { return nil }
                return OpeningReply.Facts(
                    webSearch: Self.webToolsAllowedNow(), seesPictures: tier.supportsImageInput,
                    remembers: Self.memoryAutoCaptureEnabled(),
                    spoken: UserDefaults.standard.bool(forKey: VoiceModeDefaults.activeKey),
                    newcomer: UserDefaults.standard.integer(forKey: ReviewPromptLedger.turnsKey) < OpeningReply.Facts.newcomerTurns,
                    isMini: tier == .mini
                )
            },
            appStateProvider: { Self.appStateLine(afm: afm) },
            // The Mac's tool router, mirrored. Every brain takes it (Kev, 2026-11-02): without it Lil's every
            // message was an agent turn over pasted history, and Lil copied its last answer back word for word.
            // The group head and chains stay off here until their own phone run.
            plainRouteProvider: {
                ToolRouterWiring.route(
                    provider: provider,
                    enabled: ToolRouterWiring.isEnabled(),
                    dispatch: ToolRouterWiring.dispatchEnabled(),
                    groupRouter: ToolRouterWiring.groupRouterEnabled(),
                    allTiers: ToolRouterWiring.allTiersEnabled(whenUnset: true),
                    chain: ToolRouterWiring.chainEnabled()
                )
            }
        )
    }

    // MARK: - Memory distillation factory (the iOS mirror of the Mac's

    // makeMemoryDistillation — AFM distils, the corpus is source of truth, the
    // graph adapter mirrors facts into the temporal graph best-effort)

    private static func makeMemoryDistillation(
        store: KnowledgeStore,
        embedder: any EmbeddingService,
        ingester: DocumentIngester,
        fallback: any InferenceProvider,
        graph: (any DistilledFactGraphWriting)?,
        didWrite: (@Sendable (Int) -> Void)? = nil,
        onWriteTitles: (@Sendable ([String]) -> Void)? = nil
    ) -> MemoryDistillationCoordinator {
        MemoryDistillationCoordinator(
            distiller: ProviderMemoryDistiller(
                primary: AppleFoundationModelsProvider(instructions: { MemoryDistillationPrompt.instructions }),
                fallback: fallback
            ),
            ingester: ingester,
            store: store,
            embedder: embedder,
            graph: graph,
            didWrite: didWrite,
            onWriteTitles: onWriteTitles
        )
    }

    /// The live `.style` rows into the persona's stated-style line (#699 on the Mac, #730 here). Off the
    /// main actor from the distiller's hook: the persona's box is a Mutex and the store a GRDB queue. A
    /// failed read keeps the style already set, and an overtaken read is dropped (`UserStyleRefreshGate`).
    nonisolated static func refreshUserStyle(from memoryStore: MemoryStore?) {
        guard let memoryStore else { return }
        M1K3Persona.refreshUserStyle { try memoryStore.liveStyleTexts() }
    }

    // MARK: - Container path

    /// The app's Application Support directory (inside the iOS/visionOS sandbox
    /// container — no `homeDirectoryForCurrentUser`, which is macOS-only).
    private static func appSupportDirectory() throws -> URL {
        let dir = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true
        ).appendingPathComponent("M1K3", isDirectory: true)
        // The screengrab harness (M1K3_SCREENGRAB=1) moves every store to a
        // SIBLING root so a capture run never touches the live one.
        let root = ScreengrabHarness.current.dataRoot(live: dir)
        // A new run token empties that sibling root first, as on the Mac: a simulator kept a persona seeded on
        // 2026-12-11 through every later run, and answered a lease question from a bread recipe.
        try ScreengrabHarness.current.prepareRoot(live: dir)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        return root
    }
}
