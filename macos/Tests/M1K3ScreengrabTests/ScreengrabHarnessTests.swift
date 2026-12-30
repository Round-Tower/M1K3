//
//  ScreengrabHarnessTests.swift
//  M1K3ScreengrabTests
//
//  Pins the harness contract the UI test suites and both shells depend on:
//  the env keys, the isolated data root (Kev's live memories must never be in
//  a frame), and the per-plate launch recipe (which launch ARGUMENTS override
//  which defaults — NSArgumentDomain, read-only, nothing persisted).
//
//  Signed: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.9 (pure), Prior: Unknown
//  Review: claude-fable-5.1, 2026-09-08 — pins moved to Lil + PhosphorFox with the recipe. Confidence now 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-09 — `hidesViewfinder` pinned for the pairing plate. Confidence now 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-03 — `phoneRoute` pinned per plate. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — pins -chat.avatarDisplay background on every plate. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-23 — the ask-documents plate's typed question, and the pairing route.
//  Confidence 0.9.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — the `look` plate (Kev: "we might need to add a screenshot of the
//  vision too"): a real look at a still the capture run names, in chat. Run by hand on an iPhone 17 Pro Max
//  simulator through tools/screengrab/capture-look.sh. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-11-25 — Kev: the Mac set looks "stretched", not "a real device". Pins the
//  1280×800 capture window and the shipped-default argv (Context senses, Spotlight, generation stats, auto-speak,
//  the introduction offer), each seen leaking from the owner's defaults into a plate. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the 2.0 answer plates (real typed and spoken questions, a real PDF
//  import, a real Mac's answer), and the simulator script pinned to the recipe. Confidence 0.85.

import Foundation
@testable import M1K3Screengrab
import Testing

struct ScreengrabHarnessTests {
    @Test func inactiveWithoutTheFlag() {
        let h = ScreengrabHarness(environment: [:])
        #expect(!h.isActive)
        #expect(h.plate == nil)
        let live = URL(fileURLWithPath: "/c/Library/Application Support/M1K3", isDirectory: true)
        #expect(h.dataRoot(live: live) == live)
        // An ordinary launch pushes no screen.
        #expect(h.phoneRoute.isEmpty)
    }

    @Test func activeRootIsASiblingOfTheLiveRoot() {
        let h = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1"])
        #expect(h.isActive)
        let live = URL(fileURLWithPath: "/c/Library/Application Support/M1K3", isDirectory: true)
        let root = h.dataRoot(live: live)
        #expect(root.lastPathComponent == "M1K3-screengrab")
        #expect(root.deletingLastPathComponent().path == live.deletingLastPathComponent().path)
        #expect(root.path != live.path)
    }

