//
//  YouSettingsPane.swift
//  M1K3App
//
//  The "You" Settings tab: the persona's About-you block, memory consent +
//  review, and how M1K3's replies are typeset. Split out of the old
//  single-Form SettingsView (2026-07-13) — see SettingsView.swift for the
//  shell.
//
//  Signed: Kev + claude-fable-5, 2026-07-13, Confidence 0.85 (a straight move
//  — every footer/copy verbatim). Prior: Kev + claude-opus-4-8
//  (SettingsView.swift lineage, 2026-06-06).
//
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: the Todos consent toggle ("M1K3 may
//  suggest todos", default ON) — fact + guarantee footer.
//  Review: Kev + claude-opus-5-5, 2026-09-23 — the Settings-screen pass: section headers are
//  SettingsHeader (icon + readable title) and caption text is callout, for readability. Confidence 0.85.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the footers that were `Text("…" + "…")` joins (a
//  verbatim String the catalog never sees) are single literals, so they extract as keys. English unchanged
//  (a script compared every merged literal with its old join: 0 of 24 differ).
//  Review: claude-opus-5-5, 2026-11-19 — the Reading preview line is `ReadingText(localized:)`, so the catalog sees it
//  (the String init rendered it verbatim). English unchanged.
//  Review: Kev + claude-opus-5.6, 2026-12-24 — one-line footers for reading and todos; what M1K3 knows and remembers keep their full words. Confidence 0.9.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — "How M1K3 talks": M1K3 or Plain (`PersonaPack`). Confidence 0.85.

import M1K3Inference
import SwiftUI

struct YouSettingsPane: View {
    @Environment(AppEnvironment.self) private var env
    @AppStorage(AppEnvironment.memoryAutoCaptureKey) private var memoryAutoCapture = true
    @AppStorage(AppEnvironment.todoSuggestionsKey) private var todoSuggestions = true
    @AppStorage(ReadingMode.storageKey) private var readingMode: ReadingMode = .standard
    @AppStorage(PersonaPack.storageKey) private var personaID = PersonaPack.default.id
    @State private var showMemories = false
    @State private var profileDraft = ""

    var body: some View {
        Form {
            aboutYouSection

            personaSection

            memorySection

            todosSection

            Section {
                Picker("Reading mode", selection: $readingMode) {
                    ForEach(ReadingMode.allCases) { mode in
                        Text(mode.displayName).tag(mode)
                    }
                }
                Text(readingMode.detail)
                    .font(.callout)
                    .foregroundStyle(.readableSecondary)
                // Live preview in the chosen mode.
                ReadingText(localized: "M1K3 keeps your words on this Mac — ask it anything.",
                            mode: readingMode)
                    .padding(.vertical, 4)
            } header: {
                SettingsHeader("Reading", systemImage: "text.book.closed")
            } footer: {
                Text("Dyslexia-friendly uses OpenDyslexic. Bionic bolds the start of each word.")
                    .font(.callout).foregroundStyle(.readableSecondary)
            }
        }
        .formStyle(.grouped)
        .scrollContentBackground(.hidden)
    }

    /// The consent surface for the persona's About-the-user block: fully
    /// visible, editable, clearable.
    private var aboutYouSection: some View {
        Section {
            TextField(
                "Tell M1K3 who you are",
                text: $profileDraft,
                axis: .vertical
            )
            .lineLimit(2 ... 5)
            .onSubmit { env.saveUserProfile(profileDraft) }
            HStack {
                Button("Save") { env.saveUserProfile(profileDraft) }
                    .buttonStyle(.glass)
                    .disabled(profileDraft == (M1K3Persona.userProfile ?? ""))
                Button("Clear", role: .destructive) {
                    profileDraft = ""
                    env.saveUserProfile(nil)
                }
                .buttonStyle(.glass)
                .disabled((M1K3Persona.userProfile ?? "").isEmpty)
            }
        } header: {
            SettingsHeader("About you", systemImage: "person.crop.circle")
        } footer: {
            Text(
                """
                What M1K3 knows about you — it rides every conversation's \
                system prompt. Stored on this machine only, never retrieved or \
                cited, yours to edit or clear.
                """
            )
            .font(.callout).foregroundStyle(.readableSecondary)
        }
        .onAppear { profileDraft = M1K3Persona.userProfile ?? "" }
    }

    /// How M1K3 talks (Kev, 2026-12-25). The rules, tools and honesty are the same for both.
    private var personaSection: some View {
        Section {
            Picker("Personality", selection: $personaID) {
                Text(verbatim: "M1K3").tag(PersonaPack.default.id)
                Text("Plain").tag(PersonaPack.plain.id)
            }
            .onChange(of: personaID) { _, id in M1K3Persona.setPack(.named(id)) }
        } header: {
            SettingsHeader("How M1K3 talks", systemImage: "bubble.left")
        } footer: {
            Text("Plain drops the jokes and the character. It starts with your next message.")
                .font(.callout).foregroundStyle(.readableSecondary)
        }
    }

    /// Memory auto-capture consent + the door to the review/forget surface.
    private var memorySection: some View {
        Section {
            Toggle("Learn from conversations", isOn: $memoryAutoCapture)
            Button("View memories…") { showMemories = true }
                .buttonStyle(.glass)
        } header: {
            SettingsHeader("Memories", systemImage: "brain.head.profile")
        } footer: {
            Text(
                """
                M1K3 extracts durable facts about you — preferences, decisions, \
                people — from conversations, on-device. Review and erase anytime.
                """
            )
            .font(.callout).foregroundStyle(.readableSecondary)
        }
        .sheet(isPresented: $showMemories) {
            MemoriesView().environment(env)
        }
    }

    /// The resident's and visitors' one write — a PROPOSAL — is consent-gated
    /// here. Fact + guarantee, nothing else (the cognitive-load rule).
    private var todosSection: some View {
        Section {
            Toggle("M1K3 may suggest todos", isOn: $todoSuggestions)
        } header: {
            SettingsHeader("Todos", systemImage: "checklist")
        } footer: {
            Text("Suggestions from M1K3 and connected agents wait in your inbox. Only you can accept or close a todo.")
                .font(.callout).foregroundStyle(.readableSecondary)
        }
    }
}
