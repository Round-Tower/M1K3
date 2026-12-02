//
//  BrainArrivalRow.swift
//  M1K3iOS
//
//  The brain-download moment, under the avatar and over the composer: a pixel-block bar, one narration line typed on
//  in the pixel face beside the percent, one facts line, and the nudge. Replaces the five stacked caption lines that
//  sat under the wordmark (Kev, 2026-12-02: "not on brand tho, or a moment of joy… reduce cognitive load").
//
//  What it says comes from `BrainArrival` (M1K3Chat, tested). The arrival beat (the bar sweeping full, "Lil is ready",
//  the avatar's jump, a success tap) is ChatScreen's: it owns the hold. Reduce Motion types nothing and sweeps nothing.
//  VoiceOver reads the bar as one element with the plain status line; the rotating narration is hidden from it.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.65 (built and on the phone; the feel is Kev's to call in
//  the hand). Prior: none (new file; the facts line and the nudge moved here from ChatScreen.brainLoadRow).
//

import M1K3Chat
import M1K3Inference
import SwiftUI

struct BrainArrivalRow: View {
    let core: AppCore
    let phase: BrainArrival.Phase

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var name: String {
        core.selectedBrain.displayName
    }

    private var fetching: Bool {
        if case .fetching = phase { return true }
        return false
    }

    var body: some View {
        VStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 6) {
                PixelBar(phase: phase, reduceMotion: reduceMotion)
                HStack(alignment: .firstTextBaseline) {
                    NarrationLine(
                        lines: BrainArrival.lines(for: phase, name: name, sees: core.selectedBrain.supportsImageInput),
                        reduceMotion: reduceMotion
                    )
                    Spacer(minLength: 8)
                    if case let .fetching(fraction) = phase {
                        Text(BrainArrival.percentLabel(fraction))
                            .font(.pixel(12))
                            .foregroundStyle(.white.opacity(0.85))
                            .monospacedDigit()
                    }
                }
                .accessibilityHidden(true)
                if fetching {
                    // A clock for the stall check and the ETA; the bar moves on its own.
                    TimelineView(.periodic(from: .now, by: 5)) { context in
                        Text(core.brainStall.isStalled(at: context.date)
                            ? String(localized: "Still downloading. Keep M1K3 open and on Wi-Fi.")
                            : downloadFactsLine(at: context.date) ?? "")
                            .font(.caption2)
                            .foregroundStyle(.readableSecondary)
                    }
                }
            }
            .frame(width: PixelBar.width)
            .accessibilityElement(children: .combine)
            .accessibilityLabel(core.brainLoad.statusLine(modelName: name))
            if fetching, core.isFetchingBrainBytes {
                DownloadPathNoteLine()
                leaveNote
            }
        }
        .colorScheme(.dark) // it sits on the avatar backdrop, which is dark in both appearances
        .padding(.horizontal, 24)
        .task { await core.readyNudge.refreshAuthorization() }
    }

    /// "975 MB · about 4 min left" (#919). The size is the whole download; the time is shown only once the rate is
    /// known and the transfer is moving (`DownloadETAEstimator`), so it never guesses.
    private func downloadFactsLine(at now: Date) -> String? {
        guard core.isFetchingBrainBytes, let megabytes = core.selectedBrain.approxDownloadMB else { return nil }
        let size = BrainTier.downloadSizeLabel(megabytes: megabytes)
        guard let seconds = core.brainETA.secondsRemaining(at: now) else {
            return String(localized: "\(size) download")
        }
        switch ETAPhrase(seconds: seconds) {
        case .underAMinute: return String(localized: "\(size) · less than a minute left")
        case let .minutes(count): return String(localized: "\(size) · about \(count) min left")
        case let .hours(count): return String(localized: "\(size) · about \(count) h left")
        }
    }

    /// Whether the person can leave, folded into one thing: the nudge button, its confirmation, or (no notices) the
    /// plain fact. A download iOS won't carry says to keep M1K3 open, as before.
    @ViewBuilder
    private var leaveNote: some View {
        let nudge = core.readyNudge
        let affordance = ReadyNudgePolicy.affordance(
            downloading: core.isFetchingBrainBytes, authorization: nudge.authorization, optedIn: nudge.optedIn
        )
        if !core.brainDownloadContinues {
            Text("Keep M1K3 open while \(name) downloads.")
                .font(.caption2)
                .foregroundStyle(.readableSecondary)
        }
        switch affordance {
        case .button:
            Button("Nudge me when it's ready") { Task { await nudge.optInTapped() } }
                .font(.caption)
                .buttonStyle(.bordered)
                .accessibilityHint(String(localized: "Sends one notification when \(name) has finished downloading."))
        case .confirmed:
            Text(core.brainDownloadContinues
                ? String(localized: "Leave anytime. I'll nudge you when \(name) is ready.")
                : String(localized: "We'll let you know when \(name) is ready."))
                .font(.caption2)
                .foregroundStyle(.readableSecondary)
        case .none:
            if core.brainDownloadContinues {
                Text("\(name) keeps downloading if you leave M1K3.")
                    .font(.caption2)
                    .foregroundStyle(.readableSecondary)
            }
        }
    }
}