    @Test func plateParsesFromTheEnvironment() {
        let h = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "voice-speaking"])
        #expect(h.plate == .voiceSpeaking)
        let unknown = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "nope"])
        #expect(unknown.plate == nil)
        #expect(unknown.isActive)
    }

    @Test func plateFlagsFollowTheCapturePlan() {
        func h(_ p: ScreengrabPlate) -> ScreengrabHarness {
            ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": p.rawValue])
        }
        #expect(h(.voiceListening).entersVoiceMode)
        #expect(h(.voiceSpeaking).entersVoiceMode)
        #expect(!h(.chat).entersVoiceMode)
        #expect(h(.companionGecko).entersVoiceMode, "tiles are shot on the voice-mode avatar surface")
        #expect(h(.voiceSpeaking).submitsHeroQuestion)
        #expect(!h(.voiceListening).submitsHeroQuestion)
        #expect(h(.brainAtHome).showsPairing)
        #expect(!h(.memories).showsPairing)
        #expect(h(.brainAtHome).hidesViewfinder, "the pairing plate never asks the phone's camera")
        #expect(!h(.memories).hidesViewfinder)
        #expect(h(.onboarding).showsOnboarding)
        #expect(h(.documents).showsDocuments && !h(.documents).showsMemories)
        #expect(h(.memories).showsMemories)
        #expect(h(.brainAtHome).opensSettings && h(.brainAtHome).settingsPane == "brainAtHome", "pairing lives in Settings ▸ Brain at Home")
        #expect(h(.privacyLabel).opensSettings && h(.privacyLabel).settingsPane == "privacy")
        #expect(h(.chat).settingsPane == nil)
        #expect(!h(.chat).opensSettings)
        // iOS: the plate's screen is pushed in-app, not tapped to (XCTest's AX
        // handshake times out on a loaded simulator; App Preview footage needs it).
        #expect(h(.documents).phoneRoute == [.settings, .documents])
        #expect(h(.memories).phoneRoute == [.settings, .memories])
        #expect(h(.privacyLabel).phoneRoute == [.settings])
        #expect(h(.chat).phoneRoute.isEmpty)
        #expect(h(.voiceSpeaking).phoneRoute.isEmpty, "voice plates live in the full-screen cover")
        // Pairing is pushed like the other rooms: the capture script never taps, and the
        // September plate (tapped through by the UI test) went stale (2026-10-23).
        #expect(h(.brainAtHome).phoneRoute == [.settings, .pairing])
        #expect(!h(.chat).showsOnboarding)
        #expect(h(.voiceListening).livePartial == DemoPersona.listeningDictation)
        #expect(!DemoPersona.listeningDictation.lowercased().contains("please"), "a polite endpoint submits the turn")
        #expect(h(.voiceSpeaking).livePartial == DemoPersona.heroConversation[0].text)
        #expect(h(.companionFox).livePartial == nil)
    }

    /// Frame 05 ("Ask your PDFs and notes") showed a bare Documents list: no question,
    /// no answer (store QA, 2026-10-22). This plate types a real question in chat, so
    /// the frame shows the answer and the source it came from.
    @Test func askDocumentsPlateTypesAQuestionTheSeededNotesAnswer() {
        let h = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "ask-documents"])
        #expect(h.plate == .askDocuments)
        #expect(h.chatQuestion == DemoPersona.documentQuestion)
        #expect(!h.entersVoiceMode)
        #expect(h.phoneRoute.isEmpty, "the answer is in chat")
        #expect(h.livePartial == nil)
        // Only the plates that show an answer in chat type a question.
        let asking: Set<ScreengrabPlate> = [.askDocuments, .answer, .webAnswer, .askPDF, .homeAnswer]
        for plate in ScreengrabPlate.allCases where !asking.contains(plate) {
            let env = ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": plate.rawValue]
            let other = ScreengrabHarness(environment: env)
            #expect(other.chatQuestion == nil, "\(plate.rawValue)")
        }
        #expect(ScreengrabHarness(environment: [:]).chatQuestion == nil)
        // The question is answerable from ONE seeded document, so the source chip names it.
        let question = DemoPersona.documentQuestion.lowercased()
        #expect(question.contains("roofline"))
        let answering = DemoPersona.documents.filter { $0.text.contains("Keep the original roofline") }
        #expect(answering.map(\.title) == ["Lair — planning notes"])
        #expect(!DemoPersona.documentQuestion.lowercased().contains("please"))
    }

    @Test func launchRecipeOverridesDefaultsThroughTheArgumentDomain() {
        // The recipe the UI tests pass verbatim: env for the harness, `-key value`
        // pairs for NSArgumentDomain (shadows persisted defaults, never writes).
        let recipe = ScreengrabPlate.companionFox.launchRecipe
        #expect(recipe.environment["M1K3_SCREENGRAB"] == "1")
        #expect(recipe.environment["M1K3_SCREENGRAB_PLATE"] == "companion-fox")
        #expect(recipe.arguments.contains(["-voiceMode.companion", "PhosphorFox"]))
        // Lil fronts every plate: the speaking plate is a real turn and Lil carries
        // the persona (Kev, 2026-09-08). The pure arm takes any brain — the runner's
        // M1K3_SCREENGRAB_BRAIN picks `mini` for a simulator, which has no MLX.
        #expect(recipe.arguments.contains(["-selectedBrain", "lil"]))
        #expect(ScreengrabPlate.chat.launchRecipe(brain: "mini").arguments.contains(["-selectedBrain", "mini"]))
        #expect(!ScreengrabPlate.chat.launchRecipe(brain: "mini").arguments.contains(["-selectedBrain", "lil"]))
        // The PhosphorFox tile shows its BAKED white lattice (Kev, 2026-09-12 / 09-15) — shader off.
        #expect(recipe.arguments.contains(["-companion.shadingStyle", "off"]))
        // The other creatures show their own baked colour too (Kev, 2026-09-15: "more colour
        // in the screenshots") — no phosphor skin on any tile.
        for plate in [ScreengrabPlate.companionGecko, .companionInkfish, .companionColobus] {
            #expect(plate.launchRecipe.arguments.contains(["-companion.shadingStyle", "off"]))
        }
        // The voice plates ride the house face → the lattice look too.
        #expect(ScreengrabPlate.voiceSpeaking.launchRecipe.arguments.contains(["-companion.shadingStyle", "off"]))
        // The constellation plate is the memories recipe under another name.
        #expect(ScreengrabPlate.constellation.companionID == nil)
        #expect(ScreengrabPlate.constellation.launchRecipe.environment["M1K3_SCREENGRAB_PLATE"] == "constellation")
        #expect(recipe.arguments.contains(["-hasChosenBrain", "YES"]))
        #expect(recipe.arguments.contains(["-brainServe.enabled", "NO"]))
        #expect(recipe.arguments.contains(["-notchHUD.enabled", "NO"]))
        #expect(recipe.arguments.contains(["-mcpServer.enabled", "NO"]))
        #expect(recipe.arguments.contains(["-memoryAutoCapture", "NO"]))
        #expect(recipe.arguments.contains(["-avatar.seasonalLooks", "NO"]), "a store frame outlives the week it was shot")
        #expect(recipe.arguments.contains(["-readingMode", "serif"]), "store frames show the serif face (Kev, 2026-12-28)")
        #expect(recipe.arguments.contains(["-ApplePersistenceIgnoreState", "YES"]))
        // The avatar is the backdrop on every plate, not the owner's stored choice (the harness
        // reroutes stores, not UserDefaults).
        #expect(recipe.arguments.contains(["-chat.avatarDisplay", "background"]))

        let onboarding = ScreengrabPlate.onboarding.launchRecipe
        #expect(onboarding.arguments.contains(["-hasChosenBrain", "NO"]))

        // Every plate pins the SAME face unless it is a companion tile, so the
        // chat/voice plates match each other across a capture run.
        let chat = ScreengrabPlate.chat.launchRecipe
        #expect(chat.arguments.contains(["-voiceMode.companion", ScreengrabPlate.houseFace]))
    }

    @Test func companionTilesNameTheVendoredCreatures() {
        #expect(ScreengrabPlate.companionFox.companionID == "PhosphorFox")
        #expect(ScreengrabPlate.companionGecko.companionID == "Gecko")
        #expect(ScreengrabPlate.companionInkfish.companionID == "Inkfish")
        #expect(ScreengrabPlate.companionColobus.companionID == "Colobus")
        #expect(ScreengrabPlate.chat.companionID == nil)
    }

    /// The look plate (1.4): a REAL look at a staged still, so the frame shows a photo, the question and
    /// an answer from the brain. The still is a file the capture run names, never a bundled asset, and no
    /// camera is opened (a simulator has none).
    @Test func lookPlateAsksARealQuestionOfAStagedStill() {
        let env = [
            "M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "look", "M1K3_SCREENGRAB_LOOK_FRAME": "/tmp/still.jpg",
        ]
        let h = ScreengrabHarness(environment: env)
        #expect(h.plate == .look)
        #expect(h.lookQuestion == DemoPersona.lookQuestion)
        #expect(h.lookFramePath == "/tmp/still.jpg")
        #expect(!h.entersVoiceMode)
        #expect(h.phoneRoute.isEmpty, "the look is in chat")
        #expect(h.chatQuestion == nil)
        // Only this plate looks, and a path alone stages nothing.
        for plate in ScreengrabPlate.allCases where plate != .look {
            var other = env
            other["M1K3_SCREENGRAB_PLATE"] = plate.rawValue
            let harness = ScreengrabHarness(environment: other)
            #expect(harness.lookQuestion == nil, "\(plate.rawValue)")
            #expect(harness.lookFramePath == nil, "\(plate.rawValue)")
        }
        #expect(ScreengrabHarness(environment: ["M1K3_SCREENGRAB_LOOK_FRAME": "/tmp/still.jpg"]).lookFramePath == nil)
    }

    /// Mac frame 09 ("It proposes. You approve."): the scripts' Approve rows sit at the foot of
    /// Settings ▸ Privacy, which nothing outside the app can scroll (AXScrollToVisible returns 0 on the
    /// SwiftUI Form and moves nothing; wheel events missed too, 2026-11-24). The pane scrolls itself.
    @Test func agentScriptsPlateOpensPrivacyScrolledToTheScripts() {
        let h = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "agent-scripts"])
        #expect(h.plate == .agentScripts)
        #expect(h.opensSettings && h.settingsPane == "privacy")
        #expect(h.settingsAnchor == ScreengrabHarness.scriptsAnchor)
        #expect(h.phoneRoute.isEmpty, "Mac lane only: the phone has no scripts")
        #expect(!h.entersVoiceMode)
        // The rows only render with the hands switched on; the argument shadows the owner's choice read-only.
        #expect(ScreengrabPlate.agentScripts.launchRecipe.arguments.contains(["-scriptToolsEnabled", "YES"]))
        // Only this plate scrolls Settings, and only it switches the hands on.
        for plate in ScreengrabPlate.allCases where plate != .agentScripts {
            let env = ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": plate.rawValue]
            let other = ScreengrabHarness(environment: env)
            #expect(other.settingsAnchor == nil, "\(plate.rawValue)")
            #expect(!plate.launchRecipe.arguments.contains(["-scriptToolsEnabled", "YES"]), "\(plate.rawValue)")
        }
        #expect(ScreengrabHarness(environment: [:]).settingsAnchor == nil)
    }

    /// The Mac plates are a dark set whatever the hour: on Auto appearance a midday capture came
    /// out light beside fourteen night-shot plates, and `-AppleInterfaceStyle Dark` in the argument
    /// domain did not reach the app (2026-11-25). The app pins it from the harness.
    @Test func everyCaptureRunPinsDarkAppearanceAndNothingElseDoes() {
        for plate in ScreengrabPlate.allCases {
            let h = ScreengrabHarness(environment: ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": plate.rawValue])
            #expect(h.pinsDarkAppearance, "\(plate.rawValue)")
        }
        #expect(!ScreengrabHarness(environment: [:]).pinsDarkAppearance, "the owner's appearance is never touched")
        #expect(!ScreengrabHarness(environment: ["M1K3_SCREENGRAB_PLATE": "chat"]).pinsDarkAppearance)
    }

    @Test func everyPlateInTheCapturePlanHasARawValueMatchingItsFilename() {
        // CAPTURE-PLAN.md §1 / §2 — the twelve plate files per target, plus the
        // Mac lane's constellation (2026-09-15).
        let plan = [
            "onboarding", "chat", "voice-listening", "voice-speaking", "documents", "memories",
            "brain-at-home", "companion-fox", "companion-gecko", "companion-inkfish",
            "companion-colobus", "privacy-label", "constellation", "ask-documents", "look", "agent-scripts",
            "answer", "web-answer", "voice-answer", "ask-pdf", "home-answer",
        ]
        #expect(ScreengrabPlate.allCases.map(\.rawValue) == plan)
    }

    private func harness(_ plate: ScreengrabPlate, _ extra: [String: String] = [:]) -> ScreengrabHarness {
        let base = ["M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": plate.rawValue]
        return ScreengrabHarness(environment: base.merging(extra) { $1 })
    }

    /// The 2.0 store set (2026-12-28): every frame shows a real answer, so each plate is a real turn.
    /// The seeded hero exchange is scripted text and backs none of them.
    @Test func theAnswerPlatesTypeOrSpeakARealQuestion() {
        #expect(harness(.answer).chatQuestion == DemoPersona.offlineQuestion)
        #expect(harness(.webAnswer).chatQuestion == DemoPersona.webQuestion)
        #expect(harness(.askPDF).chatQuestion == DemoPersona.pdfQuestion)
        #expect(harness(.homeAnswer).chatQuestion == DemoPersona.homeQuestion)
        let voice = harness(.voiceAnswer)
        #expect(voice.entersVoiceMode && voice.submitsHeroQuestion)
        #expect(voice.livePartial == DemoPersona.spokenQuestion)
        #expect(voice.chatQuestion == nil, "a spoken turn is not also typed")
        for question in DemoPersona.storeQuestions {
            #expect(!question.lowercased().contains("please"), "\(question)")
        }
    }

    /// A new owner's library is empty, and so is an answer plate's: the persona's notes turned up as the
    /// source of answers that had nothing to do with them.
    @Test func theAnswerPlatesStartWithNothingKept() {
        let empty: Set<ScreengrabPlate> = [.answer, .webAnswer, .voiceAnswer, .askPDF, .homeAnswer]
        for plate in ScreengrabPlate.allCases {
            #expect(harness(plate).seedsPersona == !empty.contains(plate), "\(plate.rawValue)")
        }
    }

    /// Auditioning a question needs no rebuild: the run names it. Plates that ask nothing still ask nothing.
    @Test func aRunCanAuditionAnotherQuestion() {
        let env = ["M1K3_SCREENGRAB_QUESTION": "how do I poach an egg?"]
        #expect(harness(.answer, env).chatQuestion == "how do I poach an egg?")
        #expect(harness(.voiceAnswer, env).livePartial == "how do I poach an egg?")
        #expect(harness(.voiceAnswer, env).chatQuestion == nil)
        #expect(harness(.memories, env).chatQuestion == nil)
        #expect(harness(.voiceListening, env).livePartial == DemoPersona.listeningDictation)
        #expect(harness(.answer, ["M1K3_SCREENGRAB_QUESTION": ""]).chatQuestion == DemoPersona.offlineQuestion)
        #expect(ScreengrabHarness(environment: env).chatQuestion == nil)
    }

    /// "Ask your PDFs" is shown by a PDF going through the real importer, never by seeded text.
    @Test func onlyThePDFPlateImportsTheRunsFile() {
        let env = ["M1K3_SCREENGRAB_DOCUMENT": "/c/tmp/Lease.pdf"]
        #expect(harness(.askPDF, env).documentPath == "/c/tmp/Lease.pdf")
        for plate in ScreengrabPlate.allCases where plate != .askPDF {
            #expect(harness(plate, env).documentPath == nil, "\(plate.rawValue)")
        }
        #expect(ScreengrabHarness(environment: env).documentPath == nil)
    }

    /// The borrowed-brain plate is a real answer from a real Mac. Both apps are handed one throwaway
    /// pairing link by the run; nothing outside a capture run, and no other plate, ever reads it.
    @Test func onlyTheHomePlateTakesTheRunsPairingLink() {
        let env = ["M1K3_SCREENGRAB_LINK": "m1k3-pair://v1?psk=x"]
        #expect(harness(.homeAnswer, env).pairingLink == "m1k3-pair://v1?psk=x")
        for plate in ScreengrabPlate.allCases where plate != .homeAnswer {
            #expect(harness(plate, env).pairingLink == nil, "\(plate.rawValue)")
        }
        #expect(ScreengrabHarness(environment: env).pairingLink == nil)
        #expect(harness(.homeAnswer, ["M1K3_SCREENGRAB_LINK": ""]).pairingLink == nil)
    }

    /// capture-sim.sh and capture-phone.sh launch the app themselves, so they carry the recipe by hand. A recipe change that is not
    /// copied there would put the owner's defaults, or the wrong face, in a store frame.
    @Test(arguments: ["capture-sim.sh", "capture-phone.sh"])
    func theCaptureScriptsCarryTheWholeRecipe(_ name: String) throws {
        let script = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().appendingPathComponent("tools/screengrab/\(name)")
        let text = try String(contentsOf: script, encoding: .utf8)
        for pair in ScreengrabPlate.answer.launchRecipe(brain: "mini").arguments {
            #expect(text.contains(pair[0] + " "), "\(pair[0]) is missing from \(name)")
        }
    }

    /// With a brain already chosen the app opens the chat, and the picker's shot still reports success.
    @Test func theSimulatorScriptShowsTheBrainPicker() throws {
        let script = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().appendingPathComponent("tools/screengrab/capture-sim.sh")
        let text = try String(contentsOf: script, encoding: .utf8)
        #expect(ScreengrabPlate.onboarding.launchRecipe(brain: "mini").arguments.contains(["-hasChosenBrain", "NO"]))
        #expect(text.contains("chosen=YES; [[ $plate == onboarding ]] && chosen=NO"))
        #expect(text.contains("-hasChosenBrain $chosen "))
    }
}

