//
//  BrainWarmQueue.swift
//  M1K3Inference
//
//  One brain warm at a time (#929). An MLX load can't be cancelled: `MLXBrainProvider.prepare` runs to the end
//  once started, so cancelling the outgoing warm Task stopped nothing. Re-picking Lil mid-load built a second
//  provider beside the first and loaded another 2.9 GB (Kev's 17 Pro, 2026-12-01: 2.4 → 4.7 GB active), and a
//  third pick got the app killed at 6.4 GB. Each warm now waits for the one before it to finish, so the earlier
//  load has released its weights before the next one builds. The caller keeps its own generation check: a warm
//  superseded while it waited sees a stale generation and returns without loading, so a burst of picks loads
//  only the last one.
//
//  A download in the earlier warm does honour cancellation (URLSession, the resumable fetcher), so the wait is
//  a load's few seconds, not a download's minutes.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-01, Confidence 0.8 (ordering pinned in BrainWarmQueueTests against a
//  load that ignores cancellation; the memory effect is verify-on-device: rapid Lil picks on the 17 Pro).
//  Prior: Unknown (new file).
//

import Foundation

@MainActor
public final class BrainWarmQueue {
    private var tail: Task<Void, Never>?

    public init() {}

    /// Run `body` after every warm enqueued before it has finished. Cancelling the returned Task cancels `body`
    /// (so a download inside it stops) but never lets a later warm start before this one has ended.
    @discardableResult
    public func enqueue(_ body: @escaping @MainActor () async -> Void) -> Task<Void, Never> {
        let previous = tail
        let task = Task { @MainActor in
            await previous?.value // Task.value waits even when this Task is cancelled: that is the point
            await body()
        }
        tail = task
        return task
    }
}
