//
//  SettingsScreen.swift
//  M1K3iOS / M1K3visionOS
//
//  Brain choice, grounding options, and the honest about box. The brain picker
//  offers only the mobile-safe tiers (Mini = Apple Intelligence, Lil = MLX
//  Qwen3-4B); Big (gemma-4-12B, ~7.4 GB at inference) exceeds any current mobile
//  budget and is deliberately not offered (BrainTier.recommended(platform:.mobile)).
//
//  Signed: Kev + claude-opus-4-8, 2026-07-06, Confidence 0.8. Prior: Unknown.
//  Review: claude-fable-5, 2026-07-18 — added the Reading section (the shared
//  ReadingMode picker + live ReadingText preview), part of the Mac-feel pass.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — cognitive-load pass (the Mac's #171 footer reduction, applied here):
//  every footer down to the fact + the guarantee; the one-row Knowledge section folded into the Documents row; the
//  reading sample stopped instructing.
//
//  Review: Kev + claude-fable-5.1, 2026-09-05 — Grounding footer scoped to "your conversation" (#193 review:
//  weight downloads reach the internet too, so "the only thing" overclaimed).
//  Review: Kev + claude-fable-5.1, 2026-09-03 — the Voice section (VoiceOutputSection: Built-in vs M1K3 Voice) joins
//  the face and the brain — mind, face, voice, the Mac's M1K3 tab.
//  Review: Kev + claude-fable-5.1, 2026-09-05 — the Brain rows come from MobileBrainMenu (no Mini on a device that
//  can't run Apple Intelligence, no locked Lil rows, Home listed even before pairing); the hint names the real
//  alternative. Confidence now 0.85 (verify-by-launch on the iPad 8th gen + 17 Pro).
//  Review: Kev + claude-fable-5.1, 2026-09-06 — the blocked-Mini hint names pocket by what it is
//  (`localFallbackPhrase`) — "choose Mini" beside a Mini row was the one-Mini rule leaking into copy (PR #234
//  review 12). Confidence now 0.8.
//
//  Review: Kev + claude-fable-5.1, 2026-09-15 — About gains the manual Rate M1K3 door.
//  Review: Kev + claude-opus-4-6, 2026-09-19 — Content Controls section (DeclaredAgeRange
//  age-band wiring: Settings > Content Controls > system sheet, web-tool gating for under-16,
//  @preconcurrency import for the non-Sendable DeclaredAgeRangeAction). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-01 — the entitlement this needed was never added
//  (M1K3iOS.entitlements has it now), and `catch {}` hid the refusal. A failed ask says why
//  (`AgeRangeRequestFailure`, tested) and leaves the band alone. Confidence 0.8 (verify on device).
//  Review: Kev + claude-opus-5-5, 2026-10-03 — Apple's error maps by case NAME: the switch over its cases
//  strong-linked its invalidAccount case, absent on iOS 26.5, and dyld killed the app at launch. Verified on the
//  26.5 simulator. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-03 — under the privacy screengrab plate the form scrolls to Grounding
//  (the web-search switch) on appear; inert otherwise. Confidence 0.8 (verify-by-launch on the sim).
//  Review: Kev + claude-opus-5-5, 2026-10-04 — About footer: "Private by design. No account, no analytics." (the iOS
//  listing's claims), not "Everything runs on your device." Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-09 — Content Controls reads AgeBand.contentControlsStatus: an adult
//  who shared no longer reads "No age range declared". Confidence 0.9 (copy pinned in M1K3Chat).
//  Review: Kev + claude-opus-4-6, 2026-10-12 — PCC toggle in Grounding section (`PrivateCloudRung.setting()`
//  gates visibility); footer explains both web search and PCC when offered. Confidence 0.8.
//  Review: Kev + claude-opus-4-6, 2026-10-12 — Bug fix: PCC toggle now binds to
//  `ChatEgressConsent.defaultsKey` (matching the Mac's PrivacySettingsPane), not the dead
//  `privateCloudEnabledKey` that the rung never read. Confidence 0.9.
//  Review: Kev + claude-fable-5.2, 2026-11-10 (#768 follow-ups) — "Open the camera when I ask aloud": the off switch
//  for the spoken look (voice mode hears the room). Shown only where the eye is offered. Confidence 0.7.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — one control (Kev): the Grounding toggle is gone and
//  Private Cloud Compute is a row in Brain, after Home. Picking it is the yes and the pick
//  (`core.pickPrivateCloud`); a phone brain or Home takes both back. The Grounding footer quotes
//  `PrivateCloudTurn.appleGuarantee` instead of our own claim. Confidence 0.8 (verify-by-device).
//  Review: Kev + claude-opus-5-5, 2026-10-13 — the "Answer ratings" section (AnswerRatingsSection.swift):
//  the rated count and an Export ratings (JSONL) share, for evaluating chat off the phone. Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` to `.readableSecondary`
//  (ReadableSecondary.swift), as on the Mac in #831. Not yet measured on the phone at the time of writing.
//  Review: Kev + claude-opus-5.5, 2026-11-17 — the Brain rows (each tier, Home, Private Cloud) draw
//  SettingsChoiceRow, whose whole row takes the touch; before, only the words did (Kev, on the 17 Pro).
//  Review: Kev + claude-opus-5.5, 2026-11-18 — Brain gets the weights-update rows (WeightsRefresh): Update with its
//  progress, Switch, then Remove the old weights, each a tap.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the Grounding, spoken-look and Content Controls footers
//  are single literals (no `+` join), and the Update row's detail is two whole sentences (with and without the size).
//  English unchanged.
//  Review: claude-opus-5-5, 2026-11-19 — build stage: the weights-update rows, the Home and Private Cloud rows' details
//  and the Mini hint are String(localized:) too (SettingsChoiceRow and updateRow stay String-typed). English unchanged.
//  Review: claude-opus-5-5, 2026-11-19 — the Reading preview line is `ReadingText(localized:)`, so the catalog sees it
//  (the String init rendered it verbatim). English unchanged.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — a Debug build names the model behind each brain (`withDebugModel`, Kev's ask). Release unchanged.
//  Review: Kev + claude-opus-5.6, 2026-12-24 — every build names it now (`modelLine`).
//  Review: Kev + claude-opus-5.5, 2026-12-06 — EnergyReceiptSection after Brain at Home (#696 Phase 3: no number on a phone).
//  Review: Kev + claude-opus-5.6, 2026-12-25 — "How M1K3 talks": M1K3 or Plain (`PersonaPack`); the footer says when this device's Mini ignores it. Confidence 0.85.

