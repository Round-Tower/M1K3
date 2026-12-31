//
//  LockedPDFTests.swift
//  M1K3KnowledgeTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-31, Confidence 0.85 (real PDFs made by PDFKit). Prior: none (new file).
//

import Foundation
@testable import M1K3Knowledge
import PDFKit
import Testing

struct LockedPDFTests {
    private func pdf(userPassword: String?) throws -> Data {
        let document = try #require(PDFDocument(data: makeScannedPDF(pages: ["Plots are cleared by 14 March."])))
        guard let userPassword else { return try #require(document.dataRepresentation()) }
        return try #require(document.dataRepresentation(options: [
            PDFDocumentWriteOption.userPasswordOption: userPassword,
            PDFDocumentWriteOption.ownerPasswordOption: "owner-" + userPassword,
        ]))
    }

    @Test("a PDF that needs a password says so, instead of reading as a page with no writing on it")
    func locked() throws {
        let data = try pdf(userPassword: "letmein")
        #expect(throws: PDFTextExtractor.ExtractError.locked) { try PDFTextExtractor.extract(data: data) }
        #expect(try PDFTextExtractor.extract(data: pdf(userPassword: nil)).count == 1)
    }

    @Test("every refusal has words for the person who picked the file")
    func words() {
        for error in [PDFTextExtractor.ExtractError.cannotOpen, .locked, .empty] {
            #expect(error.localizedDescription.contains("PDF"), "\(error)")
        }
    }
}
