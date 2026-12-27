//
//  SidebarView.swift
//  M1K3App
//
//  The leading NavigationSplitView column: Chat, the workspace destinations
//  (Documents/Memories/Calls — echoes the iOS shell's TabSection("Workspace")
//  grouping), and a Conversations section that IS the old HistoryView's
//  content, migrated verbatim (title/relative-date rows, active checkmark,
//  swipe/context-menu delete, the historyRevision re-render trick). History
//  as a toolbar-button-behind-a-sheet made sense when the sidebar didn't
//  exist; once navigation is always visible, "browse past conversations" is
//  just what a sidebar's own row list already is on this platform (Mail's
//  mailbox list, Notes' folder list) — a 5th parallel destination would have
//  been redundant with it.
//
//  Destinations (which stay selected + swap the detail pane) live in the
//  scrolling List; app-ACTIONS that open their own window (Settings, Agent
//  Log) live in a pinned bottom `footer` so they never read as peers of the
//  destinations and never scroll off below a long conversation list.
//
//  No .glassBackdrop() here — .listStyle(.sidebar) already paints macOS's own
//  vibrant sidebar material; stacking our own NSVisualEffectView underneath
//  would double-blur and seam at the divider for no visual gain.
//
//  Signed: Kev + claude-fable-5, 2026-07-19, Confidence 0.85 (thin view over
//  tested session logic — ChatSession+Conversations.swift's API is unchanged;
//  layout/feel verify-at-⌘R, incl. the .hiddenTitleBar top-edge gotcha the
//  trailing .inspector already hit once). Prior: Unknown
//  Review: Kev + claude-opus-5-5, 2026-09-23 — Settings moved from the footer's
//  window-launching gear to a pinned pill that SELECTS the new `.settings`
//  destination (the Settings window became a screen). Agent Log stays a window
//  action beside it. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-09-26 — the destination icons: one symbol family (bubble.left,
//  doc.text, sparkles, phone, waveform.path.ecg, checkmark.circle), grey at rest, accent only when
//  selected (`destination(_:systemImage:_:)`). Direction C of the icon mock. Confidence 0.8 (look is
//  verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the sidebar column keeps the SYSTEM show/hide toggle (the custom one in ContentView is retired) so the sidebar toggle sits at the window's left edge. Verify by launch: it must survive collapse. Confidence 0.65.
//  Review: Kev + claude-fable-5.2, 2026-11-13 — the row icon is hidden from accessibility (its title names the row). Lint-driven (`accessibility_label_for_image` / `accessibility_trait_for_button`, on since this PR); not yet heard in VoiceOver.
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: claude-opus-5-5, 2026-11-19 — l10n phase 0: `destination(_:systemImage:_:)` takes a LocalizedStringKey, so its
//  six literal titles reach the string catalog. English renders unchanged.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — New chat asks `hasMessages`: on `messages`, every streamed flush described
//  the sidebar again and read the conversation list off the disk twice, a fifth of the main thread. Confidence 0.9.

import M1K3Chat
import SwiftUI

struct SidebarView: View {
    @Environment(AppEnvironment.self) private var env
    @Environment(\.openWindow) private var openWindow
    @Binding var selection: SidebarSelection?

    var body: some View {
        List(selection: $selection) {
            destination("Chat", systemImage: "bubble.left", .chat)

            // No header text (Kev's call) — the row icons/labels carry
            // enough meaning on their own without a "Workspace" caption.
            // These are true navigation DESTINATIONS (they stay selected +
            // swap the detail pane); the app-action items (Settings/Agent
            // Log — they open a separate window and never "stay selected")
            // live in the pinned footer below, so the two kinds don't read
            // as peers.
            Section {
                destination("Documents", systemImage: "doc.text", .documents)
                destination("Memories", systemImage: "sparkles", .memories)
                destination("Calls", systemImage: "phone", .calls)
                // Promoted from the footer 2026-08-19: the Heartbeat became a
                // destination (timeline detail pane), which is precisely the
                // destination-vs-app-action line this file polices — it was on
                // the wrong side as a footer window-opener.
                destination("Heartbeat", systemImage: "waveform.path.ecg", .heartbeat)
                destination("Todos", systemImage: "checkmark.circle", .todos)
            }

            Section("Conversations") {
                let summaries = summaries // one read of the store per pass, not one per use
                if summaries.isEmpty {
                    Text("No conversations yet")
                        .font(.caption)
                        .foregroundStyle(.readableSecondary)
                } else {
                    ForEach(summaries) { summary in
                        conversationRow(for: summary)
                    }
                }
            }
        }
        .listStyle(.sidebar)
        .accessibilityLabel("Sidebar")
        // NOTE: deliberately NOT .ignoresSafeArea(.container, edges: .top)
        // here, unlike the trailing .inspector — tried it (2026-07-19), and
        // unlike the inspector's bespoke ReviewPanel, this List's own first
        // ROW slid under the traffic lights (a NavigationSplitView sidebar's
        // vibrancy already extends to the window top on its own; the
        // inspector's fix doesn't transfer — that column has no built-in
        // material). Leaving safe-area respected keeps "Chat" clear of the
        // lights; the .sidebar list style already reads correctly to the edge.
        .safeAreaInset(edge: .bottom, spacing: 0) { footer }
        // The sidebar column keeps the SYSTEM show/hide toggle: it sits at the
        // window's left edge by the traffic lights (the sidebar's mirror of the
        // Review toggle on the right) and writes through ContentView's
        // `columnVisibility` binding. The custom toggle (#68) is retired; the
        // View-menu item and ⌃⌘S come from `SidebarCommands()` in M1K3App.
        .toolbar {
            ToolbarItem(placement: .navigation) {
                Button {
                    env.chat.startNewConversation()
                    selection = .chat
                } label: {
                    Label("New chat", systemImage: "square.and.pencil")
                }
                .disabled(!env.chat.hasMessages || env.chat.isResponding)
                // ⌘N always reaches New chat even when the sidebar is
                // collapsed (narrow window) or its toolbar pencil is off-
                // screen — the input-bar pencil used to cover that, now
                // retired as a duplicate.
                .keyboardShortcut("n", modifiers: .command)
                .help("Start a fresh conversation — this one stays in Conversations (⌘N)")
            }
        }
    }

