//
//  ContentView.swift
//  M1K3App
//
//  The chat surface: a streaming transcript grounded in the user's own knowledge,
//  a Liquid Glass input bar, drop-to-ingest, and a settings sheet for the runtime
//  picker. The view is intentionally dumb — it reads `env.chat.messages` and calls
//  package methods; all the stateful folding lives in the tested ChatSession.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-fable-5, 2026-06-11 — voice-first mode: full-window body
//  swap to VoiceModeView, toolbar entry + ⌘⇧V, chat actions hidden while active.
//  Confidence 0.8.
//  Review: Kev + claude-opus-4-8, 2026-06-21 — voice-first MERGED into the chat:
//  the full-window body-swap is replaced by a bottom VoiceDock overlay
//  (safeAreaInset) over the still-visible transcript. The top avatar yields to the
//  dock's face, the input bar hides under voice, follow-latest pauses (scroll-back),
//  and chat actions stay reachable. Confidence 0.75 (layout/feel verify-at-⌘R).
//  Review: Kev + claude-opus-4-8, 2026-06-26 — the 06-21 dock was a regression in
//  use (avatar shrank to a 92pt corner card). Reverted to a FULL-WINDOW voice hero
//  (VoiceModeView) mounted as a full-window overlay: the avatar fills the window,
//  karaoke + controls float on glass. Confidence 0.75 (look verify-at-⌘R).
//  Review: Kev + claude-fable-5.1, 2026-09-06 — ModelGateView's `.unavailable` card carries the #237 download
//  offer ("Download Mini (one-time, ~630 MB)"), the Lil rescue secondary beside it. Confidence 0.75 (verify at ⌘R
//  on a blocked-AFM Mac).
//  Review: Kev + claude-fable-5.1, 2026-09-07 — the App Store screengrab beat: once `isReady` flips, ContentView fires
//  `performScreengrabBeat()` exactly once (no-op without M1K3_SCREENGRAB=1); the attachment store
//  routes through the harness root too (2026-09-08 fold). Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the Send button morphs to Stop (stop.fill, red, ⌘.) while an
//  answer streams; Return stays Send only while idle. Confidence now 0.85 (verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-09-11 — `starters` state (seeded from StarterPrompts' door) + a
//  task on the GreetingCard redraws the chips from `env.starterPrompts()` every time the canvas goes
//  blank (the card only exists in the empty branch, so a plain task re-runs per blank canvas).
//  Review: Kev + claude-fable-5.1, 2026-09-11 — the in-chat karaoke band shows only while the notch HUD
//  is OFF (Settings ▸ General): with the HUD on, M1K3's words are already captioned above every window
//  and the band doubled them (Kev: "we probably don't need the in-app HUD over the chat"). Off = the
//  read-along stays. Confidence now 0.85.
//  Review: Kev + claude-opus-5, 2026-09-14 — the Private Cloud Compute control (ADR 0006): a cloud button
//  that arms the NEXT message, shown only with a PCC backend and the switch on; an armed send opens the
//  consent sheet and the draft stays until it's confirmed. Disarms when it can't be honoured. The sheet
//  condition is `PrivateCloudRung.presentsConsent` (tested). The gate is re-read before the draft is
//  cleared, so a send refused at send time leaves the words in the field (seen live: a refusal used to
//  empty the field with nothing sent and nothing said). "Keep it on this Mac" disarms, and an exhausted or
//  unavailable control re-reads the status until it can be used (it used to recover only on relaunch).
//  Confidence 0.8 (verified by launch with the Debug echo backend).
//  Review: Kev + claude-fable-5.1, 2026-09-15 — the rating ask: a liked answer records delight, every completed turn re-checks the ledger, and this view alone calls requestReview.
//  Review: Kev + claude-fable-5.1, 2026-09-15 (2) — a re-tapped thumb no longer double-counts; the ask needs a visible window (local review fold).
//  Review: Kev + claude-opus-4-6, 2026-09-16 — file-as-context: a doc.badge.plus button, a third
//  fileImporter for text/source/markup/PDF, pendingFiles strip (capsule chips), and the send path
//  prepends file contextBlocks to the draft. Files are turn context, not permanent RAG. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-09-23 — `.settings` in the detail switch (Settings is a screen
//  now); the gate's "Open Settings" links and the screengrab beat select it. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-26 — one attach button (paperclip) and one picker replace the
//  image + file pair; `AttachmentRouting` (tested) sorts images from text and names an image a blind brain
//  can't take. Two fileImporters on one view was also a SwiftUI hazard. Confidence 0.85 (verify at ⌘R).
//  Review: Kev + claude-opus-5-5, 2026-09-26 (2) — PCC stays on for the conversation (`PrivateCloudArming`,
//  tested): the sheet shows once, later sends reuse its answer; off on decline, manual off, a conversation
//  change, an unready control, or any staged attachment (files too — they used to slip past the disable).
//  Implements the ADR 0006 amendment, which awaits Kev. Confidence 0.8 (verify by launch, Debug echo backend).
//  Review: Kev + claude-opus-5-5, 2026-09-26 (3) — review fold: a consent for another conversation (switched
//  under an open sheet) sends nothing and keeps the words; ChatSession enforces the same. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-26 (4) — PR #412 review fold: a PCC send also refuses while an
//  attachment is staged (one staged with the sheet open used to go through, text only). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-27 — ModelGateView re-reads availability every 2 s while
//  it is up (`availabilityRecheck`), so "Preparing Mini…" lifts itself when AFM recovers. Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — voice mode sits on the window glass (VoiceModeView drops its private
//  gradient); the overlay comment records the opacity fallback if the transcript ghosts through. Review fold the
//  same day: the orbs route through `AmbientBackdropPolicy` (voice mode no longer a cue — they were hidden behind
//  the hero's gradient since 06-26 and would now show), and the split view is `.disabled` under the hero so Tab
//  cannot reach the covered text field. Confidence 0.8 (the disabled Tab order is verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-09 (PR #525 fold) — the split view is also `.accessibilityHidden`
//  under the hero: `.disabled` kept the covered transcript and sidebar in the VoiceOver tree. Pinned in
//  VoiceModeFloorTests. Confidence 0.8 (verify-by-launch with VoiceOver).
//  Review: Kev + claude-fable-5.1, 2026-10-09 (#479) — the staged-switch pitch said "everything stays on
//  this Mac": it meant the weights are on disk, but read as the retired privacy absolute. Copy only.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (PR #527 fold) — the pitch says "the weights are already on
//  this Mac", so the sentence names what is on disk.
//  Review: Kev + claude-fable-5.1, 2026-10-10 (#552) — the transcript follows a streaming turn only while
//  pinned to the bottom (`onScrollGeometryChange`, 48 pt); a scroll-up releases it, a new turn re-pins; the
//  reasoning follow is unanimated so it never fights the disclosure's height animation. Verify by launch.
//  Review: Kev + claude-fable-5.1, 2026-10-10 (#554 pass) — the rule is `TranscriptFollowPolicy` (M1K3Chat,
//  tested): only a scroll UP releases the pin, so content growth under a still reader never does; the new-turn
//  re-pin is unanimated. Confidence 0.8 (verify by launch owed).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — chat chrome 1.1 (Kev, TestFlight): the avatar is the backdrop or
//  off (panel retired; a stored "panel" reads as background), the thinking rain is unmounted, and the toolbar
//  puts the sidebar toggles at the window's edges (system toggle left, Review panel last on the right with a
//  fixed spacer; ⌃⌘S / ⌥⌘R live in View-menu commands). Confidence 0.7 (verify by launch owed: overflow,
//  system toggle after collapse, light + dark).
//  Review: Kev + claude-opus-5.5, 2026-10-11 (review fold) — VoiceOver hears M1K3's state as announcements
//  (the panel was its only readable avatar); the greeting's season is `SeasonalLook.now(enabled:offline:)`.
//  Confidence 0.75 (announcements by ear).
//  Review: Kev + claude-opus-5.5, 2026-10-11 (PR 2b) — the brain-upgrade card carries a pre-ticked "Also get
//  semantic memory" (`SemanticMemoryOffer`) beside a Lil/Big fetch; "Fetch" starts `.semanticMemory` through
//  `env.startDownload`.
//  Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — O1 "Fetch" QUEUES semantic memory behind the fetch and the
//  swap (`requestSemanticMemory(after:)`); O2/O4 the toggle's reserved slot and "Starts after X is ready". Confidence 0.7.
//  Review: Kev + claude-sonnet-5.5, 2026-10-22 — Offline AI Flight Club: the greeting's season is
//  `SeasonalLook.now(enabled:offline:)` with `NetworkPathWatch.shared.isOffline`. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-27 — typed answer blocks (#717): a choices card is live on the newest
//  message only, while no turn responds (`acceptsChoices`), and a follow-up send from a chip or a card is dropped
//  here while one does, as ChatScreen's brainReady gate does on iOS: env.send ran its side effects (auto-route,
//  preempt, auto-speak, then the landing chime and artifact surfacing on the in-flight answer) before ChatSession
//  dropped the send. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-10-26 — #708: `fieldReportDraft` + the FieldReportSheet beside the PCC
//  consent sheet; MessageView's "Send this exchange…" asks `env.chat.exchange(for:)` for the one exchange and
//  FieldReporter for the redacted draft. Confidence 0.75 (verify-by-launch, UNVERIFIED this run).
//  Review: Kev + claude-opus-5.5, 2026-10-26 (code-review fold) — the offer is wired only when
//  `AgeAppropriateness.fieldReportAllowed` says the band may see it (not under 13, not 13–15), read per render
//  like the web tools' gate; otherwise MessageView gets nil and shows no button. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (bot review fold) — and only for `message.isExchangeAnswer`: a script's
//  output or a PCC notice has no exchange, so it gets no button rather than one that silently does nothing.
//  Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-27 — voice mode fades the split view to opacity 0 under the hero: the
//  10-09 glass-only cover (VoiceModeView's Open) let the transcript, its streaming answer and the sidebar show
//  through on 541. Confidence 0.7 (verify-by-launch, UNVERIFIED this run; Kev also saw a second avatar, unexplained).
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #750: SnagBanner in its own top inset (it never hides a permission
//  recovery or an ingest failure), age-gated like #708's offer, handing off to FieldReportSheet. Confidence
//  unchanged.
//  Review: Kev + claude-opus-5.5, 2026-10-30 — the banner lost `.fixedSize(vertical:)`: `.contentSize` measures the
//  root narrow, the line wrapped to a column and pushed the split view to 1,530 pt in a 964 pt window (Kev's Mac
//  check). The root's floor rises to chatDetail's 520, so the smallest window no longer clips the composer.
//  Confidence 0.8 once re-measured by launch.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — a Debug build names the model behind each brain (`withDebugModel`, Kev's ask). Release unchanged.
//  Review: Kev + claude-opus-5.6, 2026-12-24 — every build names it now (`withModel`).
//  Review: Kev + claude-opus-5.5, 2026-11-03 — a web search toggle beside the brain switcher (Kev: "a toggle on the
//  chat screen to enable web search, just so it's clear, like the brain toggle"). Same key as Settings ▸ Privacy
//  and the menu bar. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-fable-5.2, 2026-11-13 — banner and strip icons that sit beside their own text are hidden from accessibility. Lint-driven (`accessibility_label_for_image` / `accessibility_trait_for_button`, on since this PR); not yet heard in VoiceOver.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: Kev + claude-opus-5.5, 2026-11-14 — a send with files and no pictures is a READ (`env.read`: instructions only,
//  on this Mac, display-only) instead of FILE blocks prepended to a full chat turn; a read's answers offer "Keep this".
//  Review: Kev + claude-opus-5.5, 2026-11-14 (the summoned pass on #833) — a read that cannot start hands the question
//  and the files back to the composer instead of dropping them. Confidence 0.7 (compile-checked).
//  Review: Kev + claude-opus-5.5, 2026-11-18 (Kev: remove the chat's splash-screen questions, they come out odd and
//  M1K3 quotes them oddly) — the starters state and its redraw task are gone with the chips.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the call-consent message and the Lil/Big upgrade pitch
//  are single literals (no `+` join; the pitch is String(localized:)). English unchanged.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 (pre-push review fold) — the staged-switch pitch and the Switch/Fetch button
//  too. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — the window root supplies `openCodeBlock`, so every code card's Open button opens its block in the panel (1.6). Verify-by-launch. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — a conversation change closes a generated page (ReviewModel.closeArtifactIfShowing).
//  Review: Kev + claude-opus-5-5, 2026-11-23 — Open With on the Mac (#893 C): files the delegate holds
//  (`SharedFileInbox`) land through `receiveSharedFiles()` → `attach(urls)`, the paperclip's path, on the chat
//  destination, in a new chat when this one has messages, waiting out a turn, voice, the Private Cloud sheet or a
//  consented send still launching (`privateCloudSending`, as on the phone). Never sent. Confidence 0.8 (verified by
//  launch on the sandboxed Debug build: a running app, two files at once, and a menu-bar-only cold launch).
//  Review: Kev + claude-opus-5-5, 2026-11-23 (#898 review: a waiting file looked lost) — a plain caption over the
//  composer while opened files wait out a reply or the Private Cloud sheet, and on a material capsule at the top of
//  the voice overlay while voice holds them (the bar hides in voice); `SharedFileIntake.waitingHint` words it, one
//  announcement when it shows. It only tells: staging is unchanged. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-11-23 (pre-push review fold) — the hint hangs above the bottom band from a
//  zero-height anchor, on a fixed material capsule, instead of a row in it (a row grew the safe-area inset mid-reply
//  and jumped the transcript; an alignmentGuide was ignored and drew it over an offer card), and it is announced again
//  for each new wait reason. Confidence 0.8 (verified by launch: the transcript holds still when the hint appears).
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 28) — dropped and picked files ingest one
//  after another in one task, where a task per file let them interleave at every await. Confidence 0.8, not tried
//  by launch.
//  Review: Kev + claude-opus-5.6, 2026-12-24 — a shorter chat: the avatar switch and Record call fold into a More menu (a live recording
//  keeps its Stop in the toolbar), and auto-speak leaves the message box unless it is on. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — the messages and the spoken line are views of their own (`ChatTranscript`, `SpokenLineBand`):
//  read from this body, every streamed flush rebuilt the toolbar, half of a saturated main thread. The follow no longer
//  animates. Confidence 0.85: sampled before, to be sampled again on the build.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — typing no longer rebuilds the window: the words live in `ComposerDraft`, and only the
//  box, the send button and the backdrop read it, each in an `OwnBody`. As this view's own state, every key press rebuilt the toolbar
//  and its menus (76% of a main thread that was 77% busy). Confidence 0.9.

