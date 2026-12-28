//
//  MemoriesScreen.swift
//  M1K3iOS / M1K3visionOS
//
//  The temporal memory graph, on mobile: a live fact count and a hybrid recall
//  search (FTS + cosine, RRF-fused with a similarity cutoff — the same MemoryStore
//  query the MCP recall_memory tool runs). Read-only for v1; capture happens
//  through chat auto-distillation, not a form.
//
//  Signed: Kev + claude-opus-4-8, 2026-07-06, Confidence 0.75. Prior: Unknown.
//
//  Review: Kev + claude-fable-5.1, 2026-09-03 — cognitive-load cut: the description shows only while empty and lost its
//  privacy clause (Settings carries the guarantee; the search prompt carries the instruction).
//
//  Review: Kev + claude-opus-5, 2026-09-13 — the row caption is the Mac's provenance label + date, not the raw
//  `source` tag (the App Store plate showed "demo:screengrab"; real rows read "distilled"). Confidence now 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-03 — the memories screengrab plate runs `ScreengrabHarness.memoryQuery` on
//  appear (a broad recall), so App Preview footage shows the persona without typing. Inert otherwise. Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` to `.readableSecondary`
//  (ReadableSecondary.swift), as on the Mac in #831. Not yet measured on the phone at the time of writing.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — an empty search lists every memory, newest first (it showed only a
//  count, while the store page says "You can read every memory"). The harness's search on open is gone with it.
//  Confidence 0.85, checked on iPhone and iPad simulators.

import M1K3Knowledge
import M1K3Memory
import SwiftUI

struct MemoriesScreen: View {
    @Environment(AppCore.self) private var core
    @State private var query = ""
    @State private var hits: [MemoryHit] = []
    /// Every live memory, newest first; nil until the first read lands, so the empty state never flashes.
    @State private var memories: [Memory]?
    @State private var revision: MemoryRevision?
    @State private var searching = false

    var body: some View {
        List {
            if !query.isEmpty {
                ForEach(hits) { hit in
                    row(hit.memory)
                }
            } else if let memories, !memories.isEmpty {
                // The whole list (the store page: "You can read every memory"), and the count over it.
                Section {
                    ForEach(memories) { memory in
                        row(memory)
                    }
                } header: {
                    Text("\(memories.count) memories")
                }
            }
        }
        .overlay { unavailable }
        .navigationTitle("Memories")
        // What a person already gets, coming from Settings (inline). Said here because the capture harness pushes
        // both screens at once, and the large title that came with it sat on the count.
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, prompt: "Recall a memory")
        .onSubmit(of: .search) { Task { await search() } }
        .onChange(of: query) { _, new in if new.isEmpty { hits = [] } }
        // A fact is distilled a moment after the chat it came from, so this screen can be open when it lands.
        .task {
            while !Task.isCancelled {
                await loadIfChanged()
                try? await Task.sleep(for: .seconds(3))
            }
        }
    }

    /// What stands in for the rows when there are none to show; nothing while the first read is on its way.
    @ViewBuilder
    private var unavailable: some View {
        if core.memoryStore == nil {
            ContentUnavailableView(
                "Memory unavailable",
                systemImage: "brain",
                description: Text("M1K3's memory store couldn't open on this device.")
            )
        } else if !query.isEmpty {
            if hits.isEmpty, !searching {
                ContentUnavailableView.search(text: query)
            }
        } else if let memories, memories.isEmpty {
            ContentUnavailableView {
                Label("\(memories.count) memories", systemImage: "brain")
            } description: {
                // Distillation is live on mobile (AppCore wires the shared MemoryDistillationCoordinator).
                Text("Memories build up as you chat.")
            }
        }
    }

    private func row(_ memory: Memory) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(memory.text).font(.body)
            // The Mac's row caption: provenance in words + the date,
            // never the raw `source` tag ("distilled", or a harness
            // stamp like "demo:screengrab" in a store screenshot).
            Text(Self.caption(for: memory))
                .font(.caption2)
                .foregroundStyle(.readableSecondary)
        }
    }

    /// Off the main actor, and only when the store's cheap change-signal moved.
    private func loadIfChanged() async {
        guard let store = core.memoryStore else { return }
        let seen = revision
        let loaded: (MemoryRevision, [Memory])? = await Task.detached(priority: .userInitiated) {
            guard let now = try? store.revision(), now != seen, let every = try? store.everyMemory() else { return nil }
            return (now, every)
        }.value
        guard let loaded, !Task.isCancelled else { return }
        (revision, memories) = (loaded.0, loaded.1)
    }

    /// Mirrors the Mac's `MemoryProvenance.label` (MemoriesView) — the iOS
    /// shell doesn't compile the Mac target, so the three strings live here too.
    static func caption(for memory: Memory) -> String {
        let label = switch MemoryProvenance(source: memory.source) {
        case .youToldMe: String(localized: "you told me")
        case .iNoticed: String(localized: "I noticed")
        case .remembered: String(localized: "remembered")
        }
        return "\(label) · \(memory.createdAt.formatted(date: .abbreviated, time: .omitted))"
    }

    private func search() async {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, let memoryStore = core.memoryStore else { return }
        searching = true
        defer { searching = false }
        do {
            let vector = try await core.embedder.embedQuery(text)
            // Recall bar follows the embedder's cone — mobile ships hashing,
            // whose measured floor is far below the qwen default this call
            // would otherwise inherit (EmbedderFloors, 2026-07-31).
            hits = try memoryStore.recall(
                query: text, queryVector: vector, limit: 20,
                threshold: EmbedderFloors.forFingerprint(core.embedder.fingerprint).memory
            )
        } catch {
            hits = []
        }
    }
}
