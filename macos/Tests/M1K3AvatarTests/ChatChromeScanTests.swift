//
//  ChatChromeScanTests.swift
//  M1K3AvatarTests
//
//  Source-scan pins on the 1.1 chat chrome (Kev, 2026-10-11, TestFlight): no thinking rain
//  behind the avatar, no avatar panel, the Review toggle at the toolbar's right edge. The
//  views have no pure seam, so these read the shell files from disk (VoiceModeFloorTests
//  idiom) and match on strings, not line numbers.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-11, Confidence 0.6 (coarse tripwires; the look is
//  verify-by-launch). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — the window's body reads nothing that ticks. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — nor the words being typed. Confidence 0.85.
//

import Foundation
import Testing

struct ChatChromeScanTests {
    /// Source with comment lines stripped, so headers may explain what was removed.
    private static func code(_ relative: String) throws -> String {
        // …/macos/Tests/M1K3AvatarTests/<this file>
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let src = try String(contentsOf: root.appendingPathComponent(relative), encoding: .utf8)
        #expect(!src.isEmpty, "scan read an empty file — \(relative) moved")
        return src.split(separator: "\n", omittingEmptySubsequences: false)
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
    }

    @Test("no shell view mounts the thinking rain",
          arguments: ["M1K3App/VoiceModeView.swift", "M1K3App/AvatarChatBackground.swift", "M1K3App/ContentView.swift"])
    func noThinkingRain(_ path: String) throws {
        let code = try Self.code(path)
        #expect(!code.contains("InferencePhosphorView("), "\(path) mounts the thinking rain again")
        #expect(!code.contains("showsInferenceRain"), "\(path) still has the rain flag")
    }

    @Test("the avatar panel is gone")
    func noAvatarPanel() throws {
        let code = try Self.code("M1K3App/ContentView.swift")
        #expect(code.contains("struct ContentView"), "scan is not reading ContentView")
        #expect(!code.contains("avatarPanel"), "the avatar panel is back")
        #expect(!code.contains("== .panel"), "a panel avatar mode is back")
    }

    @Test("the Review toggle is the last toolbar item, after the chat items and a fixed spacer")
    func reviewToggleIsRightmost() throws {
        let code = try Self.code("M1K3App/ContentView.swift")
        let group = try #require(code.range(of: "chatToolbarItems\n"), "the chat items group moved")
        let spacer = try #require(code.range(of: "ToolbarSpacer(.fixed"), "no fixed spacer before Review")
        let review = try #require(code.range(of: "reviewPanelToolbarItem"), "no Review toolbar item")
        #expect(group.lowerBound < spacer.lowerBound, "the spacer is not after the chat items")
        #expect(spacer.lowerBound < review.lowerBound, "Review is not after the spacer")
    }

    @Test("the avatar switch and Record call sit in one menu; a live recording keeps its Stop in the toolbar")
    func toolbarIsShort() throws {
        let code = try Self.code("M1K3App/ContentView.swift")
        let items = try #require(code.components(separatedBy: "private var chatToolbarItems: some View {").dropFirst().first)
        let menu = try #require(items.range(of: "Menu {"), "no More menu")
        let stop = try #require(items.range(of: "Stop recording"), "a live recording lost its Stop")
        #expect(stop.lowerBound < menu.lowerBound, "Stop recording is buried in the menu")
        for moved in ["Record call", "avatarDisplay.toggled"] {
            let at = try #require(items.range(of: moved), "\(moved) is gone")
            #expect(at.lowerBound > menu.lowerBound, "\(moved) is back in the toolbar")
        }
    }

    /// Kev's Mac, 2026-12-27: `ContentView`'s body read the messages and the spoken word, so the toolbar was rebuilt about
    /// 20 times a second while an answer streamed: half of a main thread with no idle time left.
    @Test("nothing that ticks is read by the window's own body: streamed text and the spoken word have views of their own")
    func theWindowReadsNothingThatTicks() throws {
        let code = try Self.code("M1K3App/ContentView.swift")
        let window = try #require(code.components(separatedBy: "private struct ChatTranscript: View {").first)
        #expect(window.count < code.count, "the transcript is no longer a view of its own")
        // The one read left is in `send()`, an action.
        let reads = window.components(separatedBy: "env.chat.messages").count - 1
        #expect(reads == 1 && window.contains("ChatSession.onDeviceMessageIDs(env.chat.messages)"))
        #expect(!window.contains("env.speechHighlight"), "the spoken word is back in the window's body")
        #expect(window.contains("env.chat.hasMessages"))
        // The sidebar sits beside every answer, and its list comes off the disk.
        let sidebar = try Self.code("M1K3App/SidebarView.swift")
        #expect(!sidebar.contains("env.chat.messages") && sidebar.contains("env.chat.hasMessages"))
    }

