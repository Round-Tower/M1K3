//
//  LibraryShelf.swift
//  M1K3Knowledge
//
//  The iPhone's Library (Settings ▸ Library, was Documents): what M1K3 can read from, on shelves. Files (documents,
//  kept reads, notes), Photos it was asked to remember, Calls, and Conversations brought home from another assistant.
//
//  Memories are NOT here: their corpus twins listed beside the files flooded the old flat list (Kev's phone,
//  2026-12-02: 1 document, 1 photo, 84 memory twins, which read as "chats"). They live in Memories. Hidden kinds
//  (quarantined, superseded) are never listed anywhere, here included.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.85 (pure and tested; the screen is verify-in-the-hand).
//  Prior: none (new file).
//

import Foundation

public enum LibraryShelf: CaseIterable, Sendable, Hashable {
    case files
    case photos
    case calls
    case conversations

    /// Kinds the Library leaves out, withheld in the store query so a page is never eaten by them.
    public static let excludedKinds: Set<KnowledgeKind> = KnowledgeKind.hiddenFromRetrieval.union([.memory])

    /// The shelf an item of `kind` sits on, or nil when the Library does not show it.
    public static func shelf(for kind: KnowledgeKind) -> LibraryShelf? {
        switch kind {
        case .image: .photos
        case .call: .calls
        case .conversation: .conversations
        case _ where excludedKinds.contains(kind): nil
        default: .files // documents, kept reads, notes, and any kind added later
        }
    }

    public var title: String {
        switch self {
        case .files: String(localized: "Files", bundle: .module, comment: "Library shelf: documents and kept reads")
        case .photos: String(localized: "Photos", bundle: .module, comment: "Library shelf: photos M1K3 was asked to remember")
        case .calls: String(localized: "Calls", bundle: .module, comment: "Library shelf: transcribed calls")
        case .conversations: String(localized: "Conversations", bundle: .module,
                                    comment: "Library shelf: chats brought home from another assistant's export")
        }
    }

    /// `items` on their shelves: shelves in `allCases` order and only when they hold something, newest first inside,
    /// titles matching `query` (case- and accent-insensitive; a blank query keeps everything).
    public static func group(
        _ items: [KnowledgeItem], matching query: String
    ) -> [(shelf: LibraryShelf, items: [KnowledgeItem])] {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let shown = items.filter { item in
            needle.isEmpty || item.title.range(of: needle, options: [.caseInsensitive, .diacriticInsensitive]) != nil
        }
        var byShelf: [LibraryShelf: [KnowledgeItem]] = [:]
        for item in shown {
            guard let shelf = shelf(for: item.kind) else { continue }
            byShelf[shelf, default: []].append(item)
        }
        return allCases.compactMap { shelf in
            guard let items = byShelf[shelf], !items.isEmpty else { return nil }
            return (shelf, items.sorted { $0.createdAt > $1.createdAt })
        }
    }
}