import M1K3Avatar
import M1K3Chat
import M1K3Inference
import M1K3LanguageModel
import M1K3Preview
import M1K3Screengrab
import M1K3Voice
import os
import StoreKit
import SwiftUI
import UniformTypeIdentifiers

struct ContentView: View {
    @Environment(AppEnvironment.self) private var env
    /// Files opened in M1K3 (Finder's Open With, the Dock icon), held by the app delegate until staged here.
    @Environment(SharedFileInbox.self) private var sharedFiles
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The words in the message box. This body only passes it on: a read of it here, outside an `OwnBody` or an action,
    /// rebuilds the toolbar at every key press.
    @State private var composer = ComposerDraft()
    /// Which sidebar destination is showing. `.conversation(_)` is transient —
    /// picking a past conversation switches to it and snaps back to `.chat`
    /// (see the onChange in `body`). Not persisted: every launch opens on
    /// `.chat`, matching the app's existing "chat is the front door" rule.
    @State private var sidebarSelection: SidebarSelection? = {
        // Screengrab harness: open on the plate's room (no-op without the env).
        let harness = ScreengrabHarness.current
        if harness.showsDocuments { return .documents }
        if harness.showsMemories { return .memories }
        return .chat
    }()

    @State private var screengrabBeatFired = false
    /// The App Store rating sheet — asked only when the ledger says the
    /// moment is earned (ReviewPromptPolicy); the system may still decline.
    @Environment(\.requestReview) private var requestReview
    /// Occlusion-based (WindowVisibility): the ask is consumed only while
    /// this window can actually be seen — a popover-driven turn with the
    /// main window minimised must not spend the version's one chance.
    @Environment(\.windowVisible) private var windowVisible
    /// Sidebar column visibility, bridged to NavigationSplitViewVisibility
    /// (not directly UserDefaults-storable) — same persisted-Bool shape as
    /// `avatarDisplay` below.
    @AppStorage(AppEnvironment.sidebarVisibleKey) private var sidebarVisible = true
    /// The width-driven TRANSIENT sidebar state (auto-collapse on a narrow
    /// window); `sidebarVisible` above stays the user's persisted preference.
    /// **Optional, seeded nil**: until the first width-driven flip actually
    /// lands, `effectiveSidebarVisible` reads the persisted preference. A
    /// non-optional `true` seed made a persisted-HIDDEN sidebar render open
    /// then animate shut on every wide launch — the handoff read the stale
    /// seed the instant `windowWidth` became non-nil, before the deferred
    /// correction ran (2026-07-25 review finding).
    @State private var sidebarShown: Bool?
    /// Last observed window width — nil until the first layout pass.
    @State private var windowWidth: CGFloat?
    @State private var showImporter = false
    @State private var showAttachmentImporter = false
    @State private var pendingAttachments: [ImageAttachment] = []
    @State private var pendingFiles: [FileAttachment] = []
    /// Sends are more questions about the last read's text ("Ask more" under it), until the pill's ✕.
    @State private var aboutText: String?
    /// ADR 0006: the chat-egress consent (default OFF), held here so the input
    /// bar re-renders when Settings flips it.
    @AppStorage(ChatEgressConsent.defaultsKey) private var privateCloudConsent = false
    /// The brain picker's PCC pick and the sheet's one answer — both persisted,
    /// so they hold across conversations and relaunches until PCC is un-picked
    /// (ADR 0010).
    @State private var privateCloudArming = PrivateCloudArming(
        isOn: UserDefaults.standard.bool(forKey: PrivateCloudArming.selectedDefaultsKey),
        consent: UserDefaults.standard.object(forKey: PrivateCloudArming.consentDefaultsKey) as? Bool
    )
    /// A send waiting on the consent sheet; the draft stays until it's confirmed.
    @State private var privateCloudPending: PendingPrivateCloudSend?
    /// A consented Private Cloud send between the sheet closing and `isResponding`: an opened file waits it out,
    /// since a new chat under it would leave the send aimed at the old conversation (#893 C, as on the phone).
    @State private var privateCloudSending = false
    /// One exchange waiting on the "Send this exchange to Round Tower?" sheet (#708).
    @State private var fieldReportDraft: FieldReportDraft?
    @State private var attachmentError: String?
    @State private var showConsentDialog = false
    @State private var isDropTargeted = false
    /// Set by the intro card's "Introduce yourself" — the floor is theirs.
    @FocusState private var inputFocused: Bool
    @AppStorage(AppEnvironment.avatarDisplayKey) private var avatarDisplayRaw = AvatarDisplay.defaultValue.rawValue
    /// Backdrop or off; a stored legacy "panel" reads as the backdrop (`AvatarDisplay(persisted:)`).
    private var avatarDisplay: AvatarDisplay {
        AvatarDisplay(persisted: avatarDisplayRaw)
    }

    /// Auto-route on → M1K3 picks the brain → a manual toolbar pick would snap back
    /// next turn, so the switcher disables itself. Reactive so toggling Auto-route in
    /// Settings updates the chat toolbar live.
    @AppStorage(AppEnvironment.autoRouteBrainKey) private var autoRouteBrain = false
    @AppStorage(AppEnvironment.webSearchEnabledKey) private var webSearchEnabled = true
    /// First completed turn ever — flips the GreetingCard from the full
    /// first-session greeting to the quiet returning-user variant (a veteran's
    /// every new conversation must not replay "Nice to meet you").
    @AppStorage("greeting.firstTurnDone") private var greetingFirstTurnDone = false
    /// Settings ▸ Companion ▸ Seasonal looks. The greeting dresses up in season unless opted out.
    @AppStorage(CompanionDefaults.seasonalLooksKey) private var seasonalLooks = true
    /// Voice mode's toolbar button stays LABELED ("Voice mode", not icon-only)
    /// until the first entry — the headline feature must not hide behind an
    /// unlabeled wave glyph for someone who's never found it.
    @AppStorage(AppEnvironment.hasEnteredVoiceModeKey) private var hasEnteredVoiceMode = false
    /// Chat auto-speak: answers are spoken as they stream, karaoke band follows.
    @AppStorage(VoiceModeDefaults.autoSpeakKey) private var autoSpeakEnabled = false
    /// When the notch HUD is on it already captions what M1K3 is saying above
    /// every window; the in-chat band then only doubles it (Kev, 2026-09-11).
    @AppStorage(AppEnvironment.notchHUDEnabledKey) private var notchHUDEnabled = false

    /// Readable measure for the chat column on large windows: transcript and
    /// input bar cap at this width and centre, instead of stretching edge to
    /// edge (~90+ chars/line reads badly, and worse in the dyslexia modes).
    fileprivate static let chatContentMaxWidth: CGFloat = 760

    /// Bridges the persisted preference + the width-driven transient state to
    /// NavigationSplitView's own visibility type. The 07-14 comment here
    /// claimed `.automatic` gives native narrow-window auto-collapse — it
    /// doesn't on macOS (that's iPhone/iPad size-class behaviour; a 560pt Mac
    /// window kept the sidebar pinned and clipped the labels), so the collapse
    /// is now hand-rolled via `SidebarAutoCollapse` (M1K3Preview, unit-pinned):
    /// crossing below the threshold collapses TRANSIENTLY (`sidebarShown`),
    /// crossing back restores the persisted preference (`sidebarVisible`), and
    /// explicit writes only persist while wide — a narrow-width `.detailOnly`
    /// echo must not clobber the user's real preference.
    private var columnVisibility: Binding<NavigationSplitViewVisibility> {
        Binding(
            get: { effectiveSidebarVisible ? .automatic : .detailOnly },
            set: { setSidebar(visible: $0 != .detailOnly) }
        )
    }

    /// The persisted preference rules until the first width-driven flip seeds
    /// the transient state — so a persisted-hidden sidebar never flashes open
    /// while the deferred correction is in flight.
    private var effectiveSidebarVisible: Bool {
        sidebarShown ?? sidebarVisible
    }

    /// One write path for BOTH the binding's set and the toolbar toggle, so
    /// the transient/persisted split can't drift between them.
    private func setSidebar(visible: Bool) {
        sidebarShown = visible
        if SidebarAutoCollapse.persistsPreference(atWidth: windowWidth) {
            sidebarVisible = visible
        }
    }

    var body: some View {
        // #79 (closed-form): the review panel is a PLAIN trailing HStack
        // member, NOT the native .inspector. Both 08-06 crash reports show
        // SwiftUI's SplitViewChildController synchronously re-invalidating a
        // hosted platform view (WKWebView/QLPreviewView) inside AppKit's
        // constraint pass — _postWindowNeedsUpdateConstraints throws
        // mid-flush and the process aborts. DeferredPanelMount only moved
        // the first mount out of the pass; resize/toggle re-entered. Taking
        // the split-view controller out of the panel's path removes the
        // crashing actor entirely. Cost: fixed 420pt width (no drag-resize)
        // until AppKit's re-entrancy is fixed upstream (macOS 26.4 25E246).
        HStack(spacing: 0) {
            splitRoot
            if env.review.isPresented {
                Divider()
                ReviewPanel(review: env.review)
                    .frame(width: 420)
                    .ignoresSafeArea(.container, edges: .top)
                    .transition(.move(edge: .trailing))
            }
        }
        .animation(.easeInOut(duration: 0.25), value: env.review.isPresented)
        // Every code block's Open button opens THAT block in the panel (1.6).
        // A new chat, a switch or a delete closes a generated page (a link or file the user opened stays).
        .onChange(of: env.chat.activeConversationID) { _, _ in env.review.closeArtifactIfShowing() }
        .environment(\.openCodeBlock) { language, code in
            env.openCodeBlock(language: language, code: code)
        }
        // Screengrab harness: one launch beat per plate once the brain is ready
        // (no-op without M1K3_SCREENGRAB=1 — see AppEnvironment+Screengrab).
        .task(id: env.isReady) {
            guard env.isReady, !screengrabBeatFired else { return }
            screengrabBeatFired = true
            if ScreengrabHarness.current.opensSettings { sidebarSelection = .settings }
            await env.performScreengrabBeat()
        }
    }