#if canImport(DeclaredAgeRange)
    @preconcurrency import DeclaredAgeRange
#endif
import M1K3BrainLink
import M1K3Chat
import M1K3Inference
import M1K3LanguageModel
import M1K3Screengrab
import SwiftUI

struct SettingsScreen: View {
    @Environment(AppCore.self) private var core
    @AppStorage(AppCore.webSearchEnabledKey) private var webSearchEnabled = true
    @AppStorage(AppCore.spokenLookKey) private var spokenLook = true
    @AppStorage(PersistedAgeBandProvider.defaultsKey) private var ageBandRaw: String?
    /// Why the last "Set up" came back without an answer — shown under the button.
    @State private var ageRangeFailure: AgeRangeRequestFailure?
    @AppStorage(ReadingMode.storageKey) private var readingModeRaw = ReadingMode.standard.rawValue
    @AppStorage(AppCore.avatarBackdropKey) private var avatarBackdrop = true
    @AppStorage(PersonaPack.storageKey) private var personaID = PersonaPack.default.id

    /// What THIS device may list — Mini only where Apple Intelligence runs, Lil only
    /// above its memory floor, Brain at Home always (MobileBrainMenu).
    private var menu: MobileBrainMenu {
        core.brainMenu
    }

    private var brains: [BrainTier] {
        menu.options.compactMap { if case let .tier(tier) = $0 { tier } else { nil } }
    }

    var body: some View {
        ScrollViewReader { proxy in
            form
                .task {
                    core.refreshWeightsUpdate() // the update row reads disk on arrival, not on every render
                    // The privacy plate's subject is the web-search switch, below the fold.
                    if ScreengrabHarness.current.plate == .privacyLabel { proxy.scrollTo(Self.groundingID, anchor: .center) }
                }
        }
        .navigationTitle("Settings")
    }

    private static let groundingID = "grounding"

