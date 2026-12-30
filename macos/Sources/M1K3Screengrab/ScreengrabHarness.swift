//
//  ScreengrabHarness.swift
//  M1K3Screengrab
//
//  The launch-time switch both shells read (M1K3_SCREENGRAB=1). Active, it
//  moves every store to a SIBLING data root (`M1K3-screengrab` beside `M1K3`
//  in Application Support — inside the sandbox container, so the sandboxed
//  app can write it), seeds the demo persona there, and answers the per-plate
//  questions the shells ask (enter voice mode? speak the hero answer? show
//  pairing?). Inert for every ordinary launch: no env, no behaviour change.
//
//  Why a sibling root and not a wipe: Kev's live memories are the one thing
//  that must never appear in a store frame (#225), and a capture run that
//  deleted them to get a clean slate would be worse than the placeholder.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.9 (pure; root
//  isolation + plate flags pinned), Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-08 — `livePartial`: the listening plate's
//  hero question through the open mic. Confidence now 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-09 — `hidesViewfinder` for the iOS pairing plate. Confidence now 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-03 — `phoneRoute`: the iOS shell pushes the plate's screen itself
//  (XCTest's AX handshake timed out on the simulator, and App Preview footage wants no taps); `memoryQuery`
//  fills the phone's Memories search the way the UI test used to type it. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-23 — `chatQuestion`: the ask-documents plate's typed turn; the iOS pairing
//  plate is pushed (`.pairing`) instead of tapped to. Confidence 0.9.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — the `look` plate (Kev: "we might need to add a screenshot of the
//  vision too"): a real look at a still the capture run names, in chat. Run by hand on an iPhone 17 Pro Max
//  simulator through tools/screengrab/capture-look.sh. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-11-25 — `settingsAnchor`: the agent-scripts plate opens Privacy and the pane
//  scrolls itself to the scripts; `pinsDarkAppearance` for every capture run. Confidence 0.85 (pure, pinned).
//  Review: Kev + claude-opus-5.5, 2026-11-25 — the Mac capture window is the first-launch 1280×800
//  (`macWindowWidth`), and `chatQuestion` drives the Mac too. Kev: "don't look like a real device",
//  so the Mac frames show whole windows. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the 2.0 answer plates: `questionKey` auditions a question without a rebuild,
//  `documentKey` names the PDF the ask-pdf plate imports, `linkKey` pairs the home-answer phone with the Mac serving
//  it. Each is read by its own plate only, inside a capture run only. `memoryQuery` retires: Memories on the phone
//  lists everything now, so the plate shows the list a person sees. Confidence 0.85 (pinned).
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `macWindow`: the 2.0 Mac answer plates are shot in a smaller window, so
//  the answer reads at store size. Confidence 0.8 (pinned; the look is verify-by-capture).
//

import Foundation

public struct ScreengrabHarness: Sendable, Equatable {
    public static let activeKey = "M1K3_SCREENGRAB"
    public static let plateKey = "M1K3_SCREENGRAB_PLATE"
    /// The sibling directory name beside the live `M1K3` data root.
    public static let dataRootName = "M1K3-screengrab"
    /// One token per capture run (capture.sh stamps it): the first launch that
    /// sees a new token starts from an empty sibling root.
    public static let runKey = "M1K3_SCREENGRAB_RUN"
    /// The file inside the sibling root that remembers which run it belongs to.
    public static let runStampName = ".screengrab-run"
    /// The look plate's still: the path of a JPEG the capture run supplies (the test runner forwards it).
    public static let lookFrameKey = "M1K3_SCREENGRAB_LOOK_FRAME"
    /// Another question for a plate that asks one, so a run can audition questions without a rebuild.
    public static let questionKey = "M1K3_SCREENGRAB_QUESTION"
    /// The ask-pdf plate's file: a PDF the capture run put inside the app's container.
    public static let documentKey = "M1K3_SCREENGRAB_DOCUMENT"
    /// The home-answer plate's pairing link (`m1k3-pair://…`), handed to the phone AND the serving Mac.
    public static let linkKey = "M1K3_SCREENGRAB_LINK"

    /// The process-wide read; the shells consult this at init.
    public static let current = ScreengrabHarness(environment: ProcessInfo.processInfo.environment)

