//
//  HashingKeywordLaneTests.swift
//  M1K3KnowledgeTests
//
//  #670: on the phone's hashing embedder a whole-document chunk never reached the
//  0.35 chunk floor for a keyword question ("roofline" scored 0.084), so "ask your
//  notes" missed on iPhone and iPad. The keyword lane admits ONE document chunk that
//  BM25 matched on every content word of the query, on the hashing arm only. These
//  pins are the challenger's measurement plan: the keyword rows admit the right
//  document, off-domain and chit-chat admit nothing, a relaxed (OR) match never
//  counts, memories are untouched, and a real embedder never reaches the lane.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-23
//  Context: deterministic (hashing + FTS5), so the bars run in CI beside HashingFloorMeasurementTests.
//  Confidence: 0.8 — the bars are pinned; the live Mini turn is verify-by-capture.
//  Format: MurphySig v0.4 (https://murphysig.dev/spec). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 — the lane now scores passages by the rare words they share
//  with the question and replaces the hashing cosine for documents. The strict-AND and cosine-first pins
//  went with it; every no-leak pin above is unchanged. Confidence 0.75.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 (2) — the review's cases (live-sounding document questions, word swaps, long messages,
//  two-mark letters, possessives); the one-letter-slip pins went with the typo fix. Confidence 0.85.
//

import Foundation
@testable import M1K3Knowledge
import Testing

struct HashingKeywordLaneTests {
    static let lairTitle = "Lair — planning notes"
    static let lairText = """
    Lair planning notes (the terrace, as its owner insists on calling it).

    Property: a late-Victorian two-storey terrace, south-facing, slate roof. \
    Architect: Niamh Cullen, Cullen & Daly Architects.

    Call, Tuesday. Keep the original roofline. Dormers were discussed and rejected; \
    the conservation officer flagged them at pre-planning. Internal wall insulation \
    to the front elevation only; external wrap to the rear return. Breathable lime \
    plaster throughout. Heat pump: air-to-water, sited in the rear yard, acoustic \
    screen required. Sash windows: refurbish and draught-seal, not replace.

    Actions. Planning drawings to the council by Friday. Get two quotes for the lime \
    plaster. Book the BER assessor for after first fix.
    """
    static let loafTitle = "Weekend loaf — formula"
    static let loafText = """
    Weekend loaf formula, baker's percentages for a single 900 g loaf.

    Strong white flour 90% (450 g). Wholemeal flour 10% (50 g). Water 72% (360 g). \
    Levain at 100% hydration 20% (100 g). Salt 2% (10 g).
    """
    /// The weather-bug class (⌘R): a document that shares a city and a topic word
    /// with chit-chat, so a loose lexical rule would inject it.
    static let corkText = "Moved to Cork in 2019. The bread from the Saturday market is the best in the city."

    private static func store(
        _ docs: [(String, String)], memories: [String] = [], embedder: HashingEmbeddingService = .init()
    ) async throws -> KnowledgeStore {
        let store = try KnowledgeStore()
        let ingester = DocumentIngester(store: store, embedder: embedder)
        for (title, text) in docs {
            try await ingester.ingest(title: title, text: text, sourceRef: "test://\(title)")
        }
        for text in memories {
            let id = UUID()
            try await store.index(
                item: KnowledgeItem(id: id, kind: .memory, title: text, sourceRef: "sha:\(id)"),
                chunks: [KnowledgeChunk(itemID: id, ordinal: 0, content: text)],
                embeddings: embedder.embedBatch([text])
            )
        }
        return store
    }

    private static func search(_ query: String, in store: KnowledgeStore) throws -> [ChunkHit] {
        try HashingKeywordLane.search(store: store, query: query, fingerprint: HashingEmbeddingService().fingerprint) ?? []
    }

    private static func admit(_ query: String, in store: KnowledgeStore) throws -> ChunkHit? {
        try search(query, in: store).first
    }