    private var form: some View {
        Form {
            Section("Workspace") {
                NavigationLink {
                    MemoriesScreen()
                } label: {
                    Label("Memories", systemImage: "brain")
                }
                NavigationLink {
                    LibraryScreen()
                } label: {
                    // The indexed count rides the row — it was a one-row
                    // "Knowledge" section of its own (cut 2026-09-03).
                    LabeledContent {
                        Text("\(core.libraryItemCount)")
                    } label: {
                        // Was "Documents": it listed memory twins too and read as chats (Kev, 2026-12-02).
                        Label("Library", systemImage: "books.vertical")
                    }
                }
            }

            Section("Brain") {
                ForEach(brains) { tier in
                    SettingsChoiceRow(
                        glyph: tier.glyph,
                        title: tier.displayName,
                        // A failed download says so on its own row (#919): the tap that retries it is this row's.
                        // While Home or Private Cloud fronts, the row is not the chosen one and its tap leaves them:
                        // no failure line then, so a retry never silently leaves Home.
                        detail: !(core.homeBrainActive || core.privateCloudArming.isOn)
                            && BrainRetryPolicy.rowStatus(tier: tier, selected: core.selectedBrain, load: core.brainLoad)
                            == .failedTryAgain
                            ? tier.modelLine(above: String(localized: "Couldn't finish — tap to try again"))
                            : tier.modelLine(above: tier.tagline),
                        isChosen: core.selectedBrain == tier && !core.homeBrainActive && !core.privateCloudArming.isOn
                    ) {
                        core.pickPrivateCloud(false)
                        core.selectBrain(tier)
                    }
                }
                weightsUpdateRows
                if let brain = core.homeBrain {
                    homeBrainRow(brain)
                } else {
                    pairRow
                }
                if privateCloudRow != .hidden {
                    privateCloudBrainRow
                }
                if let note = menu.note {
                    Text(note).font(.caption).foregroundStyle(.readableSecondary)
                }
                if let note = core.brainNote {
                    Text(note).font(.caption).foregroundStyle(.orange)
                }
                if let hint = miniHint {
                    Text(hint).font(.caption).foregroundStyle(.readableSecondary)
                }
            }

            BrainAtHomeSection()

            EnergyReceiptSection()

            CompanionPickerSection()

            VoiceOutputSection()

            personaSection

            contentControlsSection

            Section {
                Toggle("Web search in chat", isOn: $webSearchEnabled)
            } header: {
                Text("Grounding")
            } footer: {
                if privateCloudRow != .hidden {
                    // One key each, not a `+` join (a joined Text is a plain String the catalog never sees).
                    Text("""
                    Web search sends your query to DuckDuckGo. Private Cloud Compute, under Brain, sends your \
                    messages to Apple. \(PrivateCloudTurn.appleGuarantee)
                    """)
                } else {
                    Text("The only thing that sends your conversation to the internet. Every search shows in the reply as it happens.")
                }
            }
            .id(Self.groundingID)

            if core.canLook {
                Section {
                    Toggle("Open the camera when I ask aloud", isOn: $spokenLook)
                } footer: {
                    Text("""
                    In voice mode, saying “what am I looking at?” takes one picture and answers on this device. Voice \
                    mode hears the room, so turn this off if someone else might say it. The eye button always works.
                    """)
                }
            }

            Section {
                Toggle("Avatar backdrop in chat", isOn: $avatarBackdrop)
            } header: {
                Text("Appearance")
            } footer: {
                Text("M1K3's face fills the background while you chat. Reduce Transparency also turns it off.")
            }

            Section {
                Picker("Reply typeface", selection: $readingModeRaw) {
                    ForEach(ReadingMode.allCases) { mode in
                        Text(mode.displayName).tag(mode.rawValue)
                    }
                }
                ReadingText(localized: "Reading should feel effortless.")
                    .font(.callout)
            } header: {
                Text("Reading")
            } footer: {
                Text(readingMode.detail)
            }

            AnswerRatingsSection()

            Section {
                LabeledContent("Version", value: appVersion)
                Link("m1k3.app", destination: URL(string: "https://m1k3.app")!)
                // The manual door beside the earned prompt (ReviewPromptPolicy) —
                // user-initiated, so it bypasses the ledger on purpose.
                Link(
                    "Rate M1K3 on the App Store",
                    destination: ReviewPromptPolicy.writeReviewURL(storefront: .appStore)
                )
            } header: {
                Text("About")
            } footer: {
                Text("Private by design. No account, no analytics.")
            }
        }
    }

    #if !os(visionOS)
        @Environment(\.requestAgeRange) private var requestAgeRange

