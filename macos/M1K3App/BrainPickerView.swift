//
//  BrainPickerView.swift
//  M1K3App
//
//  The standalone brain picker — the honest download UI (explicit Download
//  button, per-tier progress, Try-again/Use-Mini fallback). Reached only by
//  deep link now: Settings → "Change brain…" and the chat toolbar's brain
//  switcher (`routeToOnboardingBrainPicker()`, unchanged). First-run no longer
//  passes through here — HelloView is the one-screen hello, and Mini-first
//  means a stranger never meets a download bar (FirstRunBrainPolicy owns the
//  fallback when Apple Intelligence can't serve).
//
//  This file IS the former OnboardingView's brain step (git mv, 2026-07-03):
//  the four-step flow (You → Brain → Ears → Voice) collapsed to HelloView +
//  Settings — every cut step's action (enableWhisperKit, selectVoiceTier,
//  speakSample, the profile editor) already lived in Settings, so nothing was
//  lost, only relocated. It always completes on wake (the old `startAtBrain`
//  behaviour, now the only behaviour).
//
//  Signed: Kev + claude-sonnet-4-6, 2026-06-08, Confidence 0.8,
//  Prior: Kev + claude-opus-4-8 2026-06-08 (single-step brain-only version)
//  Review: Kev + claude-opus-4-8, 2026-06-21, Confidence 0.85 — added the
//  brain-only re-pick entry (startAtBrain) so "Change brain…" deep-links to the
//  brain step and completes on wake instead of restarting the whole flow.
//  Review: Kev + claude-fable-5, 2026-07-02, Confidence 0.85 — fixed the first-run
//  regression (ed711813 shipped opening on .speech); restored the live avatar as
//  the full-window reactive backdrop; step dots + spring transitions.
//  Review: Kev + claude-fable-5, 2026-07-03, Confidence 0.85 — the one-screen
//  collapse: OnboardingView → BrainPickerView. You/Ears/Voice steps, step dots
//  and the Step enum removed (HelloView + Settings own those beats); the brain
//  picker, wake/download screen, alreadyAwake guard and Use-Mini fallback kept
//  byte-equivalent. Look/feel verify-by-launch.
//  Review: Kev + claude-fable-5, 2026-08-30, Confidence 0.85 — background
//  downloads: a pick that needs weights no longer parks you on the progress
//  bar when the current brain can keep serving (stageDirectedBrainFetch +
//  toast + immediate completion; the upgrade ladder's fetch/swap machinery
//  does the rest). The blocking wake screen remains only for the
//  nothing-resident case. Verify-owed: the felt hand-back on ⌘R.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — cards iterate `BrainTier.offered(afm:)` (pocket in Mini's place when
//  Apple Intelligence is blocked); the failed-wake "Use Mini (built-in) instead" escape is hidden on a blocked Mac —
//  it would land on a brain that never answers. Confidence now 0.8 (verify-by-launch on a blocked Mac owed).
//  Review: Kev + claude-opus-5.5, 2026-10-11 (PR 2b) — a pre-ticked "Also get semantic memory" beside a Lil/Big
//  download (`SemanticMemoryOffer`; never Mini); the wake tap starts `.semanticMemory` via `env.startDownload`.
//  Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — O1 the tap QUEUES semantic memory (`requestSemanticMemory(after:)`)
//  behind the brain; O2/O4 the toggle's reserved slot and "Starts after X is ready". Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — TestFlight 505: "the list grows right to the edge of the screen". The picker
//  column is capped at `pickerWidth` (520, the onboarding card's content width) and centred. Confidence 0.85.
//  Review: Kev + claude-opus-4-6, 2026-10-12 — removed `isRecommended:` from BrainCard init (the badge is gone;
//  the tier's policy role stays in MobileBrainMenu.recommended). Confidence 0.9.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.

import M1K3Avatar
import M1K3Inference
import SwiftUI

struct BrainPickerView: View {
    @Environment(AppEnvironment.self) private var env
    let onComplete: () -> Void

    @State private var selectedBrain: BrainTier = .recommendedForThisMac
    /// "Let M1K3 choose" (auto-route) selected instead of a specific tier. When
    /// true the explicit tier cards show unselected and the button hands the pick
    /// to M1K3 (ADR 0001). Restored from the saved auto-route flag on appear.
    @State private var autoSelected = false
    @State private var isWakingBrain = false
    /// "Also get semantic memory", pre-ticked while it is offered (Kev, 2026-10-11).
    @State private var alsoSemanticMemory = SemanticMemoryOffer.preTicked
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The cards' column: the onboarding card's content width, never the window's (a wide window stretched every card).
    private static let pickerWidth: CGFloat = 520