    private var splitRoot: some View {
        NavigationSplitView(columnVisibility: columnVisibility) {
            SidebarView(selection: $sidebarSelection)
                .navigationSplitViewColumnWidth(min: 220, ideal: 260, max: 340)
        } detail: {
            switch sidebarSelection {
            case .documents:
                NavigationStack { DocumentsView() }
            case .memories:
                // MemoriesView carries its own NavigationStack (it's also
                // presented as a sheet from Settings → You) — don't nest one.
                MemoriesView()
            case .calls:
                NavigationStack { CallsView() }
            case .heartbeat:
                NavigationStack { HeartbeatScreen(env: env) }
            case .todos:
                NavigationStack { TodosScreen(env: env) }
            case .settings:
                // Its own stack, like every destination: the chat's toolbar
                // items must not follow you into Settings.
                NavigationStack { SettingsView() }
            default:
                // .chat, the transient .conversation(_) (see onChange below),
                // and nil all read as chat.
                chatDetail
            }
        }
        // Cross-scene destination requests (Settings' "Show the Heartbeat",
        // the menu bar): consume-and-clear — the selection itself stays local
        // (the AppEnvironment+Sidebar deliberate call); this is only the
        // request channel. The .task arm covers a request set BEFORE this
        // window (re)opened, which onChange would miss.
        .onChange(of: env.pendingSidebarRequest) { _, requested in
            if let requested {
                sidebarSelection = requested
                env.pendingSidebarRequest = nil
            }
        }
        .task {
            if let requested = env.pendingSidebarRequest {
                sidebarSelection = requested
                env.pendingSidebarRequest = nil
            }
        }
        // A file opened in M1K3 (Open With, the Dock icon) waits out a turn, voice or the Private Cloud sheet,
        // then lands in the composer. `initial` stages one held through onboarding or a cold launch.
        .onChange(of: sharedFiles.files, initial: true) { _, _ in receiveSharedFiles() }
        .onChange(of: sharedFilesWait) { _, _ in receiveSharedFiles() }
        // VoiceOver hears the waiting hint when it shows, and again each time the reason changes.
        .onChange(of: sharedFileWaitReason, initial: true) { _, reason in
            if reason != nil, let sharedFileHintText {
                AccessibilityNotification.Announcement(sharedFileHintText).post()
            }
        }
        // A conversation row is a PICK, not a destination to linger on —
        // switch to it and immediately return the selection to .chat so the
        // sidebar highlight settles on "Chat", matching what's now showing.
        .onChange(of: sidebarSelection) { _, newValue in
            if case let .conversation(id) = newValue {
                env.chat.switchTo(id)
                sidebarSelection = .chat
            }
        }
        .frame(minWidth: 480, minHeight: 520)
        // The hand-rolled narrow-window auto-collapse (see columnVisibility's
        // comment): edge-triggered on threshold CROSSINGS only, so a manual
        // re-open on a narrow window survives further resizing within the band.
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.width
        } action: { newWidth in
            let firstLayout = windowWidth == nil
            let change = SidebarAutoCollapse.transition(
                from: windowWidth, to: newWidth, preferredVisible: sidebarVisible
            )
            windowWidth = newWidth
            guard let change else { return }
            if firstLayout {
                // First layout has no established NavigationSplitView tiling to
                // re-enter, so seed the transient state SYNCHRONOUSLY (matching
                // the preference already showing) — no animation, no flash, and
                // not the re-entrant re-tile the deferral below guards against.
                sidebarShown = change
                return
            }
            // Defer the column flip OUT of the layout pass this callback runs
            // in: toggling NavigationSplitView visibility re-tiles the
            // titlebar/sidebar (NSThemeFrame), and doing that re-entrantly
            // inside AppKit's display cycle is the NSGenericException
            // crash class caught on 07-25 (twice, EXC_BREAKPOINT via
            // _crashOnException during _updateSidebarPositionIfNeeded).
            Task { @MainActor in
                withAnimation(.snappy) { sidebarShown = change }
            }
        }
        // Voice-first as a FULL-WINDOW hero: the avatar fills the window with the
        // karaoke line + controls floating on glass, covering the chat while
        // active (the chat answer still lands in the transcript underneath). This
        // replaced the 06-21 bottom dock — Kev wanted the face full screen, not a
        // 92pt corner card. Mounted as an overlay (not a body-swap) so the toolbar
        // chrome stays reachable and the transition is a clean fade. The hero's glass
        // alone did not cover the chat: on 541 the transcript, its streaming answer
        // and the sidebar showed through (Kev, 2026-10-27). So the split view fades
        // out under the overlay while voice is active, riding the hero's spring.
        // Disabled underneath the hero: the covered transcript, input and sidebar
        // leave the key-view loop, so Tab from the hero cannot land typing in a
        // text field nobody can see (and Space stays the barge-in). The overlay
        // and the toolbar sit outside this modifier, so they stay live. Hidden
        // from VoiceOver for the same reason: `.disabled` leaves the covered
        // transcript and sidebar in the accessibility tree, so the cursor could
        // still land on rows nobody can see.
        .opacity(env.isVoiceModeActive ? 0 : 1)
        .disabled(env.isVoiceModeActive)
        .accessibilityHidden(env.isVoiceModeActive)
        .overlay {
            if env.isVoiceModeActive {
                VoiceModeView()
                    // The waiting hint, at the top where nothing of voice's own glass sits (its spoken lines and
                    // controls are bottom-anchored), on a fixed material capsule so it reads over the face.
                    .overlay(alignment: .top) {
                        if let sharedFileHintText {
                            sharedFileHint(sharedFileHintText)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(.ultraThinMaterial, in: Capsule())
                                .padding(.top, 12)
                        }
                    }
                    // Grow open from the centre, where the backdrop's face sits, instead of a
                    // flat cross-fade — the felt "hero zoom" without matchedGeometry's
                    // empty-frame trap: the hero is a FRESH RealityView that rebuilds
                    // its scene, so a matched-frame morph would zoom an empty rect and
                    // pop the face in after. A plain scale+opacity spring is robust
                    // (no namespace, no two-scenes), and the opacity masks the scene
                    // build during the grow. Collapses back on exit.
                    .transition(.scale(scale: 0.88).combined(with: .opacity))
            }
        }
        .animation(.spring(response: 0.42, dampingFraction: 0.82), value: env.isVoiceModeActive)
        .background {
            // Ambient drifting orbs while capturing audio (recording / dictation)
            // or throughout voice-first mode, fading in over the glass. Sits
            // above the window glass, behind content. Global (not chat-scoped):
            // a call recording can be started from CallsView too, and stays in
            // flight while browsing elsewhere.
            if showsAmbientBackdrop {
                AudioCaptureBackdrop().transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.45), value: showsAmbientBackdrop)
        .glassBackdrop()
        .dropDestination(for: URL.self) { urls, _ in
            // One task, one file at a time. A task per file ran the ingests interleaved: the first to
            // finish cleared `isIngesting` under the others, and each finisher overwrote the banner.
            Task {
                for url in urls {
                    await env.ingest(url: url)
                }
            }
            return true
        } isTargeted: { isDropTargeted = $0 }
        .overlay { if isDropTargeted { DropHintView() } }
        .toolbar { toolbarContent }
    }

    /// The chat surface: avatar + transcript + input, plus everything only
    /// meaningful while actively chatting (the readiness gate, the fading top
    /// scrim, the avatar backdrop, top banners, the record-call consent
    /// dialog, image-attach/document importers). Extracted so the
    /// NavigationSplitView's other three destinations (Documents/Memories/
    /// Calls) don't inherit chat-only chrome.
    private var chatDetail: some View {
        VStack(spacing: 0) {
            transcript
                // Bottom chrome rides a safeAreaInset (not a VStack sibling) so
                // the transcript SCROLLS UNDER the bar and its material blurs
                // real content — the macOS bar idiom, matching the toolbar's
                // material above. followLatest's .bottom anchor automatically
                // lands above the inset.
                .safeAreaInset(edge: .bottom, spacing: 0) { bottomChrome }
        }
        .animation(.spring(duration: 0.35), value: showsBrainUpgradeNudge)
        // 480 to MATCH the window's own minWidth — the old 600 exceeded it, so
        // a 480-560pt window clipped the detail (the download bar overflowed
        // the window edge in Kev's 07-25 screenshots). The transcript/input
        // column is cap-and-centre (chatContentMaxWidth), so it degrades fine.
        .frame(minWidth: 480, minHeight: 520)
        // Readiness gate, narrowed 2026-07-25: the full blocking surface only
        // mounts when NOTHING can serve a turn (.blocked). While the selected
        // brain's weights download WITH Mini available, the gate is `.interim`
        // — Mini answers (InterimBrainPolicy routes the façade) and a slim
        // banner over the transcript carries the progress instead of a wall.
        // Turns still can't fire against still-downloading weights: the façade
        // override routes them to AFM until `modelLoad == .ready`.
        .overlay {
            if env.chatGate == .blocked {
                ModelGateView(
                    readiness: env.readiness,
                    brainName: env.downloadingBrainName,
                    switchToLil: env.isBrainDownloaded(.lil) && [.mini, .pocket].contains(env.selectedBrain)
                        ? { env.selectBrain(.lil) }
                        : nil,
                    downloadOffer: env.pendingBrainDownloadOffer.map { tier in
                        (tier, { env.acceptPendingBrainDownloadOffer() })
                    }
                ) { Task { await env.warmUpSelectedBrainOnLaunch() } }
                    .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.3), value: env.chatGate)
        // Warm the restored brain on launch so readiness can reach .ready without
        // the user firing the first turn (init's direct assignment skips the
        // didSet that would otherwise kick the load). Idempotent.
        .task { await env.warmUpSelectedBrainOnLaunch() }
        .background {
            // The avatar as a full-window backdrop behind the glass bubbles (the
            // default; the toolbar toggle turns it off). Standard chat mode only —
            // voice mode has its own hero. It recedes reactively while you
            // read/type so text stays legible.
            if avatarDisplay == .background, !env.isVoiceModeActive {
                OwnBody { AvatarChatBackground(env: env, isTyping: !composer.isEmpty) }
                    .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.35), value: avatarDisplay)
        // Faded top chrome, mirroring the bottom bar: a gradient-masked
        // material scrim over the titlebar region that dissolves downward —
        // no hard system band (toolbarBackground can't fade; this overlay
        // is the counterpart to bottomChrome's masked material). Hidden in
        // voice mode so the full-window hero keeps its clean edges.
        .overlay(alignment: .top) {
            if !env.isVoiceModeActive {
                Rectangle()
                    .fill(.ultraThinMaterial)
                    .frame(height: 96)
                    .mask {
                        LinearGradient(
                            stops: [
                                .init(color: .black, location: 0.0),
                                .init(color: .black.opacity(0.6), location: 0.55),
                                .init(color: .clear, location: 1.0),
                            ],
                            startPoint: .top, endPoint: .bottom
                        )
                    }
                    .ignoresSafeArea(edges: .top)
                    .allowsHitTesting(false)
            }
        }
        // The interim banner mounts AFTER the top scrim so it rides ABOVE the
        // fog band, not inside it — a later .overlay draws on top (2026-07-25
        // review finding: the banner was being drawn under the 96pt scrim).
        .overlay(alignment: .top) {
            if env.chatGate == .interim {
                InterimMiniBanner(load: env.modelLoad, brainName: env.downloadingBrainName)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .confirmationDialog("Record this call?", isPresented: $showConsentDialog, titleVisibility: .visible) {
            Button("Record once") { Task { await env.affirmConsentAndRecord(scope: .once) } }
            Button("Always allow") { Task { await env.affirmConsentAndRecord(scope: .remembered) } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("""
            You’re responsible for having consent from everyone on the call. Recording is on-device only — audio \
            never leaves this Mac.
            """)
        }
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: [.pdf, .plainText, .text, .rtf],
            allowsMultipleSelection: true
        ) { result in
            if case let .success(urls) = result {
                Task {
                    for url in urls {
                        await env.ingest(url: url)
                    }
                }
            }
        }
        .alert(
            "Couldn't attach",
            isPresented: Binding(
                get: { attachmentError != nil },
                set: { if !$0 { attachmentError = nil } }
            )
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(attachmentError ?? "")
        }
        // One picker for images and files; AttachmentRouting sorts them.
        .fileImporter(
            isPresented: $showAttachmentImporter,
            allowedContentTypes: AttachmentRouting.contentTypes(
                imagesAccepted: env.selectedBrain.supportsImageInput
            ),
            allowsMultipleSelection: true
        ) { result in
            if case let .success(urls) = result {
                attach(urls)
            }
        }
        .sheet(item: $privateCloudPending) { pending in
            PrivateCloudConsentSheet(
                consent: pending.consent,
                // Asked once: later sends skip the sheet with the same choice until
                // PCC is un-picked (ADR 0010).
                onSend: { includeConversation in
                    privateCloudPending = nil
                    // Clears only the on-device messages this sheet showed, captured
                    // when it opened — never whatever is active or new by now.
                    privateCloudArming.consented(
                        includeConversation: includeConversation, seen: pending.onDeviceShown
                    )
                    sendToPrivateCloud(pending.consent, includeConversation: includeConversation)
                },
                // "Keep it on this Mac" un-picks PCC: the words stay in the field, and
                // the next Return sends them here instead of reopening the sheet.
                onCancel: {
                    privateCloudPending = nil
                    privateCloudArming.declined()
                }
            )
        }
        .sheet(item: $fieldReportDraft) { draft in
            // Every send shows this sheet; nothing is remembered between them (#708).
            FieldReportSheet(draft: draft, onDone: { fieldReportDraft = nil })
        }
        .task { await env.refreshPrivateCloudStatus() }
        .modifier(privateCloudLifecycle)
        .sheet(isPresented: Binding(
            get: { env.scriptProposals.pending != nil },
            set: { if !$0 { env.scriptProposals.pending = nil } }
        )) {
            // The hands' consent sheet: the agent proposed a script; the user
            // reads the source and decides. See ScriptProposalSheet.
            if let proposal = env.scriptProposals.pending {
                ScriptProposalSheet(proposal: proposal)
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            // The mic/speech recovery outranks ingest status — it's the only
            // way back from a denied grant (which used to fail silently).
            if let recovery = env.voicePermissionRecovery {
                VoicePermissionBanner(
                    recovery: recovery,
                    onOpenSettings: { env.openVoicePermissionSettings() },
                    onDismiss: { env.voicePermissionRecovery = nil }
                )
            }
            // The M1K3 Voice earned moment — raised only on LEAVING voice mode,
            // after the user has actually heard the everyday voice.
            else if env.voiceUpgradeOffered {
                VoiceUpgradeBanner(
                    onAccept: { env.acceptVoiceUpgrade() },
                    onDismiss: { env.dismissVoiceUpgrade() }
                )
            }
            // The swap toast ("Lil's awake") rides the same banner slot with
            // its own glyph.
            else if let notice = env.brainUpgradeNotice {
                IngestBanner(text: notice, busy: false, icon: "sparkles", iconColor: .accentColor)
            }
            // Suppressed while the GreetingCard is up — its hero zone shows the
            // same busy/indexed beat where the user is actually looking; two
            // simultaneous "Indexed" surfaces is noise. FAILURES pierce the
            // suppression: the card has no failure state, so without this a
            // failed drop would be silent (or revert to a stale "Got it").
            else if let status = env.lastIngestStatus,
                    !greetingCardVisible || env.lastIngestFailed
            {
                IngestBanner(text: status, busy: env.isIngesting)
            }
        }
        // #750: the last session didn't close cleanly. Its own inset, so it never hides a permission
        // recovery or an ingest failure, and they never hide it. Withheld from the bands #708's offer
        // is withheld from; either button ends it for good (the launch already consumed the mark).
        .safeAreaInset(edge: .top, spacing: 0) {
            if let snag = env.snag, fieldReportAllowed {
                SnagBanner(
                    onSee: {
                        fieldReportDraft = FieldReporter.snagDraft(
                            snag, brain: env.selectedBrain.displayName, crashLines: env.recentCrashLines()
                        )
                        env.snag = nil
                    },
                    onDismiss: { env.snag = nil }
                )
            }
        }
        // The first completed turn retires the full first-session greeting.
        .onChange(of: env.chat.hasMessages) { _, hasMessages in
            if hasMessages { greetingFirstTurnDone = true }
        }
        // Every completed turn re-asks the ledger; it answers yes once per
        // version, a day after the first use, or at once after a liked answer.
        .onChange(of: env.reviewLedger.completedTurns) { _, _ in
            askForRatingIfEarned()
        }
        // The retired panel was the only avatar VoiceOver could read; the backdrop stays
        // decorative, so M1K3's state reaches VoiceOver as announcements (policy in
        // AvatarActivity.voiceOverAnnouncement — quiet for generating and idle).
        .onChange(of: env.avatar.state.activity) { previous, activity in
            if let announcement = activity.voiceOverAnnouncement(from: previous) {
                AccessibilityNotification.Announcement(announcement).post()
            }
        }
    }

    /// One flag for both consumers (card mount + banner suppression) so the
    /// conditions can't drift apart.
    private var greetingCardVisible: Bool {
        !env.chat.hasMessages
    }

    /// The rating ask, consumed HERE and nowhere else — this is the view that
    /// can show the sheet. A short beat after the answer lands so the dialog
    /// never arrives on the last token; the system's own throttle decides
    /// whether it appears at all.
    private func askForRatingIfEarned() {
        guard windowVisible, env.reviewLedger.consumePromptIfDue() else { return }
        // The version is marked asked before the beat, on purpose: the
        // system's quota is spent the moment we call it, and a window closed
        // inside these two seconds forfeits one ask rather than re-asking.
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2))
            requestReview()
        }
    }

    /// The nudge shows for a fresh offer AND for the rarer "Lil's already on
    /// disk but you're on Mini" one-tap switch (staged without this-session
    /// consent — e.g. downloaded once via the picker, then switched back).
    private var showsBrainUpgradeNudge: Bool {
        env.brainUpgrade == .offered || env.brainUpgrade == .staged(consented: false)
    }

    // MARK: - Transcript

    @ViewBuilder
    private var transcript: some View {
        if !env.chat.hasMessages {
            VStack {
                Spacer()
                GreetingCard(
                    userName: UserDefaults.standard.string(forKey: AppEnvironment.userDisplayNameKey),
                    isFirstSession: !greetingFirstTurnDone,
                    isIngesting: env.isIngesting,
                    lastIngestedTitle: env.lastIngestedTitle,
                    season: SeasonalLook.now(enabled: seasonalLooks, offline: NetworkPathWatch.shared.isOffline),
                    onImport: { showImporter = true },
                    onSend: { text in Task { await env.send(text) } }
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                // The idle main screen IS the heartbeat surface — "what's
                // going on", chilled back under the greeting. Renders
                // nothing until the toggle is on and a pulse exists.
                // Click-through selects the Heartbeat destination (the
                // window it used to open was retired 2026-08-19).
                HeartbeatIdleCard(env: env, onOpen: { sidebarSelection = .heartbeat })
                    .padding(.bottom, 16)
            }
        } else {
            ChatTranscript(
                aboutText: $aboutText,
                fieldReportAllowed: fieldReportAllowed,
                onSendExchange: sendExchange(for:),
                onDelight: askForRatingIfEarned
            )
        }
    }

    // MARK: - Input

    /// The bottom bar band: earned-offer cards + the input row on one shared
    /// material, so the transcript blurs through as it scrolls beneath (the
    /// counterpart to the toolbar's material). Empty in voice mode — zero
    /// height, no band.
    private var bottomChrome: some View {
        VStack(spacing: 0) {
            // The upgrade encore — after the first whoa, never before or during
            // (BrainUpgradePolicy gates the offer to between-turns moments).
            if showsBrainUpgradeNudge, !env.isVoiceModeActive, let target = env.brainUpgradeTarget {
                BrainUpgradeNudgeCard(
                    target: target,
                    currentBrainName: env.selectedBrain.displayName,
                    isStagedSwitch: env.brainUpgrade == .staged(consented: false),
                    isReOffer: env.brainUpgradeIsReOffer,
                    onAccept: { alsoSemanticMemory in
                        env.acceptBrainUpgrade()
                        // Queued behind the fetch and the swap, never beside them (SemanticMemoryQueue).
                        if alsoSemanticMemory { env.requestSemanticMemory(after: target) }
                    },
                    onDismiss: { env.dismissBrainUpgrade() }
                )
                .frame(maxWidth: Self.chatContentMaxWidth)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
            // The intro invitation shares the ONE bottom earned-offer slot —
            // the brain nudge outranks it (coordinator guarantees they never
            // both raise; this else-if is the belt to that suspender).
            else if env.introductionOffered, !env.isVoiceModeActive {
                IntroductionOfferCard(
                    onAccept: {
                        env.acceptIntroductionOffer()
                        inputFocused = true
                    },
                    onDismiss: { env.dismissIntroductionOffer() }
                )
                .frame(maxWidth: Self.chatContentMaxWidth)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
            // The input bar hides while voice owns the conversation — the dock
            // below IS the bottom chrome then, so there's no typed-vs-spoken clash.
            if !env.isVoiceModeActive {
                inputBar
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        // A file opened in M1K3 that is waiting out a reply or the Private Cloud sheet says so, just above the band
        // it will land in. An overlay hung from the band's top edge, not a row in it: a row would grow this
        // safe-area inset mid-reply and jump the transcript. In voice the hint rides the voice overlay instead.
        // A zero-height anchor on the band's top edge; the hint hangs from it, upward (an `alignmentGuide` on the
        // conditional child was not honoured: the hint drew inside the band, over an offer card's title).
        .overlay(alignment: .top) {
            Color.clear
                .frame(height: 0)
                .overlay(alignment: .bottom) {
                    if !env.isVoiceModeActive, let sharedFileHintText {
                        sharedFileHint(sharedFileHintText)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 4)
                            .background(.ultraThinMaterial, in: Capsule())
                            .frame(maxWidth: Self.chatContentMaxWidth, alignment: .leading)
                            .padding(.horizontal, 16)
                            .padding(.bottom, 4)
                            .frame(maxWidth: .infinity)
                    }
                }
                .allowsHitTesting(false)
        }
        .background {
            // Faded bar: the material dissolves upward through a gradient mask
            // (with a little bleed above the band) instead of cutting a hard
            // edge — messages melt into the blur as they scroll beneath.
            Rectangle()
                .fill(.ultraThinMaterial)
                .padding(.top, -28)
                .mask {
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: 0.0),
                            .init(color: .black.opacity(0.6), location: 0.25),
                            .init(color: .black, location: 0.5),
                        ],
                        startPoint: .top, endPoint: .bottom
                    )
                }
                .allowsHitTesting(false)
        }
    }

    private var inputBar: some View {
        VStack(spacing: 8) {
            // Only when the notch HUD is off: with it on, the same words are
            // already captioned above the window, and two HUDs is one too many.
            if autoSpeakEnabled, !notchHUDEnabled { SpokenLineBand(maxWidth: Self.chatContentMaxWidth) }
            if !pendingAttachments.isEmpty {
                pendingAttachmentsStrip
            }
            if !pendingFiles.isEmpty {
                pendingFilesStrip
            }
            // The pill holds its own title: `lastRead` is nil while a follow-up streams, and the
            // chain must survive that. It ends on its ✕, an ordinary send, or another conversation.
            if let aboutText {
                aboutTextPill(aboutText)
            }
            inputRow
        }
        .onChange(of: env.chat.activeConversationID) { aboutText = nil }
    }

    /// Thumbnails of images staged for the next send, each removable. Only
    /// reachable on a vision-capable brain (the attach button gates), and
    /// cleared if the brain switches to one that can't see.
    private var pendingAttachmentsStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(pendingAttachments, id: \.url) { attachment in
                    ZStack(alignment: .topTrailing) {
                        AsyncImage(url: attachment.url) { image in
                            image.resizable().aspectRatio(contentMode: .fill)
                        } placeholder: {
                            Color.secondary.opacity(0.2)
                        }
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                        Button {
                            pendingAttachments.removeAll { $0 == attachment }
                            // The staged copy is ours — removing the chip
                            // removes the file (privacy: nothing lingers).
                            AttachmentStore.discard([attachment])
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .symbolRenderingMode(.palette)
                                .foregroundStyle(.white, .black.opacity(0.6))
                        }
                        .buttonStyle(.plain)
                        .padding(2)
                        .accessibilityLabel("Remove attachment")
                    }
                }
            }
            .padding(.horizontal, 16)
        }
        .frame(maxWidth: Self.chatContentMaxWidth)
        .frame(maxWidth: .infinity)
        .onChange(of: env.selectedBrain) {
            if !env.selectedBrain.supportsImageInput {
                AttachmentStore.discard(pendingAttachments)
                pendingAttachments = []
            }
        }
    }

    /// Over the composer while the next send is a question about the last read's text.
    private func aboutTextPill(_ title: String) -> some View {
        HStack(spacing: 6) {
            Image(systemName: "doc.text.magnifyingglass")
                .accessibilityHidden(true)
            Text("Asking about “\(title)”")
                .lineLimit(1)
            Button {
                aboutText = nil
            } label: {
                Image(systemName: "xmark.circle.fill")
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Stop asking about this text")
        }
        .font(.caption)
        .foregroundStyle(.readableSecondary)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .padding(.bottom, 6)
    }

    private var pendingFilesStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(pendingFiles) { file in
                    HStack(spacing: 6) {
                        Image(systemName: "doc.text")
                            .accessibilityHidden(true)
                            .foregroundStyle(.readableSecondary)
                        Text(file.filename)
                            .lineLimit(1)
                            .font(.caption)
                        Button {
                            pendingFiles.removeAll { $0 == file }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .symbolRenderingMode(.palette)
                                .foregroundStyle(.white, .black.opacity(0.6))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Remove \(file.filename)")
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(.ultraThinMaterial, in: Capsule())
                }
            }
            .padding(.horizontal, 16)
        }
        .frame(maxWidth: Self.chatContentMaxWidth)
        .frame(maxWidth: .infinity)
    }

    private var inputRow: some View {
        GlassEffectContainer(spacing: 12) {
            HStack(spacing: 12) {
                if env.isListening {
                    Text(env.liveTranscript.isEmpty ? String(localized: "Listening…") : env.liveTranscript)
                        .foregroundStyle(env.liveTranscript.isEmpty ? Color.readableSecondary : Color.primary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .lineLimit(1 ... 5)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 12)
                        .glassEffect(.regular, in: .rect(cornerRadius: 22))
                } else {
                    OwnBody {
                        TextField("Ask M1K3…", text: $composer.text, axis: .vertical)
                            // A placeholder is not a name: the Mac audit found this field with no description.
                            .accessibilityLabel("Ask M1K3")
                            .focused($inputFocused)
                            .textFieldStyle(.plain)
                            .lineLimit(1 ... 5)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 12)
                            .glassEffect(.regular, in: .rect(cornerRadius: 22))
                            .onSubmit(send)
                    }
                }

                Button { showAttachmentImporter = true } label: {
                    Image(systemName: "paperclip")
                        .imageScale(.large)
                        .fontWeight(.semibold)
                        .frame(width: 22, height: 22)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .disabled(env.chat.isResponding || !env.isReady)
                .help(env.selectedBrain.supportsImageInput
                    ? "Attach an image or a file — \(env.selectedBrain.displayName) can see images"
                    : "Attach a file as context for this message")
                .accessibilityLabel("Attach")

                // New chat lives in the sidebar now (its toolbar pencil +
                // ⌘N) — a second identical pencil here was pure duplication
                // once the sidebar owned conversation lifecycle.
                if env.isListening {
                    // The bail-out: discard the dictation WITHOUT sending. The
                    // mic stays tap-to-send (muscle memory); this is the exit
                    // that never existed when the take goes wrong. Escape works.
                    Button { env.cancelDictation() } label: {
                        Image(systemName: "xmark")
                            .imageScale(.large)
                            .fontWeight(.semibold)
                            .frame(width: 22, height: 22)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .keyboardShortcut(.cancelAction)
                    .help("Discard dictation — nothing is sent")
                    .accessibilityLabel("Discard dictation")
                    .accessibilityHint("Stops listening without sending")
                    .transition(.scale.combined(with: .opacity))
                }

                // The switch lives in Settings ▸ M1K3; while it is on, this is the way to hush it.
                if autoSpeakEnabled {
                    Button {
                        autoSpeakEnabled = false
                        // Off means quiet NOW, not after the sentence finishes.
                        env.cancelAutoSpeak()
                        Task { await env.stopSpeaking() }
                    } label: {
                        Image(systemName: "speaker.wave.2.fill")
                            .imageScale(.large)
                            .fontWeight(.semibold)
                            .frame(width: 22, height: 22)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .tint(.accentColor)
                    .help("Stop reading answers aloud")
                    .accessibilityLabel("Stop reading answers aloud")
                }

                Button { env.toggleDictation() } label: {
                    Image(systemName: env.isListening ? "mic.fill" : "mic")
                        .imageScale(.large)
                        .fontWeight(.semibold)
                        .frame(width: 22, height: 22)
                        // Same listening state as the voice-mode mic — same life:
                        // breathe while hot, smooth fill/outline swap. Breathe
                        // scales, so it sits out under Reduce Motion.
                        .contentTransition(.symbolEffect(.replace))
                        .symbolEffect(.breathe, isActive: env.isListening && !reduceMotion)
                        .animation(.default, value: env.isListening)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .tint(env.isListening ? .red : nil)
                // Matches the voice-mode button's own pattern (line ~1004): don't let
                // a NEW dictation start while a turn is streaming (#126) — but never
                // disable out from under an ALREADY-listening user, so they can still
                // tap to stop/cancel a dictation that was already in flight.
                .disabled((!env.canDictate || env.chat.isResponding) && !env.isListening)
                .help(micButtonHelp)
                .accessibilityLabel("Voice input")
                .accessibilityValue(env.isListening ? "Listening" : "Off")
                .accessibilityHint("Dictate a message")

                // One button, two faces: Send while idle, Stop while an answer
                // streams (hit list 2026-09-08). The symbol swaps with the
                // same replace transition the mic uses, so it reads as the
                // control changing its mind, not a second control appearing.
                // ⌘. is the Mac's stop chord; Return stays Send only while idle
                // so a stray Return mid-answer can't stop it.
                // ONE Button whose face flips (review 1, #249): an if/else of
                // two Buttons remounts the subtree and the replace transition
                // has nothing to morph — the mic button above is the precedent.
                let responding = env.chat.isResponding
                OwnBody {
                    Button {
                        if responding { env.stopResponding() } else { send() }
                    } label: {
                        Image(systemName: responding ? "stop.fill" : "arrow.up")
                            .imageScale(.large)
                            .fontWeight(.semibold)
                            .frame(width: 22, height: 22)
                            .contentTransition(.symbolEffect(.replace))
                            .animation(.default, value: responding)
                    }
                    .buttonStyle(.glassProminent)
                    .buttonBorderShape(.circle)
                    .tint(responding ? .red : nil)
                    .disabled(!canSend && !responding)
                    .keyboardShortcut(responding ? "." : .return, modifiers: responding ? .command : [])
                    .help(responding ? "Stop generating (⌘.)" : "Send")
                    .accessibilityLabel(responding ? "Stop generating" : "Send")
                }
            }
            .padding(16)
            .frame(maxWidth: Self.chatContentMaxWidth)
            .frame(maxWidth: .infinity) // centre with the transcript column
            // #126: a dictation that finished mid-answer is queued (never
            // dropped) — fold it into the draft the moment it's ready and
            // focus the field so the user sees their own words land.
            .onChange(of: env.pendingDictationText) { _, newValue in
                guard newValue != nil, let queued = env.consumePendingDictationText() else { return }
                composer.append(queued)
                inputFocused = true
            }
        }
    }

    private var canSend: Bool {
        composer.hasWords
            && !env.chat.isResponding
            && env.chatGate.canTakeTurn // open, or interim (Mini serving)
    }

    // MARK: - Private Cloud Compute (ADR 0006)

    private var privateCloudControl: PrivateCloudRung.Control {
        PrivateCloudRung.control(env.privateCloudState(consent: privateCloudConsent))
    }

    /// The pick's lifecycle, hosted on the chat (the brain picker is a toolbar
    /// Menu, mounted only while it's showing). A rung that no longer exists
    /// un-picks PCC; a passing outage or a staged attachment only keeps that
    /// send local (ADR 0010).
    private var privateCloudLifecycle: PrivateCloudLifecycle {
        PrivateCloudLifecycle(
            control: privateCloudControl,
            arming: $privateCloudArming,
            refresh: { await env.refreshPrivateCloudStatus() },
            currentControl: { privateCloudControl }
        )
    }

    /// The next typed send goes to Private Cloud Compute — what the brain picker
    /// shows. Never in voice mode: voice turns answer on this Mac (ADR 0010).
    private var privateCloudServesNextSend: Bool {
        !env.isVoiceModeActive
            && privateCloudArming.servesNextSend(control: privateCloudControl, hasAttachments: hasStagedAttachments)
    }

    /// The mic button's tooltip: names WHY it's disabled rather than leaving
    /// an unexplained greyed-out control (#126 — the busy state is new).
    private var micButtonHelp: String {
        guard env.canDictate else { return String(localized: "Microphone unavailable") }
        if env.chat.isResponding, !env.isListening {
            return String(localized: "Voice input — wait for M1K3 to finish answering")
        }
        return String(localized: "Voice input — tap to speak, tap to send")
    }

    /// Cue for the ambient animated backdrop: audio capture (dictation / call
    /// recording). Voice mode is NOT a cue any more (AmbientBackdropPolicy): its
    /// hero covered the orbs with an opaque gradient from 2026-06-26, so they only
    /// ticked a 30 fps clock during decode; on the window glass they would show
    /// again, over the face. A call recorded from inside
    /// voice mode still raises them — that is capture, not the mode.
    private var showsAmbientBackdrop: Bool {
        AmbientBackdropPolicy.shows(isListening: env.isListening, isRecording: env.isRecording)
    }

    /// One spoken label for the toolbar status pill — the colour-coded dots carry
    /// no meaning to VoiceOver on their own.
    private var statusAccessibilityLabel: String {
        if env.isRecording { return String(localized: "Recording in progress") }
        if env.modelLoad.isActive { return env.modelLoad.label(modelName: env.downloadingBrainName) }
        return String(localized: "Brain unavailable")
    }

    /// Status earns its place only when it deviates from "ready and quiet":
    /// recording, a model download in flight, or an unavailable backend. When all
    /// is well it renders nothing — the runtime lives in Settings, not the chrome.
    @ViewBuilder
    private var statusIndicator: some View {
        if env.isRecording || env.modelLoad.isActive || !env.providerAvailable {
            statusContent
                .padding(.horizontal, 12)
                .padding(.vertical, 3)
                .accessibilityElement(children: .combine)
                .accessibilityLabel(statusAccessibilityLabel)
        }
    }

    /// The status pill's content; the wrapper above gives it breathing room inside
    /// the toolbar's glass capsule so text/spinner aren't jammed against the edges.
    @ViewBuilder
    private var statusContent: some View {
        if env.isRecording {
            // "Tape is rolling": the pill only mounts while recording, so the
            // pulse runs its whole lifetime — the live-capture privacy signal.
            Label("Recording", systemImage: "record.circle.fill")
                .symbolRenderingMode(.hierarchical)
                .symbolEffect(.pulse)
                .font(.caption)
                .foregroundStyle(.red)
        } else if env.modelLoad.isActive {
            HStack(spacing: 6) {
                ProgressView().controlSize(.small)
                // Minimal chrome: just the percentage while downloading; the
                // spinner alone carries "preparing" (there's no honest number).
                let compact = env.modelLoad.compactLabel
                if !compact.isEmpty {
                    Text(compact)
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.readableSecondary)
                }
            }
        } else if !env.providerAvailable {
            Label("Model unavailable", systemImage: "exclamationmark.triangle")
                .symbolRenderingMode(.hierarchical)
                .font(.caption)
                .foregroundStyle(.orange)
        }
    }

    private func send() {
        guard canSend else { return }
        // "Ask more" under a read: the question goes to the same text, on this Mac, before any
        // Private Cloud arming (a read never leaves the device). STICKY (Kev, 2026-11-14): the pill
        // stays for a chain of questions until its ✕, a new attachment, or the read is no longer last.
        if aboutText != nil, env.chat.lastRead != nil, pendingAttachments.isEmpty, pendingFiles.isEmpty,
           env.reader != nil
        {
            let question = composer.take()
            Task {
                // Could not start (the brain changed under the pill): the question comes back, unsent.
                let started = await env.readAgain(question)
                if !started, pendingFiles.isEmpty, pendingAttachments.isEmpty { composer.giveBack(question) }
            }
            return
        }
        aboutText = nil
        // ADR 0006 (amended by 0007 + 0010): the first PCC send ever goes through
        // the consent sheet, later ones reuse its answer — except where on-device
        // history would ride along unseen. Attachments never ride a PCC turn
        // (that send stays local; the pick holds).
        let onDevice = ChatSession.onDeviceMessageIDs(env.chat.messages)
        // Voice turns answer on this Mac (ADR 0010); the field is hidden in voice
        // mode, and this keeps a typed send from ever disagreeing with the label.
        // Nor does someone in danger: they get no consent sheet (`CrisisReply`).
        let staysHere = env.isVoiceModeActive || env.chat.isHoldingCrisis || CrisisReply.staysHere(composer.text)
        let action: PrivateCloudArming.Action = staysHere ? .local : privateCloudArming.action(
            control: privateCloudControl, hasAttachments: hasStagedAttachments, onDeviceMessages: onDevice
        )
        switch action {
        case .askConsent:
            privateCloudPending = PendingPrivateCloudSend(
                consent: env.chat.privateCloudConsent(for: composer.text), onDeviceShown: onDevice
            )
            return
        case let .sendDirect(includeConversation):
            sendToPrivateCloud(env.chat.privateCloudConsent(for: composer.text), includeConversation: includeConversation)
            return
        case .local:
            break
        }
        // Prose files asked ABOUT are READ (instructions only, on this Mac, display-only) rather than
        // prepended to a chat turn that carries the persona, the tools and the history. Code, a
        // "write"/"draft"/"translate" ask, or a brain that can't read here keeps the chat turn.
        if pendingAttachments.isEmpty, env.reader != nil, env.isReady,
           ReadRoute.reads(files: pendingFiles, draft: composer.text)
        {
            let question = composer.take()
            let files = pendingFiles
            pendingFiles = []
            Task {
                // Cleaning a long file is real work: off the main actor.
                let source = await Task.detached(priority: .userInitiated) { ReadSource(files: files) }.value
                if let source {
                    // Could not start (the brain changed, a turn in flight): the words and the files
                    // come back to the composer, never silently dropped (the summoned pass).
                    if await !env.read(question, source: source), composer.isEmpty, pendingFiles.isEmpty {
                        composer.giveBack(question)
                        pendingFiles = files
                    }
                } else {
                    await env.send(question)
                }
            }
            return
        }
        var text = composer.take()
        if !pendingFiles.isEmpty {
            let fileContext = pendingFiles.map(\.contextBlock).joined(separator: "\n\n")
            text = fileContext + "\n\n" + text
        }
        let images = pendingAttachments
        pendingAttachments = []
        pendingFiles = []
        Task { await env.send(text, images: images) }
    }

    /// The opt-in field report (#708) is withheld in code from the bands the web tools are
    /// withheld from (under 13, 13–15). Read per render, like the palette's age gate.
    private var fieldReportAllowed: Bool {
        AgeAppropriateness.fieldReportAllowed(for: AppEnvironment.ageBandProvider.currentBand())
    }

    /// Opt-in field report (#708): exactly this exchange, redacted, shown in the sheet before
    /// anything can leave.
    private func sendExchange(for messageID: UUID) -> (String?) -> Void {
        { note in
            guard let exchange = env.chat.exchange(for: messageID) else { return }
            fieldReportDraft = FieldReporter.draft(
                exchange: exchange, note: note, fallbackBrain: env.selectedBrain.displayName
            )
        }
    }

    private var hasStagedAttachments: Bool {
        !pendingAttachments.isEmpty || !pendingFiles.isEmpty
    }

    /// Re-reads the gate BEFORE touching the draft: if the switch, the org policy
    /// or the quota changed since the control was read, nothing is sent and the
    /// words stay where they are.
    /// A consent for another conversation (switched under an open sheet) sends
    /// nothing; ChatSession refuses it too, and this keeps the words in the field.
    private func sendToPrivateCloud(_ consent: PrivateCloudTurn.Consent, includeConversation: Bool) {
        guard env.privateCloudSendAllowed(),
              consent.conversationID == nil || consent.conversationID == env.chat.activeConversationID,
              // Staged while the sheet was open: attachments never ride a PCC turn (PR #412 review).
              !hasStagedAttachments
        else { return }
        let text = composer.take()
        privateCloudSending = true
        Task {
            let sent = await env.sendPrivateCloud(consent, includeConversation: includeConversation)
            privateCloudSending = false
            // The async re-check can still refuse (a change inside one hop);
            // hand the words back unless something new was typed.
            if !sent { composer.giveBack(text) }
        }
    }

    /// The one attach button's landing: images to the vision path, the rest
    /// to file-as-context. A swallowed failure (disk full, source vanished, an
    /// image the brain can't see) reads as "the picker ignored me" — the exact
    /// silent-failure class the vision probe caught model-side — so every
    /// failed file is named, not just whichever failed last.
    private func attach(_ urls: [URL]) {
        let route = AttachmentRouting.route(urls, imagesAccepted: env.selectedBrain.supportsImageInput)
        let refused = route.refusedImages.map {
            "\($0.lastPathComponent): \(env.selectedBrain.displayName) can't see images"
        }
        let failures = refused + attachImages(at: route.images) + attachFiles(at: route.files)
        if !failures.isEmpty {
            attachmentError = failures.joined(separator: "\n")
        }
    }

    /// A file opened in M1K3 (Finder's Open With, a drop on the Dock icon, `open -a M1K3 file`): staged through
    /// the paperclip's own `attach`, so it takes the same route and the same on-device rules (ADR 0010), on the
    /// chat destination, in a new chat when this one has messages. Never sent: the person reads what landed and
    /// sends it themselves (#893 C). Launch Services' sandbox extension covers the read; `attach` still brackets
    /// it with `startAccessingSecurityScopedResource`, a no-op for these URLs.
    private func receiveSharedFiles() {
        guard !sharedFiles.files.isEmpty else { return }
        switch SharedFileIntake.step(
            isResponding: env.chat.isResponding || env.isVoiceModeActive,
            hasMessages: env.chat.hasMessages,
            consentPending: privateCloudPending != nil || privateCloudSending
        ) {
        case .wait:
            return
        case .newChatThenStage:
            env.chat.startNewConversation()
        case .stageHere:
            break
        }
        sidebarSelection = .chat
        let urls = sharedFiles.take()
        Self.intakeLog.notice("open: staged \(urls.count, privacy: .public) file(s) in the composer")
        attach(urls)
    }

    /// The delegate's "open:" line is on `launch` too: one category reads an Open With end to end.
    /// Everything an opened file waits out; a change re-tries the staging.
    private var sharedFilesWait: Bool {
        env.chat.isResponding || env.isVoiceModeActive || privateCloudPending != nil || privateCloudSending
    }

    /// What the hint says while opened files wait, or nil when none do. A consented send still launching reads as
    /// the reply it starts; voice is named on its own, since the Mac stages only after voice ends.
    private var sharedFileHintText: String? {
        SharedFileIntake.waitingHint(count: sharedFiles.files.count, reason: sharedFileWaitReason)
    }

    /// Why opened files wait, or nil when none do. VoiceOver hears the hint again each time this changes.
    private var sharedFileWaitReason: SharedFileIntake.WaitReason? {
        guard !sharedFiles.files.isEmpty else { return nil }
        return SharedFileIntake.waitReason(
            isResponding: env.chat.isResponding || privateCloudSending,
            inVoice: env.isVoiceModeActive,
            consentPending: privateCloudPending != nil
        )
    }

    /// A plain caption, not glass (callers set it on a fixed material capsule): it only tells, and nothing in it
    /// ticks.
    private func sharedFileHint(_ text: String) -> some View {
        Label {
            Text(text)
        } icon: {
            Image(systemName: "doc.badge.clock")
        }
        .font(.caption)
        .foregroundStyle(.readableSecondary)
        .fixedSize(horizontal: false, vertical: true)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(text)
    }

    private static let intakeLog = Logger(subsystem: "app.m1k3", category: "launch")

    /// Copy picked images into the app's attachments store (security-scoped
    /// picker URLs are only readable inside the access window — the copy is
    /// what makes the attachment durable for the send and history replay).
    private func attachImages(at urls: [URL]) -> [String] {
        var failures: [String] = []
        for url in urls {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            do {
                try pendingAttachments.append(Self.attachmentStore.store(originalURL: url))
            } catch {
                failures.append("\(url.lastPathComponent): \(error.localizedDescription)")
            }
        }
        return failures
    }

    private func attachFiles(at urls: [URL]) -> [String] {
        var failures: [String] = []
        for url in urls {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            do {
                let attachment = try FileTextExtractor.extract(from: url)
                pendingFiles.append(attachment)
            } catch {
                failures.append("\(url.lastPathComponent): \(error.localizedDescription)")
            }
        }
        return failures
    }

    /// Attachments live in the app container beside the other user data.
    private static let attachmentStore = AttachmentStore(
        directory: ScreengrabHarness.current.dataRoot(
            live: FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        ).appendingPathComponent("attachments")
    )

    // MARK: - Toolbar

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        // The sidebar toggle is the SYSTEM one (SidebarView no longer removes it):
        // it sits by the traffic lights in both states and writes through the
        // `columnVisibility` binding to `setSidebar`; View ▸ Show/Hide Sidebar and
        // ⌃⌘S come from `SidebarCommands()` in the app's `.commands`.
        ToolbarItem(placement: .principal) {
            statusIndicator
        }
        ToolbarItemGroup(placement: .primaryAction) {
            // Voice mode + the chat-specific actions only make sense while the
            // chat destination is showing — Documents/Memories/Calls get just
            // the always-relevant item (the Review panel).
            if isChatSelected {
                voiceModeButton
                chatToolbarItems
            }
        }
        // The Review-panel toggle is the LAST item, at the window's right edge,
        // mirroring the sidebar toggle at the left. Overflow spills the trailing
        // items into ">>" first, so ⌥⌘R (View ▸ Show/Hide Review Panel,
        // `ReviewPanelCommands`) keeps the panel reachable if this button hides.
        ToolbarSpacer(.fixed, placement: .primaryAction)
        ToolbarItem(placement: .primaryAction) {
            reviewPanelToolbarItem
        }
    }

    /// True for `.chat`, the transient `.conversation(_)` (see the onChange in
    /// `body`), and `nil` — false only for the four other destinations.
    /// Chat and its transient conversation pick are the chat; every other
    /// destination is not — named the chat side, so a new destination
    /// (Todos, Settings) can't inherit the chat's toolbar by default.
    private var isChatSelected: Bool {
        switch sidebarSelection {
        case .chat, .conversation, nil: true
        default: false
        }
    }

    private var voiceModeButton: some View {
        Button {
            if env.isVoiceModeActive {
                env.exitVoiceMode()
            } else {
                env.enterVoiceMode()
            }
        } label: {
            // Text + icon until the user has entered voice mode once — the
            // headline feature earns a label while it's undiscovered, then
            // steps back to the toolbar's default icon-only rendering.
            Group {
                let label = Label(
                    env.isVoiceModeActive ? "Leave voice mode" : "Voice mode",
                    systemImage: env.isVoiceModeActive ? "person.wave.2.fill" : "person.wave.2"
                )
                .contentTransition(.symbolEffect(.replace))
                .animation(.default, value: env.isVoiceModeActive)
                if hasEnteredVoiceMode {
                    label
                } else {
                    label.labelStyle(.titleAndIcon)
                }
            }
        }
        .keyboardShortcut("v", modifiers: [.command, .shift])
        // Voice is a conversation, so it can take a turn whenever the chat can —
        // including the interim state where Mini serves while a heavier brain
        // downloads. Was `!env.isReady`, which denied voice exactly where the
        // interim bridge promises Mini can answer (2026-07-25 review finding);
        // now matches `canSend` (chatGate.canTakeTurn).
        .disabled(!env.isVoiceModeActive
            && (!env.canDictate || env.chat.isResponding || env.isListening
                || !env.chatGate.canTakeTurn))
        .help(env.isVoiceModeActive
            ? "Back to the chat (⌘⇧V)"
            : "Talk with M1K3 — hands-free conversation (⌘⇧V)")
    }

    /// Reachable from every sidebar destination, not just Chat. Settings and
    /// Agent Log moved to the sidebar's Workspace section (Kev's call — they
    /// were crowding the toolbar into its ">>" overflow); the Review panel
    /// stays toolbar-only since it isn't a sidebar destination (see
    /// SidebarView's own comment on why). Its ⌥⌘R lives on the View-menu command
    /// (`ReviewPanelCommands`), so the panel stays reachable if this button overflows.
    private var reviewPanelToolbarItem: some View {
        Button { env.review.isPresented.toggle() } label: {
            Label("Review panel", systemImage: "sidebar.right")
        }
        .help("Open a side panel to review links and files (⌥⌘R)")
    }

    /// Brain hot-swap + the "currently using X" indicator. This intentionally
    /// REVERSES the older "runtime lives in Settings, not the chrome" choice
    /// (`statusIndicator` renders nothing when ready): the brain you're on is now
    /// visible at a glance and one tap to change — Kev's "easy optics on which
    /// we're using". The label reads the ONE live source (`env.selectedBrain`)
    /// composed with `env.modelLoad` so it never claims a brain that's still
    /// downloading. A switch to a downloaded tier (or Mini) is instant via
    /// `selectBrain` (transcript preserved); an un-downloaded tier routes to the
    /// onboarding brain step (the honest download UI) rather than silently pulling
    /// gigabytes from a single tap.
    /// Signed: Kev + claude-opus-4-8, 2026-06-21, Confidence 0.8, Prior: Unknown
    /// Review: Kev + claude-fable-5.1, 2026-09-06 — rows follow `BrainTier.offered(afm:)`: a blocked Mac
    /// lists pocket as its Mini and never the AFM Mini (PR #234 review 1). Confidence now 0.8.
    private var brainSwitcher: some View {
        Menu {
            ForEach(BrainSwitcher.rows(
                active: env.selectedBrain,
                isDownloaded: { env.isBrainDownloaded($0) },
                isLocked: { !$0.isSelectableOnThisMac },
                afm: env.afmAvailability
            )) { row in
                Button {
                    if row.needsDownload {
                        // Don't start a multi-GB pull from one toolbar tap — route to
                        // the onboarding brain step (the honest download UI). Same
                        // entry point Settings "Change brain…" uses.
                        env.routeToOnboardingBrainPicker()
                    } else {
                        // Choosing a brain on this Mac un-picks PCC (ADR 0010); a row
                        // that only routes to its download leaves the pick alone.
                        privateCloudArming.select(false)
                        env.selectBrain(row.tier)
                    }
                } label: {
                    Label(
                        row.tier.withModel(inTitle: row.menuTitle),
                        systemImage: row.isActive && !privateCloudArming.isOn ? "checkmark" : row.tier.glyph
                    )
                }
                // Auto-route owns the choice of local brain; the active row stays
                // tappable so PCC can be un-picked back to it.
                .disabled(row.isLocked || (autoRouteBrain && !row.isActive))
            }
            // Private Cloud Compute is a brain you pick, and the pick holds until a
            // brain on this Mac is chosen (Kev, 2026-10-01; ADR 0010). Exists only
            // with a PCC backend and the Settings switch on.
            let control = privateCloudControl
            if control != .hidden {
                Divider()
                Button {
                    privateCloudArming.select(true)
                } label: {
                    Label(
                        PrivateCloudRung.menuTitle(control),
                        systemImage: privateCloudArming.isOn ? "checkmark" : PrivateCloudLabel.symbolName
                    )
                }
                .disabled(control != .ready)
            }
        } label: {
            // The Menu label IS the persistent indicator. During a download it shows
            // "Big M1K3 · 34%" — deliberately the same figure the transient principal
            // statusIndicator shows; both read env.modelLoad, so they always agree.
            // Names whoever answers the NEXT send: PCC only when it would really
            // go there (not while an attachment is staged or PCC is out).
            if privateCloudServesNextSend {
                Label(PrivateCloudLabel.text, systemImage: "cloud.fill")
            } else {
                Label(
                    BrainSwitcher.indicatorLabel(active: env.selectedBrain, load: env.modelLoad),
                    systemImage: env.selectedBrain.glyph
                )
                .symbolRenderingMode(.hierarchical)
            }
        }
        .disabled(autoRouteBrain && privateCloudControl == .hidden)
        .help(brainSwitcherHelp)
        // In the toolbar the menu shows its icon alone, and its name fell back to the symbol's:
        // the Mac audit (and VoiceOver) read this control as "bolt.fill".
        .accessibilityLabel("Brain")
        .accessibilityValue(privateCloudServesNextSend ? PrivateCloudLabel.text : env.selectedBrain.displayName)
    }

    private var brainSwitcherHelp: String {
        PrivateCloudRung.brainPickerHelp(
            picked: privateCloudArming.isOn,
            control: privateCloudControl,
            hasAttachments: hasStagedAttachments,
            voiceMode: env.isVoiceModeActive,
            autoRoute: autoRouteBrain,
            brainName: env.selectedBrain.displayName,
            now: Date()
        )
    }

    /// The chat-specific actions — History/Documents/Memories/Calls moved to
    /// the sidebar (they're destinations now, not toolbar-button-behind-a-
    /// sheet), and Settings/Agent Log now live there too (the Workspace
    /// section). Only the Review panel stays toolbar-only (`reviewPanelToolbarItem`,
    /// the rightmost item). What's left here is genuinely chat-only: which brain
    /// answers, whether the avatar shows, importing a document, and
    /// starting/stopping a call recording.
    private var chatToolbarItems: some View {
        Group {
            brainSwitcher

            // Web search beside the brain: the one thing that sends a question off this Mac,
            // so its switch sits where you chat, not only in Settings.
            // The state that applies, not just the switch: a child's age band withholds web tools.
            let web = ChatStatusLine(
                brainName: "", privateCloudNext: false, webSearchOn: webSearchEnabled,
                ageBand: AppEnvironment.ageBandProvider.currentBand()
            )
            Toggle(isOn: Binding(get: { web.webSearchOn }, set: { webSearchEnabled = $0 })) {
                Label(web.webText, systemImage: ChatStatusLine.webSymbol)
            }
            .toggleStyle(.button)
            .disabled(web.webLockedByAge)
            .help(web.webLockedByAge
                ? String(localized: "Web search isn't available here.")
                : web.webSearchOn
                ? String(localized: "Web search is on: M1K3 can send a search to \(EgressFacts.searchProvider). Click to turn it off.")
                : String(localized: "Web search is off: M1K3 won't search the web. Click to turn it on."))
            .accessibilityLabel("Web search")
            .accessibilityValue(web.webSearchOn ? "On" : "Off")

            // A live recording keeps its Stop in plain sight; starting one is in the menu.
            if env.isRecording {
                Button { Task { await env.stopRecording() } } label: {
                    Label("Stop recording", systemImage: "stop.circle.fill")
                }
                .tint(.red)
            }

            Menu {
                Button {
                    avatarDisplayRaw = avatarDisplay.toggled.rawValue
                } label: {
                    Label(
                        avatarDisplay == .background
                            ? String(localized: "Hide avatar")
                            : String(localized: "Show avatar"),
                        systemImage: avatarDisplay.systemImage
                    )
                }
                if !env.isRecording {
                    Button {
                        if env.recordingPreAuthorised {
                            Task { await env.startRecording() }
                        } else {
                            showConsentDialog = true
                        }
                    } label: {
                        Label("Record call", systemImage: "record.circle")
                    }
                }
            } label: {
                Label("More", systemImage: "ellipsis.circle")
            }
            .help("More")
        }
    }
}

