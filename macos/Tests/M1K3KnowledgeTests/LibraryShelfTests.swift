//
//  LibraryShelfTests.swift
//  M1K3KnowledgeTests
//
//  The iPhone's Library (was Documents): what M1K3 can read from, on shelves. Kev's phone, 2026-12-02: the old flat
//  list held 1 document, 1 photo and 84 memory twins, so it read as "chats" and was no use. Memories live in Memories.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-02, Confidence 0.85. Prior: none (new file).
//

import Foundation
@testable import M1K3Knowledge
import Testing

struct LibraryShelfTests {
    private static func item(_ title: String, _ kind: KnowledgeKind, daysAgo: Double = 0) -> KnowledgeItem {
        KnowledgeItem(kind: kind, title: title, createdAt: Date(timeIntervalSince1970: 1_000_000 - daysAgo * 86400))
    }

    @Test("each kind has its shelf; memories and hidden kinds are not in the Library")
    func shelves() {
        #expect(LibraryShelf.shelf(for: .document) == .files)
        #expect(LibraryShelf.shelf(for: .note) == .files)
        #expect(LibraryShelf.shelf(for: .image) == .photos)
        #expect(LibraryShelf.shelf(for: .call) == .calls)
        #expect(LibraryShelf.shelf(for: .conversation) == .conversations)
        #expect(LibraryShelf.shelf(for: .memory) == nil)
        for hidden in KnowledgeKind.hiddenFromRetrieval {
            #expect(LibraryShelf.shelf(for: hidden) == nil)
        }
        #expect(LibraryShelf.excludedKinds.contains(.memory))
        #expect(LibraryShelf.excludedKinds.isSuperset(of: KnowledgeKind.hiddenFromRetrieval))
    }

    @Test("shelves come in a fixed order, only when they hold something, newest first inside")
    func grouping() {
        let items = [
            Self.item("Old PDF", .document, daysAgo: 3),
            Self.item("Harbour photo", .image, daysAgo: 1),
            Self.item("New PDF", .document, daysAgo: 0),
            Self.item("A memory", .memory),
        ]
        let grouped = LibraryShelf.group(items, matching: "")
        #expect(grouped.map(\.shelf) == [.files, .photos])
        #expect(grouped.first?.items.map(\.title) == ["New PDF", "Old PDF"])
    }

    @Test("search matches titles, ignoring case and accents; a blank query keeps everything")
    func search() {
        let items = [Self.item("Café menu", .document), Self.item("Lifeboat rota", .document)]
        #expect(LibraryShelf.group(items, matching: "CAFE").flatMap(\.items).map(\.title) == ["Café menu"])
        #expect(LibraryShelf.group(items, matching: "  ").flatMap(\.items).count == 2)
        #expect(LibraryShelf.group(items, matching: "zebra").isEmpty)
    }

    @Test("every shelf has a title")
    func titles() {
        for shelf in LibraryShelf.allCases {
            #expect(!shelf.title.isEmpty)
        }
    }

    @Test("the store counts what the Library shows: withheld kinds are not counted")
    func storeCount() throws {
        let store = try KnowledgeStore()
        for (title, kind) in [("Doc", KnowledgeKind.document), ("Mem", .memory), ("Mem 2", .memory)] {
            let id = UUID()
            try store.index(
                item: KnowledgeItem(id: id, kind: kind, title: title),
                chunks: [KnowledgeChunk(itemID: id, ordinal: 0, content: title)], embeddings: nil
            )
        }
        #expect(try store.itemCount() == 3)
        #expect(try store.itemCount(excluding: LibraryShelf.excludedKinds) == 1)
    }
}

/// The Library's reader reads an item once: the chunker's ~200-character window overlap is stitched, as get_document
/// does (a review find: joining raw chunks printed every overlap twice).
struct LibraryReaderTextTests {
    @Test("overlapping windows of one section read once; a call keeps every segment")
    func readsOnce() {
        let id = UUID()
        // ~200 characters with no repeating period (a periodic run would also match at a shorter shift).
        // The chunker ends a window on a word boundary, so the next one carries on with a space.
        let shared = (1 ... 40).map { "w\($0)" }.joined(separator: " ")
        let first = "Opening words. " + shared
        let second = shared + " Closing words."
        let chunks = [first, second].enumerated().map {
            KnowledgeChunk(itemID: id, ordinal: $0.offset, content: $0.element)
        }
        let body = DocumentRenderer.readableBody(chunks, kind: .document)
        #expect(body == "Opening words. " + shared + " Closing words.")
        #expect(DocumentRenderer.readableBody(chunks, kind: .call) == first + "\n\n" + second)
        #expect(DocumentRenderer.readableBody([], kind: .document).isEmpty)
    }
}
