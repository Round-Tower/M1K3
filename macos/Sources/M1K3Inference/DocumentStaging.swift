//
//  DocumentStaging.swift
//  M1K3Inference
//
//  A PDF picked in the chat goes into the Library, and this says whether it also rides the next question. One that
//  fits is attached, so the question is answered from THAT file (`ReadRoute`: no tools, no web search) rather than
//  from whatever a search across the Library finds. Attached is not read whole: the read picks the passages that fit
//  the question (`ReadCompressor`), and the chat says so when it will. Past the limit it is not attached and never
//  cut short: the pages after the cut would not even be there to pick from.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-31, Confidence 0.8 (pure + tested; the limit is the text files' own, not
//  measured for PDFs). Prior: none (new file).
//  Context: Kev, on the phone: "it won't open it pal - it's grayed out"; "definitely a pain point for users."
//

import Foundation

public enum DocumentStaging: Equatable, Sendable {
    /// It rides the next question.
    case attach(FileAttachment)
    /// The same file is on the question already.
    case alreadyAttached
    /// Only in the Library: too long, alone or with what is already attached.
    case tooLong
    /// Nothing was found to read in it, so there is nothing to ask about.
    case noText

    /// Where a text file is cut (`FileTextExtractor`), about 20 pages: the most the attached files hold between them.
    static let characterLimit = FileTextExtractor.characterCap

    public static func decide(filename: String, text: String, attached: [FileAttachment] = []) -> DocumentStaging {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .noText }
        guard !attached.contains(where: { $0.extractedText == trimmed }) else { return .alreadyAttached }
        let held = attached.reduce(0) { $0 + $1.extractedText.count }
        guard held + trimmed.count <= characterLimit else { return .tooLong }
        return .attach(FileAttachment(filename: filename, extractedText: trimmed))
    }
}