// MARK: - Supporting views

/// The messages, in a view of their own. The answer's text changes about 20 times a second as it streams, and whatever
/// reads it is described again each time. Read from `ContentView`'s body that was the whole window: its toolbar was torn
/// down and rebuilt at every flush, about half of a saturated main thread, and Lil wrote at half speed (Kev's Mac,
/// 2026-12-27, sampled with the avatar on and off). `ContentView` asks `hasMessages`; only this view reads `messages`.
private struct ChatTranscript: View {
    @Environment(AppEnvironment.self) private var env
    @Binding var aboutText: String?
    let fieldReportAllowed: Bool
    let onSendExchange: (UUID) -> (String?) -> Void
    /// A liked answer: the strongest earned moment the rating ask has.
    let onDelight: () -> Void

    /// The transcript follows the streaming turn ONLY while the reader is at the
    /// bottom (#552). Scrolling up to read the live reasoning used to be undone
    /// ~20 times a second by `followLatest`; now a scroll-up releases the pin and
    /// a new turn (or scrolling back down) takes it again. The rule is
    /// `TranscriptFollowPolicy` (pure, tested): content growing under a still
    /// reader — the reasoning expanding — never unpins.
    @State private var transcriptPinnedToBottom = true
    @State private var transcriptScroll: TranscriptScrollSnapshot?

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 16) {
                    ForEach(env.chat.messages, id: \.id) { message in
                        MessageView(
                            message: message,
                            verdict: env.chat.feedbackVerdicts[message.id],
                            existingComment: env.chat.feedbackComments[message.id],
                            onFeedback: { verdict, comment in
                                // Only the transition INTO liked counts — a
                                // re-tapped thumb is one opinion, not two.
                                let wasLiked = env.chat.feedbackVerdicts[message.id] == .good
                                env.chat.recordFeedback(
                                    messageID: message.id,
                                    verdict: verdict,
                                    comment: comment,
                                    brain: env.selectedBrain.displayName
                                )
                                // A liked answer is the strongest earned
                                // moment the rating ask has.
                                if verdict == .good, !wasLiked {
                                    env.reviewLedger.recordDelight()
                                    onDelight()
                                }
                            },
                            onSendExchange: fieldReportAllowed && message.isExchangeAnswer
                                ? sendExchange(for: message.id) : nil,
                            onKeep: env.chat.readSource(answeredBy: message.id).map { source in
                                { await env.keep(source) }
                            },
                            onSpeak: { text in env.readAloud(text, from: message.id) },
                            isSpoken: env.spokenMessage == message.id,
                            onOpenLink: { url in env.review.open(url: url) },
                            onSendFollowUp: { text in
                                // ChatSession drops a send while a turn responds, but
                                // env.send's side effects would run first (iOS: brainReady).
                                guard !env.chat.isResponding else { return }
                                Task { await env.send(text) }
                            },
                            acceptsChoices: message.id == env.chat.messages.last?.id && !env.chat.isResponding,
                            contextWindow: env.selectedBrain.approximateContextTokens
                        )
                        .id(message.id)
                    }
                    if env.chat.lastRead != nil, !env.chat.isResponding, aboutText == nil {
                        readActions
                    }
                }
                // The messages' own container: unnamed, the Mac audit found it as an element
                // with no description sitting between the window and every message.
                .accessibilityElement(children: .contain)
                .accessibilityLabel("Conversation")
                // Horizontal > vertical on purpose — flat assistant turns (no
                // card, see MessageView's LegibilityScrim) had ZERO inset of
                // their own outside this padding, so headings/code blocks sat
                // right at the column edge (Kev's catch, 2026-07-22).
                .padding(.horizontal, 40)
                .padding(.vertical, 24)
                .frame(maxWidth: ContentView.chatContentMaxWidth)
                .frame(maxWidth: .infinity) // centre the capped column
            }
            // The reader's scroll is the only thing that releases the pin (see
            // TranscriptFollowPolicy): a scroll up lets go, near-bottom takes it,
            // growth under a still reader leaves it alone.
            .onScrollGeometryChange(for: TranscriptScrollSnapshot.self) { geometry in
                TranscriptScrollSnapshot(
                    offsetY: geometry.contentOffset.y,
                    containerHeight: geometry.containerSize.height,
                    contentHeight: geometry.contentSize.height
                )
            } action: { _, snapshot in
                transcriptPinnedToBottom = TranscriptFollowPolicy.next(
                    pinned: transcriptPinnedToBottom, previous: transcriptScroll, current: snapshot
                )
                transcriptScroll = snapshot
            }
            // A new turn always re-pins: the reader asked for it. Unanimated — this
            // also fires on a history load or a conversation switch.
            .onChange(of: env.chat.messages.count) { _, _ in
                transcriptPinnedToBottom = true
                followLatest(proxy)
            }
            .onChange(of: env.chat.messages.last?.text) { followLatest(proxy) }
            // Follow the live reasoning too — during the think phase `text` is
            // empty, so without this the auto-expanded reasoning grows off the
            // bottom edge. Throttled upstream (~20Hz); no animation here, so the
            // follow never fights the disclosure's own height animation.
            .onChange(of: env.chat.messages.last?.reasoning) { followLatest(proxy) }
        }
    }

    private func sendExchange(for messageID: UUID) -> (String?) -> Void {
        onSendExchange(messageID)
    }

    /// Under the newest read: the next question goes to the same text.
    private var readActions: some View {
        HStack {
            Button {
                aboutText = env.chat.lastRead?.source.title
            } label: {
                Label("Ask more", systemImage: "doc.text.magnifyingglass")
                    .lineLimit(1)
                    .fixedSize()
            }
            .buttonStyle(.glass)
            .accessibilityLabel("Ask more about this text")
            .help("Your next message is answered from this text again, on this Mac")
            Spacer(minLength: 0)
        }
        .font(.callout)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Keep the newest turn pinned to the bottom as it streams (text or reasoning).
    /// Paused while voice is active so the transcript becomes the calm scroll-back
    /// record — the dock's karaoke is the live read — and the user can read earlier
    /// turns without being yanked to the bottom mid-utterance.
    ///
    /// Never animated: text lands every 50 ms, so a 150 ms ease was restarted three times before it could finish,
    /// and the column shivered instead of gliding (Kev, 2026-12-27).
    private func followLatest(_ proxy: ScrollViewProxy) {
        guard !env.isVoiceModeActive, transcriptPinnedToBottom,
              let last = env.chat.messages.last?.id else { return }
        proxy.scrollTo(last, anchor: .bottom)
    }
}