/// A capture run starts from a fresh sibling root (2026-09-23): a shell can no
/// longer clear the app's container, so the stale seed marker from an old run
/// kept the #383 backstory out and the constellation plate showed five motes.
/// The app clears its OWN root, once per run token.
struct ScreengrabFreshRootTests {
    private func sandbox() throws -> (live: URL, sibling: URL) {
        let base = FileManager.default.temporaryDirectory
            .appendingPathComponent("screengrab-fresh-\(UUID().uuidString)", isDirectory: true)
        let live = base.appendingPathComponent("M1K3", isDirectory: true)
        try FileManager.default.createDirectory(at: live, withIntermediateDirectories: true)
        try Data("mine".utf8).write(to: live.appendingPathComponent("knowledge.sqlite"))
        let sibling = base.appendingPathComponent(ScreengrabHarness.dataRootName, isDirectory: true)
        try FileManager.default.createDirectory(at: sibling, withIntermediateDirectories: true)
        try Data("stale".utf8).write(to: sibling.appendingPathComponent("seed.marker"))
        return (live, sibling)
    }

    private func harness(run: String?) -> ScreengrabHarness {
        var environment = [ScreengrabHarness.activeKey: "1", ScreengrabHarness.plateKey: "chat"]
        environment[ScreengrabHarness.runKey] = run
        return ScreengrabHarness(environment: environment)
    }

