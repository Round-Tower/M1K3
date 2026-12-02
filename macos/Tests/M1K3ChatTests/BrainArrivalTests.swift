//
//  BrainArrivalTests.swift
//  M1K3ChatTests
//
//  The brain-download moment under the avatar: the pixel-block bar, the one narration line at a time, the arrival.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.85. Prior: none (new file).
//

@testable import M1K3Chat
import M1K3Inference
import Testing

struct BrainArrivalTests {
    @Test("a load maps to fetching while bytes come, waking once they are in, and nothing when settled")
    func phases() {
        #expect(BrainArrival.phase(for: .progress(0.15)) == .fetching(fraction: 0.15))
        #expect(BrainArrival.phase(for: .progress(1)) == .waking)
        #expect(BrainArrival.phase(for: .preparing) == .waking)
        #expect(BrainArrival.phase(for: .idle) == nil)
        #expect(BrainArrival.phase(for: .ready) == nil)
        #expect(BrainArrival.phase(for: .failed(message: "no space")) == nil)
    }

    @Test("fetching opens on what is happening, and says the brain sees only when it does")
    func fetchingLines() {
        let lil = BrainArrival.lines(for: .fetching(fraction: 0.2), name: "Lil", sees: true)
        #expect(lil.first == "Fetching Lil")
        #expect(lil.contains("Lil can see photos too"))
        let mini = BrainArrival.lines(for: .fetching(fraction: 0.2), name: "Mini", sees: false)
        #expect(mini.first == "Fetching Mini")
        #expect(!mini.contains { $0.contains("photos") })
        #expect(mini.count >= 3) // something to rotate through on a long download
    }

    @Test("waking and arrival are one line each")
    func wakingAndArrival() {
        #expect(BrainArrival.lines(for: .waking, name: "Lil", sees: true) == ["Waking Lil"])
        #expect(BrainArrival.lines(for: .arrived, name: "Lil", sees: true) == ["Lil is ready"])
    }

    @Test("every line, for every brain, is short enough and plain enough for the pixel face")
    func everyLineSuitsThePixelFace() {
        let phases: [BrainArrival.Phase] = [.fetching(fraction: 0.5), .waking, .arrived]
        for tier in BrainTier.allCases {
            for phase in phases {
                for line in BrainArrival.lines(for: phase, name: tier.displayName, sees: true) {
                    #expect(BrainWordmark.suitsPixelFace(line), "\(line)")
                }
            }
        }
    }

    @Test("the bar lights a block as soon as bytes move, never rounds a started download to empty, and fills at 1")
    func litBlocks() {
        let total = BrainArrival.blockCount
        #expect(BrainArrival.litBlocks(0) == 0)
        #expect(BrainArrival.litBlocks(0.001) == 1)
        #expect(BrainArrival.litBlocks(0.5) == total / 2)
        #expect(BrainArrival.litBlocks(0.999) == total - 1) // full only when it is full
        #expect(BrainArrival.litBlocks(1) == total)
        #expect(BrainArrival.litBlocks(1.7) == total)
        #expect(BrainArrival.litBlocks(-0.2) == 0)
    }

    @Test("the percent keeps the TestFlight 505 rule: a started download under half a percent reads <1%")
    func percent() {
        #expect(BrainArrival.percentLabel(0) == "0%")
        #expect(BrainArrival.percentLabel(0.003) == "<1%")
        #expect(BrainArrival.percentLabel(0.15) == "15%")
        #expect(BrainArrival.percentLabel(1) == "100%")
    }

    // MARK: - The tracker (moved out of the view on review: a view mounted mid-download missed it)

    @Test("a load that had to download arrives; one from disk only settles")
    func trackerArrival() {
        var tracker = BrainArrivalTracker()
        #expect(tracker.loadChanged(from: .idle, to: .progress(0)) == [.fetching])
        #expect(tracker.loadChanged(from: .progress(0), to: .progress(0.5)) == [.fetching])
        #expect(tracker.loadChanged(from: .progress(0.5), to: .preparing) == [.fetching])
        #expect(tracker.loadChanged(from: .preparing, to: .ready) == [.settled, .arrived])

        var fromDisk = BrainArrivalTracker()
        #expect(fromDisk.loadChanged(from: .idle, to: .preparing) == [.fetching])
        #expect(fromDisk.loadChanged(from: .preparing, to: .ready) == [.settled])
    }

    @Test("a failed or abandoned load settles without arriving, and the next one starts clean")
    func trackerFailure() {
        var tracker = BrainArrivalTracker()
        _ = tracker.loadChanged(from: .idle, to: .progress(0.3))
        #expect(tracker.loadChanged(from: .progress(0.3), to: .failed(message: "offline")) == [.settled])
        #expect(tracker.loadChanged(from: .failed(message: "offline"), to: .idle) == [])
        _ = tracker.loadChanged(from: .idle, to: .preparing) // the retry, from disk this time
        #expect(tracker.loadChanged(from: .preparing, to: .ready) == [.settled])
    }
}