    @Test("the iPhone's screen gives its transcript a body of its own, and asks hasMessages everywhere else")
    func thePhoneScreenToo() throws {
        let code = try Self.code("M1K3iOSApp/ChatScreen.swift")
        #expect(code.contains("OwnBody { transcript }"))
        #expect(!code.contains("core.chat.messages.isEmpty"))
        #expect(code.contains("scrollToLatest(proxy, animated: false)"))
    }

    /// `code` with every block that opens with `opener` taken out, to its closing brace.
    private static func without(_ opener: String, in code: String) -> String {
        var rest = code[...], kept = ""
        while let start = rest.range(of: opener), let brace = rest[start.upperBound...].firstIndex(of: "{") {
            kept += rest[..<start.lowerBound]
            var depth = 0, at = brace
            repeat {
                if rest[at] == "{" { depth += 1 } else if rest[at] == "}" { depth -= 1 }
                at = rest.index(after: at)
            } while depth > 0 && at < rest.endIndex
            rest = rest[at...]
        }
        return kept + rest
    }

    /// What a screen's own body can read: its code less every `OwnBody { … }` and the actions a tap or Return starts.
    private static func bodyCode(_ path: String) throws -> String {
        let actions = ["private func send()", "private func sendToPrivateCloud(", "private func receiveSharedFiles()"]
        return try (["OwnBody"] + actions).reduce(code(path)) { without($1, in: $0) }
    }

    /// Kev's Mac, 2026-12-28: "I do notice some jank when typing". The words were the window's own state, so every key
    /// press rebuilt the toolbar and its menus, 76% of a main thread that was 77% busy.
    @Test("typing wakes the message box, not the window: only an OwnBody or an action reads the words",
          arguments: ["M1K3App/ContentView.swift", "M1K3iOSApp/ChatScreen.swift"])
    func typingDoesNotWakeTheWindow(_ path: String) throws {
        let code = try Self.code(path)
        #expect(code.contains("@State private var composer = ComposerDraft()"))
        #expect(!code.contains("@State private var draft = "), "the typed words are the screen's own state again")
        #expect(code.contains("$composer.text"))
        let body = try Self.bodyCode(path)
        #expect(!body.contains("$composer"), "the message box is back in the screen's own body")
        #expect(body.contains("struct "), "the scan ate the file")
        let reads = body.components(separatedBy: "\n").filter { $0.contains("composer.text") && !$0.contains("composer.text = ") }
        #expect(reads.isEmpty, "read by a body: \(reads)")
    }

    @Test("the Mac's toolbar sits out the first letter too: the window never asks whether there are words")
    func theMacWindowAsksNothing() throws {
        let body = try Self.without("private var canSend: Bool", in: Self.bodyCode("M1K3App/ContentView.swift"))
        #expect(body.contains("private var chatToolbarItems"), "the scan lost the toolbar")
        for ask in ["composer.isEmpty", "composer.hasWords", "canSend"] {
            #expect(!body.contains(ask), "\(ask) is read by the window")
        }
    }

    @Test("following a streaming answer never animates: an ease restarted at every flush never finishes")
    func followIsNotAnimated() throws {
        let code = try Self.code("M1K3App/ContentView.swift")
        let follow = try #require(code.components(separatedBy: "private func followLatest(").dropFirst().first)
        #expect(!follow.prefix(320).contains("withAnimation"))
    }

    @Test("auto-speak is a Settings switch; the message box shows it only while it is on, as the way to stop it")
    func autoSpeakLeavesTheMessageBox() throws {
        #expect(try Self.code("M1K3App/ContentView.swift").contains("if autoSpeakEnabled {\n                    Button {"))
        #expect(try Self.code("M1K3App/Settings/M1K3SettingsPane.swift").contains("Toggle(\"Auto-speak answers\""))
    }
}
