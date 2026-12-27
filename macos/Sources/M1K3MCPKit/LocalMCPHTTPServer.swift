//
//  LocalMCPHTTPServer.swift
//  M1K3MCPKit
//
//  Loopback-only HTTP/1.1 listener that fronts the in-app MCP server. The MCP
//  SDK's StatelessHTTPServerTransport is framework-agnostic (it answers
//  HTTPRequest values; it binds no socket), so this NWListener shell feeds it:
//  accumulate bytes (read deadline) → HTTPWireCodec.parseRequest →
//  LoopbackRequestGate → transport.handleRequest → HTTPWireCodec.encode →
//  write → close. One request per connection.
//
//  Session rebuild: the SDK Server rejects a second `initialize` for its
//  lifetime, so a fresh client connecting would 400 forever. We sniff
//  initialize POSTs and rebuild the (Server, transport) pair via the injected
//  factory — the previous client's session simply ends (documented v1 limit:
//  one MCP client at a time).
//
//  Bound to 127.0.0.1 explicitly — never an interface address. The OS-level
//  guarantee is the privacy story: no LAN exposure, ever.
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.8 (wire layer is
//  test-pinned; the NWListener shell is verify-by-launch — exercised live via
//  `claude mcp add`). Prior: Unknown.
//  Review: claude-fable-5, 2026-08-19 — added `onClientInitialize` (reports each
//  initialize's self-declared client name for the Agent Log identity stamp;
//  call-site wiring test-pinned in LocalMCPHTTPServerTests).
//
//  Review: Kev + claude-fable-5.1, 2026-09-10 — every request passes
//  LoopbackRequestGate BEFORE the initialize sniff (a forged Host / foreign
//  Origin / non-JSON body used to tear down the live session and stamp an
//  attacker-chosen visitor name before the SDK's validators ever ran), and a
//  connection that goes quiet mid-request is closed after `readDeadline`
//  (no idle socket holds a Task forever). Both pinned in
//  LocalMCPHTTPServerTests (raw-socket forgeries; the live session survives).
//  Confidence now 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-28 — #270 slice 3: `accessToken` is read on every
//  request and handed to the gate, so a request without it is 401 before the sniff and a
//  rotation needs no restart. Confidence 0.85 (pinned; live 401 driven in the PR). Then
//  (#448 review) `access: LoopbackAccess` is REQUIRED — `.token` or an explicit `.open` —
//  so a new construction site can't get an open door by leaving an argument out.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 15) — `stop()` now closes connections
//  still waiting on a request, and a connection accepted by one run serves nothing in the next (a run generation);
//  a request already parsed still gets its reply, and an initialize caught mid-rebuild by a stop builds nothing
//  (503). Before, a connection that had sent half a request stayed open after the server was switched off, and
//  finishing an initialize on it rebuilt a session. Confidence 0.8: pinned over loopback, not tried from the
//  app's toggle.
//  Review: Kev + antigravity, 2026-12-27 — #721 `onVisitStart` / `onVisitEnd` hooks wrap admitted MCP HTTP
//  dispatches after `LoopbackRequestGate`, passing the declared `lastClientName`. Confidence 0.85.
//

import Foundation
import MCP
import Network
import os

/// Who may use the listener. Required, with no default: a new construction
/// site has to choose, and "open" has to be written out (#448 review — an
/// optional token defaulting to nil was a fail-open door for the next caller).
public enum LoopbackAccess: Sendable {
    /// Every request must carry this token, read per request (rotation applies at once).
    case token(@Sendable () -> String)
    /// No token check. Tests of the wire layer only — the app never serves open.
    case open
}

public actor LocalMCPHTTPServer {
    public typealias SessionFactory = @Sendable () async throws -> (Server, StatelessHTTPServerTransport)
    public typealias VisitStartHook = @Sendable (String?) async -> UInt64
    public typealias VisitEndHook = @Sendable (UInt64) async -> Void

    private static let log = Logger(subsystem: "app.m1k3", category: "mcp")
    private let port: UInt16
    private let makeSession: SessionFactory
    /// Called when the server stops itself (session rebuild failed) — the
    /// host UI uses it to show an honest status instead of a stale "Running".
    private let onAbnormalStop: (@Sendable (String) -> Void)?
    /// Called on every initialize with the client's self-reported name (nil
    /// when it sent none) — the host stamps it onto the opt-in Agent
    /// Interaction Log so the timeline can fold visits per client. Fires on
    /// EVERY initialize, including a re-initialize with no name, so a stale
    /// identity can't outlive its session.
    private let onClientInitialize: (@Sendable (String?) -> Void)?
    /// Called after the loopback gate admits a request so the avatar can
    /// mirror live visitor presence (#721); never fires for refused forgeries.
    private let onVisitStart: VisitStartHook?
    private let onVisitEnd: VisitEndHook?
    /// Self-declared `clientInfo.name` from the latest `initialize`, cleared on
    /// `stop()`. Shared on the actor across stateless HTTP calls (cosmetic: an
    /// interleaved request before a re-initialize inherits this label).
    private var lastClientName: String?
    /// Seconds a connection may take to deliver one complete request. The
    /// clock covers the READ only — a tool call may legitimately run longer.
    private let readDeadline: TimeInterval
    /// `.token`: every request must carry it, read per request so a rotation
    /// in Settings applies at once — the app's only mode. `.open`: no check,
    /// for wire-layer tests only (#270).
    private let access: LoopbackAccess
    private var listener: NWListener?
    private var session: (server: Server, transport: StatelessHTTPServerTransport)?
    /// Accepted connections still waiting on their request. Cancelling the listener does not close
    /// them, so `stop()` does: a held socket must not outlive "off". A connection leaves the set once
    /// its request has parsed: its answer is in flight and is still delivered.
    private var waitingConnections: [ObjectIdentifier: NWConnection] = [:]
    /// Bumped by `start()` and by `stop()`. A connection accepted by one run is never served by the
    /// next, and an initialize that was mid-rebuild when the server stopped builds nothing (`serving`).
    private var runGeneration: UInt64 = 0

    /// Whether the run that accepted a connection is still the one serving.
    private func serving(_ accepted: UInt64) -> Bool {
        isRunning && runGeneration == accepted
    }

    /// How many accepted connections are still waiting on their request (tests wait on it).
    var waitingConnectionCount: Int {
        waitingConnections.count
    }

    /// Monotonic source of process-unique JSON-RPC ids. The shared stateless
    /// transport routes responses by request id GLOBALLY; clients all start at
    /// id 1, so without this two concurrent requests collide and orphan each
    /// other (issue #176). Rewriting every request to a unique id before the
    /// transport sees it makes the waiter keys collision-proof. Actor-isolated
    /// → the increment needs no extra lock.
    private var requestIDCounter: UInt64 = 0

    public private(set) var isRunning = false

    public init(
        port: UInt16,
        access: LoopbackAccess,
        onAbnormalStop: (@Sendable (String) -> Void)? = nil,
        onClientInitialize: (@Sendable (String?) -> Void)? = nil,
        onVisitStart: VisitStartHook? = nil,
        onVisitEnd: VisitEndHook? = nil,
        readDeadline: TimeInterval = 15,
        makeSession: @escaping SessionFactory
    ) {
        self.port = port
        self.access = access
        self.onAbnormalStop = onAbnormalStop
        self.onClientInitialize = onClientInitialize
        self.onVisitStart = onVisitStart
        self.onVisitEnd = onVisitEnd
        self.readDeadline = readDeadline
        self.makeSession = makeSession
    }

    /// Bind the loopback listener and serve until `stop()`.
    ///
    /// Awaits the listener's REAL bind result before returning: `listener.start`
    /// is fire-and-forget and delivers a bind failure (e.g. EADDRINUSE when a
    /// second instance already holds the port) asynchronously on
    /// `stateUpdateHandler`. Without awaiting `.ready`, start() returned success
    /// while the socket never bound — the host then showed a stale "Running".
    public func start() async throws {
        guard !isRunning else { return }
        let parameters = NWParameters.tcp
        guard let nwPort = NWEndpoint.Port(rawValue: port) else {
            throw MCPVoiceError("invalid port \(port)")
        }
        // Loopback pin: connections from other machines never reach us.
        parameters.requiredLocalEndpoint = NWEndpoint.hostPort(host: .ipv4(.loopback), port: nwPort)
        let listener = try NWListener(using: parameters)
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else {
                connection.cancel()
                return
            }
            Task { await self.handle(connection) }
        }

        try await awaitListenerReady(listener)

        // Bound. Swap in the long-lived handler: a listener that dies mid-session
        // must flip the host status off (parity with the session-rebuild honesty
        // path). Route only genuine failures — normal stop() fires `.cancelled`,
        // which must NOT be reported as an abnormal stop.
        listener.stateUpdateHandler = { [weak self] state in
            if case let .failed(error) = state {
                Task { await self?.handleListenerFailure(error) }
            }
        }
        self.listener = listener
        session = try await makeSession()
        runGeneration &+= 1
        isRunning = true
    }

    /// Suspend until the listener binds (`.ready`) or fail fast on a bind error
    /// (`.failed` / `.waiting` — EADDRINUSE surfaces as `.waiting`). Guards against
    /// a double-resume since `stateUpdateHandler` fires repeatedly, and cancels the
    /// listener on failure so a rejected bind can't leak.
    private func awaitListenerReady(_ listener: NWListener) async throws {
        do {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                let resumed = OSAllocatedUnfairLock(initialState: false)
                let resumeOnce: @Sendable (Result<Void, Error>) -> Void = { result in
                    let firstTime = resumed.withLock { done -> Bool in
                        if done { return false }
                        done = true
                        return true
                    }
                    if firstTime { continuation.resume(with: result) }
                }
                listener.stateUpdateHandler = { state in
                    switch state {
                    case .ready: resumeOnce(.success(()))
                    case let .failed(error): resumeOnce(.failure(error))
                    case let .waiting(error): resumeOnce(.failure(error))
                    case .cancelled: resumeOnce(.failure(CancellationError()))
                    default: break
                    }
                }
                listener.start(queue: .global(qos: .userInitiated))
            }
        } catch {
            listener.cancel()
            throw error
        }
    }

    /// A listener that failed after it was serving — tear down honestly so the
    /// host UI stops claiming "Running". No-op if we already stopped cleanly.
    private func handleListenerFailure(_ error: NWError) async {
        guard isRunning else { return }
        Self.log.error("MCP listener failed: \(error.localizedDescription, privacy: .public)")
        await stop()
        onAbnormalStop?("MCP listener failed: \(error.localizedDescription)")
    }

    public func stop() async {
        listener?.cancel()
        listener = nil
        runGeneration &+= 1
        // Cancelling fails each pending receive, which ends that connection's loop.
        for connection in waitingConnections.values {
            connection.cancel()
        }
        waitingConnections.removeAll()
        if let session {
            await session.server.stop()
            await session.transport.disconnect()
        }
        session = nil
        lastClientName = nil
        isRunning = false
    }

    // MARK: - Connection handling

    private func handle(_ connection: NWConnection) async {
        // Accepted in the same breath as a stop (or before start finished): not ours to serve. `listener`
        // is cleared at the top of stop(), before it suspends, so a connection that arrives while stop() is
        // still tearing the session down is refused too (`isRunning` alone is still true then).
        guard isRunning, listener != nil else {
            connection.cancel()
            return
        }
        let accepted = runGeneration
        let key = ObjectIdentifier(connection)
        waitingConnections[key] = connection
        defer { waitingConnections[key] = nil }
        connection.start(queue: .global(qos: .userInitiated))
        // A socket that never finishes its request must not hold this Task
        // forever: cancelling the connection makes the pending receive return
        // nil, which ends the loop. `receive` itself has no deadline.
        let deadline = Task { [readDeadline] in
            try await Task.sleep(for: .seconds(readDeadline))
            // The request may have completed while we slept: its cancel() below
            // is set while the actor is held, so this check is exact.
            guard !Task.isCancelled else { return }
            Self.log.notice("closed a connection that sent no complete request in \(readDeadline)s")
            connection.cancel()
        }
        var buffer = Data()
        while isRunning {
            guard let chunk = await receiveChunk(connection) else { break }
            // stop() may have run while that receive was pending (and a start() after it): off means
            // off, so a request that completed in the window is dropped, not answered by a rebuilt session.
            guard serving(accepted) else { break }
            buffer.append(chunk)
            guard let parsed = HTTPWireCodec.parseRequest(buffer) else {
                if buffer.count > 1_048_576 {
                    // Dropped silently before — a client whose request never lands
                    // looked identical to a hung server.
                    Self.log.notice("dropped oversized request (\(buffer.count) bytes) before parse")
                    break
                }
                continue
            }
            deadline.cancel()
            // No longer waiting: a stop() from here on (respond's own rebuild failure included) leaves
            // this connection to deliver its answer, as before.
            waitingConnections[key] = nil
            let response = await respond(
                to: parsed.request, duplicateHeaders: parsed.duplicateHeaders, accepted: accepted
            )
            await send(HTTPWireCodec.encode(response), over: connection)
            break // Connection: close — one request per connection
        }
        deadline.cancel()
        connection.cancel()
    }

    private func respond(
        to request: HTTPRequest, duplicateHeaders: [String] = [], accepted: UInt64
    ) async -> HTTPResponse {
        // The door first: a refused request never reaches the initialize
        // sniff below, so a forgery can neither evict the live session nor
        // plant a visitor name.
        let expectedToken: String? = switch access {
        case let .token(current): current()
        case .open: nil
        }
        if let refusal = LoopbackRequestGate.refusal(
            for: request, boundPort: port, duplicateHeaders: duplicateHeaders, accessToken: expectedToken
        ) {
            Self.log.notice("refused MCP request: \(refusal.description, privacy: .public)")
            return .error(statusCode: refusal.statusCode, MCPError.invalidRequest(refusal.description))
        }
        if let body = request.body, HTTPWireCodec.isInitializeRequest(body: body) {
            let client = HTTPWireCodec.clientName(fromInitializeBody: body)
            lastClientName = client
            onClientInitialize?(client)
            if let failure = await rebuildSession(accepted: accepted) { return failure }
        }
        let visitToken: UInt64? = if let onVisitStart {
            await onVisitStart(lastClientName)
        } else {
            nil
        }
        let response = await dispatchAdmitted(request)
        if let visitToken, let onVisitEnd {
            await onVisitEnd(visitToken)
        }
        return response
    }

    private func dispatchAdmitted(_ request: HTTPRequest) async -> HTTPResponse {
        guard let transport = session?.transport else {
            return .error(statusCode: 500, MCPError.internalError("MCP session unavailable"))
        }

        // Isolate this request's response waiter from client id collisions (the
        // #176 DoS): the shared transport keys waiters by the client-chosen id
        // globally. MCPRequestIDRemap is the SAME seam the LAN route applies. A
        // notification (no id) forwards unchanged; a re-encode failure
        // (unreachable in practice) forwards the original id and logs loudly.
        requestIDCounter &+= 1
        guard let isolated = MCPRequestIDRemap.isolate(request, as: .string("m1k3#\(requestIDCounter)")) else {
            Self.log.error("id-remap re-encode failed; forwarding un-isolated request (collision risk)")
            return await transport.handleRequest(request)
        }
        let response = await transport.handleRequest(isolated.request)
        return MCPRequestIDRemap.restore(response, to: isolated.clientID)
    }

    /// Replace the session for a new client's initialize.
    /// - Returns: the response to send instead when the rebuild did not happen, or `nil` when the new session is in.
    private func rebuildSession(accepted: UInt64) async -> HTTPResponse? {
        if let session {
            await session.server.stop()
            await session.transport.disconnect()
        }
        // Each await above and below frees the actor, so stop() (and a start() after it) can run in
        // between. A rebuild that carried on would put a live session on a server that reads OFF, or
        // clear the NEXT run's session. Check before every write.
        guard serving(accepted) else { return Self.stoppedMidRequest }
        session = nil
        do {
            let fresh = try await makeSession()
            guard serving(accepted) else {
                await fresh.0.stop()
                await fresh.1.disconnect()
                return Self.stoppedMidRequest
            }
            session = fresh
            return nil
        } catch {
            // The server was switched off while the factory ran: nothing to stop, nothing abnormal.
            guard serving(accepted) else { return Self.stoppedMidRequest }
            // A factory throw must not leave a zombie listener returning
            // 500s while claiming to run — stop honestly and tell the host.
            Self.log.error("MCP session rebuild failed: \(error.localizedDescription, privacy: .public)")
            await stop()
            onAbnormalStop?("MCP session rebuild failed: \(error)")
            return .error(statusCode: 500, MCPError.internalError("MCP session rebuild failed"))
        }
    }

    /// The answer to a request whose server was switched off while it was being handled.
    private static var stoppedMidRequest: HTTPResponse {
        .error(statusCode: 503, MCPError.internalError("MCP server stopped"))
    }

    private func receiveChunk(_ connection: NWConnection) async -> Data? {
        await withCheckedContinuation { continuation in
            connection.receive(minimumIncompleteLength: 1, maximumLength: 262_144) { data, _, isComplete, error in
                if let data, !data.isEmpty, error == nil {
                    continuation.resume(returning: data)
                } else {
                    _ = isComplete
                    continuation.resume(returning: nil)
                }
            }
        }
    }

    private func send(_ data: Data, over connection: NWConnection) async {
        await withCheckedContinuation { continuation in
            connection.send(content: data, completion: .contentProcessed { _ in
                continuation.resume()
            })
        }
    }
}
