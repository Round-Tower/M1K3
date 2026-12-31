//
//  DocumentStagingTests.swift
//  M1K3InferenceTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-31, Confidence 0.85 (pure). Prior: none (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct DocumentStagingTests {
    @Test("a PDF that fits rides the next question whole, under its own name")
    func fits() {
        let staged = DocumentStaging.decide(filename: "Lease.pdf", text: "  The deposit is 35 euro.\n")
        guard case let .attach(file) = staged else {
            Issue.record("expected the document in the message box, got \(staged)")
            return
        }
        #expect(file.filename == "Lease.pdf")
        #expect(file.extractedText == "The deposit is 35 euro.")
    }

    @Test("the limit itself fits; one character more goes to the Library alone, never cut short")
    func limit() {
        let whole = String(repeating: "a", count: DocumentStaging.characterLimit)
        guard case let .attach(file) = DocumentStaging.decide(filename: "a.pdf", text: whole) else {
            Issue.record("the limit itself should fit")
            return
        }
        #expect(file.extractedText == whole)
        #expect(DocumentStaging.decide(filename: "a.pdf", text: whole + "a") == .tooLong)
    }

    @Test("the limit is the one a text file is cut at, so no attached document is ever cut")
    func limitMatchesTextFiles() {
        #expect(DocumentStaging.characterLimit == FileTextExtractor.characterCap)
    }

    @Test("no text left to ask about: nothing is put in the message box")
    func empty() {
        #expect(DocumentStaging.decide(filename: "a.pdf", text: " \n ") == .noText)
    }

    @Test("the limit holds for the attached files together, so the last of several is never dropped in silence")
    func limitIsForAll() {
        let half = String(repeating: "a", count: DocumentStaging.characterLimit / 2 + 1)
        let first = FileAttachment(filename: "one.pdf", extractedText: half)
        #expect(DocumentStaging.decide(filename: "two.pdf", text: "b" + half.dropFirst(), attached: [first]) == .tooLong)
        guard case .attach = DocumentStaging.decide(filename: "two.pdf", text: "short", attached: [first]) else {
            Issue.record("a short one still fits beside it")
            return
        }
    }

    @Test("the same file picked twice is attached once")
    func twice() {
        let first = FileAttachment(filename: "a.pdf", extractedText: "The deposit is 35 euro.")
        #expect(DocumentStaging.decide(filename: "a.pdf", text: "The deposit is 35 euro.\n", attached: [first]) == .alreadyAttached)
    }
}
