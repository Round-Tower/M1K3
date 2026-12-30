//
//  AnswerLabelLocalisationTests.swift
//  M1K3ChatTests
//
//  The words around an answer in the four shipped languages: the tool trace under it, and the heading over the app's
//  own sources. The stored answer keeps its English headings (voice, the follow-up split and old chats read them);
//  only what is drawn is translated. SwiftPM doesn't compile the catalog for `swift test`, so the translations are
//  read from the catalog itself.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.8 (pinned on the pure paths and the catalogs; not yet
//  seen on a device in German). Prior: none (new file).
//

import Foundation
@testable import M1K3Chat
import Testing

struct AnswerLabelLocalisationTests {
    static let locales = ["de", "es", "fr", "pt-BR"]

    static func catalog(_ path: String) throws -> [String: Any] {
        let data = try Data(contentsOf: LocalisationRatchetScanTests.macosRoot.appendingPathComponent(path))
        let json = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        return try #require(json["strings"] as? [String: Any])
    }

    static func translations(_ key: String, in strings: [String: Any]) -> [String: Any] {
        ((strings[key] as? [String: Any])?["localizations"] as? [String: Any]) ?? [:]
    }

    static let shipped = [
        "Used %@", "Web sources:", "Wikipedia sources:",
        "web search", "knowledge search", "web page", "fact lookup", "date & time", "system status", "deep dive",
        "documents", "document", "link", "the camera", "recent activity", "battery status", "calendar peek",
        "current location", "execute script", "propose script",
    ]
    /// Privacy copy (more than three words about the web or the private cloud): English until a native reader.
    static let held = [
        "Web search brought nothing back", "Web search brought nothing back · used %@", "ask private cloud",
    ]
    static let packageCatalog = "Sources/M1K3Chat/Resources/Localizable.xcstrings"

    @Test("every trace word and source heading is in all four languages", arguments: shipped)
    func translated(key: String) throws {
        let found = try Self.translations(key, in: Self.catalog(Self.packageCatalog))
        #expect(found.keys.sorted() == Self.locales, "\(key)")
    }

    @Test("a line that says what left the device waits for a native read", arguments: held)
    func heldForReview(key: String) throws {
        let strings = try Self.catalog(Self.packageCatalog)
        #expect(strings[key] != nil, "\(key) is in the catalog")
        #expect(Self.translations(key, in: strings).isEmpty, "\(key)")
        let pending = LocalisationRatchetScanTests.macosRoot.appendingPathComponent("docs/l10n/pending-review.json")
        let data = try Data(contentsOf: pending)
        let rows = try #require(try JSONSerialization.jsonObject(with: data) as? [[String: Any]])
        let waiting = rows.filter { $0["key"] as? String == key && $0["catalog"] as? String == Self.packageCatalog }
        #expect(waiting.compactMap { $0["locale"] as? String }.sorted() == Self.locales, "\(key)")
    }

    @Test("the phone's memory count has a singular and a plural in all four")
    func memoryCount() throws {
        let found = try Self.translations("%lld memories", in: Self.catalog("M1K3iOSApp/Localizable.xcstrings"))
        for locale in Self.locales {
            let variations = (found[locale] as? [String: Any])?["variations"] as? [String: Any]
            let plural = variations?["plural"] as? [String: Any]
            #expect(plural?["one"] != nil && plural?["other"] != nil, "\(locale)")
        }
    }

    @Test("English names are unchanged, for every tool a person can see")
    func englishNames() {
        let tools = [
            "recent_activity", "battery_status", "calendar_peek", "current_location", "execute_script",
            "propose_script", "ask_private_cloud", "query_graph",
        ]
        for tool in tools {
            #expect(ActivityLabeler.displayName(forTool: tool) == tool.replacingOccurrences(of: "_", with: " "))
        }
        #expect(ActivityLabeler.label(for: .usingTool(name: "battery_status", argument: "")) == "Using battery status…")
        #expect(ActivityLabeler.label(for: .usingTool(name: "look", argument: "")) == "Using the camera…")
        #expect(ActivityLabeler.traceLabel(for: ["web_search", "datetime"], searchMissed: true)
            == "Web search brought nothing back · used date & time")
    }

    // MARK: - The sources heading, as drawn

    private func answer(_ text: String, cited: [String]?) -> ChatMessage {
        var message = ChatMessage(role: .assistant, text: text, status: .complete)
        message.citedURLs = cited
        return message
    }

    private func german(_ kind: SourcesKind) -> String {
        kind == .web ? "Webquellen:" : "Wikipedia-Quellen:"
    }

    private let fox = "https://example.com/fox"
    private let wiki = "https://de.wikipedia.org/wiki/Fuchs"

    @Test("the app's own headings are translated on screen, and the stored text is left alone")
    func headingsAreDrawnTranslated() {
        let stored = "Ein Fuchs.\n\nWeb sources:\n• \(fox)\n\nWikipedia sources:\n• \(wiki)"
        let message = answer(stored, cited: [fox, wiki])
        #expect(CitedSource.displayText(of: message, heading: german)
            == "Ein Fuchs.\n\nWebquellen:\n• \(fox)\n\nWikipedia-Quellen:\n• \(wiki)")
        #expect(message.text == stored)
    }

    @Test("English draws the text exactly as stored")
    func englishIsUnchanged() {
        let stored = "A fox.\n\nWeb sources:\n• \(fox)"
        #expect(CitedSource.displayText(of: answer(stored, cited: [fox])) == stored)
    }

    @Test("a block the app didn't write, and a mention in prose, are the answer's own words")
    func onlyTheAppsBlock() {
        for message in [
            answer("Hi.\n\nWeb sources:\n• https://evil.example/phish", cited: [fox]),
            answer("Hi.\n\nWeb sources:\n• \(fox)", cited: nil),
            answer("Web sources:\nare what I list below, and there are none.", cited: [fox]),
        ] {
            #expect(CitedSource.displayText(of: message, heading: german) == message.text)
        }
        let mention = answer("The line says Web sources: here.\n\nWeb sources:\n• \(fox)", cited: [fox])
        #expect(CitedSource.displayText(of: mention, heading: german)
            == "The line says Web sources: here.\n\nWebquellen:\n• \(fox)")
    }
}