/// The karaoke follow for auto-speak: the sentence being spoken, word-highlighted, riding above the input bar (the
/// voice-in-chat design's band). Read along while M1K3 talks, keep typing. Its own view for the reason above: the
/// highlight moves at every spoken word.
private struct SpokenLineBand: View {
    @Environment(AppEnvironment.self) private var env
    let maxWidth: CGFloat

    var body: some View {
        Group {
            if env.speechHighlight.isActive, let text = env.speechHighlight.utteranceText {
                KaraokeReadingText(
                    text: text,
                    timeline: env.speechHighlight.timeline,
                    currentWordRange: env.speechHighlight.currentWordRange,
                    compact: true
                )
                .frame(maxHeight: 110)
                .clipped()
                .padding(.horizontal, 18)
                .padding(.vertical, 12)
                .glassEffect(.regular, in: .rect(cornerRadius: 18))
                .frame(maxWidth: maxWidth)
                .transition(.opacity.combined(with: .move(edge: .bottom)))
                .accessibilityLabel("M1K3 is speaking")
            }
        }
        .animation(.easeOut(duration: 0.2), value: env.speechHighlight.isActive)
    }
}

// EmptyChatView retired 2026-07-03 — GreetingCard (its own file) owns the
// empty-transcript slot now, with an actual guided affordance.

