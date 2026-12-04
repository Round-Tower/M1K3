//
//  DocumentsView.swift
//  M1K3App
//
//  See and manage what M1K3 remembers: the indexed items, newest first, with a
//  delete affordance and a quarantine toggle. Thin UI over AppEnvironment.documents()
//  / deleteDocument() / tagDocument() (which wrap the tested KnowledgeStore methods).
//
//  Quarantine doctrine: items tagged .quarantined are stored and embedded normally
//  but invisible to every retrieval surface (search, grounding, listing, MCP).
//  This view is the ONLY place users can quarantine or restore items. The
//  show-internal toggle reveals the quarantined section; quarantined items are
//  shown muted with a lock icon so their status is unambiguous.
//
//  Restore always targets .document — the original kind is not persisted at the
//  item level. In practice quarantined items are always .document (QA notes,
//  canary honeypots); .call items restored here still expose their content
//  correctly, just with a "document" kind label.
//
//  Signed: Kev + claude-sonnet-4-6, 2026-07-14, Confidence 0.85 (store layer
//  unit-pinned; UI is verify-by-launch). Prior: Kev + claude-opus-4-8, 2026-06-06.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — Photo rows (caption memory): `photo` icon, "Photo" label, no
//  quarantine button (restore would make it Spotlight-donatable), privacy line in the empty state. TDD_SKIP: view
//  body.
//  Review: Kev + claude-fable-5.2, 2026-11-13 — the lock toggle is named for VoiceOver with the words its tooltip already used. Lint-driven (`accessibility_label_for_image` / `accessibility_trait_for_button`, on since this PR); not yet heard in VoiceOver.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the item and chunk counts are inflected keys, not
//  English plural ternaries. English unchanged (renders byte-identical for 0, 1, 2, 21, 1234).
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 23 and 28) — rows read their chunk count
//  from a map loaded once per reload (it was a query per row per body pass), and picked files ingest one after
//  another. Confidence 0.8, not tried by launch.

import M1K3Knowledge
import SwiftUI
import UniformTypeIdentifiers

struct DocumentsView: View {
    @Environment(AppEnvironment.self) private var env

    @State private var docs: [KnowledgeItem] = []
    @State private var quarantinedDocs: [KnowledgeItem] = []
    /// Chunk count per document, read once per `reload()`: the rows never query the store from `body`.
    @State private var chunkCounts: [UUID: Int] = [:]
    @State private var showInternal = false
    @State private var showImporter = false

