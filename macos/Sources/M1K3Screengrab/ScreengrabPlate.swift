//
//  ScreengrabPlate.swift
//  M1K3Screengrab
//
//  The App Store plates (marketing/app-store/CAPTURE-PLAN.md §1/§2), one case
//  per plate FILE. Each knows its launch recipe: the harness env plus the
//  `-key value` launch arguments that shadow persisted defaults through
//  NSArgumentDomain — read-only, so a capture run never rewrites the face,
//  brain or first-run state of the person whose Mac/phone it runs on.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 (recipe pinned by
//  test; the argument-domain shadowing is Foundation's documented search order,
//  verified by launch on the Mac suite), Prior: Unknown
//  Review: claude-fable-5.1, 2026-09-08 — `-selectedBrain lil` on every recipe (Lil fronts the plates;
//  Mini answered flat) and the Fox tile shows the registered PhosphorFox creature, not Fox + phosphor skin (Kev). Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — shading per plate: the house face's lattice under
//  `off`, other creatures under `phosphor`. Confidence 0.85 (pinned).
//  Review: Kev + claude-fable-5.1, 2026-09-15 — shader `off` on every plate (the other creatures in their
//  own colour: "more colour in the screenshots") and a thirteenth plate, `constellation` (Mac lane). Pinned.
//  Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-15 (later) — the brain is no longer pinned in the recipe:
//  `launchRecipe(brain:)` is the pure arm and `launchRecipe` reads the test runner's
//  `M1K3_SCREENGRAB_BRAIN` (default `lil`), so an iPad-simulator run fronts on `mini` (no MLX there).
//  Proven: 12/12 plates on the iPad Pro 13" simulator, the real iPad set on the 1.0.0 listing. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — -chat.avatarDisplay background on every recipe, so plates stop showing the owner's stored choice (UserDefaults is not rerouted). Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Phosphor Fox (white lattice) is the house default via CompanionDefaults.registeredDefaults / houseCompanion (Kev, TestFlight 499). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-23 — a fourteenth plate, `ask-documents`, for frame 05 (the
//  Documents list backed none of its caption). Confidence 0.85 (pinned; the answer is verify-by-capture).
//  Review: Kev + claude-fable-5.2, 2026-11-11 — the `look` plate (Kev: "we might need to add a screenshot of the
//  vision too"): a real look at a still the capture run names, in chat. Run by hand on an iPhone 17 Pro Max
//  simulator through tools/screengrab/capture-look.sh. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-11-25 — the `agent-scripts` plate (Mac frame 09): Privacy scrolled to the
//  scripts by the pane itself, hands switched on by argument. Confidence 0.8 (pinned; the scroll is verify-by-capture).
//  Review: Kev + claude-opus-5.5, 2026-11-25 — every recipe pins the Context senses and Spotlight off, as shipped
//  (frame 09 now shows the Privacy pane whole), and the generation stats off + the introduction offer dismissed
//  and chat auto-speak off (all three leaked from the owner's defaults into ask-documents). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — five plates for the 2.0 iPhone/iPad set, each a REAL turn (`answer`, `web-answer`,
//  `voice-answer`, `ask-pdf`, `home-answer`): the `chat` plate's hero exchange is seeded text, and a store frame
//  never shows an answer nobody's model wrote. Confidence 0.85 (pinned; the answers are read by eye per capture).
//

import Foundation

public enum ScreengrabPlate: String, CaseIterable, Sendable {
    case onboarding
    case chat
    case voiceListening = "voice-listening"
    case voiceSpeaking = "voice-speaking"
    case documents
    case memories
    case brainAtHome = "brain-at-home"
    case companionFox = "companion-fox"
    case companionGecko = "companion-gecko"
    case companionInkfish = "companion-inkfish"
    case companionColobus = "companion-colobus"
    case privacyLabel = "privacy-label"
    /// The 3D memory field in its own window (Mac lane; Kev, 2026-09-15:
    /// "the constellation, which is gorgeous"). Same recipe as the memories
    /// plate — the seeded persona's memories are the motes.
    case constellation
    /// Frame 05 ("Ask your PDFs and notes"): a typed question the seeded lair notes
    /// answer, so the frame shows the answer and its source chip, not a bare
    /// Documents list (store QA, 2026-10-22). iOS only: the Mac has no beat and
    /// shows the seeded hero exchange.
    case askDocuments = "ask-documents"
    /// The look (1.4, #768): a real look at a staged still, in chat, so the frame shows the photo, the
    /// question and the answer. iOS only. No camera is opened: the capture run names the still's file.
    /// Captured by `tools/screengrab/capture-look.sh`, not the XCUITest lane: a test install gives the app
    /// a new container, so a still placed for it is gone (measured 2026-11-11).
    case look
    /// Mac frame 09 ("It proposes. You approve."): Settings ▸ Privacy scrolled to the scripts' Approve
    /// rows. Since Settings grew panes (1.6) the brain-at-home plate no longer shows them, and nothing
    /// outside the app can scroll the Form, so the pane scrolls itself (`ScreengrabHarness.settingsAnchor`).
    /// Mac lane only. The rows are the owner's installed scripts, read, never written.
    case agentScripts = "agent-scripts"
    /// The 2.0 iPhone/iPad set (2026-12-28). A typed everyday question, answered on the device.
    case answer
    /// A question that needs the web, so the frame shows the answer and the pages it read.
    case webAnswer = "web-answer"
    /// Voice mode on a spoken everyday question: the face, and one line of the real answer.
    case voiceAnswer = "voice-answer"
    /// A PDF the capture run names, through the real importer, then a question it answers.
    case askPDF = "ask-pdf"
    /// The phone's question, answered by a Mac over Brain at Home. On the Mac the same plate is the
    /// serving side: both launches are handed one throwaway pairing link (`ScreengrabHarness.linkKey`).
    case homeAnswer = "home-answer"