    @Test("a new run token clears the sibling root and stamps it")
    func newRunClears() throws {
        let (live, sibling) = try sandbox()
        let cleared = try harness(run: "run-1").prepareRoot(live: live)
        #expect(cleared)
        #expect(!FileManager.default.fileExists(atPath: sibling.appendingPathComponent("seed.marker").path))
        let stamp = try String(contentsOf: sibling.appendingPathComponent(ScreengrabHarness.runStampName), encoding: .utf8)
        #expect(stamp == "run-1")
    }

    @Test("the same run token keeps the root: later plates reuse the seed")
    func sameRunKeeps() throws {
        let (live, sibling) = try sandbox()
        _ = try harness(run: "run-1").prepareRoot(live: live)
        try Data("seeded".utf8).write(to: sibling.appendingPathComponent("seed.marker"))
        let cleared = try harness(run: "run-1").prepareRoot(live: live)
        #expect(!cleared)
        #expect(FileManager.default.fileExists(atPath: sibling.appendingPathComponent("seed.marker").path))
    }

    @Test("no run token, or an inactive harness, touches nothing — and the live root never")
    func noTokenNoop() throws {
        let (live, sibling) = try sandbox()
        #expect(try harness(run: nil).prepareRoot(live: live) == false)
        #expect(try harness(run: "").prepareRoot(live: live) == false)
        let inactive = ScreengrabHarness(environment: [ScreengrabHarness.runKey: "run-9"])
        #expect(try inactive.prepareRoot(live: live) == false)
        #expect(FileManager.default.fileExists(atPath: sibling.appendingPathComponent("seed.marker").path))
        #expect(FileManager.default.fileExists(atPath: live.appendingPathComponent("knowledge.sqlite").path))
    }
}