/// Twenty square blocks. Fetching lights them with the fraction; waking runs a lit block back and forth (no honest
/// number, so no fill); arrival sweeps them full left to right.
private struct PixelBar: View {
    let phase: BrainArrival.Phase
    let reduceMotion: Bool

    private static let block: CGFloat = 9
    private static let gap: CGFloat = 3
    static let width = CGFloat(BrainArrival.blockCount) * block + CGFloat(BrainArrival.blockCount - 1) * gap

    @State private var arrivedAt = Date()

    private var animates: Bool {
        guard !reduceMotion else { return false }
        switch phase {
        case .fetching: return false
        case .waking, .arrived: return true
        }
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !animates)) { context in
            HStack(spacing: Self.gap) {
                ForEach(0 ..< BrainArrival.blockCount, id: \.self) { index in
                    Rectangle()
                        .fill(.white.opacity(level(index, at: context.date)))
                        .frame(width: Self.block, height: Self.block)
                }
            }
        }
        .onChange(of: phase == .arrived) { _, arrived in if arrived { arrivedAt = .now } }
        .accessibilityHidden(true)
    }

    private static let dim = 0.16

    /// 0…1 brightness of block `index`.
    private func level(_ index: Int, at date: Date) -> Double {
        let count = BrainArrival.blockCount
        switch phase {
        case let .fetching(fraction):
            return index < BrainArrival.litBlocks(fraction) ? 0.95 : Self.dim
        case .waking:
            guard !reduceMotion else { return 0.5 }
            // A scanner: one bright block sweeping end to end and back, a short tail behind it.
            let period = 1.6
            let t = date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: period) / period
            let head = (t < 0.5 ? t * 2 : (1 - t) * 2) * Double(count - 1)
            let distance = abs(Double(index) - head)
            return max(Self.dim, 0.95 - distance * 0.28)
        case .arrived:
            guard !reduceMotion else { return 0.95 }
            // Full in 0.45 s, left to right, each block flaring as it lands.
            let elapsed = date.timeIntervalSince(arrivedAt)
            let landed = elapsed / 0.45 * Double(count)
            if Double(index) > landed { return Self.dim }
            let since = landed - Double(index)
            return since < 2 ? 1 : 0.95
        }
    }
}

/// One line at a time, typed on with a block cursor, the next after `BrainArrival.linePeriod`. The longest line,
/// hidden, holds the width, so nothing beside it moves while it types.
private struct NarrationLine: View {
    let lines: [String]
    let reduceMotion: Bool

    @State private var index = 0
    @State private var step = 0

    var body: some View {
        let line = lines.isEmpty ? "" : lines[index % lines.count]
        let typing = !reduceMotion && step < line.count
        Text((lines.max(by: { $0.count < $1.count }) ?? "") + "▮")
            .font(.pixel(14))
            .hidden()
            .overlay(alignment: .leading) {
                Text(reduceMotion ? line : BrainWordmark.typed(line, step: step) + (typing ? "▮" : ""))
                    .font(.pixel(14))
                    .foregroundStyle(.white)
                    .lineLimit(1)
            }
            .task(id: lines) { await run() }
    }

    private func run() async {
        index = 0
        while !Task.isCancelled, !lines.isEmpty {
            let line = lines[index % lines.count]
            step = 0
            if reduceMotion {
                step = line.count
            } else {
                for next in 1 ... max(1, line.count) {
                    try? await Task.sleep(for: BrainArrival.typingStep)
                    guard !Task.isCancelled else { return }
                    step = next
                }
            }
            guard lines.count > 1 else { return }
            try? await Task.sleep(for: BrainArrival.linePeriod)
            guard !Task.isCancelled else { return }
            index += 1
        }
    }
}
