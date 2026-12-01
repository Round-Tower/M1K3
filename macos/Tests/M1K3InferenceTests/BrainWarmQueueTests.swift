//
//  BrainWarmQueueTests.swift
//  M1K3InferenceTests
//
//  #929: re-picking Lil while it loaded stacked a second 2.9 GB copy (4.7 GB active on Kev's 17 Pro), and a
//  third pick got the app killed. An MLX load can't be cancelled, so the fix is ordering: one warm at a time,
//  each waiting for the one before it. These pin that order against fakes; the shell's generation check
//  (a superseded warm bails) is modelled the way AppCore does it.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-01, Confidence 0.85. Prior: Unknown (new file).
//

@testable import M1K3Inference
import Testing

@MainActor
private final class LoadProbe {
    var running = 0
    var maxRunning = 0
    var loaded: [Int] = []
    var generation = 0

    /// A load that ignores cancellation, like `MLXBrainProvider.prepare`: it runs to the end once started.
    func load(_ id: Int) async {
        running += 1
        maxRunning = max(maxRunning, running)
        for _ in 0 ..< 5 {
            await Task.yield()
        }
        loaded.append(id)
        running -= 1
    }
}

@MainActor
struct BrainWarmQueueTests {
    @Test("a burst of warms never runs two loads at once")
    func oneLoadAtATime() async {
        let queue = BrainWarmQueue()
        let probe = LoadProbe()
        let tasks = (1 ... 3).map { id in queue.enqueue { await probe.load(id) } }
        for task in tasks {
            await task.value
        }
        #expect(probe.maxRunning == 1)
        #expect(probe.loaded == [1, 2, 3]) // in the order they were asked for
    }

    @Test("a cancelled earlier warm still finishes before the next one starts (a load can't be stopped)")
    func cancelDoesNotLetTheNextOverlap() async {
        let queue = BrainWarmQueue()
        let probe = LoadProbe()
        let first = queue.enqueue { await probe.load(1) }
        first.cancel() // what selectBrain does to the outgoing warm
        let second = queue.enqueue { await probe.load(2) }
        await second.value
        #expect(probe.maxRunning == 1)
        #expect(probe.loaded == [1, 2])
    }

    @Test("with the shell's generation check, a burst of picks loads only the last one")
    func burstLoadsOnlyTheLastPick() async {
        let queue = BrainWarmQueue()
        let probe = LoadProbe()
        var tasks: [Task<Void, Never>] = []
        for id in 1 ... 3 {
            probe.generation += 1
            let generation = probe.generation
            tasks.append(queue.enqueue {
                guard generation == probe.generation else { return } // superseded while it waited
                await probe.load(id)
            })
        }
        for task in tasks {
            await task.value
        }
        #expect(probe.loaded == [3])
        #expect(probe.maxRunning == 1)
    }

    @Test("a warm asked for after the queue went quiet starts at once")
    func idleQueueRunsImmediately() async {
        let queue = BrainWarmQueue()
        let probe = LoadProbe()
        await queue.enqueue { await probe.load(1) }.value
        await queue.enqueue { await probe.load(2) }.value
        #expect(probe.loaded == [1, 2])
    }
}
