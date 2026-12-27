//
//  MemoryVisibleWiringScanTests.swift
//  M1K3AvatarTests
//
//  Source tripwires ensuring memory pocketing beats and visible visitor halos
//  (#721) stay wired on both Mac and iOS shells without leaking visitor text.
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.85, Prior: Unknown
//

import Foundation
import Testing

struct MemoryVisibleWiringScanTests {
    private static func code(_ relative: String) throws -> String {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        return try String(contentsOf: root.appendingPathComponent(relative), encoding: .utf8)
    }

    @Test("Mac and iOS shells wire distillation, photo memory, and save earcons through AvatarController")
    func memoryPocketHooksWired() throws {
        let macEnv = try Self.code("M1K3App/AppEnvironment.swift")
        #expect(macEnv.contains("onWriteTitles:"))
        #expect(macEnv.contains("noteOwnMemoryPocketed"))
        #expect(macEnv.contains("avatar.onPocket ="))
        #expect(macEnv.contains("photoMemory.onRemember ="))

        let macIntel = try Self.code("M1K3App/AppEnvironment+Intelligence.swift")
        #expect(macIntel.contains("noteMemoryPocketed(provenance: provenance, title: title)"))
        #expect(!macIntel.contains("hasPrefix(\"mcp:\")"))

        let iosCore = try Self.code("M1K3iOSApp/AppCore.swift")
        #expect(iosCore.contains("onWriteTitles:"))
        #expect(iosCore.contains("noteOwnMemoryPocketed"))
        #expect(iosCore.contains("avatar.onPocket ="))
        #expect(iosCore.contains("photoMemory.onRemember ="))
    }

    @Test("MCPHostController and BrainServeController drive live visitor presence alongside shared surfaces")
    func visitorPresenceAndSurfacesWired() throws {
        let mcpHost = try Self.code("M1K3App/MCPHostController.swift")
        #expect(mcpHost.contains("onVisitStart:"))
        #expect(mcpHost.contains("onVisitEnd:"))
        #expect(mcpHost.contains("VisitorSwarm.seed"))

        let brainServe = try Self.code("M1K3App/BrainServeController.swift")
        #expect(brainServe.contains("beginVisit("))
        #expect(brainServe.contains("endVisit("))

        let macSurface = try Self.code("M1K3App/AvatarSurface.swift")
        let iosSurface = try Self.code("M1K3iOSApp/AvatarSurface.swift")
        #expect(macSurface.contains("AvatarPresenceOverlay("))
        #expect(iosSurface.contains("AvatarPresenceOverlay("))

        let pixelFace = try Self.code("M1K3App/AvatarView.swift")
        #expect(pixelFace.contains("controller.pocketBeat != nil"))
        #expect(pixelFace.contains("pocketing: pocketing"))

        let companionView = try Self.code("M1K3App/CompanionAvatarView.swift")
        #expect(companionView.contains("choreographer?.pocket("))
    }
}