private struct DropHintView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        RoundedRectangle(cornerRadius: 20)
            .strokeBorder(.tint, style: StrokeStyle(lineWidth: 2, dash: [8]))
            .overlay {
                Label("Drop to ingest", systemImage: "tray.and.arrow.down")
                    .font(.title3.weight(.semibold))
                    // A gentle beckon while the drag hovers — self-limiting, the
                    // view unmounts when the drag ends. Keep the delay ≥1.5s.
                    // Wiggle moves, so it sits out under Reduce Motion.
                    .symbolEffect(
                        .wiggle.down,
                        options: .repeat(.periodic(delay: 1.5)),
                        isActive: !reduceMotion
                    )
                    .padding(20)
                    .glassEffect(.regular, in: .rect(cornerRadius: 16))
            }
            .padding(24)
            .allowsHitTesting(false)
    }
}

/// The global readiness gate: shown over the chat surface while the active brain
/// is still loading, failed to load, or can't run on this Mac. Swallows
/// interaction so a turn can't be fired before the model is warm. The window
/// toolbar (Settings) stays reachable as chrome above this overlay.
private struct ModelGateView: View {
    @Environment(AppEnvironment.self) private var env
    let readiness: AppReadiness
    let brainName: String
    /// Non-nil when Lil's weights are on disk — the `.unavailable` dead-end
    /// gains a one-tap way out (AFM turned off post-onboarding).
    var switchToLil: (() -> Void)?
    /// #237: the launch restore held back an eased download; this is the tap it
    /// waits for. Shown in the `.unavailable` dead-end beside the Lil rescue.
    var downloadOffer: (tier: BrainTier, accept: () -> Void)?
    let retry: () -> Void