        private var contentControlsSection: some View {
            // One answer for both shells (ContentControlsStatus): an adult who shared
            // used to read "No age range declared" here.
            let status = AgeBand(persisted: ageBandRaw).contentControlsStatus
            return Section {
                HStack {
                    Label(status.title, systemImage: status.systemImage)
                    Spacer()
                    if status.canClear {
                        Button("Clear") {
                            ageBandRaw = nil
                        }
                        .buttonStyle(.borderless)
                    }
                }
                Button(status.actionTitle) {
                    requestAgeBand()
                }
                if let ageRangeFailure {
                    Label(ageRangeFailure.message, systemImage: "exclamationmark.circle")
                        .font(.footnote)
                        .foregroundStyle(.orange)
                }
            } header: {
                Text("Content Controls")
            } footer: {
                Text("""
                Uses Apple's Declared Age Range to adjust content for younger users. Web search is disabled for under \
                16; the assistant's tone adjusts for all minors. Declining gives full capability.
                """)
            }
        }

        private func requestAgeBand() {
            ageRangeFailure = nil
            Task { @MainActor in
                do {
                    let response = try await requestAgeRange(ageGates: 13, 16, 18)
                    switch response {
                    case .declinedSharing:
                        ageBandRaw = AgeBand.undeclared.rawValue
                    case let .sharing(range):
                        ageBandRaw = AgeBand(lowerBound: range.lowerBound, upperBound: range.upperBound).rawValue
                    @unknown default:
                        break
                    }
                } catch let error as AgeRangeService.Error {
                    ageRangeFailure = AgeRangeRequestFailure(error)
                } catch {
                    ageRangeFailure = .other
                }
            }
        }
    #else
        private var contentControlsSection: some View {
            EmptyView()
        }
    #endif

    /// The Home tier row: the paired Mac's brain, selectable like a tier.
    /// A brain's weights update (WeightsRefresh): Update, its progress, Switch, then Remove the old weights. Each
    /// step is the person's tap; the old weights keep Lil working until they choose.
    @ViewBuilder private var weightsUpdateRows: some View {
        let name = core.selectedBrain.displayName
        if let fraction = core.weightsUpdateFraction {
            VStack(alignment: .leading, spacing: 4) {
                ProgressView(value: fraction)
                    .accessibilityLabel("\(name) update download")
                    .accessibilityValue("\(Int((fraction * 100).rounded())) percent")
                Text("Downloading \(name)'s update… \(Int((fraction * 100).rounded()))%")
                    .font(.caption.monospacedDigit()).foregroundStyle(.readableSecondary)
            }
        } else if core.weightsUpdate == .available {
            Button {
                core.fetchWeightsUpdate()
            } label: {
                // Two whole sentences (with and without the size), not a fragment glued on.
                updateRow(
                    title: String(localized: "Update \(name)", comment: "%@ is a brain's name (Lil, Big): keep it untranslated"),
                    detail: core.selectedBrain.approxDownloadMB.map { megabytes in
                        let size = BrainTier.downloadSizeLabel(megabytes: megabytes)
                        return String(
                            localized: "New weights for \(name), \(size). \(name) keeps working meanwhile; keep M1K3 open until it's done.",
                            comment: "%1$@ is a brain's name (Lil, Big): keep it untranslated; %2$@ is a download size"
                        )
                    } ?? String(
                        localized: "New weights for \(name). \(name) keeps working meanwhile; keep M1K3 open until it's done.",
                        comment: "%@ is a brain's name (Lil, Big): keep it untranslated"
                    ),
                    systemImage: "arrow.down.circle"
                )
            }
            .buttonStyle(.plain)
        } else if core.weightsUpdate == .ready {
            Button {
                core.useWeightsUpdate()
            } label: {
                updateRow(
                    title: String(
                        localized: "Switch \(name) to its update",
                        comment: "%@ is a brain's name (Lil, Big): keep it untranslated"
                    ),
                    detail: String(localized: "Downloaded. Takes a moment to load."),
                    systemImage: "arrow.triangle.2.circlepath"
                )
            }
            .buttonStyle(.plain)
            .disabled(core.chat.isResponding)
        }
        if let leftover = core.leftoverWeights {
            Button(role: .destructive) {
                core.removeLeftoverWeights()
            } label: {
                updateRow(
                    title: String(
                        localized: "Remove \(name)'s old weights",
                        comment: "%@ is a brain's name (Lil, Big): keep it untranslated"
                    ),
                    detail: String(
                        localized: "Nothing uses them now. Frees \(leftover.bytes.formatted(.byteCount(style: .file))).",
                        comment: "%@ is a file size, already formatted"
                    ),
                    systemImage: "trash"
                )
            }
            .buttonStyle(.plain)
        }
        if let failure = core.weightsUpdateFailure {
            Text(failure).font(.caption).foregroundStyle(.orange)
        }
    }