    /// Computed, not stored: the badge must land on pocket when Apple
    /// Intelligence is blocked (PR #234 review 1).
    private var recommended: BrainTier {
        BrainTier.recommendedForThisMac(afm: env.afmAvailability)
    }

    init(onComplete: @escaping () -> Void) {
        self.onComplete = onComplete
    }

    var body: some View {
        // ScrollView: the brain cards (plus header and button) outgrow
        // the window on smaller screens — the download button must never be
        // clipped behind a resize.
        ScrollView {
            VStack(spacing: 24) {
                Spacer()
                header(
                    title: "Brain",
                    subtitle: isWakingBrain
                        ? String(localized: "Configuring M1K3's mainframe")
                        : String(localized: "Pick a brain")
                )

                if isWakingBrain { brainAwakening } else { brainPicker.frame(maxWidth: Self.pickerWidth) }
                Spacer()
            }
            .padding(32)
            .frame(maxWidth: .infinity)
            .animation(
                reduceMotion ? nil : .spring(response: 0.42, dampingFraction: 0.82),
                value: isWakingBrain
            )
        }
        .frame(minWidth: 580, minHeight: 640)
        .background {
            // The LIVE face is the room, not a picture on the wall: the same
            // full-window reactive backdrop the chat uses, mounted ONCE outside
            // any conditional so the RealityView keeps a stable identity.
            // `isTyping` maps to the download/waking screen — M1K3 steps back
            // while he's working so the progress copy reads.
            AvatarChatBackground(env: env, isTyping: isWakingBrain)
        }
        .glassBackdrop()
        .onAppear {
            // Highlight the brain you're already running — or the Auto card if
            // auto-route is the live choice.
            selectedBrain = env.selectedBrain
            autoSelected = UserDefaults.standard.bool(forKey: AppEnvironment.autoRouteBrainKey)
            env.avatar.setEmotion(.thinking)
            env.refreshDownloads() // the semantic-memory offer waits for the first disk scan
        }
        .onDisappear { env.avatar.resetToIdle() }
        .onChange(of: env.modelLoad) { _, state in
            if case .ready = state, isWakingBrain {
                isWakingBrain = false
                onComplete()
            }
        }
    }

    /// Title + subtitle over the live backdrop.
    private func header(title: String, subtitle: String) -> some View {
        VStack(spacing: 8) {
            Text(title)
                .font(.pixel(40))
                .kerning(2)
            Text(subtitle)
                .font(.title3)
                .foregroundStyle(.readableSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: 460)
        }
    }

    private var brainPicker: some View {
        VStack(spacing: 16) {
            Text("Each one gets my tools, your memories and your files.")
                .font(.callout)
                .foregroundStyle(.readableSecondary)
                .multilineTextAlignment(.center)

            AutoBrainCard(isSelected: autoSelected) { autoSelected = true }

            // One Mini per Mac: AFM's when it can serve, pocket when it is blocked.
            ForEach(BrainTier.offered(afm: env.afmAvailability, including: env.selectedBrain)) { tier in
                BrainCard(
                    tier: tier,
                    isSelected: !autoSelected && selectedBrain == tier,
                    isLocked: !tier.isSelectableOnThisMac,
                    isDownloaded: env.isBrainDownloaded(tier)
                ) {
                    autoSelected = false
                    selectedBrain = tier
                }
            }

            SemanticMemoryOfferToggle(isOn: $alsoSemanticMemory, slot: semanticMemorySlot, brainName: pickedTier.displayName)
                .padding(.horizontal, 4)

            Button(action: wakeBrain) {
                Text(brainButtonTitle)
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
            }
            .buttonStyle(.glassProminent)
            .padding(.top, 4)
        }
    }

