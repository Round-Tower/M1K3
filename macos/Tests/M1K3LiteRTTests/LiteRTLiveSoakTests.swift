//
//  LiteRTLiveSoakTests.swift
//  M1K3LiteRTTests
//
//  Live, opt-in: `M1K3_LITERT_LIVE=1 tools/dev/tdd.sh M1K3LiteRTTests`. Loads the pinned E2B bundle
//  (fetched on first run, ~2.5 GB, into the unsandboxed store under ~/Library/Application Support/models,
//  where the MLX live tests' weights already sit) and stops turns at random points.
//
//  Why: upstream LiteRT-LM has open teardown crashes (#2613: engine delete on an arbitrary thread;
//  #3771: a conversation destroyed while its prefill is in flight). The runner retires a cancelled
//  conversation and drops it only once it holds the last reference. This is the check that the
//  discipline holds under a storm, and that the engine still answers afterwards (ADR 0013, owed list).
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.75. Prior: Unknown.
//

#if canImport(LiteRTLM)
    import Foundation
    import M1K3Inference
    @testable import M1K3LiteRT
    import Synchronization
    import Testing

    @Suite(.enabled(if: ProcessInfo.processInfo.environment["M1K3_LITERT_LIVE"] == "1"), .serialized)
    struct LiteRTLiveSoakTests {
        /// About 3,000 tokens, so a stop can land in the prefill (~1 s on E2B) as well as the decode.
        private static let longAsk = "Retell this as a story of at least 300 words: "
            + String(repeating: "The keeper climbed the stairs and lit the lamp for the boats at sea. ", count: 200)

        @Test("twenty turns stopped in the queue, the prefill or the decode, then a clean turn still answers")
        func cancelStorm() async throws {
            let provider = LiteRTBrainProvider(model: LiteRTCatalogue.gemma4E2B, maxTokens: 512, windowTokens: 8192)
            try await provider.prepare { _ in }
            // ms after the send starts. A send after a stop can wait up to 3 s for LiteRT to let go of
            // the stopped conversation, then prefills ~3,000 tokens, so mid-decode needs 5 s and more.
            let delays = [0, 50, 300, 800, 5500, 7000]
            var stopped = 0
            var finished = 0
            var tokensBeforeStop: [Int] = [] // 0 = stopped before any output (queue or prefill)
            var firstOutput: [Duration] = []
            for index in 0 ..< 20 {
                let session = try await provider.makeToolTurnSession(tools: [], options: .init())
                let streamed = Mutex(0)
                let firstAt = Mutex<Duration?>(nil)
                let clock = ContinuousClock()
                let started = clock.now
                let task = Task {
                    try await session.send(
                        [ToolMessage.user("\(index). " + Self.longAsk)],
                        onToken: { _ in
                            streamed.withLock { $0 += 1 }
                            firstAt.withLock { if $0 == nil { $0 = clock.now - started } }
                        }
                    )
                }
                try await Task.sleep(for: .milliseconds(delays[index % delays.count]))
                task.cancel()
                switch await task.result {
                case .success: finished += 1
                case .failure: stopped += 1
                }
                tokensBeforeStop.append(streamed.withLock { $0 })
                if let first = firstAt.withLock({ $0 }) { firstOutput.append(first) }
                await session.finish()
            }
            let counts = provider.runner.counts
            let firsts = firstOutput.map { String(format: "%.2f", Double($0.components.seconds) + Double($0.components.attoseconds) / 1e18) }
            print("litert soak: stopped=\(stopped) finished=\(finished) chunksBeforeStop=\(tokensBeforeStop) firstOutputSeconds=\(firsts) counts=\(counts)")
            #expect(stopped >= 10, "most sends should have been stopped (stopped \(stopped), finished \(finished))")
            #expect(tokensBeforeStop.contains(0), "some stops should land before any output (the queue or the prefill)")
            #expect(stopped + finished == 20)
            #expect(finished == 0, "a 300-word answer should still be running at 4 s (finished \(finished))")
            #expect(tokensBeforeStop.contains { $0 > 0 }, "some stops should land mid-decode")

            let session = try await provider.makeToolTurnSession(tools: [], options: .init())
            let turn = try await session.send([ToolMessage.user("What is 2 + 2? Reply with the number only.")], onToken: { _ in })
            await session.finish()
            guard case let .text(answer) = turn else {
                Issue.record("expected a text answer after the storm, got \(turn)")
                return
            }
            #expect(answer.contains("4"), "answer after the storm: \(answer)")
            #expect(provider.runner.counts.retiredHeld <= 1, "retired conversations should not pile up")
        }

        @Test("a second send on one session answers from the first: text turns restart, never append to drift")
        func appendKeepsContext() async throws {
            let provider = LiteRTBrainProvider(model: LiteRTCatalogue.gemma4E2B, maxTokens: 128, windowTokens: 4096)
            let session = try await provider.makeToolTurnSession(tools: [], options: .init())
            _ = try await session.send([ToolMessage.user("My cat is called Biscuit. Reply with OK.")], onToken: { _ in })
            let turn = try await session.send([ToolMessage.user("What is my cat called? One word.")], onToken: { _ in })
            await session.finish()
            guard case let .text(answer) = turn else {
                Issue.record("expected text, got \(turn)")
                return
            }
            #expect(answer.localizedCaseInsensitiveContains("Biscuit"), "answer: \(answer)")
            // A finished text turn sits past its mirror (the 2026-12-17 soak), so the second send must
            // restart rather than append onto tokens M1K3 can't account for.
            let counts = provider.runner.counts
            print("litert second send: counts=\(counts)")
            #expect(counts.appends == 0 && counts.restarts == 2, "a text turn should restart: \(counts)")
        }

        @Test("greedy: an answer built on the appended KV matches one built from a whole fresh prefill")
        func appendMatchesRestart() async throws {
            let greedy = LiteRTSampling(
                profile: SamplingProfile(temperature: 0, topP: 1, topK: 1, repetitionPenalty: nil)
            )
            func secondAnswer(append: Bool) async throws -> (String, Int) {
                let provider = LiteRTBrainProvider(
                    model: LiteRTCatalogue.gemma4E2B, maxTokens: 160, windowTokens: 4096,
                    sampling: greedy, appendAllowed: append
                )
                let session = try await provider.makeToolTurnSession(tools: [], options: .init())
                _ = try await session.send(
                    [ToolMessage.user("My cat Biscuit is ginger and sleeps on the boiler. Reply with OK.")],
                    onToken: { _ in }
                )
                let turn = try await session.send(
                    [ToolMessage.user("Write a short paragraph about my cat, in the third person.")], onToken: { _ in }
                )
                await session.finish()
                guard case let .text(answer) = turn else { return ("", provider.runner.counts.appends) }
                return (answer, provider.runner.counts.appends)
            }
            let (appended, appends) = try await secondAnswer(append: true)
            let (fresh, freshAppends) = try await secondAnswer(append: false)
            print("litert equivalence: appends=\(appends)/\(freshAppends) same=\(appended == fresh)\nA: \(appended)\nB: \(fresh)")
            #expect(freshAppends == 0)
            #expect(appended.count > 80, "the paragraph should be long enough to tell two contexts apart")
            #expect(appended == fresh, "the appended KV should hold what a fresh prefill of the same render holds")
        }
    }
#endif
