//
//  SnagReportTests.swift
//  M1K3DiagnosticsTests
//
//  The "I hit a snag last time" report (#750): when the session that didn't close began, when
//  it was noticed, the brain, the app and system versions, any crash summaries the device
//  kept, and nothing else. Like FieldReport, the stored properties ARE the contract, pinned
//  by reflection, and the body says what it leaves out. The user sees and edits it first, and
//  their own mail app sends it.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-29, Confidence 0.8 (pure; the sheet and the mail
//  hand-off are verify-by-launch). Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-10-29 — the recipient pin. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-29 (pre-push review fold) — "Brain now:" (it is the brain the next
//  launch restored, not necessarily the one that crashed). Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-21 — `mlxErrors` (MLX's own messages from `MLXFailureLedger`): a section of
//  their own, redacted like the crash lines. Confidence 0.85.
//  Review: claude-opus-5-6, 2026-12-26 — the device model and the last moment join the field set, and the question
//  comes first: seven of eight senders left it blank at the end. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — the note gains `localBrain` and `stamp` (the Lil breaker). Confidence 0.85.
//

import Foundation
@testable import M1K3Diagnostics
import Testing

private func report(
    crashLines: [String] = [], mlxErrors: [String] = [], last: SessionNote? = nil
) -> SnagReport {
    SnagReport(
        openedAt: Date(timeIntervalSince1970: 1_800_000_000),
        noticedAt: Date(timeIntervalSince1970: 1_800_003_600),
        brain: "Big",
        appVersion: "1.3.0",
        build: "542",
        system: "macOS 27.0",
        device: "Mac14,2",
        last: last,
        crashLines: crashLines,
        mlxErrors: mlxErrors
    )
}