/// The privacy plates show the SHIPPED privacy defaults, never the owner's own
/// switches: the harness reroutes stores, not UserDefaults, and the 2026-09-23
/// run caught Private Cloud Compute ON in the Privacy plate (the owner's choice).
struct ScreengrabPrivacyDefaultsTests {
    @Test("every plate pins Private Cloud Compute consent off and web search at its default")
    func pinsShippedPrivacyDefaults() {
        for plate in ScreengrabPlate.allCases {
            let arguments = plate.launchRecipe.arguments
            #expect(arguments.contains(["-chatEgressAllowed", "NO"]), "\(plate.rawValue)")
            #expect(arguments.contains(["-webSearchEnabled", "YES"]), "\(plate.rawValue)")
        }
    }

    /// Frame 09 shows Settings ▸ Privacy whole (no crop since 2026-11-25), so the Context and Spotlight
    /// switches above the scripts are in the frame: they show the shipped OFF, not the owner's Battery/Calendar.
    @Test("every plate pins the Context senses and Spotlight off, as shipped")
    func pinsContextAndSpotlightOff() {
        let keys = [
            "contextTools.battery", "contextTools.calendar", "contextTools.location",
            "contextTools.locationPrecise", "spotlight.indexingEnabled",
        ]
        for plate in ScreengrabPlate.allCases {
            for key in keys {
                #expect(plate.launchRecipe.arguments.contains(["-\(key)", "NO"]), "\(plate.rawValue) \(key)")
            }
        }
    }
}