    /// A destination row. One symbol family (single-object outlines, one
    /// weight), grey at rest; only the page you're on wears the accent. Every
    /// row in accent blue made the selection hard to find (Kev, 2026-09-26:
    /// "our blue menu icons need some re-designing"; direction C of the mock).
    private func destination(_ title: LocalizedStringKey, systemImage: String, _ tag: SidebarSelection) -> some View {
        Label {
            Text(title)
        } icon: {
            Image(systemName: systemImage)
                .accessibilityHidden(true)
                .foregroundStyle(selection == tag ? AnyShapeStyle(Color.accentColor) : AnyShapeStyle(.secondary))
        }
        .tag(tag)
    }

    /// App-action items pinned to the sidebar's bottom edge — Settings and
    /// Agent Log open their OWN window/scene (they never "stay selected"
    /// like a destination), so they don't belong in the scrolling
    /// destination list where they'd (a) read as peers of Documents/
    /// Memories/Calls and (b) get pushed off-screen below a long
    /// conversation list (Kev's actual complaint). A pinned footer keeps
    /// them one glance away, always. Review panel stays toolbar-only — it's
    /// a resizable inspector beside the chat, not something you launch.
    private var footer: some View {
        VStack(spacing: 0) {
            Divider()
            HStack(spacing: 6) {
                // Settings is a destination now (2026-09-23): it selects, it
                // doesn't launch a window — a pinned pill, like Kev's reference.
                Button {
                    selection = .settings
                } label: {
                    Label("Settings", systemImage: "gearshape")
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .foregroundStyle(selection == .settings ? Color.white : Color.primary)
                        .background {
                            Capsule().fill(
                                selection == .settings ? AnyShapeStyle(Color.accentColor) : AnyShapeStyle(.quaternary)
                            )
                        }
                        .contentShape(Capsule())
                }
                .help("M1K3 settings (⌘,)")
                .accessibilityAddTraits(selection == .settings ? .isSelected : [])

                Button {
                    openWindow(id: M1K3App.agentLogWindowID)
                } label: {
                    Image(systemName: "list.bullet.rectangle")
                        .imageScale(.large)
                }
                .help("Agent Log — MCP tool calls captured from connected agents (opt-in)")
                .accessibilityLabel("Agent Log")

                Spacer()
            }
            .buttonStyle(.borderless)
            .foregroundStyle(.readableSecondary)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
        .background(.bar)
    }

    private func conversationRow(for summary: ConversationSummary) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(summary.title ?? String(localized: "New chat"))
                    .font(.body)
                    .lineLimit(1)
                Text(summary.updatedAt, format: .relative(presentation: .named))
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
            }
            Spacer()
            if summary.id == env.chat.activeConversationID {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(.tint)
                    .accessibilityLabel("Current conversation")
            }
        }
        .contentShape(Rectangle())
        .tag(SidebarSelection.conversation(summary.id))
        .disabled(env.chat.isResponding)
        .swipeActions {
            Button("Delete", role: .destructive) { env.chat.deleteConversation(summary.id) }
        }
        .contextMenu {
            Button("Delete", role: .destructive) { env.chat.deleteConversation(summary.id) }
        }
    }

    /// historyRevision is the observable invalidator — reading it here makes
    /// SwiftUI re-call conversationSummaries() after every save/title/delete.
    private var summaries: [ConversationSummary] {
        _ = env.chat.historyRevision
        return env.chat.conversationSummaries()
    }
}
