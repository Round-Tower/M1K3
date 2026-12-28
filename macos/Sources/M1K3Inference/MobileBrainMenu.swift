//
//  MobileBrainMenu.swift
//  M1K3Inference
//
//  Which brains the iOS/iPadOS/visionOS shell may LIST on this device, and which
//  to recommend. Before this, onboarding and Settings hard-coded [.mini, .lil]:
//  an iPad with no Apple Intelligence was shown Mini anyway (it could never
//  answer), a 3 GB iPad saw Lil dimmed behind a memory badge, and the paired
//  Mac's brain — the only thing that device can actually run — was not on the
//  menu at all (Kev's iPad, QA pass 2026-09-05). Pure so the whole table is
//  `swift test`-able; the shell supplies live AFM availability + RAM.
//
//  Rules:
//    · One Mini per device (`BrainTier.offered(afm:)`): Apple's when it can serve
//      (`.available`, and `.notReady` — a transient sync), pocket (LFM2.5-1.2B)
//      whenever it is `.blocked` — either reason; the Settings hint still points
//      a user-fixable block at the switch. Pocket has its own mobile floor.
//    · Lil is listed only when it clears the mobile memory floor (BrainTier).
//    · Big is never listed on mobile (the floor is infinite there).
//    · Brain at Home is ALWAYS listed, last — pairing is a real choice on every
//      device, and on a device with no local brain it is the way in.
//    · The recommendation is the mobile ladder's tier when it is listed, else
//      the best local tier that is, else Brain at Home.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-05, Confidence 0.85 (pinned by
//  MobileBrainMenuTests; the device-shape assumptions come from Kev's iPad
//  8th gen + iPhone 17 Pro). Prior: none (new file).
//  Review: Kev + claude-fable-5.1, 2026-09-05 — `hasLocalBrain` (backed by `note`): the shell auto-activates a paired
//  Mac when it is false. Confidence now 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — options come from `BrainTier.offered(afm:)` filtered by the mobile
//  floor (Big never); a blocked device gets pocket as its Mini, Lil recommended over pocket where memory allows;
//  `localFallback` falls back to pocket. The 3 GB A12 class is still Home-only (pocket's 3.5 GB floor). Confidence
//  now 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-06 (2) — `resolve(…active:)` keeps the serving tier listed through the
//  notReady window (the Mac switcher's fix, PR #234 review 6). Confidence now 0.9.
//  Review: Kev + claude-fable-5.2, 2026-12-28 — `startHintTier`: a newcomer shown Mini and Lil was told nothing
//  (#919; `recommended` has had no reader in any view since the badge went, #585). It names the quickest start, the
//  listed local brain with the least to download, and is nil with one local card or while Apple Intelligence is
//  still getting ready. A pre-push review caught the first draft passing `recommended` through: that told a roomy
//  phone without Apple Intelligence to start with a 3 GB download. `recommended` itself is unchanged. Confidence 0.8.
//

import Foundation

/// One row of the mobile brain menu.
public enum MobileBrainOption: Equatable, Sendable, Hashable, Identifiable {
    case tier(BrainTier)
    case brainAtHome

    public var id: String {
        switch self {
        case let .tier(tier): tier.rawValue
        case .brainAtHome: "home"
        }
    }
}

public struct MobileBrainMenu: Equatable, Sendable {
    /// The rows to show, in order. Never empty — Brain at Home is always last.
    public let options: [MobileBrainOption]
    /// The ladder's pick: capability first where memory allows. No view badges it since 2026-10-12 (#585).
    public let recommended: MobileBrainOption
    /// The brain first run suggests starting with, or nil when there is nothing to suggest: one local card, Home
    /// only, or Apple Intelligence still getting ready (its Mini could not answer yet). It is the QUICKEST start,
    /// the listed local brain with the least to download, which is not always `recommended`: a roomy phone
    /// without Apple Intelligence is recommended Lil (about 3 GB) and is told to start with its smaller Mini.
    /// Said as a quiet line, not as a badge on a card.
    public let startHintTier: BrainTier?
    /// The local tier a "Mini can't run here" hint should point at, or nil when
    /// pairing with a Mac is the only alternative.
    public let localFallback: BrainTier?
    /// One plain-words line when this device can run NO local brain, else nil.
    public let note: String?

