//
//  UserScriptRunnerTests.swift
//  M1K3AgentToolsTests
//
//  The live NSUserUnixTask adapter, exercised against a temp directory —
//  `swift test` runs unsandboxed, so NSUserUnixTask happily runs a chmod+x
//  fixture from /tmp here; in the app the directory is
//  ~/Library/Application Scripts/app.m1k3 (the sandbox-sanctioned folder).
//
//  Signed: Kev + claude-fable-5, 2026-08-23, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-5, 2026-09-12 — the abandon test's elapsed bound 10 s → 30 s: it
//  measured 8.8 s of pool backlog on CI (#296); 30 s still sits under the test's 1-minute
//  .timeLimit, so a regression fails on the bound itself. Confidence now 0.85.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — the three success-path runs get a 60 s timeout (was 10): a 23 s
//  CI pool stall timed out a trivial echo script on #598's run. The timeout tests keep their 1 s. Confidence 0.9.
//  Review: Kev + claude-fable-5.2, 2026-12-03 — the two timeout tests are one. `sleep 30` was a hidden clock
//  bound (a 35–39 s stall let the script print "finished": 9 red CI runs, 11-15 → 12-01), and the abandon
//  test's `elapsed < 30` measured 51 s. One hour-long sleep now; timedOut says which side acted and the
//  .timeLimit (1 minute → 10) proves the wait was abandoned. Still a bet, unchanged and never seen to lose:
//  "started" must reach the pipe inside the 1 s timeout. Confidence 0.85 (read from the code and the logs,
//  not reproduced).

import CryptoKit
import Foundation
@testable import M1K3AgentTools
import Testing

struct UserScriptRunnerTests {
    private func makeScriptsDir() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("m1k3-scripts-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private func sha(_ content: String) -> String {
        SHA256.hash(data: Data(content.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    private func write(_ name: String, _ content: String, in dir: URL, executable: Bool = true) throws {
        let url = dir.appendingPathComponent(name)
        try content.write(to: url, atomically: true, encoding: .utf8)
        if executable {
            try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: url.path)
        }
    }

    @Test("lists regular visible files with their content hashes")
    func listsInstalled() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        try write("hello.sh", "#!/bin/sh\necho hi\n", in: dir)
        try write(".hidden", "nope", in: dir)
        let runner = UserScriptRunner(directory: { dir })
        let scripts = await runner.installedScripts()
        #expect(scripts.map(\.name) == ["hello.sh"])
        // SHA-256 of the exact bytes — stable, so approval pinning works.
        #expect(scripts.first?.sha256.count == 64)
    }

    @Test("runs a script, capturing stdout and stderr")
    func runsAndCaptures() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        try write("hello.sh", "#!/bin/sh\necho out-line\necho err-line 1>&2\n", in: dir)
        let runner = UserScriptRunner(directory: { dir })
        let outcome = try await runner.run(named: "hello.sh", arguments: [], timeout: 60, expectedSHA256: sha("#!/bin/sh\necho out-line\necho err-line 1>&2\n"))
        #expect(outcome.succeeded)
        #expect(outcome.timedOut == false)
        #expect(outcome.output.contains("out-line"))
        #expect(outcome.output.contains("err-line"))
    }

    @Test("arguments reach the script")
    func passesArguments() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        try write("args.sh", "#!/bin/sh\necho \"got:$1:$2\"\n", in: dir)
        let runner = UserScriptRunner(directory: { dir })
        let outcome = try await runner.run(named: "args.sh", arguments: ["alpha", "beta"], timeout: 60, expectedSHA256: sha("#!/bin/sh\necho \"got:$1:$2\"\n"))
        #expect(outcome.output.contains("got:alpha:beta"))
    }

    @Test("a nonzero exit reports failure with a reason, not a throw")
    func nonzeroExit() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        try write("fail.sh", "#!/bin/sh\necho before-death\nexit 3\n", in: dir)
        let runner = UserScriptRunner(directory: { dir })
        let outcome = try await runner.run(named: "fail.sh", arguments: [], timeout: 60, expectedSHA256: sha("#!/bin/sh\necho before-death\nexit 3\n"))
        #expect(outcome.succeeded == false)
        #expect(outcome.failureReason?.isEmpty == false)
        #expect(outcome.output.contains("before-death"))
    }

    @Test(
        "a script that outlives its timeout is abandoned: timedOut, with the output so far",
        .timeLimit(.minutes(10))
    )
    func timesOut() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        // A script that will not exit within any test timescale (an hour), so
        // "the wait was abandoned" and "the script ran to its end" cannot be
        // confused however long the runner stalls. Deliberately a long `sleep`,
        // NOT a `while true` busy-loop: NSUserUnixTask children can't be killed,
        // so a spinner would peg a core for an hour and starve the parallel
        // suite (it flaked exactly this way once). A sleeping child costs
        // nothing and self-reaps.
        let body = "#!/bin/sh\necho started\nsleep 3600\n"
        try write("slow.sh", body, in: dir)
        let runner = UserScriptRunner(directory: { dir })
        let outcome = try await runner.run(named: "slow.sh", arguments: [], timeout: 1, expectedSHA256: sha(body))
        // Which side acted, not how long it took: timedOut says the timer won.
        // "The wait was abandoned" is the .timeLimit's to prove: a run() that
        // waited the child out would still be here in an hour, and fails at ten
        // minutes. No elapsed bound (30 s measured 51 s on a starved runner).
        #expect(outcome.timedOut)
        #expect(outcome.succeeded == false)
        #expect(outcome.output.contains("started"))
    }

    @Test("a missing script throws launchFailed")
    func missingScript() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let runner = UserScriptRunner(directory: { dir })
        await #expect(throws: ScriptRunFailure.self) {
            _ = try await runner.run(named: "ghost.sh", arguments: [], timeout: 5, expectedSHA256: "deadbeef")
        }
    }

    @Test("bytes that drift from the approved hash are refused at the exec boundary")
    func refusesDriftAtExec() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        try write("drift.sh", "#!/bin/sh\necho now\n", in: dir)
        let runner = UserScriptRunner(directory: { dir })
        await #expect(throws: ScriptRunFailure.self) {
            _ = try await runner.run(named: "drift.sh", arguments: [], timeout: 5, expectedSHA256: "notthehash")
        }
    }

    @Test("a symlinked script is excluded from the listing and refused at run")
    func refusesSymlink() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let target = dir.appendingPathComponent("real.sh")
        try "#!/bin/sh\necho hi\n".write(to: target, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: target.path)
        let link = dir.appendingPathComponent("link.sh")
        try FileManager.default.createSymbolicLink(at: link, withDestinationURL: target)
        let runner = UserScriptRunner(directory: { dir })
        let listed = await runner.installedScripts().map(\.name)
        #expect(listed.contains("real.sh"))
        #expect(!listed.contains("link.sh"))
        await #expect(throws: ScriptRunFailure.self) {
            _ = try await runner.run(named: "link.sh", arguments: [], timeout: 5, expectedSHA256: "x")
        }
    }

    @Test("traversal names never resolve outside the directory")
    func refusesTraversal() async throws {
        let dir = try makeScriptsDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let runner = UserScriptRunner(directory: { dir })
        for name in ["../sh", "/bin/sh", "a/../../b"] {
            await #expect(throws: ScriptRunFailure.self) {
                _ = try await runner.run(named: name, arguments: [], timeout: 5, expectedSHA256: "deadbeef")
            }
        }
    }
}