struct SnagReportTests {
    @Test("the payload is exactly: the two times, brain, versions, device, last moment, crash summaries, brain errors")
    func fieldSet() {
        let labels = Mirror(reflecting: report()).children.compactMap(\.label)
        #expect(labels == [
            "openedAt", "noticedAt", "brain", "appVersion", "build", "system", "device", "last", "crashLines", "mlxErrors",
        ])
        // The nested values are part of the contract too: no field here can hold a user's words.
        let note = SessionNote(moment: .init(activity: .idle, inVoiceMode: false, brain: "Lil"), since: .now)
        #expect(Mirror(reflecting: note).children.compactMap(\.label)
            == ["moment", "since", "freeMemoryMB", "memoryWarnings", "modelRunning", "stamp"])
        #expect(Mirror(reflecting: note.moment).children.compactMap(\.label)
            == ["activity", "inVoiceMode", "brain", "localBrain"])
        // A tier's stored name and three flags, and a build stamp: neither is printed in the report.
        let use = SessionMoment.LocalBrainUse(tier: "lil", loading: true, answering: false)
        #expect(Mirror(reflecting: use).children.compactMap(\.label) == ["tier", "loading", "answering", "voiceLoading"])
    }

    @Test("MLX's own messages ride along when the device kept some; none, no section (2026-11-21)")
    func brainErrorsAreOptional() {
        #expect(!SnagReportFormatter.body(report()).contains("Brain errors"))
        let line = "2027-01-15T08:59:00Z [metal::malloc] Unable to allocate 268435456 bytes."
        let body = SnagReportFormatter.body(report(mlxErrors: [line]))
        #expect(body.contains("Brain errors this device kept:\n" + line))
        #expect(body.contains("brain errors"), "the preamble says they are in it")
    }

    @Test("brain errors are redacted like crash lines: MLX can name a file path")
    func brainErrorsAreRedacted() {
        let leaky = report(mlxErrors: ["2027-01-15T08:59:00Z [load] Failed to open /Users/aoife/models/x.safetensors"])
        let body = SnagReportFormatter.redactedBody(leaky, homeDirectory: "/Users/aoife", userName: nil)
        #expect(!body.contains("/Users/aoife"))
        #expect(body.contains("[load] Failed to open"))
    }

    @Test("the body says what happened, when, on what, and what it leaves out")
    func bodyCarriesTheFacts() {
        let body = SnagReportFormatter.body(report())
        #expect(body.contains("didn't close cleanly"))
        #expect(body.contains("2027-01-15T08:00:00Z"), "when the session began, in UTC")
        #expect(body.contains("2027-01-15T09:00:00Z"), "when the next launch noticed")
        // The brain the next launch restored, not necessarily the one that crashed.
        #expect(body.contains("Brain now: Big · App: 1.3.0 (542) · macOS 27.0 · Mac14,2"))
        for absent in ["anything you typed or said", "memories", "documents"] {
            #expect(body.contains(absent), "the preamble names \(absent) as left out")
        }
        #expect(body.hasPrefix(SnagReportFormatter.question + "\n\n"), "the question is the first thing they see")
        #expect(SnagReportFormatter.question.contains("vanish"), "a crash, a freeze and a force-quit look alike from here")
    }

    @Test("the last moment says what M1K3 was doing, on which brain, since when, and the memory")
    func lastMomentIsNamed() {
        let since = Date(timeIntervalSince1970: 1_800_000_040)
        func line(
            _ activity: SessionMoment.Activity, voice: Bool = false, free: Int? = nil, warnings: Int = 0
        ) -> String {
            SnagReportFormatter.body(report(last: SessionNote(
                moment: .init(activity: activity, inVoiceMode: voice, brain: "Lil"),
                since: since, freeMemoryMB: free, memoryWarnings: warnings, modelRunning: free != nil
            )))
        }
        #expect(line(.answering, voice: true, free: 80, warnings: 2).contains(
            "Last seen: answering, in voice mode, since 2027-01-15T08:00:40Z · Chat brain: Lil · "
                + "Brain on the GPU: yes · Memory free when last checked: 80 MB · Memory warnings: 2"
        ))
        #expect(line(.idle).contains(
            "Last seen: no answer under way, since 2027-01-15T08:00:40Z · Chat brain: Lil · Brain on the GPU: no\n"
        ))
        #expect(line(.loadingBrain).contains("Last seen: loading a brain"))
        #expect(line(.longTask).contains("Last seen: working on a long task"))
        #expect(line(.downloadingBrain).contains("Last seen: downloading a brain"))
        #expect(!SnagReportFormatter.body(report()).contains("Last seen"), "no note, no line")
    }

    @Test("a session that never got past starting up names no brain")
    func startingUpNamesNoBrain() {
        let note = SessionNote(moment: .startingUp, since: Date(timeIntervalSince1970: 1_800_000_000))
        let body = SnagReportFormatter.body(report(last: note))
        #expect(body.contains("Last seen: starting up, since 2027-01-15T08:00:00Z · Brain on the GPU: no\n"))
    }

    @Test("the preamble names everything the body can hold")
    func preambleIsComplete() {
        let phone = SessionNote(moment: .startingUp, since: .now, freeMemoryMB: 80)
        #expect(SnagReportFormatter.body(report(last: phone)).contains("the memory it had"))
        let body = SnagReportFormatter.body(report())
        #expect(!body.contains("the memory it had"), "a Mac's report carries none, so it claims none")
        for held in ["next launch noticed", "what M1K3 was doing", "device model", "versions", "crash summaries", "brain errors"] {
            #expect(body.contains(held), "\(held)")
        }
    }

    @Test("crash summaries ride along when the device kept some; none, no section")
    func crashLinesAreOptional() {
        #expect(!SnagReportFormatter.body(report()).contains("Crash summaries"))
        let body = SnagReportFormatter.body(report(crashLines: ["crash · 2027-01-15T08:59:00Z · v1.3.0 · M1K3"]))
        #expect(body.contains("Crash summaries this device kept:\ncrash · 2027-01-15T08:59:00Z · v1.3.0 · M1K3"))
    }

    @Test("reports go to the one address SECURITY.md names, on every shell")
    func recipient() {
        #expect(RoundTowerReports.recipient == "hello@round-tower.ie")
    }

    @Test("the subject is Round Tower's support format: the app, the platform and the version, nothing else")
    func subject() {
        #expect(SnagReportFormatter.subject(report()) == "M1K3 | macOS Support | v1.3.0")
        for (system, platform) in [("iOS 27.0", "iOS"), ("iPadOS 27.0", "iPadOS"), ("visionOS 27.0", "visionOS")] {
            var other = report()
            other.system = system
            #expect(SnagReportFormatter.subject(other) == "M1K3 | \(platform) Support | v1.3.0")
        }
    }

    @Test("crash lines are redacted; M1K3's own lines are left alone, even for a user called Big")
    func redaction() {
        let leaky = report(crashLines: ["crash · v1.3.0 · /Users/aoife/Library/x.dylib", "hang · kev@example.com"])
        let body = SnagReportFormatter.redactedBody(leaky, homeDirectory: "/Users/kev", userName: "Big")
        #expect(!body.contains("/Users/aoife"))
        #expect(!body.contains("kev@example.com"))
        #expect(body.contains("Brain now: Big · App: 1.3.0 (542)"), "the user's name never mangles M1K3's lines")
    }

    @Test("the extra scrub runs last, over the redacted body")
    func extraScrubRunsLast() {
        var seen = ""
        let body = SnagReportFormatter.redactedBody(
            report(crashLines: ["crash · /Users/kev/x"]), homeDirectory: "/Users/kev", userName: nil,
            scrubExtra: { text in
                seen = text
                return text + "[scrubbed]"
            }
        )
        #expect(!seen.contains("/Users/kev/x"), "the scrub sees the redacted text")
        #expect(body.hasSuffix("[scrubbed]"))
    }
}