    @Test(
        "the issue's keyword rows admit the right document",
        arguments: [
            ("roofline", lairTitle),
            ("dormers", lairTitle),
            ("heat pump", lairTitle),
            ("lair notes roofline", lairTitle),
            ("weekend loaf hydration", loafTitle),
            ("what does the lair say about the roofline?", lairTitle),
        ]
    )
    func keywordRowsAdmit(query: String, title: String) async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText), (Self.loafTitle, Self.loafText)])
        let hit = try Self.admit(query, in: store)
        #expect(hit?.itemTitle == title)
    }

    @Test(
        "chit-chat and the weather class admit nothing, even beside a Cork document",
        arguments: [
            "what's the weather in Cork", "yo what's up", "what model are you", "tell me a joke",
            "what is it?", "how are you today?", "", "   ",
        ]
    )
    func chitChatAdmitsNothing(query: String) async throws {
        let store = try await Self.store([
            ("Cork", Self.corkText), (Self.lairTitle, Self.lairText), (Self.loafTitle, Self.loafText),
        ])
        #expect(try Self.admit(query, in: store) == nil)
    }

    @Test(
        "live-data questions are the web's, even beside a note that names the city and the weather",
        arguments: ["what's the weather in Cork", "cork weather today", "latest news from Cork", "cork rain tomorrow"]
    )
    func liveDataAdmitsNothing(query: String) async throws {
        let store = try await Self.store([("Cork", "The weather in Cork is wet; the rain is the news in Cork every winter.")])
        #expect(try Self.admit(query, in: store) == nil)
        // The city alone is a keyword question and still grounds.
        #expect(try Self.admit("cork", in: store)?.itemTitle == "Cork")
    }

    @Test(
        "a live-data word does not hide the person's own document when they say it is theirs",
        arguments: ["what is the price in my quote", "is our quote price current", "wie ist der price in meinem quote"]
    )
    func theirOwnDocumentStillAnswers(query: String) async throws {
        let store = try await Self.store([("Quote", "The price in the current quote is 900 euro for the boiler.")])
        #expect(try Self.admit(query, in: store)?.itemTitle == "Quote")
    }

    @Test("a question about the notes themselves, with no subject, admits nothing")
    func containerWordsAdmitNothing() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText)])
        for query in ["what did my notes say?", "what's in my documents", "show me my files", "read the pdf"] {
            #expect(try Self.admit(query, in: store) == nil, "\(query)")
        }
    }

    @Test("the Mac's swappable embedder reaches the lane only while its hashing fallback is active")
    func swappableForwardsTheActiveArm() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText)])
        let swappable = SwappableEmbeddingService(HashingEmbeddingService())
        let hits = try await GroundedSearch.run(store: store, embedder: swappable, query: "roofline", limit: 5)
        #expect(hits.map(\.itemTitle) == [Self.lairTitle])
    }

    @Test("on the hashing arm the lane, not the cosine, decides which documents ground")
    func replacesTheCosineLane() async throws {
        let embedder = HashingEmbeddingService()
        // Shares only function words with the question: the cosine lane kept this kind of chunk.
        let filler = "What did the and about the and what did the about the what did the about the."
        let store = try await Self.store([(Self.lairTitle, Self.lairText), ("Filler", filler)])
        let hits = try await GroundedSearch.run(
            store: store, embedder: embedder, query: "what did the architect say about the roofline?", limit: 5
        )
        #expect(hits.map(\.itemTitle) == [Self.lairTitle])
    }

    @Test("the ABSEP off-domain pairs admit nothing")
    func offDomainAdmitsNothing() async throws {
        for pair in SeparationEvalFixtures.offDomain {
            let store = try await Self.store([("doc", pair.document)])
            #expect(try Self.admit(pair.query, in: store) == nil, "\(pair.query)")
        }
    }

    @Test("one shared word among three is not enough")
    func oneSharedWordIsACoincidence() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText)])
        #expect(try Self.admit("roofline gutters chimney", in: store) == nil)
    }

    @Test("most of the content words are enough: the strict AND missed these")
    func partialMatchAdmits() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText), (Self.loafTitle, Self.loafText)])
        let hit = try Self.admit("were the dormers and the roofline approved by the officer", in: store)
        #expect(hit?.itemTitle == Self.lairTitle)
    }

    @Test(
        "another form of the word still finds the passage",
        arguments: ["why was the dormer rejected"]
    )
    func inflections(query: String) async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText), (Self.loafTitle, Self.loafText)])
        #expect(try Self.admit(query, in: store)?.itemTitle == Self.lairTitle)
    }

    @Test(
        "a word of three letters finds its plural",
        arguments: [
            ("can i get a dog?", "Dogs need the landlord's written consent."),
            ("where can i leave the car", "Cars are parked behind the building."),
            ("is there a job going", "Jobs are pinned to the board by the door."),
            ("what about the gym", "Both gyms are shut."),
        ]
    )
    func shortWordsFindTheirPlural(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        #expect(try Self.admit(query, in: store)?.itemTitle == "Notice", "\(query)")
    }

    @Test(
        "a short word does not match a longer word that only starts the same way",
        arguments: [
            ("car", "The card and the carpet were careful choices."), ("dog", "Church dogma was debated."),
            ("job", "The jobless figures were published."), ("gym", "A gymnastics display is planned."),
            ("cat", "Each category is listed in the catalogue."),
        ]
    )
    func shortWordsMatchNothingLonger(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        #expect(try Self.search(query, in: store).isEmpty, "\(query)")
    }

    @Test(
        "with no dictionary forms (the Simulator), a plural and its singular still meet",
        arguments: [
            ("can i get a dog?", "Dogs need the landlord's written consent."),
            ("what about the dormer", "Dormers were turned down."),
            ("where are the dormers", "A dormer sits at the rear."),
            ("what about policies", "The policy runs for a year."),
            ("where are the boxes", "One box is in the hall."),
        ]
    )
    func pluralsWithoutLemmas(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        let hit = try HashingKeywordLane.$lemmasOff.withValue(true) { try Self.admit(query, in: store) }
        #expect(hit?.itemTitle == "Notice", "\(query)")
    }

    @Test(
        "with no dictionary forms, a longer word still does not match a shorter one",
        arguments: [("car", "The card and the carpet were careful choices."), ("notes", "We do not.")]
    )
    func pluralsWithoutLemmasStayNarrow(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        let hits = try HashingKeywordLane.$lemmasOff.withValue(true) { try Self.search(query, in: store) }
        #expect(hits.isEmpty, "\(query)")
    }

    @Test(
        "a question about a document is searched, whatever live-sounding word it holds",
        arguments: [
            ("What does the lease say about price increases?", "Price increases are capped at two percent each year."),
            ("What temperature should I wash towels at?", "Wash towels at 60 degrees, the temperature on the label."),
            ("what does the lease say about the weather", "The tenant keeps the property safe from bad weather."),
            ("what is the current balance", "The current balance is 40 euro."),
            ("what does the manual say about the news button", "The news button on the manual remote."),
        ]
    )
    func liveSoundingDocumentQuestions(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        #expect(try Self.admit(query, in: store)?.itemTitle == "Notice", "\(query)")
    }

    @Test(
        "a word is never swapped for another one letter away",
        arguments: [("hotels in paris", "The parts are listed inside."), ("a walk on the trail", "The trial lasts a week.")]
    )
    func noWordSwaps(query: String, text: String) async throws {
        let store = try await Self.store([("Notice", text)])
        #expect(try Self.search(query, in: store).isEmpty, "\(query)")
    }

    @Test("a long message is cut before its words are read")
    func longMessagesAreCut() {
        let long = String(repeating: "boiler service ", count: 100) + "zebra"
        let words = HashingKeywordLane.searchTerms(long).compactMap(\.word)
        #expect(words.contains("boiler"))
        #expect(!words.contains("zebra"))
    }

    @Test("a word with two marks on a letter is still found (Vietnamese)")
    func twoMarks() async throws {
        let store = try await Self.store([("Nha", "Tiền thuê nhà là năm triệu đồng mỗi tháng.")])
        #expect(try Self.admit("tiền triệu đồng", in: store)?.itemTitle == "Nha")
    }

    @Test(
        "my and our, and not the Spanish or Portuguese words that only look like them",
        arguments: [
            ("notre bail", true), ("my lease", true), ("minha renda", true), ("moramos nos Estados Unidos", false),
            ("cuánto pago este mes", false),
        ]
    )
    func possessives(query: String, theirs: Bool) {
        #expect(HashingKeywordLane.saysItIsTheirs(query) == theirs, "\(query)")
    }

    @Test("a word in the title counts toward the passage")
    func titleWordsCount() async throws {
        let store = try await Self.store([("Dishwasher manual", "Turn the filter a quarter turn and rinse it weekly.")])
        #expect(try Self.admit("dishwasher filter", in: store) != nil)
    }

    @Test("a heading's words count: the chunker files some lines as headings")
    func headingWordsCount() async throws {
        let store = try await Self.store([("Manual", "1.1 Descaling\nRun it empty with vinegar once a month.")])
        #expect(try Self.admit("descaling", in: store) != nil)
    }

    @Test("several passages come back, the best first, no more than asked for")
    func ranksAndLimits() async throws {
        let store = try await Self.store([
            ("Half", "The boiler is serviced in May."),
            ("Whole", "The boiler service costs 90 euro and the warranty ends in May."),
            ("Other", "The garden gate is painted green."),
        ])
        let hits = try Self.search("boiler service warranty", in: store)
        #expect(hits.map(\.itemTitle) == ["Whole", "Half"])
        let one = try HashingKeywordLane.search(
            store: store, query: "boiler service warranty",
            fingerprint: HashingEmbeddingService().fingerprint, limit: 1
        )
        #expect(one?.map(\.itemTitle) == ["Whole"])
    }

    @Test("the right passage is found among many documents that share words with it")
    func largeLibrary() async throws {
        let others = (0 ..< 120).map { ("Note \($0)", "Meeting \($0): the budget, the roof and the schedule were discussed.") }
        let store = try await Self.store(others + [(Self.lairTitle, Self.lairText)])
        #expect(try Self.admit("were dormers discussed for the roof", in: store)?.itemTitle == Self.lairTitle)
    }

    static let flat = [
        ("Mietvertrag", "Die Miete beträgt 1450 Euro und ist am Ersten des Monats fällig. Haustiere sind nur mit Erlaubnis gestattet."),
        ("Bail", "Le loyer est de 1450 euros, payable le premier du mois. Les animaux sont interdits sans accord écrit."),
        ("Contrato", "El alquiler es de 1450 euros y vence el primero de cada mes. No se permiten mascotas sin permiso."),
        ("Arrendamento", "A renda é de 1450 euros e vence no primeiro dia do mês. Animais só com autorização por escrito."),
    ]

    @Test(
        "German, French, Spanish and Portuguese questions find their own document",
        arguments: [
            ("Wann ist die Miete fällig?", "Mietvertrag"),
            ("Sind Haustiere erlaubt?", "Mietvertrag"),
            ("Quand faut-il payer le loyer ?", "Bail"),
            ("Est-ce que les animaux sont autorisés ?", "Bail"),
            ("¿Cuándo vence el alquiler?", "Contrato"),
            ("Quando vence a renda?", "Arrendamento"),
        ]
    )
    func otherLanguages(query: String, title: String) async throws {
        let store = try await Self.store(Self.flat)
        #expect(try Self.search(query, in: store).map(\.itemTitle).first == title)
    }

    @Test(
        "function words in those languages admit nothing",
        arguments: ["Was ist das für eine?", "Qu'est-ce que tu as ?", "¿Qué es lo que hay?", "O que é que você tem?"]
    )
    func otherLanguageFunctionWords(query: String) async throws {
        let store = try await Self.store(Self.flat)
        #expect(try Self.search(query, in: store).isEmpty)
    }

    @Test("a real embedder never reaches the lane")
    func onlyTheHashingArm() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText)])
        for fingerprint in ["embeddinggemma-2/mrl512", "qwen3-embed-512", ""] {
            #expect(try HashingKeywordLane.search(store: store, query: "roofline", fingerprint: fingerprint) == nil)
        }
    }

    @Test("memories are never admitted: the memory lane keeps its own floor")
    func memoriesUntouched() async throws {
        let store = try await Self.store([], memories: ["Keeps the original roofline on the lair."])
        #expect(try Self.admit("roofline", in: store) == nil)
    }

    @Test("excluded kinds stay excluded")
    func excludedKinds() async throws {
        let store = try await Self.store([(Self.lairTitle, Self.lairText)])
        let hits = try HashingKeywordLane.search(
            store: store, query: "roofline", fingerprint: HashingEmbeddingService().fingerprint,
            excludedKinds: [.document]
        )
        #expect(hits == [])
    }

    @Test("GroundedSearch serves the lane on the hashing arm")
    func groundedSearchUsesTheLane() async throws {
        let embedder = HashingEmbeddingService()
        let store = try await Self.store([(Self.lairTitle, Self.lairText), (Self.loafTitle, Self.loafText)])
        let hits = try await GroundedSearch.run(store: store, embedder: embedder, query: "roofline", limit: 5)
        #expect(hits.map(\.itemTitle) == [Self.lairTitle])
        // Chit-chat still grounds on nothing.
        let joke = try await GroundedSearch.run(store: store, embedder: embedder, query: "tell me a joke", limit: 5)
        #expect(joke.isEmpty)
    }

    @Test("content terms drop stopwords, punctuation and case; nil when nothing is left")
    func contentTerms() {
        let terms = HashingKeywordLane.contentTerms("What did the architect say about the Roofline?")
        #expect(terms == ["architect", "roofline"])
        #expect(HashingKeywordLane.contentTerms("what’s up?") == nil)
        #expect(HashingKeywordLane.contentTerms("") == nil)
        #expect(HashingKeywordLane.contentTerms("heat-pump") == ["heat", "pump"])
        #expect(HashingKeywordLane.contentTerms("the roofline’s pitch") == ["roofline", "pitch"])
        #expect(HashingKeywordLane.contentTerms("who won the match") == ["won", "match"])
    }
}