    public let isActive: Bool
    public let plate: ScreengrabPlate?
    /// The capture run this launch belongs to; nil outside a capture run.
    public let runToken: String?
    /// The look plate's staged still; nil for every other plate and outside the harness.
    public let lookFramePath: String?
    /// The PDF the ask-pdf plate imports; nil for every other plate and outside the harness.
    public let documentPath: String?
    /// The throwaway pairing link of a home-answer run; nil for every other plate and outside the harness.
    public let pairingLink: String?
    /// The run's own question for a plate that asks one; nil keeps the persona's.
    private let auditionQuestion: String?

    public init(environment: [String: String]) {
        isActive = environment[Self.activeKey] == "1"
        plate = isActive ? environment[Self.plateKey].flatMap(ScreengrabPlate.init(rawValue:)) : nil
        runToken = isActive ? environment[Self.runKey].flatMap { $0.isEmpty ? nil : $0 } : nil
        lookFramePath = plate == .look ? environment[Self.lookFrameKey].flatMap { $0.isEmpty ? nil : $0 } : nil
        documentPath = plate == .askPDF ? environment[Self.documentKey].flatMap { $0.isEmpty ? nil : $0 } : nil
        pairingLink = plate == .homeAnswer ? environment[Self.linkKey].flatMap { $0.isEmpty ? nil : $0 } : nil
        auditionQuestion = isActive ? environment[Self.questionKey].flatMap { $0.isEmpty ? nil : $0 } : nil
    }

    /// Where the stores live for this launch: the live root when inactive, the
    /// sibling screengrab root when active.
    public func dataRoot(live: URL) -> URL {
        guard isActive else { return live }
        return live.deletingLastPathComponent()
            .appendingPathComponent(Self.dataRootName, isDirectory: true)
    }

    /// Empties the sibling root once per capture run, before any store opens.
    /// A shell can't clear another app's container under macOS app-data privacy,
    /// so a stale seed marker used to survive every run (the constellation plate
    /// kept five motes after #383 seeded thirty-nine). The app clears its OWN
    /// root: when the run token differs from the one stamped inside it. Returns
    /// whether it cleared. Never touches `live`.
    @discardableResult
    public func prepareRoot(live: URL, fileManager: FileManager = .default) throws -> Bool {
        guard isActive, let runToken else { return false }
        let root = dataRoot(live: live)
        let stamp = root.appendingPathComponent(Self.runStampName)
        if let existing = try? String(contentsOf: stamp, encoding: .utf8), existing == runToken {
            return false
        }
        if fileManager.fileExists(atPath: root.path) {
            try fileManager.removeItem(at: root)
        }
        try fileManager.createDirectory(at: root, withIntermediateDirectories: true)
        try Data(runToken.utf8).write(to: stamp)
        return true
    }

    // MARK: - Per-plate questions the shells ask

    public var showsOnboarding: Bool {
        plate == .onboarding
    }

    /// Voice plates AND the companion tiles: voice mode is the full-window
    /// avatar surface the plan asks for ("same framing, creature centred").
    public var entersVoiceMode: Bool {
        guard let plate else { return false }
        return plate == .voiceListening || plate == .voiceSpeaking || plate == .voiceAnswer || plate.companionID != nil
    }

    /// The speaking plate is a REAL turn: the open mic submits the hero question
    /// (a final segment), the loop answers from the seeded knowledge and speaks
    /// it with the karaoke line. A direct `speak` never moves the loop into
    /// `.speaking`, so it never showed the line (runs 3 + 4).
    public var submitsHeroQuestion: Bool {
        plate == .voiceSpeaking || plate == .voiceAnswer
    }

    /// The voice plates' live partial: the hero question arriving word by word
    /// through `OpenMicTranscriber` (listening: the frame shows a real listen;
    /// speaking: the question that is then submitted). Nil for a companion tile
    /// — that plate is the face, not a bubble.
    public var livePartial: String? {
        switch plate {
        case .voiceSpeaking: auditionQuestion ?? DemoPersona.heroConversation[0].text
        case .voiceAnswer: auditionQuestion ?? DemoPersona.spokenQuestion
        case .voiceListening: DemoPersona.listeningDictation
        default: nil
        }
    }

    /// A question the shell types into a NEW chat once the seeded documents are indexed — the
    /// ask-documents plate's real turn (iOS since 2026-10-23, the Mac since 11-25) and the 2.0 answer
    /// plates'. Nil for every plate that asks nothing in chat.
    public var chatQuestion: String? {
        let question: String? = switch plate {
        case .askDocuments: DemoPersona.documentQuestion
        case .answer: DemoPersona.offlineQuestion
        case .webAnswer: DemoPersona.webQuestion
        case .askPDF: DemoPersona.pdfQuestion
        case .homeAnswer: DemoPersona.homeQuestion
        default: nil
        }
        return question.map { auditionQuestion ?? $0 }
    }