    private func updateRow(title: String, detail: String, systemImage: String) -> some View {
        HStack(spacing: 12) {
            Image(systemName: systemImage)
                .font(.title3)
                .foregroundStyle(.tint)
                .frame(width: 28)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(.primary)
                Text(detail).font(.caption).foregroundStyle(.readableSecondary)
            }
            Spacer()
        }
        .contentShape(Rectangle())
    }

    private func homeBrainRow(_ brain: PairedBrain) -> some View {
        SettingsChoiceRow(
            glyph: "house",
            title: "Home",
            detail: String(localized: "\(brain.name)’s brain, over your Wi-Fi", comment: "%@ is the paired Mac's name"),
            isChosen: core.homeBrainActive && !core.privateCloudArming.isOn
        ) {
            core.pickPrivateCloud(false)
            core.selectHomeBrain()
        }
    }

    /// Home before a Mac is paired: the same row shape, leading into the ceremony —
    /// on a device with no local brain this is the only row (QA pass, 2026-09-05).
    private var pairRow: some View {
        NavigationLink {
            BrainPairingScreen()
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "house")
                    .font(.title3)
                    .foregroundStyle(.tint)
                    .frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Home").foregroundStyle(.primary)
                    Text("Your Mac’s brain, over your Wi‑Fi — pair to use it")
                        .font(.caption)
                        .foregroundStyle(.readableSecondary)
                }
            }
        }
    }

    /// How M1K3 talks (Kev, 2026-12-25). LFM2.5, the Mini of a 4 GB phone, has a frozen persona: there the
    /// setting would do nothing, so the footer says so. Every other brain follows it.
    private var personaSection: some View {
        Section {
            Picker("Personality", selection: $personaID) {
                Text(verbatim: "M1K3").tag(PersonaPack.default.id)
                Text("Plain").tag(PersonaPack.plain.id)
            }
            .onChange(of: personaID) { _, id in core.setPersona(.named(id)) }
        } header: {
            Text("How M1K3 talks")
        } footer: {
            if brains.contains(.pocket), !BrainTier.pocket.followsPersonaPack {
                Text("Plain drops the jokes and the character. It starts with your next message. Mini always sounds like M1K3 on this device.")
            } else {
                Text("Plain drops the jokes and the character. It starts with your next message.")
            }
        }
    }

    private var readingMode: ReadingMode {
        ReadingMode(rawValue: readingModeRaw) ?? .standard
    }

    private var miniHint: String? {
        guard core.selectedBrain == .mini else { return nil }
        switch core.miniAvailability {
        case .available: return nil
        case .notReady:
            return String(
                localized: "Apple Intelligence is still getting ready on this device. It can take a while after it's turned on."
            )
        case let .blocked(userFixable):
            let alternative = menu.localFallbackPhrase(verb: "choose")
                ?? String(localized: "use Home", comment: "Ends \"…, or %@.\"; Home is Brain at Home: keep it untranslated")
            return userFixable
                ? String(localized: "Turn on Apple Intelligence in Settings, or \(alternative).")
                : String(localized: "This device can't run Apple Intelligence — \(alternative).")
        }
    }

    /// The phone's one PCC control: present wherever the rung can exist, whatever was stored.
    private var privateCloudRow: PrivateCloudRung.Control {
        PrivateCloudRung.pickerControl(core.privateCloudState(consent: nil))
    }

    /// Private Cloud Compute as a brain: the same row shape as Home, disabled (and
    /// saying why) while PCC is out or its limit is spent.
    private var privateCloudBrainRow: some View {
        SettingsChoiceRow(
            glyph: PrivateCloudLabel.symbolName,
            title: PrivateCloudRung.menuTitle(privateCloudRow),
            detail: String(localized: "Answers on Apple's servers — asks before your first message goes"),
            isChosen: core.privateCloudArming.isOn
        ) {
            core.pickPrivateCloud(true)
        }
        .disabled(privateCloudRow != .ready)
    }

    private var appVersion: String {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "\(version) (\(build))"
    }
}

#if canImport(DeclaredAgeRange) && !os(visionOS)
    extension AgeRangeRequestFailure {
        /// The boundary map: M1K3Chat never imports DeclaredAgeRange. (The Mac's
        /// twin lives in PrivacySettingsPane; the two shells share no app files.)
        init(_ error: AgeRangeService.Error) {
            // By NAME: a switch over Apple's
            // cases links each case symbol at launch, and an OS that predates
            // one (iOS 26.5, the iOS 27 beta) never starts the app (2026-10-03).
            self.init(appleCaseName: String(describing: error))
        }
    }
#endif
