//
//  CompanionLoadScanTests.swift
//  M1K3AvatarTests
//
//  Kev's iPhone round, 2026-10-30: fast switching in Settings left a creature stuck looping one
//  animation, and picking the Phosphor Fox often didn't reach the chat screen. CompanionAvatarView
//  lives in the app shell, out of `swift test`'s reach, so these are coarse tripwires over its
//  load path. What they cannot prove (whether the swap lands on a device) is a device check.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-30, Confidence 0.7 (string tripwires; the behaviour is
//  verify-by-launch). Prior: none (new file).
//

import Foundation
import Testing

struct CompanionLoadScanTests {
    private static func source() throws -> String {
        // …/macos/Tests/M1K3AvatarTests/<this file>
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let src = try String(
            contentsOf: root.appendingPathComponent("M1K3App/CompanionAvatarView.swift"), encoding: .utf8
        )
        #expect(!src.isEmpty, "scan read an empty file: CompanionAvatarView moved")
        return src
    }

    @Test("only a complete clip harvest reaches the process-wide cache")
    func cachesOnlyCompleteHarvest() throws {
        let src = try Self.source()
        #expect(!src.contains("if !harvested.isEmpty { CompanionClipCache"))
        #expect(src.contains("CompanionAssets.isComplete(harvested.keys, for: companion)"))
    }

    @Test("the harvest reads the load's target, not the view's current companion")
    func harvestTakesItsTarget() throws {
        #expect(try Self.source().contains("harvestClips(idleHost: host, for: companion)"))
    }

    @Test("a cancelled load gives its claim back, only while the claim is still its own")
    func cancelledLoadReleasesClaim() throws {
        let src = try Self.source()
        // A cancelled load can resume before its successor bumps the token, with the claim already
        // on the new target: releasing it unguarded re-triggers a switch (bot pass on #754).
        let release = "scene.loadedCompanionID = scene.displayedCompanion?.id"
        #expect(src.components(separatedBy: release).count == 3, "both release sites")
        #expect(src.components(separatedBy: "scene.loadedCompanionID == companion.id").count == 3)
    }

    /// Off to Tube swaps M1K3's own surface for a RealityView under one scene (review, 2026-12-29). The old surface's
    /// creature and camera must not reach the new one: RealityKit traps on a post-process set before anything has loaded.
    @Test("a new surface starts over, and hears no update until it is the one that was built")
    func aSwapOfSurfaceStartsOver() throws {
        let src = try Self.source()
        let build = try #require(src.components(separatedBy: "private func build(ownPace: Bool").dropFirst().first)
        let reset = try #require(build.range(of: "scene.startOver(ownPace: ownPace)"))
        let first = try #require(build.range(of: "let frame = Entity()"))
        #expect(reset.lowerBound < first.lowerBound)
        #expect(src.contains("guard scene.scaffoldBuilt, scene.ownPace == ownPace else { return }"))
        #expect(src.contains("if scene.scaffoldBuilt, scene.ownPace == false, scene.built, scene.mounted { runTube"))
        let over = try #require(src.components(separatedBy: "func startOver(ownPace: Bool) {").dropFirst().first?.prefix(900))
        for held in ["built = false", "host = nil", "camera = nil", "cameraDistance = nil", "spinSubscription = nil", "halo = nil"] {
            #expect(over.contains(held), "\(held) survives the swap")
        }
    }

    @Test("iPhone: the keyboard goes down BEFORE the push: after it, this screen loses its keyboard avoidance")
    func chatDropsKeyboardBeforeLeaving() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let chat = try String(contentsOf: root.appendingPathComponent("M1K3iOSApp/ChatScreen.swift"), encoding: .utf8)
        let dropped = try #require(chat.range(of: "inputFocused = false\n                        showSettings = true"))
        #expect(!dropped.isEmpty)
        #expect(chat.contains("inputFocused = false\n                        core.enterVoiceMode()"))
        // A NavigationLink pushes with no hook before the transition: that's how the bug got in.
        #expect(!chat.contains("NavigationLink {\n                        SettingsScreen()"))
    }

    @Test("a companion change doesn't wait on a RealityView update: the covered chat hero follows it")
    func changeIsObserved() throws {
        let src = try Self.source()
        #expect(src.contains(".onChange(of: companion.id)"))
        let appear = try #require(src.range(of: ".onAppear {"))
        let disappear = try #require(src.range(of: ".onDisappear {"))
        #expect(src[appear.upperBound ..< disappear.lowerBound].contains("claimSwitch()"))
    }

    @Test("iPhone: Settings' preview never builds a 3D view while it's open; a pick shows one or the other")
    func previewKeepsItsViews() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let picker = try String(
            contentsOf: root.appendingPathComponent("M1K3iOSApp/CompanionPickerSection.swift"), encoding: .utf8
        )
        // A 3D view built into Settings' list row after the first one drew black, fresh identity
        // or not, pixel face or creature (Kev's phone, 11-02). Both faces now live from the start.
        #expect(picker.contains("AvatarView(controller: core.avatar, paused: !pixelShown)"))
        #expect(picker.contains(".opacity(creatureChosen ? 1 : 0)"))
        #expect(!picker.contains("if !noneChosen {\n                preview"), "None keeps the row and its views")
        #expect(!picker.contains("AvatarSurface(controller: core.avatar)"))
    }

    @Test("iPhone: the chat builds no 3D face while Settings covers it")
    func chatFaceOnlyOnScreen() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let chat = try String(contentsOf: root.appendingPathComponent("M1K3iOSApp/ChatScreen.swift"), encoding: .utf8)
        // A face built under Settings (a creature after Pixel face or None) never got a drawable:
        // 60 failed frames a second while covered, black when the chat came back (Kev's phone, 11-02).
        #expect(chat.contains("backdropActive && core.voiceLoop == nil && chatOnScreen"))
        // The boxed face is the hero's only content since the wordmark moved under the avatar (2026-12-02).
        #expect(chat.contains("if !chatting, !avatarHidden, !backdropActive, chatOnScreen {"))
        #expect(chat.contains(".onDisappear { chatOnScreen = false }"))
    }

    @Test("a load into a hidden view never arms the fidget timer: no animating ghosts")
    func hiddenLoadStaysParked() throws {
        let src = try Self.source()
        // A view the pixel face replaced while it was hidden kept playing clips for the life of
        // the process (two ghosts on Kev's phone, 11-02).
        #expect(src.contains("presenceChanged(scene.mounted ? (paused ? .paused : .animating) : .unmounted"))
        #expect(src.contains("scene.mounted = true"))
        #expect(src.contains("scene.mounted = false"))
    }
}
