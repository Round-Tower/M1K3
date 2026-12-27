//
//  IOSNoticeClearingScanTests.swift
//  M1K3AvatarTests
//
//  Taking a notification back is a synchronous call to the system's notification service, and the phone does it
//  every time the app comes to the front. On the main thread it froze the launch for as long as the service took to
//  answer: past 10 s in a new Simulator (2026-12-26). No unit test can reach the shell, so this scan holds the
//  rule: one helper takes notices back, off the main thread, and nothing else calls the system directly.
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.7 (a tripwire over text; the freeze itself was sampled in the
//  Simulator). Prior: none (new file).
//

import Foundation
import Testing

struct IOSNoticeClearingScanTests {
    private static let shell = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("M1K3iOSApp")

    private static func code(_ name: String) throws -> String {
        try String(contentsOf: shell.appendingPathComponent(name), encoding: .utf8)
            .split(separator: "\n", omittingEmptySubsequences: false)
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
    }

    private static let calls = ["removeDeliveredNotifications", "removePendingNotificationRequests"]

    @Test("only the helper takes notices back, and it does so off the main thread")
    func clearingIsOffTheMainThread() throws {
        let walker = try #require(FileManager.default.enumerator(atPath: Self.shell.path))
        let files = walker.compactMap { $0 as? String }.filter { $0.hasSuffix(".swift") }
        #expect(files.count > 20, "the shell moved")
        for file in files where file != "NoticeClearing.swift" {
            let source = try Self.code(file)
            for call in Self.calls {
                #expect(!source.contains(call), "\(file) calls \(call) itself: use NoticeClearing.clear")
            }
        }
        let helper = try Self.code("NoticeClearing.swift")
        let detached = try #require(helper.range(of: "Task.detached"))
        for call in Self.calls {
            let made = try #require(helper.range(of: call))
            #expect(made.lowerBound > detached.lowerBound, "\(call) runs before the hop off the main thread")
        }
    }
}
