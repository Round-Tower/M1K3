//
//  BrainArrival.swift
//  M1K3Chat
//
//  The brain-download moment on the iPhone chat, under the avatar: a pixel-block bar, ONE narration line at a time
//  typed on in the pixel face, a facts line, and an arrival beat when the brain is in. This is the pure part: which
//  phase a load is in, what M1K3 says in it, and how many blocks are lit.
//
//  Kev, 2026-12-02, on the 1.6.1 candidate: the download row "is not on brand tho, or a moment of joy... perhaps it
//  should sit below the 3D Avatar - and use our pixelated font, with clear animated narrations, and reduce cognitive
//  load". One line at a time is how "animated" and "less to read" sit together: the narration rotates, it never stacks.
//
//  Every line is true and app-written (the pixel face's house rule, `BrainWordmark.suitsPixelFace`): what is happening,
//  that the brain works offline once it lands, that it stays on the device, and that it sees photos only when it does.
//  No progress claims beyond the bar and the facts line, which carry the numbers.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.8 (pure and tested; the feel is verify-in-the-hand).
//  Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-12-02 (pre-push review) — `BrainArrivalTracker`, the load → walk / settle /
//  arrive rule, moved here from ChatScreen so AppCore drives it and it is tested. Confidence 0.85.
//

import M1K3Inference

public enum BrainArrival {
    public enum Phase: Equatable, Sendable {
        /// Bytes are coming: the bar has a number.
        case fetching(fraction: Double)
        /// The bytes are in (or were on disk) and the brain is loading into memory: no honest number.
        case waking
        /// The brain just became ready: a short beat before the row goes.
        case arrived
    }

    /// Blocks in the bar. Twenty is 5% a block: a 975 MB download lights one every ~49 MB.
    public static let blockCount = 20

    /// How long one narration line stands before the next types on.
    public static let linePeriod: Duration = .seconds(5)

    /// One letter of a narration line typing on.
    public static let typingStep: Duration = .milliseconds(45)

    /// How long the arrival beat ("Lil is ready", the full bar) holds before the row goes.
    public static let arrivalHold: Duration = .milliseconds(1800)

    /// The phase a load is in, or nil when there is no download moment to show (idle, ready, failed: a failure has
    /// its own row with Try again).
    public static func phase(for load: ModelLoadState) -> Phase? {
        switch load {
        case let .downloading(fraction) where fraction < 1: .fetching(fraction: fraction)
        case .downloading, .preparing: .waking
        case .idle, .ready, .failed: nil
        }
    }

    /// What M1K3 says in a phase, in order. Fetching rotates through these; waking and arrival are one line each.
    /// `name` is the brain's short name (Lil, Mini, Big), kept untranslated.
    public static func lines(for phase: Phase, name: String, sees: Bool) -> [String] {
        switch phase {
        case .fetching:
            var lines = [
                String(localized: "Fetching \(name)", bundle: .module,
                       comment: "Pixel-font narration while a brain downloads. %@ is the brain's name (Lil, Mini, Big): keep it untranslated. 28 characters at most, no full stop."),
                String(localized: "Works offline once it lands", bundle: .module,
                       comment: "Pixel-font narration while a brain downloads: once downloaded, it needs no connection. 28 characters at most, no full stop."),
                String(localized: "It stays on this device", bundle: .module,
                       comment: "Pixel-font narration while a brain downloads: the brain lives on this phone or iPad. 28 characters at most, no full stop."),
            ]
            if sees {
                lines.insert(
                    String(localized: "\(name) can see photos too", bundle: .module,
                           comment: "Pixel-font narration while a brain that understands images downloads. %@ is the brain's name: keep it untranslated. 28 characters at most, no full stop."),
                    at: 2
                )
            }
            return lines
        case .waking:
            return [String(localized: "Waking \(name)", bundle: .module,
                           comment: "Pixel-font narration while a downloaded brain loads into memory. %@ is the brain's name: keep it untranslated. 28 characters at most, no full stop.")]
        case .arrived:
            return [String(localized: "\(name) is ready", bundle: .module,
                           comment: "Pixel-font line when a brain has finished loading. %@ is the brain's name: keep it untranslated. 28 characters at most, no full stop.")]
        }
    }

    /// Lit blocks for a fraction: one as soon as bytes move (a started download never shows an empty bar), all of
    /// them only at 1, clamped either side.
    public static func litBlocks(_ fraction: Double) -> Int {
        guard fraction > 0 else { return 0 }
        guard fraction < 1 else { return blockCount }
        return min(blockCount - 1, max(1, Int(fraction * Double(blockCount))))
    }

    /// The bar's number, with `ModelLoadState`'s rule: a started download under half a percent reads "<1%".
    public static func percentLabel(_ fraction: Double) -> String {
        ModelLoadState.percentLabel(fraction)
    }
}

/// What a brain-load change means for the avatar and the arrival beat. Lives in the core, not the view: a view mounted
/// mid-download missed the start, and one gone when the load ended left the avatar walking (the #929-stack review).
public struct BrainArrivalTracker: Sendable, Equatable {
    public enum Effect: Sendable, Equatable {
        /// A load is running: the avatar walks.
        case fetching
        /// The load ended (ready, failed, abandoned): the walk stops.
        case settled
        /// It ended ready after bytes came this load: the beat. A warm from disk never earns it.
        case arrived
    }

    private var fetchedBytes = false

    public init() {}

    public mutating func loadChanged(from old: ModelLoadState, to new: ModelLoadState) -> [Effect] {
        if new.isActive {
            if new.fraction != nil { fetchedBytes = true }
            return [.fetching]
        }
        defer { fetchedBytes = false }
        guard old.isActive else { return [] }
        return new == .ready && fetchedBytes ? [.settled, .arrived] : [.settled]
    }
}
