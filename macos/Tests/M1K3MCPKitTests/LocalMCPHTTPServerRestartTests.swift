//
//  LocalMCPHTTPServerRestartTests.swift
//  M1K3MCPKitTests
//
//  The port must be free again the moment the server says it is off (#975).
//  Both tests bind real loopback sockets.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.85, Prior: none (new file).
//

import Foundation
@testable import M1K3MCPKit
import MCP
import Network
import Testing

private struct FactoryDown: Error {}

private final class FailFirstCall: @unchecked Sendable {
    private let lock = NSLock()
    private var called = false

    func shouldFail() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        let first = !called
        called = true
        return first
    }
}

private func makeServer(port: UInt16, failing: FailFirstCall? = nil) -> LocalMCPHTTPServer {
    LocalMCPHTTPServer(port: port, access: .open) {
        if failing?.shouldFail() == true { throw FactoryDown() }
        let transport = StatelessHTTPServerTransport()
        let server = await makeM1K3Server(registry: MCPToolRegistry([]))
        try await server.start(transport: transport)
        return (server, transport)
    }
}

/// A port nothing holds right now, below macOS's ephemeral range (#190).
private func freePort() async throws -> UInt16 {
    for _ in 0 ..< 5 {
        let port = UInt16.random(in: 20000 ... 40000)
        let probe = makeServer(port: port)
        do {
            try await probe.start()
        } catch let NWError.posix(code) where code == .EADDRINUSE {
            continue
        }
        await probe.stop()
        return port
    }
    throw MCPVoiceError("no free loopback port")
}

private func initializeStatus(port: UInt16) async throws -> Int {
    var request = try URLRequest(url: #require(URL(string: "http://127.0.0.1:\(port)/mcp")))
    request.httpMethod = "POST"
    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    request.setValue("application/json", forHTTPHeaderField: "Accept")
    request.httpBody = Data(
        """
        {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
        "capabilities":{},"clientInfo":{"name":"restart","version":"1"}}}
        """.utf8
    )
    request.timeoutInterval = 10
    // A session of its own: a pooled connection to the previous server must not answer for this one.
    let session = URLSession(configuration: .ephemeral)
    defer { session.finishTasksAndInvalidate() }
    let (_, response) = try await session.data(for: request)
    return (response as? HTTPURLResponse)?.statusCode ?? -1
}

@Suite(.serialized)
struct LocalMCPHTTPServerRestartTests {
    @Test("off then on at once binds again, with the same server or a new one")
    func restartWithoutWaiting() async throws {
        let port = try await freePort()
        var server = makeServer(port: port)
        for round in 0 ..< 40 {
            // Settings builds a new server for every start; the actor also allows reuse.
            if round.isMultiple(of: 2) { server = makeServer(port: port) }
            try await server.start()
            #expect(try await initializeStatus(port: port) == 200, "round \(round)")
            await server.stop()
        }
    }

    @Test("a start that fails after binding lets the port go")
    func failedStartReleasesThePort() async throws {
        let port = try await freePort()
        let server = makeServer(port: port, failing: FailFirstCall())
        await #expect(throws: FactoryDown.self) { try await server.start() }
        #expect(await server.isRunning == false)

        try await server.start()
        #expect(try await initializeStatus(port: port) == 200)
        await server.stop()
    }
}