    var body: some View {
        ZStack {
            Rectangle().fill(.ultraThinMaterial).ignoresSafeArea()
            card
                .padding(28)
                .padding(40)
        }
        .contentShape(Rectangle()) // swallow taps to the gated surface beneath
        // Re-read availability while the gate is up, so it lifts itself when Mini
        // recovers from a transient not-ready. The task ends with the gate.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                env.availabilityRecheck &+= 1
            }
        }
    }

    @ViewBuilder
    private var card: some View {
        switch readiness {
        case let .loading(state):
            VStack(spacing: 16) {
                if let fraction = state.fraction {
                    // Unlabeled on purpose: the sibling Text(loadingLabel) below
                    // is the visible caption (109 review nit — was an empty closure).
                    ProgressView(value: fraction)
                        .progressViewStyle(.linear)
                        .frame(maxWidth: 280)
                } else {
                    ProgressView().controlSize(.large)
                }
                Text(loadingLabel(state))
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                DialUpMuteButton()
            }
        case let .failed(message):
            VStack(spacing: 14) {
                Label("Couldn’t load \(brainName)", systemImage: "exclamationmark.triangle")
                    .font(.headline)
                Text(message)
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                    .multilineTextAlignment(.center)
                HStack(spacing: 12) {
                    Button("Try again", action: retry)
                        .buttonStyle(.borderedProminent)
                    Button("Open Settings") { env.pendingSidebarRequest = .settings }
                }
            }
        case .unavailable:
            VStack(spacing: 14) {
                Label("\(brainName) isn’t available here", systemImage: "questionmark.circle")
                    .font(.headline)
                Text(
                    downloadOffer == nil
                        ? "This Mac can’t run the selected brain. Choose a different one in Settings."
                        : "Apple Intelligence isn’t available on this Mac. M1K3’s own Mini runs here after a one-time download."
                )
                .font(.callout)
                .foregroundStyle(.readableSecondary)
                .multilineTextAlignment(.center)
                // Two ways out of the dead end, neither a Settings expedition:
                // the #237 download offer (the restore held a needed download
                // back for this tap), and the older rescue — Apple Intelligence
                // turned off AFTER first run with Lil's weights already on disk.
                if let downloadOffer {
                    // The consent moment: says the size, downloads only on the tap.
                    Button(
                        "Download \(downloadOffer.tier.displayName) (one-time, ~\(downloadOffer.tier.approxDownloadMB ?? 0) MB)",
                        action: downloadOffer.accept
                    )
                    .buttonStyle(.borderedProminent)
                }
                if let switchToLil {
                    // Secondary when the download offer holds the prominent slot.
                    if downloadOffer == nil {
                        Button("Switch to Lil (already downloaded)", action: switchToLil)
                            .buttonStyle(.borderedProminent)
                    } else {
                        Button("Switch to Lil (already downloaded)", action: switchToLil)
                            .buttonStyle(.bordered)
                    }
                }
                Button("Open Settings") { env.pendingSidebarRequest = .settings }
            }
        case .ready:
            EmptyView() // unreachable: the overlay is only mounted while !env.isReady
        }
    }

    /// Prefer the load state's own label (with %); fall back to a plain line when
    /// it has none (e.g. `.idle`, the instant before warm-up starts).
    private func loadingLabel(_ state: ModelLoadState) -> String {
        let label = state.label(modelName: brainName)
        return label.isEmpty ? "Loading \(brainName)…" : label
    }
}