    /// The face every non-tile plate wears, so chat/voice/memories match each
    /// other across a run. The Phosphor Fox (white lattice) is the house default
    /// on both platforms (`CompanionDefaults.houseCompanion`).
    public static let houseFace = "PhosphorFox"

    /// The vendored creature a companion tile shows; nil for every other plate.
    public var companionID: String? {
        switch self {
        case .companionFox: "PhosphorFox"
        case .companionGecko: "Gecko"
        case .companionInkfish: "Inkfish"
        case .companionColobus: "Colobus"
        default: nil
        }
    }

    /// What the test runner passes to `XCUIApplication` for this plate.
    public struct LaunchRecipe: Sendable, Equatable {
        public var environment: [String: String]
        /// Flattened `-key value` pairs; `arguments.contains([k, v])` reads
        /// naturally in tests and the runner just concatenates.
        public var arguments: [[String]]

        public var flatArguments: [String] {
            arguments.flatMap { $0 }
        }
    }

    /// The brain the plates front on. Lil by default (Kev, 2026-09-08: the speaking
    /// plate is a REAL turn and Lil carries the persona; Mini answered flat). The
    /// TEST RUNNER's `M1K3_SCREENGRAB_BRAIN` overrides it — a simulator has no MLX,
    /// so an iPad-simulator run fronts on `mini` (2026-09-15).
    public static let brainOverrideKey = "M1K3_SCREENGRAB_BRAIN"
    public static var brain: String {
        ProcessInfo.processInfo.environment[brainOverrideKey] ?? "lil"
    }

    public var launchRecipe: LaunchRecipe {
        launchRecipe(brain: Self.brain)
    }

    /// The recipe for a given brain — pure, so the tests can pin both arms.
    public func launchRecipe(brain: String) -> LaunchRecipe {
        var arguments: [[String]] = [
            ["-hasChosenBrain", self == .onboarding ? "NO" : "YES"],
            // Weights come from the live model store (the harness reroutes data,
            // not brains); see `brain` for why Lil, and when not.
            ["-selectedBrain", brain],
            ["-voiceMode.companion", companionID ?? Self.houseFace],
            // Shader off on EVERY plate: the house face shows its baked white
            // lattice (Kev, 2026-09-12 and again 09-15 — the green tint was tried
            // and rejected), and the other creatures show their own baked colour
            // so the companion frame carries some colour (Kev, 2026-09-15).
            ["-companion.shadingStyle", "off"],
            // No seasonal costume: the fox came out Christmas red on 2026-12-28.
            ["-avatar.seasonalLooks", "NO"],
            // Brain at Home serving reads the paired-device keys from the Keychain;
            // off for every plate (the pairing plate shows the QR from Settings).
            ["-brainServe.enabled", "NO"],
            // The notch HUD is a floating panel over the window: it captioned the
            // spoken line into two voice plates.
            ["-notchHUD.enabled", "NO"],
            // The avatar is the backdrop on every plate — not the owner's stored choice
            // (the harness reroutes stores, not UserDefaults).
            ["-chat.avatarDisplay", "background"],
            // Off: beside a live app it fails on :4242 and the Privacy pane prints the error.
            ["-mcpServer.enabled", "NO"],
            // The SHIPPED privacy defaults, not the owner's: the harness reroutes stores,
            // not UserDefaults, and a run showed the owner's own PCC switch ON in the
            // Privacy plate (2026-09-23). PCC consent is off by default; web search on.
            ["-chatEgressAllowed", "NO"],
            ["-webSearchEnabled", "YES"],
            // Context senses and Spotlight at their shipped OFF: the Mac frames show Settings ▸ Privacy
            // whole since 2026-11-25, and a run showed the owner's own Battery and Calendar switches on.
            ["-contextTools.battery", "NO"],
            ["-contextTools.calendar", "NO"],
            ["-contextTools.location", "NO"],
            ["-contextTools.locationPrecise", "NO"],
            ["-spotlight.indexingEnabled", "NO"],
            // The owner's testing aid (per-turn generation stats, shipped OFF) and the earned
            // "Introduce yourself" offer both landed in the first ask-documents plate (2026-11-25).
            ["-showGenerationStats", "NO"],
            ["-introduction.dismissed", "YES"],
            // Chat auto-speak (shipped OFF): its karaoke caption sat over the composer.
            ["-chat.autoSpeak", "NO"],
            // No auto-distillation of the seeded conversation: the Memories plate
            // shows the persona's dated facts, not "I noticed" rows stamped today.
            ["-memoryAutoCapture", "NO"],
            // Replies in the Serif reading mode (Kev, 2026-12-28: "screenshots should use the Serif … which reads
            // better"). The app's own Default is the system sans, so an unpinned run shot that, or the owner's choice.
            ["-readingMode", "serif"],
            // AppKit: never restore the saved window state — a killed run can leave
            // one with no visible window, and every later launch inherits it.
            ["-ApplePersistenceIgnoreState", "YES"],
        ]
        if self == .agentScripts {
            // The script rows render only with the hands on; read-only, like every other argument here.
            arguments.append(["-scriptToolsEnabled", "YES"])
        }
        if self == .onboarding {
            // A fresh Mac lands on HelloView, never the brain-only repick.
            arguments.append(["-onboarding.startAtBrain", "NO"])
        }
        return LaunchRecipe(
            environment: [
                ScreengrabHarness.activeKey: "1",
                ScreengrabHarness.plateKey: rawValue,
            ],
            arguments: arguments
        )
    }
}
