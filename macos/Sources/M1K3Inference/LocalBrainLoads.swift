//
//  LocalBrainLoads.swift
//  M1K3Inference
//
//  One on-device brain load at a time, followed until it really ends. Cancelling a waiter on
//  `SingleFlightLoader` returns at once while the load runs on, so a warm queue that waits for the CANCELLED warm
//  starts the next load beside it: two copies of Lil (Lil → Mini → Lil mid-load), or an 8 GB phone's memory check
//  counting Lil's own part-loaded weights against it. The load runs in a task of its own that no caller's
//  cancellation reaches.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.85 (pinned with fakes in LilHoldPolicyTests; the MLX
//  wiring is device-owed). Prior: none (new file).
//

@MainActor
public final class LocalBrainLoads<Brain: AnyObject & Sendable> {
    private var pending: (brain: Brain, task: Task<Void, Error>)?
    /// The last brain whose load succeeded, held weakly: its weights go when it does.
    public private(set) weak var loaded: Brain?

    public init() {}

    public var inFlight: Brain? {
        pending?.brain
    }

    /// Its weights are in memory or on their way: asking for them again adds nothing.
    public func isLoadedOrLoading(_ brain: Brain) -> Bool {
        loaded === brain || inFlight === brain
    }

    /// Wait for whatever is loading, however it ends.
    public func settle() async {
        while let pending {
            _ = await pending.task.result
        }
    }

    /// Run `operation` as `brain`'s load, or join the one already running for it. Another brain's load is waited
    /// out first.
    public func load(_ brain: Brain, operation: @escaping @MainActor () async throws -> Void) async throws {
        while let pending {
            if pending.brain === brain { return try await pending.task.value }
            _ = await pending.task.result
        }
        let task = Task { @MainActor in
            defer { pending = nil }
            try await operation()
            loaded = brain
        }
        pending = (brain, task)
        try await task.value
    }
}