    /// False when Home is the only row: the shell then activates a paired Mac
    /// on its own (after pairing, and at launch) instead of leaving the device on
    /// a Mini that can never answer (Kev's iPad, round 3).
    /// The words a hint uses for `localFallback` — pocket is ALSO called "Mini",
    /// so "choose Mini" beside an unready Mini would read as nonsense; name it
    /// by what it is (PR #234 review 12). `verb` is the hint's own ("choose",
    /// "pick"); nil when there is no local fallback.
    public func localFallbackPhrase(verb: String) -> String? {
        localFallback.map { tier in
            tier == .pocket ? "download M1K3's own Mini" : "\(verb) \(tier.displayName)"
        }
    }

    public var hasLocalBrain: Bool {
        note == nil // one truth table: `resolve` sets the note exactly when no tier is listed
    }

    /// The listed local brain with the least to download (Apple's Mini has nothing to download), when there is a
    /// choice to make and every card can answer once picked.
    private static func quickestStart(among options: [MobileBrainOption], afm: AFMAvailability) -> BrainTier? {
        let local = options.compactMap { if case let .tier(tier) = $0 { tier } else { nil } }
        guard local.count > 1, afm != .notReady else { return nil }
        return local.min { ($0.approxDownloadMB ?? 0) < ($1.approxDownloadMB ?? 0) }
    }

    /// `active` is the tier answering right now: kept listed even when the
    /// offered set would drop it (the `.notReady` window after Apple
    /// Intelligence is switched on while pocket serves) — Settings must never
    /// show no row for the brain that is answering.
    public static func resolve(
        afm: AFMAvailability, physicalMemoryGB gigabytes: Double, active: BrainTier? = nil
    ) -> MobileBrainMenu {
        // One Mini per device (BrainTier.offered): AFM's when it can serve,
        // pocket (LFM2.5-1.2B) when Apple Intelligence is blocked. Big never
        // fits a mobile budget; Lil needs its 8 GB floor.
        let offered = active.map { BrainTier.offered(afm: afm, including: $0) } ?? BrainTier.offered(afm: afm)
        var options: [MobileBrainOption] = offered
            .filter { $0 != .big && $0.isSelectable(forPhysicalMemoryGB: gigabytes, platform: .mobile) }
            .map(MobileBrainOption.tier)
        options.append(.brainAtHome)

        let ladder = MobileBrainOption.tier(
            BrainTier.recommended(forPhysicalMemoryGB: gigabytes, platform: .mobile, afm: afm)
        )
        // A roomy device without Apple Intelligence gets Lil over pocket —
        // capability first where the memory allows it.
        // Not blocked → the ladder's Mini is always listed, so the second arm
        // covers every remaining case (review 10: the old Lil fallback was dead).
        let recommended: MobileBrainOption = if options.contains(.tier(.lil)), afm.isBlocked {
            .tier(.lil)
        } else if options.contains(ladder) {
            ladder
        } else {
            .brainAtHome
        }

        let hasLocal = options.contains { if case .tier = $0 { true } else { false } }
        let device = HostPlatform.thisDevice
        let sentenceDevice = device.prefix(1).uppercased() + device.dropFirst()
        return MobileBrainMenu(
            options: options,
            recommended: recommended,
            startHintTier: quickestStart(among: options, afm: afm),
            localFallback: options.contains(.tier(.lil)) ? .lil
                : options.contains(.tier(.pocket)) ? .pocket : nil,
            note: hasLocal ? nil : "\(sentenceDevice) can’t run a brain of its own — use your Mac’s over Wi‑Fi."
        )
    }
}