/// The first Mac ask-documents plate (2026-11-25) carried two of the owner's own states: the per-turn
/// generation stats (a testing aid, shipped OFF) under the answer, and the "Introduce yourself" card (an
/// earned first-run offer) over the composer. Neither is what a new owner sees on that screen.
struct ScreengrabOwnerStateTests {
    @Test("every plate hides the generation stats, the introduction offer and chat auto-speak")
    func pinsTestingAidsAndNudgesOff() {
        for plate in ScreengrabPlate.allCases {
            let arguments = plate.launchRecipe.arguments
            #expect(arguments.contains(["-showGenerationStats", "NO"]), "\(plate.rawValue)")
            #expect(arguments.contains(["-introduction.dismissed", "YES"]), "\(plate.rawValue)")
            // Chat auto-speak (shipped OFF) captioned the answer over the composer in run two.
            #expect(arguments.contains(["-chat.autoSpeak", "NO"]), "\(plate.rawValue)")
        }
    }
}

/// The Mac window the plates are shot in: the app's own first-launch size (1280×800 pt, `defaultSize` in
/// M1K3App), not the 1440×900 it was. Shown whole on the frames' laptop, the UI reads about 12% larger,
/// and it is the window a new owner actually sees (Kev, 2026-11-25: "don't look like a real device").
struct ScreengrabMacWindowTests {
    @Test("the capture window is the first-launch 1280×800, 16:10, with the 52 pt toolbar strip on top")
    func captureWindowIsTheFirstLaunchSize() {
        #expect(ScreengrabHarness.macWindowWidth == 1280)
        #expect(ScreengrabHarness.macWindowHeight == 800)
        #expect(ScreengrabHarness.macContentHeight == 748)
        #expect(ScreengrabHarness.macWindowWidth * 10 == ScreengrabHarness.macWindowHeight * 16)
        // The answer plates use a smaller window of the same shape, so the words read at store size.
        let answers: Set<ScreengrabPlate> = [.webAnswer, .voiceAnswer, .askDocuments]
        for plate in ScreengrabPlate.allCases {
            let window = ScreengrabHarness(environment: [
                "M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": plate.rawValue,
            ]).macWindow
            #expect(window.width == (answers.contains(plate) ? 1024 : 1280), "\(plate.rawValue)")
            #expect(window.width * 10 == (window.contentHeight + 52) * 16, "\(plate.rawValue)")
        }
    }
}
