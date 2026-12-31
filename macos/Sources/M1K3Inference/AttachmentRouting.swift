//
//  AttachmentRouting.swift
//  M1K3Inference
//
//  One attach button, two destinations. The composer used to carry an image
//  button (vision tower) and a file button (text as turn context), which asked
//  the user to know which half of the model a file was for. Now one picker
//  takes both and this sorts them: images go to the vision path when the brain
//  can see, text goes to FileTextExtractor. An image a blind brain can't take is
//  refused by name, never read as bytes-as-text.
//
//  Signed: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.85 (pure + tested;
//  kind-by-extension, so a mislabelled file routes by its name). Prior: the two
//  fileImporters in ContentView / ChatScreen.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — `imagesAccepted(brainSees:homeBrainActive:)`: no image is offered
//  while Brain at Home answers, which can't carry one. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-31 — PDFs, for the shell that says it takes them (`documentsAccepted`: the
//  phone's ＋ grayed them out while the store page said "add PDFs"). Off by default: the Mac's paperclip still
//  gets a PDF as a file and refuses it by name. Confidence 0.85.
//

import Foundation
import UniformTypeIdentifiers

public enum AttachmentRouting {
    public struct Route: Equatable, Sendable {
        public var images: [URL] = []
        public var files: [URL] = []
        /// Images picked while the brain can't see them. The shell names these
        /// in its error rather than dropping them silently.
        public var refusedImages: [URL] = []
        /// PDFs, for a shell that takes them: into the Library, then onto the question (`DocumentStaging`).
        public var documents: [URL] = []
    }

    /// What the file path accepted before the merge; FileTextExtractor has the
    /// last word on whether a given file actually reads as text.
    static let fileTypes: [UTType] = [.plainText, .text, .sourceCode, .json, .yaml, .xml, .html]

    /// Whether the phone offers images at all: a brain that sees, answering here. Brain at Home carries
    /// no image to the Mac (its route is a text prompt), so while Home answers nothing is offered rather
    /// than a photo the Mac's brain would answer unseen (2026-10-19).
    public static func imagesAccepted(brainSees: Bool, homeBrainActive: Bool) -> Bool {
        brainSees && !homeBrainActive
    }

    /// The one picker's types. Images are offered only to a brain that can see; a PDF is read as text, so any
    /// brain takes one, where the shell does.
    public static func contentTypes(imagesAccepted: Bool, documentsAccepted: Bool = false) -> [UTType] {
        (imagesAccepted ? [.image] : []) + fileTypes + (documentsAccepted ? [.pdf] : [])
    }

    /// A shell that doesn't take documents gets a PDF among `files`, where the extractor refuses it by name.
    public static func route(_ urls: [URL], imagesAccepted: Bool, documentsAccepted: Bool = false) -> Route {
        var route = Route()
        for url in urls {
            if isImage(url) {
                if imagesAccepted { route.images.append(url) } else { route.refusedImages.append(url) }
            } else if documentsAccepted, isPDF(url) {
                route.documents.append(url)
            } else {
                route.files.append(url)
            }
        }
        return route
    }

    public static func isPDF(_ url: URL) -> Bool {
        UTType(filenameExtension: url.pathExtension)?.conforms(to: .pdf) ?? false
    }

    static func isImage(_ url: URL) -> Bool {
        UTType(filenameExtension: url.pathExtension)?.conforms(to: .image) ?? false
    }
}
