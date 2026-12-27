//
//  MemoryPocketBeat.swift
//  M1K3Avatar
//
//  Pure value for the avatar's "tuck it away" beat when M1K3 writes a durable
//  memory (#721). Privacy is structural: own-conversation writes may carry a
//  short sanitised caption, while visitor writes have no string initializer
//  and can never put a visitor's text on screen.
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.9 (pure data; the
//  companion clip + visual pulse are verify-by-launch in QA_2_0.md).
//  Prior: Unknown
//

import Foundation

public struct MemoryPocketBeat: Equatable, Sendable {
    public static let displayDuration: TimeInterval = 2.6
    public static let maxCaptionLength = 44

    public let id: UInt64
    public let isOwnConversation: Bool
    private let ownTitle: String?

    /// A fact M1K3 kept from the person's own chat, photo, or shortcut.
    public static func own(id: UInt64, title: String?) -> MemoryPocketBeat {
        MemoryPocketBeat(id: id, isOwnConversation: true, ownTitle: sanitize(title))
    }

    /// A fact a visiting agent asked M1K3 to remember — structurally carries
    /// no title or text so visitor content can never surface as a caption.
    public static func visitor(id: UInt64) -> MemoryPocketBeat {
        MemoryPocketBeat(id: id, isOwnConversation: false, ownTitle: nil)
    }

    /// Build a pocketing beat from a provenance tag, failing closed: only
    /// explicit on-device user origins (`intent:`, `chat:`, `photo:`) may show
    /// a caption; `mcp:`, `nil`, or any unknown provenance yields `.visitor`.
    public static func forProvenance(
        _ provenance: String?, id: UInt64, title: String?
    ) -> MemoryPocketBeat {
        guard isOwnProvenance(provenance) else {
            return .visitor(id: id)
        }
        return .own(id: id, title: title)
    }

    public static func isOwnProvenance(_ provenance: String?) -> Bool {
        guard let normalized = provenance?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased(),
            !normalized.isEmpty
        else {
            return false
        }
        return normalized.hasPrefix("intent:")
            || normalized.hasPrefix("chat:")
            || normalized.hasPrefix("photo:")
    }

    /// Short caption for own writes; always nil for visitor writes.
    public var visibleCaption: String? {
        isOwnConversation ? ownTitle : nil
    }

    private static func sanitize(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let collapsed = raw.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        guard !collapsed.isEmpty else { return nil }
        guard collapsed.count > maxCaptionLength else { return collapsed }
        return String(collapsed.prefix(maxCaptionLength - 1)) + "…"
    }
}
