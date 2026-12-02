//
//  LibraryScreen.swift (was DocumentsScreen.swift)
//  M1K3iOS / M1K3visionOS
//
//  The RAG corpus, on mobile: list indexed documents, import a PDF/text file, and
//  delete. Ingest runs the SAME DocumentIngester the Mac app uses (embed → chunk →
//  index), so anything added here becomes retrievable by the chat's grounding.
//
//  Signed: Kev + claude-opus-4-8, 2026-07-06, Confidence 0.8. Prior: Unknown.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — cognitive-load cut: the empty-state description says what goes here,
//  not how to do it — the button does that.
//
//  Review: Kev + claude-fable-5.1, 2026-10-09 — Photo rows (caption memory): `photo` icon + accessibility label,
//  privacy line in the empty state. TDD_SKIP: view body.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` to `.readableSecondary`
//  (ReadableSecondary.swift), as on the Mac in #831. A row is one accessibility element and its date is `.caption`
//  (the phone audit: hit area too small, text that does not scale at `.caption2`). Not yet measured on the phone at
//  the time of writing.
//  Review: Kev + claude-opus-5.5, 2026-12-02 (Kev: Documents "also includes chats… on iOS it's not very usable or helpful
//  right now") — it is the Library now: shelves (Files, Photos, Calls, Conversations from `LibraryShelf`, tested),
//  search over titles, and a reader behind each row. Memories are not listed (their corpus twins were 84 of the 86
//  rows on Kev's phone; they live in Memories). Confidence 0.7 until it has been used in the hand.

import M1K3Knowledge
import SwiftUI
import UniformTypeIdentifiers

struct LibraryScreen: View {
    @Environment(AppCore.self) private var core
    @State private var items: [KnowledgeItem] = []
    @State private var importing = false
    @State private var query = ""

    var body: some View {
        Group {
            if items.isEmpty {
                ContentUnavailableView {
                    Label("Nothing to read yet", systemImage: "books.vertical")
                } description: {
                    // M1K3's own voice, two short lines (Kev, 2026-12-02: "fix the empty state wordings").
                    Text("Add a PDF or text file and I'll answer from it. Photos you ask me to remember land here too.")
                } actions: {
                    Button("Add a file") { importing = true }
                        .buttonStyle(.borderedProminent)
                }
            } else {
                let shelves = LibraryShelf.group(items, matching: query)
                List {
                    ForEach(shelves, id: \.shelf) { shelf in
                        Section(shelf.shelf.title) {
                            ForEach(shelf.items) { item in
                                NavigationLink {
                                    LibraryItemScreen(item: item) { refresh() }
                                } label: {
                                    row(item)
                                }
                            }
                            .onDelete { offsets in delete(offsets.map { shelf.items[$0] }) }
                        }
                    }
                }
                .overlay {
                    if shelves.isEmpty {
                        ContentUnavailableView.search(text: query)
                    }
                }
                .searchable(text: $query, prompt: Text("Search the Library"))
            }
        }
        .navigationTitle("Library")
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { importing = true } label: { Label("Add a file", systemImage: "plus") }
            }
        }
        .fileImporter(
            isPresented: $importing,
            allowedContentTypes: [.pdf, .plainText, .text],
            allowsMultipleSelection: false
        ) { result in
            guard case let .success(urls) = result, let url = urls.first else { return }
            Task {
                await core.ingest(url: url)
                refresh()
            }
        }
        .overlay(alignment: .bottom) {
            if let status = core.lastIngestStatus {
                Text(status)
                    .font(.caption)
                    .padding(10)
                    .m1k3Glass(cornerRadius: 12)
                    .padding()
            }
        }
        .onAppear(perform: refresh)
    }

    private func row(_ item: KnowledgeItem) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(item.title).font(.body).lineLimit(2)
            Text(item.createdAt, format: .dateTime.day().month().year())
                .font(.caption)
                .foregroundStyle(.readableSecondary)
        }
        // One element a row: on the phone the audit found the title and the date as
        // two separate targets, each too small to hit.
        .accessibilityElement(children: .combine)
    }

    private func refresh() {
        items = core.libraryItems()
    }

    private func delete(_ doomed: [KnowledgeItem]) {
        for item in doomed {
            core.deleteDocument(id: item.id)
        }
        refresh()
    }
}

/// One item, read: its text in full (a photo's is the description M1K3 wrote), selectable, with a way to remove it.
private struct LibraryItemScreen: View {
    let item: KnowledgeItem
    let onDelete: () -> Void

    @Environment(AppCore.self) private var core
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var confirmingDelete = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("\(item.kind.displayLabel) · \(item.createdAt.formatted(.dateTime.day().month().year()))")
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                Text(text)
                    .font(.body)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding()
        }
        .navigationTitle(item.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .destructiveAction) {
                Button(role: .destructive) { confirmingDelete = true } label: {
                    Label("Remove from Library", systemImage: "trash")
                }
            }
        }
        .confirmationDialog(
            "Remove “\(item.title)”?", isPresented: $confirmingDelete, titleVisibility: .visible
        ) {
            Button("Remove from Library", role: .destructive) {
                core.deleteDocument(id: item.id)
                onDelete()
                dismiss()
            }
        } message: {
            Text("M1K3 won't be able to answer from it any more.")
        }
        .task { text = core.libraryText(for: item.id) }
    }
}