/// The `.interim` gate's slim companion: the selected brain is still
/// downloading but Mini is serving, so instead of ModelGateView's full wall
/// this floats the progress over the top of the transcript and stays out of
/// the way. Copy is honest about WHO is answering — the turn quality changes
/// while Mini holds the fort.
private struct InterimMiniBanner: View {
    let load: ModelLoadState
    let brainName: String

    var body: some View {
        HStack(spacing: 10) {
            if let fraction = load.fraction {
                ProgressView(value: fraction)
                    .progressViewStyle(.circular)
                    .controlSize(.small)
            } else {
                ProgressView().controlSize(.small)
            }
            VStack(alignment: .leading, spacing: 1) {
                Text("Mini’s answering while \(brainName) arrives")
                    .font(.callout.weight(.medium))
                Text(progressLine)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .monospacedDigit()
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        // .regularMaterial, NOT glassEffect: a Liquid Glass surface near the
        // titlebar that re-renders on every download-progress tick resonated
        // with NSThemeFrame's corner-inset updates — the NSGenericException
        // layout crash (3 instances, 07-25; master control soaked clean, this
        // banner is the branch's only glass near the chrome). Material gives
        // the same legibility without entering the glass/corner-inset cycle.
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 12))
        .padding(.top, 10)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Mini is answering while \(brainName) downloads. \(progressLine)")
    }

    private var progressLine: String {
        let label = load.label(modelName: brainName)
        return label.isEmpty ? "Getting \(brainName) ready…" : label
    }
}

/// The user-intro earned moment — a few real exchanges in, when M1K3 doesn't
/// know them yet. Accepting just hands over the floor (focuses the input):
/// the intro is a conversation memory auto-capture learns from, not a form.
/// One dismissal is terminal.
private struct IntroductionOfferCard: View {
    let onAccept: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("I remember things — properly, on this Mac.")
                .font(.callout.weight(.semibold))
            Text("Tell me a bit about yourself and I'll keep what matters in mind.")
                .font(.callout)
                .foregroundStyle(.readableSecondary)
                .fixedSize(horizontal: false, vertical: true)
            HStack(spacing: 12) {
                Button("Introduce yourself", action: onAccept)
                    .buttonStyle(.glassProminent)
                Button("Not now", action: onDismiss)
                    .buttonStyle(.plain)
                    .foregroundStyle(.readableSecondary)
            }
            .padding(.top, 4)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 16))
        .padding(.horizontal, 20)
        .padding(.bottom, 8)
    }
}

/// #750's one-time offer after a session that didn't close cleanly, in M1K3's voice.
private struct SnagBanner: View {
    let onSee: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "bandage")
                .accessibilityHidden(true)
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(.tint)
            Text("I hit a snag last time. Send Round Tower a short report? You'll see it first.")
                .font(.callout)
            Spacer()
            Button("See the report", action: onSee)
                .buttonStyle(.glassProminent)
            Button("Not now", action: onDismiss)
                .buttonStyle(.plain)
                .foregroundStyle(.readableSecondary)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .glassEffect(.regular, in: .rect(cornerRadius: 12))
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }
}

/// The M1K3 Voice earned moment — one line, two honest actions, shown only
/// after real spoken exchanges on the built-in voice (never mid-session).
private struct VoiceUpgradeBanner: View {
    let onAccept: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "waveform.badge.plus")
                .accessibilityHidden(true)
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(.tint)
            Text("That was my everyday voice. Want to hear my proper one?")
                .font(.callout)
            Spacer()
            Button("Get M1K3 Voice", action: onAccept)
                .buttonStyle(.glassProminent)
            Button("Not now", action: onDismiss)
                .buttonStyle(.plain)
                .foregroundStyle(.readableSecondary)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .glassEffect(.regular, in: .rect(cornerRadius: 12))
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }
}

/// The capability ladder's invitation, in M1K3's voice. Three flavours: the
/// first offer (after the first answer), the struggle-earned re-offer ("that
/// one stretched me" — only shown when a past "Maybe later" was lifted by
/// felt limitations, never by a timer), and the one-tap switch for weights
/// already on disk. Consent lives HERE; the fetch is disk-only and invisible;
/// the swap is the payoff at the next idle moment.
private struct BrainUpgradeNudgeCard: View {
    /// The rung being offered (Lil on 16GB Macs, Big directly on 24GB+).
    let target: BrainTier
    let currentBrainName: String
    /// True for the one-tap switch (weights already on disk, no fetch needed).
    let isStagedSwitch: Bool
    /// True when a prior dismissal was lifted by felt struggles.
    let isReOffer: Bool
    /// `true` when the pre-ticked "Also get semantic memory" is still on (it is only offered with a fetch).
    let onAccept: (Bool) -> Void
    let onDismiss: () -> Void

    @Environment(AppEnvironment.self) private var env
    @State private var alsoSemanticMemory = SemanticMemoryOffer.preTicked

    /// A fetch (not the staged one-tap switch) of Lil or Big, while the Mac is not already on MLX embeddings;
    /// reserved (invisible) until the first disk scan lands so the offer never shoves the buttons.
    private var semanticMemorySlot: SemanticMemoryOffer.Slot {
        isStagedSwitch ? .none : env.semanticMemoryOfferSlot(alongside: target)
    }

    private var sizeText: String {
        guard let mb = target.approxDownloadMB else { return "" }
        return BrainTier.downloadSizeLabel(megabytes: mb)
    }

    private var headline: String {
        if isStagedSwitch {
            String(localized: "\(target.displayName)'s already here — my sharper brain is sitting on disk.")
        } else if isReOffer {
            String(localized: "That one stretched me.")
        } else if target == .big {
            String(localized: "That was \(currentBrainName) — and this Mac can run my full brain.")
        } else {
            String(localized: "That was \(currentBrainName), my quickest brain.")
        }
    }

    private var pitch: String {
        if isStagedSwitch {
            String(localized: "Want me to switch over? Takes a few seconds; the weights are already on this Mac.")
        } else {
            // ONE download pitch (reduction pass, 2026-07-03): the headlines
            // carry the flavour; two near-identical pitches were saying the
            // same thing twice.
            String(localized: """
            \(target.displayName) is sharper — a \(sizeText) one-time fetch, grabbed in the background while we \
            keep talking.
            """)
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(headline)
                .font(.callout.weight(.semibold))
            Text(pitch)
                .font(.callout)
                .foregroundStyle(.readableSecondary)
                .fixedSize(horizontal: false, vertical: true)
            SemanticMemoryOfferToggle(isOn: $alsoSemanticMemory, slot: semanticMemorySlot, brainName: target.displayName)
                .padding(.top, 2)
            HStack(spacing: 12) {
                Button(
                    isStagedSwitch
                        ? String(localized: "Switch to \(target.displayName)")
                        : String(localized: "Fetch \(target.displayName)"),
                    action: { onAccept(semanticMemorySlot == .shown && alsoSemanticMemory) }
                )
                .buttonStyle(.glassProminent)
                Button("Maybe later", action: onDismiss)
                    .buttonStyle(.plain)
                    .foregroundStyle(.readableSecondary)
            }
            .padding(.top, 4)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: 16))
        .padding(.horizontal, 20)
        .padding(.bottom, 8)
        .onAppear { env.refreshDownloads() } // the semantic-memory offer waits for the first disk scan
        // No .accessibilityElement(children: .combine) here: it would merge the
        // accept/decline buttons into one opaque element — VoiceOver users must
        // be able to reach each independently (review catch, 2026-07-03).
    }
}

/// The mic/speech denial recovery — today's silent empty listen made loud and
/// fixable. Three short lines (dyslexia-friendly), one honest action. The copy
/// names the ACTUAL blocked grant (the policy distinguishes them for a reason —
/// telling a mic-granted user "the mic is blocked" would send them to fix the
/// wrong thing).
private struct VoicePermissionBanner: View {
    let recovery: VoicePermissionPolicy.Recovery
    let onOpenSettings: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "mic.slash")
                .accessibilityHidden(true)
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(.orange)
            VStack(alignment: .leading, spacing: 2) {
                Text("I can't hear you yet.")
                    .font(.callout.weight(.semibold))
                Text(recovery == .microphone
                    ? "Your Mac is blocking the mic. Flip M1K3 on in System Settings, then try me again."
                    : "Your Mac is blocking Speech Recognition for M1K3. Flip it on in System Settings, then try me again.")
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
            }
            Spacer()
            Button("Open System Settings", action: onOpenSettings)
                .buttonStyle(.glassProminent)
            Button("Not now", action: onDismiss)
                .buttonStyle(.plain)
                .foregroundStyle(.readableSecondary)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .glassEffect(.regular, in: .rect(cornerRadius: 12))
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }
}

private struct IngestBanner: View {
    let text: String
    let busy: Bool
    /// The idle glyph. Defaults to the ingest success tick; the brain-swap /
    /// voice-fetch toasts pass their own so a swap doesn't read as "document
    /// indexed" (reduction pass, 2026-07-03).
    var icon = "checkmark.circle.fill"
    var iconColor: Color = .green

    var body: some View {
        HStack(spacing: 8) {
            if busy {
                ProgressView().controlSize(.small)
            } else {
                // Insertion transition, not a Bool-keyed bounce (Bools
                // double-fire and the view is freshly inserted on the flip).
                Image(systemName: icon)
                    .accessibilityHidden(true)
                    .foregroundStyle(iconColor)
                    .transition(.symbolEffect)
            }
            Text(text).font(.callout).lineLimit(2)
            Spacer()
        }
        .animation(.default, value: busy)
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .glassEffect(.regular, in: .rect(cornerRadius: 12))
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }
}

/// The PCC pick's lifecycle events (ADR 0010), forwarded to the pure
/// `PrivateCloudArming`, plus the persistence of the pick + answer and the status
/// re-read while the control can't be used (the quota resets, the service
/// comes back).
struct PrivateCloudLifecycle: ViewModifier {
    let control: PrivateCloudRung.Control
    @Binding var arming: PrivateCloudArming
    let refresh: () async -> Void
    let currentControl: () -> PrivateCloudRung.Control

    func body(content: Content) -> some View {
        content
            // Reconcile a restored pick once: a rung switched off or forbidden
            // since the last run ends it. Safe at launch because only `.hidden`
            // acts, and `.hidden` reads synchronous inputs (backend, switch,
            // policy) — never the async status that starts out unknown.
            .onAppear {
                arming.controlChanged(control)
                // Self-healing pair: an answer stored without a pick (a crash between
                // the two writes) must never come back as consent on a later pick.
                if !arming.isOn {
                    UserDefaults.standard.removeObject(forKey: PrivateCloudArming.consentDefaultsKey)
                }
            }
            .onChange(of: control) { _, newValue in
                arming.controlChanged(newValue)
            }
            .onChange(of: arming.isOn) { _, on in
                UserDefaults.standard.set(on, forKey: PrivateCloudArming.selectedDefaultsKey)
                if !on { UserDefaults.standard.removeObject(forKey: PrivateCloudArming.consentDefaultsKey) }
            }
            .onChange(of: arming.consent) { _, consent in
                if let consent {
                    UserDefaults.standard.set(consent, forKey: PrivateCloudArming.consentDefaultsKey)
                } else {
                    UserDefaults.standard.removeObject(forKey: PrivateCloudArming.consentDefaultsKey)
                }
            }
            .task(id: control) {
                while let delay = PrivateCloudRung.statusRecheckDelay(for: currentControl(), now: Date()) {
                    try? await Task.sleep(for: .seconds(delay))
                    if Task.isCancelled { return }
                    await refresh()
                }
            }
    }
}

/// A send waiting on the Private Cloud Compute consent sheet (`.sheet(item:)`
/// needs an identity; the consent itself is a value).
struct PendingPrivateCloudSend: Identifiable {
    let id = UUID()
    let consent: PrivateCloudTurn.Consent
    /// The on-device message ids in the history this sheet shows — what its yes clears.
    let onDeviceShown: Set<UUID>
}