    /// Quiet by design (Kev's ⌘R call): no tier glyph, no "Waking up…" title —
    /// the receded avatar backdrop already says who's working. A download shows
    /// its honest progress bar; everything else is just the spinner.
    private var brainAwakening: some View {
        VStack(alignment: .center, spacing: 20) {
            Spacer()

            switch env.modelLoad {
            case let .downloading(fraction):
                VStack(spacing: 6) {
                    Spacer()
                    ProgressView(value: fraction).frame(maxWidth: 320)
                    Text(env.modelLoad.label(modelName: selectedBrain.displayName))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.readableSecondary)

                    DialUpMuteButton()
                    Spacer()
                }
            case .failed:
                VStack(spacing: 10) {
                    Label(env.modelLoad.label(modelName: selectedBrain.displayName),
                          systemImage: "exclamationmark.triangle")
                        .symbolRenderingMode(.hierarchical)
                        .font(.callout)
                        .foregroundStyle(.orange)
                    Button("Try again") { wakeBrain() }
                        .buttonStyle(.glass)
                    // Only where Apple's Mini can actually serve — on a blocked
                    // Mac the escape would land on a brain that never answers.
                    if !env.afmAvailability.isBlocked {
                        Button("Use Mini (built-in) instead") {
                            selectedBrain = .mini
                            isWakingBrain = false
                            env.selectBrain(.mini)
                            onComplete()
                        }
                        .buttonStyle(.plain)
                        .font(.caption)
                        .foregroundStyle(.readableSecondary)
                    }
                }
            case .idle, .ready, .preparing:
                ProgressView().controlSize(.large)
            }

            Spacer()
        }
    }

    /// The brain the button would act on right now (auto-route resolves without committing).
    private var pickedTier: BrainTier {
        autoSelected ? env.resolvedAutoRouteTier() : selectedBrain
    }

    /// "Also get semantic memory" only beside a Lil/Big download (never Mini), and only while the Mac is not
    /// already on MLX embeddings or holding the embedder (`SemanticMemoryOffer`). Reserved (invisible) until the
    /// first disk scan lands, so it popping in never shoves the button.
    private var semanticMemorySlot: SemanticMemoryOffer.Slot {
        let tier = pickedTier
        guard tier.requiresDownload, !env.isBrainDownloaded(tier) else { return .none }
        return env.semanticMemoryOfferSlot(alongside: tier)
    }

    /// The wake button's label tracks the selection: auto hands the pick to M1K3,
    /// an un-fetched tier offers a download, a ready tier wakes in place.
    private var brainButtonTitle: String {
        if autoSelected { return String(localized: "Let M1K3 choose →") }
        return selectedBrain.requiresDownload && !env.isBrainDownloaded(selectedBrain)
            ? String(localized: "Download \(selectedBrain.displayName) →")
            : String(localized: "Wake up \(selectedBrain.displayName) →")
    }

    private func wakeBrain() {
        // Rides along with the brain's own tap, but QUEUED behind it: the embedder starts when the brain is ready
        // and the chat is idle (`SemanticMemoryQueue`), never beside the brain's own download or load.
        if semanticMemorySlot == .shown, alsoSemanticMemory { env.requestSemanticMemory(after: pickedTier) }
        // Resolve the concrete tier WITHOUT waking it first — the background
        // path below must decide before selectBrain starts a blocking load.
        let picked = autoSelected ? env.resolvedAutoRouteTier() : selectedBrain

        // Background path: the pick needs a download, but the CURRENT brain can
        // keep serving while it lands. Stage the fetch through the upgrade
        // machinery (the pick IS the consent — it stages consented and
        // hot-swaps at the next idle moment) and hand the room straight back
        // instead of parking the user on a progress bar.
        if picked.requiresDownload, !env.isBrainDownloaded(picked), env.isReady {
            UserDefaults.standard.set(autoSelected, forKey: AppEnvironment.autoRouteBrainKey)
            selectedBrain = picked
            let serving = env.selectedBrain.displayName
            env.stageDirectedBrainFetch(picked)
            env.showBrainUpgradeNotice(
                String(localized: "I'll keep us on \(serving) while \(picked.displayName) downloads — switching the moment it's ready.")
            )
            onComplete()
            return
        }

        // Blocking path — nothing resident to serve meanwhile (or no download
        // needed): the original wake. Auto-route: M1K3 resolves the concrete
        // brain for this Mac, then drives the SAME download/wake path as a
        // manual pick.
        let alreadyAwake: Bool
        if autoSelected {
            let resolved = env.enableAutoRouteForOnboarding()
            selectedBrain = resolved.tier
            alreadyAwake = resolved.alreadyAwake
        } else {
            // A specific pick is sovereign — turn auto-route off so it isn't
            // overridden on the next turn (matters on a re-pick where auto-route
            // was previously on).
            UserDefaults.standard.set(false, forKey: AppEnvironment.autoRouteBrainKey)
            alreadyAwake = env.selectBrain(selectedBrain)
        }
        // Already loaded → selectBrain no-opped and modelLoad will NEVER
        // transition to .ready (it already is), so the waking screen's onChange
        // would spin forever. Complete now. Common case: the launch warm-up made
        // the picked brain ready before the user got here.
        if alreadyAwake || !selectedBrain.requiresDownload {
            onComplete()
        } else {
            isWakingBrain = true
        }
    }
}
