//
//  LilSafetyNetScanTests.swift
//  M1K3AvatarTests
//
//  Source-scan tripwires (the SnagNoteScanTests idiom) for the shell glue no unit test can reach: where the
//  phone checks memory before Lil loads, where it reads the last session, and what it says. The rules themselves
//  are pinned in MobileLilSafetyTests and LocalBrainCrashBreakerTests.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.6 (coarse tripwires over text). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 (review fold) — the pins fail with their fix removed. Confidence 0.65.
//

import Foundation
import Testing

struct LilSafetyNetScanTests {
    private static var root: URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    }

    private static func code(_ relative: String) throws -> String {
        let src = try String(contentsOf: root.appendingPathComponent(relative), encoding: .utf8)
        #expect(!src.isEmpty, "scan read an empty file — \(relative) moved")
        return src.split(separator: "\n", omittingEmptySubsequences: false)
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
    }

    /// The body of `func <name>`, up to the next `func `.
    private static func body(of name: String, in source: String) throws -> Substring {
        let start = try #require(source.range(of: "func \(name)"), "\(name) moved")
        let rest = source[start.upperBound...]
        return rest[..<(rest.range(of: "\n    func ")?.lowerBound ?? rest.endIndex)]
    }

    @Test("memory is checked before the weights load, and the app is looked at again after it")
    func gateSitsBeforeTheLoad() throws {
        let core = try Self.code("M1K3iOSApp/AppCore.swift")
        let gate = try #require(core.range(of: "await lilMayLoad("))
        let load = try #require(core.range(of: "try await loads.load(mlx)"))
        #expect(gate.lowerBound < load.lowerBound)
        #expect(core[gate.upperBound ..< load.lowerBound].contains("ContinuedDownload.loadsNow("))
        let download = try #require(core.range(of: "try await downloadWeights("))
        let precheck = try #require(core.range(of: "lilIsRefusedBeforeDownload()"))
        #expect(precheck.lowerBound < download.lowerBound, "nobody downloads 3 GB to be refused")
    }

    @Test("the gate runs the pinned order, drops the outgoing weights and reuses a load in flight")
    func gateWiring() throws {
        let safety = try Self.code("M1K3iOSApp/AppCore+LilSafety.swift")
        let gate = try Self.body(of: "lilMayLoad", in: safety)
        #expect(gate.contains("LilPreflight.run("))
        #expect(gate.contains("releaseModel()"), "retire() alone keeps the cached weights")
        #expect(gate.contains("loads.isLoadedOrLoading(mlx)") || safety.contains("loads.isLoadedOrLoading(mlx)"))
        let core = try Self.code("M1K3iOSApp/AppCore.swift")
        #expect(core.contains("let carried = loads.inFlight.flatMap { $0.modelIdentifier == modelID ? $0 : nil }"),
                "another model's load is never held: its weights would outlive it")
    }

    @Test("the launch uses the plan's brain, read before any restore, with this build's stamp on both sides")
    func breakerSitsBeforeTheRestore() throws {
        let app = try Self.code("M1K3iOSApp/M1K3iOSHarnessApp.swift")
        let read = try #require(app.range(of: "sessionGuard.unclosedSession()"))
        let mark = try #require(app.range(of: "markSessionActive() }"))
        #expect(read.lowerBound < mark.lowerBound)
        #expect(app.contains("AppCore(lastSession:"))
        #expect(app.contains("stamp: AppCore.buildStamp"))
        let core = try Self.code("M1K3iOSApp/AppCore.swift")
        let trip = try #require(core.range(of: "LocalBrainCrashBreaker.trips("))
        #expect(core[trip.upperBound...].prefix(120).contains("stamp: Self.buildStamp"))
        let restore = try #require(core.range(of: "BrainRestoreConsent.resolve("))
        #expect(trip.lowerBound < restore.lowerBound)
        #expect(core.contains("let persisted = lilPlan.brain"))
        #expect(core.contains("closedWithLilAtWork: lilClosedTheApp"))
        #expect(core.contains("lilOnDisk: Self.weightsResolution(for: .lil"))
    }

    @Test("Try Lil again leaves Private Cloud as the person set it")
    func retryKeepsPrivateCloud() throws {
        let safety = try Self.code("M1K3iOSApp/AppCore+LilSafety.swift")
        #expect(try !Self.body(of: "retryLil", in: safety).contains("pickPrivateCloud"))
    }

    @Test("on an 8 GB device the M1K3 voice restores after Lil settles, and only in front")
    func voiceWaitsForLil() throws {
        let core = try Self.code("M1K3iOSApp/AppCore.swift")
        #expect(core.contains("restoreM1K3VoiceWhenBrainSettles()"))
        let safety = try Self.code("M1K3iOSApp/AppCore+LilSafety.swift")
        let restore = try Self.body(of: "restoreM1K3VoiceWhenBrainSettles", in: safety)
        #expect(restore.contains("BrainSwitcher.launchVoiceRestoreMayStart("))
        #expect(restore.contains("Self.appIsActive"))
        #expect(restore.contains("selectedVoiceTier == .m1k3Voice"), "a Built-in pick made meanwhile stands")
    }

    @Test("a swipe that terminates without a background trip still closes the session")
    func willTerminateCloses() throws {
        let app = try Self.code("M1K3iOSApp/M1K3iOSHarnessApp.swift")
        #expect(app.contains("UIApplication.willTerminateNotification"))
    }

    @Test("the note carries the brain this device is running, and the card offers Lil again")
    func noteAndCard() throws {
        let snag = try Self.code("M1K3iOSApp/AppCore+Snag.swift")
        #expect(snag.contains("localBrain: localBrainUse"))
        let host = try Self.code("M1K3iOSApp/SnagNoteHost.swift")
        #expect(host.contains("core.lilHold"))
        #expect(host.contains("core.retryLil()"))
    }
}