    /// iOS: the question the look plate asks of its staged still, a REAL look through the
    /// shipping chat path. Nil for every other plate.
    public var lookQuestion: String? {
        plate == .look ? DemoPersona.lookQuestion : nil
    }

    /// Whether the launch seeds the demo persona. The 2.0 answer plates start as a new owner does, with
    /// nothing kept: with the persona's notes in the library, "I have a headache" was answered with
    /// "Lair — planning notes" as its source (2026-12-28).
    public var seedsPersona: Bool {
        switch plate {
        case .answer, .webAnswer, .voiceAnswer, .askPDF, .homeAnswer: false
        default: true
        }
    }

    public var showsPairing: Bool {
        plate == .brainAtHome
    }

    /// iOS: the pairing screen mounts no viewfinder (and asks no camera
    /// permission) — the system's TCC alert sat in the plate (2026-09-09,
    /// phone run 1), and a real camera feed of the desk is no App Store frame.
    /// The plate shows the instructions and the paste path.
    public var hidesViewfinder: Bool {
        showsPairing
    }

    /// Mac: the sidebar room ContentView opens on instead of chat.
    public var showsDocuments: Bool {
        plate == .documents
    }

    public var showsMemories: Bool {
        plate == .memories
    }

    /// Mac: the Settings scene is the subject. Pairing lives in Settings ▸ Brain at Home
    /// (its own pane since 1.1), the privacy stand-in in Settings ▸ Privacy.
    public var opensSettings: Bool {
        plate == .brainAtHome || plate == .privacyLabel || plate == .agentScripts
    }

    /// Mac: a capture run is a dark set whatever the hour. On Auto appearance a midday run came out
    /// light beside night-shot plates, and `-AppleInterfaceStyle Dark` never reached the app (2026-11-25),
    /// so the app pins `NSApp.appearance` itself. Never outside a capture run.
    public var pinsDarkAppearance: Bool {
        isActive
    }

    /// Mac: the section the Settings pane scrolls to once it is up, nil to stay at the top.
    /// Nothing outside the app can scroll the SwiftUI Form (AXScrollToVisible returns 0 and moves
    /// nothing; wheel events missed too, 2026-11-24), so the pane does it.
    public var settingsAnchor: String? {
        plate == .agentScripts ? Self.scriptsAnchor : nil
    }

    /// The Privacy pane's Scripts section scroll id (the pane tags the section with it).
    public static let scriptsAnchor = "scripts"

    /// The Mac capture window, in points: the app's own first-launch size (`defaultSize` 1280×800), so a
    /// plate is the window a new owner sees, and shown whole on a laptop its UI reads larger than the
    /// 1440×900 it was (2026-11-25). The hidden title bar's toolbar strip takes 52 pt of the height.
    public static let macWindowWidth = 1280
    public static let macWindowHeight = 800
    public static let macContentHeight = macWindowHeight - 52

    /// Mac: this plate's window, in points. A plate that shows an answer is shot at 1024×640, the desktop
    /// of a 13-inch MacBook Air set to larger text, so the words are read at store size; every other plate keeps
    /// the first-launch size (`answer` too: a smaller window's answer covers the fox's head). Both are 16:10, so the laptop shows either one whole.
    public var macWindow: (width: Int, contentHeight: Int) {
        switch plate {
        case .webAnswer, .voiceAnswer, .askDocuments: (1024, 640 - 52)
        default: (Self.macWindowWidth, Self.macContentHeight)
        }
    }

    /// Mac: the `SettingsView.Pane` raw value the plate opens on, nil when Settings is not the subject.
    public var settingsPane: String? {
        switch plate {
        case .brainAtHome: "brainAtHome"
        case .privacyLabel, .agentScripts: "privacy"
        default: nil
        }
    }

    /// iOS: the NavigationStack path the shell pushes once the brain is ready —
    /// Memories, Documents and pairing are rooms behind Settings there. Empty for
    /// the voice plates (the full-screen cover).
    public var phoneRoute: [ScreengrabRoute] {
        switch plate {
        case .documents: [.settings, .documents]
        case .memories: [.settings, .memories]
        case .privacyLabel: [.settings]
        case .brainAtHome: [.settings, .pairing]
        default: []
        }
    }
}

/// A screen the iOS shell can push for a plate (see `ScreengrabHarness.phoneRoute`).
public enum ScreengrabRoute: Hashable, Sendable {
    case settings
    case documents
    case memories
    case pairing
}