    var body: some View {
        VStack(spacing: 0) {
            header
            let hasContent = !docs.isEmpty || (showInternal && !quarantinedDocs.isEmpty)
            if !hasContent {
                ContentUnavailableView {
                    Label("Nothing remembered yet", systemImage: "tray")
                } description: {
                    Text("Drop or import a PDF or text file and it'll appear here. Photos you ask me to remember appear too; their descriptions stay on this device.")
                }
            } else {
                List {
                    ForEach(docs) { doc in
                        DocumentRow(
                            doc: doc,
                            chunks: chunkCounts[doc.id] ?? 0,
                            onDelete: { delete(doc) },
                            onTag: { quarantine(doc) }
                        )
                    }
                    if showInternal && !quarantinedDocs.isEmpty {
                        Section {
                            ForEach(quarantinedDocs) { doc in
                                DocumentRow(
                                    doc: doc,
                                    chunks: chunkCounts[doc.id] ?? 0,
                                    onDelete: { delete(doc) },
                                    onTag: { restore(doc) }
                                )
                            }
                        } header: {
                            Label("Internal — hidden from AI", systemImage: "lock.fill")
                                .font(.caption)
                                .foregroundStyle(.readableSecondary)
                        }
                    }
                }
                .listStyle(.inset)
                .accessibilityLabel("Documents")
                .scrollContentBackground(.hidden)
            }
        }
        .onAppear { reload() }
        // Import lives WITH Documents now (not only on the chat toolbar,
        // which vanished on this destination) — the same file types the
        // global drop-to-ingest accepts. Reloads after each ingest so a
        // freshly-added doc appears without leaving the view.
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: [.pdf, .plainText, .text, .rtf],
            allowsMultipleSelection: true
        ) { result in
            if case let .success(urls) = result {
                // One task, one file at a time: a task per file let the first to finish clear the busy
                // state while the others were still reading (the same serial shape as the chat drop).
                Task {
                    for url in urls {
                        await env.ingest(url: url)
                        reload()
                    }
                }
            }
        }
    }

    private var header: some View {
        HStack {
            Label("Documents", systemImage: "books.vertical")
                .font(.pixelTitle)
            Spacer()
            Text("^[\(docs.count) item](inflect: true)")
                .font(.caption.monospacedDigit())
                .foregroundStyle(.readableSecondary)
            Button {
                showInternal.toggle()
                reload()
            } label: {
                Image(systemName: showInternal ? "lock.open" : "lock")
                    .accessibilityLabel(showInternal ? "Hide internal items" : "Show quarantined items")
            }
            .buttonStyle(.borderless)
            .help(showInternal ? "Hide internal items" : "Show quarantined items")
            // An icon, so `.secondary` (3:1 is its bar): the wide gap to primary is the on/off cue.
            .foregroundStyle(showInternal ? Color.primary : Color.secondary)
            .accessibilityAddTraits(showInternal ? .isSelected : [])
            Button { showImporter = true } label: {
                Label("Import", systemImage: "doc.badge.plus")
            }
            .buttonStyle(.borderless)
            .help("Add a PDF or text file")
        }
        .padding(16)
    }

    private func reload() {
        docs = env.documents()
        quarantinedDocs = showInternal ? env.documents(kind: .quarantined) : []
        chunkCounts = env.chunkCounts()
    }

    private func delete(_ doc: KnowledgeItem) {
        env.deleteDocument(id: doc.id)
        reload()
    }

    private func quarantine(_ doc: KnowledgeItem) {
        env.tagDocument(id: doc.id, kind: .quarantined)
        reload()
    }

    private func restore(_ doc: KnowledgeItem) {
        env.tagDocument(id: doc.id, kind: .document)
        reload()
    }
}

private struct DocumentRow: View {
    let doc: KnowledgeItem
    let chunks: Int
    let onDelete: () -> Void
    let onTag: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(.tint)
                .opacity(doc.kind == .quarantined ? 0.4 : 1.0)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(doc.title)
                    .lineLimit(1)
                    .foregroundStyle(doc.kind == .quarantined ? Color.readableSecondary : Color.primary)
                Text("\(kindLabel) · ^[\(chunks) chunk](inflect: true)")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.readableSecondary)
            }
            Spacer()
            // A Photo has no quarantine: restoring re-tags to .document, which is
            // donatable -- the caption's title would land in Spotlight. Delete is its off switch.
            if doc.kind != .image {
                Button(action: onTag) {
                    Image(systemName: doc.kind == .quarantined ? "lock.open" : "lock")
                }
                .buttonStyle(.borderless)
                .help(doc.kind == .quarantined ? "Restore to documents" : "Quarantine (hidden from AI)")
                .accessibilityLabel(
                    doc.kind == .quarantined
                        ? "Restore \(doc.title)"
                        : "Quarantine \(doc.title)"
                )
            }
            Button(role: .destructive, action: onDelete) {
                Image(systemName: "trash")
            }
            .buttonStyle(.borderless)
            .help(doc.kind == .image ? "Forget this photo" : "Delete this document")
            .accessibilityLabel("Delete \(doc.title)")
        }
        .padding(.vertical, 4)
    }

    private var kindLabel: String {
        switch doc.kind {
        default: doc.kind.displayLabel
        }
    }

    private var icon: String {
        switch doc.kind {
        case .call: "phone"
        case .note: "note.text"
        case .memory: "brain"
        case .quarantined: "lock.doc"
        case .image: "photo"
        default: "doc.text"
        }
    }
}
