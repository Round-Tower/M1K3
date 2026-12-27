//
//  FieldReportSheet.swift
//  M1K3App
//
//  The "Send this exchange to Round Tower?" sheet (#708), in the shape of the Private Cloud
//  Compute consent sheet: one sentence on what leaves and where, the EXACT body in an editable
//  field (trim it, take a word out, add one), and three honest buttons — keep it on this Mac,
//  copy it instead, or send it by email. Nothing leaves until Send, and then only through the
//  user's own mail app; M1K3 makes no connection. Every send shows this sheet: there is no
//  once-and-remember here, by design.
//
//  App glue, committed with TDD_SKIP: the body and the link are M1K3Diagnostics' and pinned
//  there; FieldReportScanTests pins that this is the only caller of FieldReporter.send.
//
//  Signed: Kev + claude-fable-5.1, 2026-10-26, Confidence 0.7 (verify-by-launch owed: the sheet,
//  the mail app's compose window, the clipboard fallback — UNVERIFIED this run).
//  Prior: none (new file).
//  Review: Kev + claude-fable-5.1, 2026-10-26 (pre-push review fold) — the sentence names the note and says the
//  answer may quote what M1K3 read; a could-not-open outcome with its own caption. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (code-review fold) — the sentence says what Round Tower does
//  with it (reads it to fix what went wrong, may rewrite it as a made-up test case, deletes it on request:
//  the wording is Kev's to rule on); the outcomes are `MailHandoff.Outcome`. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-27 (bot review fold) — Send no longer closes the sheet on `.opened`:
//  that is Launch Services accepting the link, and a Mail with no account opens its setup instead of a compose
//  window, which lost the edited text. The sheet stays open with a caption until Done (nothing put on the
//  clipboard unasked). Copy and Send are off while the editor is blank. Confidence 0.7 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-29 — Send gives up Return after its first hand-off: the sheet stays
//  open, and a second Return opened a second email. The button still sends on a click. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #750's snag report rides this sheet: `draft.kind` picks the title
//  and the one sentence on what leaves; Copy, Send, the clipboard rules and Return-once are shared. Confidence 0.7.
//
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: claude-opus-5-5, 2026-11-21 — the snag intro names the brain errors the body now carries (privacy copy:
//  the new key is held in English until a native reader approves it). Confidence 0.85.

import M1K3Diagnostics
import SwiftUI

struct FieldReportSheet: View {
    let draft: FieldReportDraft
    let onDone: () -> Void

    @State private var text: String
    /// What happened after Copy or Send. The sheet stays open after either, to say so.
    @State private var caption: String?
    /// Send has handed the message off once. The sheet stays open, so Return must not send it again.
    @State private var sent = false

    /// Nothing to copy or send: an emptied editor would clear the clipboard or mail a blank message.
    private var isBlank: Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    init(draft: FieldReportDraft, onDone: @escaping () -> Void) {
        self.draft = draft
        self.onDone = onDone
        _text = State(initialValue: draft.body)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            switch draft.kind {
            case .exchange:
                Label("Send this exchange to Round Tower?", systemImage: "envelope")
                    .font(.title3.weight(.semibold))
                Text("""
                This is the whole message: your message, M1K3's answer, your note, the brain and the app version — \
                nothing else from this Mac, though the answer may quote what M1K3 read to write it. \
                It goes to \(FieldReporter.recipient) from your own mail app, which opens with it filled in. \
                M1K3 sends nothing itself. Round Tower reads it to fix what went wrong, may rewrite it as a \
                made-up test case, and deletes it if you ask. Change anything below first if you like.
                """)
                .fixedSize(horizontal: false, vertical: true)
            case .snag:
                Label("Send a short report to Round Tower?", systemImage: "envelope")
                    .font(.title3.weight(.semibold))
                Text("""
                This is the whole message: that M1K3 didn't close cleanly last time, when that session began and the next \
                launch noticed, what M1K3 was doing, the brain, the model of this Mac, the app and macOS versions, and any crash \
                summaries and brain errors this Mac kept. \
                Nothing you typed or said goes with it. It goes to \(FieldReporter.recipient) from your own mail app, which opens \
                with it filled in. M1K3 sends nothing itself. Round Tower reads it to find what went wrong, and \
                deletes it if you ask. If you remember what you were doing, add it at the top: that helps most.
                """)
                .fixedSize(horizontal: false, vertical: true)
            }

            TextEditor(text: $text)
                .font(.callout)
                .frame(minHeight: 240)
                .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(.quaternary))
                .accessibilityLabel("The exact text that will be sent")

            if let caption {
                Text(caption)
                    .font(.caption)
                    .foregroundStyle(.readableSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            HStack {
                Spacer()
                Button(caption == nil ? "Keep it on this Mac" : "Done", role: .cancel, action: onDone)
                    .keyboardShortcut(.cancelAction)
                Button("Copy instead") {
                    FieldReporter.copy(text)
                    caption = "Copied. Nothing was sent — paste it wherever you like."
                }
                .disabled(isBlank)
                Button("Send by email") {
                    sent = true
                    switch FieldReporter.send(subject: draft.subject, body: text) {
                    case .opened:
                        // Accepted is not a compose window (a Mail with no account opens its
                        // setup), so the text stays here until the user is done with it.
                        caption = """
                        Your mail app should now show it, addressed and filled in; it goes when you send it \
                        there. If no message appeared, Copy instead still has the text.
                        """
                    case .copiedTruncated:
                        caption = """
                        Your mail app opened with the start of it. The message was too long for one link, \
                        so the full text is on your clipboard — paste it in before you send.
                        """
                    case .copiedNoMailClient:
                        caption = """
                        No mail app is set up on this Mac. The full text is on your clipboard — \
                        paste it into an email to \(FieldReporter.recipient).
                        """
                    case .copiedCouldNotOpen:
                        caption = """
                        Your mail app didn't open the message — the link may be too long for it. The full text \
                        is on your clipboard; paste it into an email to \(FieldReporter.recipient).
                        """
                    }
                }
                .disabled(isBlank)
                .keyboardShortcut(sent ? nil : .defaultAction)
                .buttonStyle(.glassProminent)
            }
        }
        .padding(20)
        .frame(width: 560)
    }
}
