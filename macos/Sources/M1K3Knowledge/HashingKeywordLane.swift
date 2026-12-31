//
//  HashingKeywordLane.swift
//  M1K3Knowledge
//
//  #670: the phone embeds with HashingEmbeddingService (no ~600 MB download on the
//  first-run path), and a bag-of-words cosine against a whole-document chunk sits far
//  under the hashing chunk floor for a keyword question: "roofline" scored 0.084
//  against notes that say "Keep the original roofline", and a question cleared 0.35
//  only on shared function words ("what did the … about the"). So the cosine lane
//  measured stopword overlap, and "ask your notes" missed on iPhone and iPad.
//
//  On the hashing arm ONLY, when the cosine lane kept no document, this lane admits
//  ONE document chunk that FTS5 matched on EVERY content word of the query (strict
//  AND, never the relaxed OR retry). Lexical is all hashing measures anyway, and BM25
//  measures it better. It never touches memories (their lane has its own floor) and a
//  real embedder never reaches it. The ⌘R weather bug (7 KB of OR-matched noise
//  drowning web_search routing) is held off by the strict AND, the stopword strip, the
//  one-chunk cap, and a live-data refusal: a question about the weather, the news or a
//  price is the web's, so the lane never answers it from a note that names the city —
//  pinned in HashingKeywordLaneTests.
//
//  "Hashing arm" is not iOS-only: the Mac's SwappableEmbeddingService forwards the
//  ACTIVE fingerprint, so while MLX warms (hashing fallback active) the lane runs there
//  too. That's wanted — the Mac's stored vectors are Gemma then, so the cosine lane is
//  meaningless and lexical grounding beats none.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-23
//  Context: the narrowed option (a) from a challenger pass on #670; options (b) stopword-stripped
//  hashing vectors (re-index, a dedupe hazard on "not") and (c) a phone embedder were set aside.
//  Confidence: 0.75 — precision pinned on the fixtures; conversational phrasings ("what did we
//  decide…") still miss by design (no stemming, no synonyms) until the phone gets a real embedder.
//  Open: an English-only stopword list — elsewhere every word is a content word, so the lane
//  only fires when the query's words all appear (precision kept, recall not gained).
//  Format: MurphySig v0.4 (https://murphysig.dev/spec). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 — the strict-AND, one-chunk lane above is replaced. The
//  cosine over hashed words mostly measured function words (on the phone it kept no passage for 24 of 45
//  document questions), so on the hashing arm documents are now found here only: passages are scored by
//  the share of the question's content words they hold, weighted by how rare each word is in the library.
//  Lemmas (NaturalLanguage), a one-letter typo fix against the library's own words, stop words for
//  English, German, French, Spanish and Portuguese, up to `limit` passages. Candidates come from FTS5,
//  so the cost does not grow with the library. The live-data refusal and the hashing-only guard are kept.
//  The floor was chosen on the development set alone (see `floor`). Confidence 0.7: pinned in
//  HashingKeywordLaneTests; small libraries only in the sets measured, nothing run on a phone.
//  Open: stop words for other languages; CJK text is not split into words.
//  Review: Kev + claude-sonnet-5-6, 2026-12-31 (2) — plurals: where no dictionary form comes back they are
//  spelled out (`numberForms`), and whether one does is asked of the lemmatiser itself (`hasLemmas`): inside the
//  app on the iOS 27.2 Simulator the system offers lemmas and returns none. The accuracy figures were measured
//  with lemmas, on a Mac; whether a real iPhone has them is unchecked. Confidence 0.65.
//

import Foundation
#if canImport(NaturalLanguage)
    import NaturalLanguage
#endif

public enum HashingKeywordLane {
    /// The least share of a question's rarity-weighted content words a passage must hold. Chosen on the
    /// development set alone (100 questions over three short documents), 2026-12-31, by one rule: keep the
    /// right passage for as many document questions as possible while no more web questions keep any passage
    /// than the path this replaced (19 of 45); ties go to the higher bar. At 0.20: 28 of 45 right against 21
    /// before. The curve steps down just above (0.24 keeps 22), so treat the figure as soft. At this bar one
    /// word of a two-word question is enough. Not a cosine: `EmbedderFloors` does not apply to it.
    public static let floor = 0.20

    /// What one shared word is worth when the question has several: less, being likelier a coincidence.
    static let loneWordWeight = 0.6
    /// Content words read from one question; a pasted page is not a lookup.
    static let maxTerms = 32
    /// Passages FTS5 hands over to be scored, whatever the library's size.
    static let candidateLimit = 60

    /// Shorter words are too often one letter from another real word ("read" became "rear").
    static let typoMinimumLength = 5

    public static func serves(_ fingerprint: String) -> Bool {
        fingerprint.hasPrefix("hashing/")
    }

    /// The document passages that hold enough of the question, best first; empty when none does.
    /// Nil off the hashing arm: the caller keeps what its cosine lane found. A live-data question is the
    /// web's and finds nothing, unless it says the thing is the person's own ("the price in my quote").
    /// A throw is a store read error.
    public static func search(
        store: KnowledgeStore,
        query: String,
        fingerprint: String,
        excludedKinds: Set<KnowledgeKind> = [],
        limit: Int = 5,
        floor: Double = HashingKeywordLane.floor
    ) throws -> [ChunkHit]? {
        guard serves(fingerprint) else { return nil }
        guard !asksForLiveData(query) || saysItIsTheirs(query) else { return [] }
        let kinds = KnowledgeStore.groundingDocumentKinds.subtracting(excludedKinds)
        var terms = searchTerms(query)
        let language = language(of: query)
        guard limit > 0, !kinds.isEmpty, !terms.isEmpty else { return [] }

        var match = try store.lexicalMatch(terms: terms, kinds: kinds, candidateLimit: candidateLimit)
        // A word the library has in no form may be a slip of one letter from one it has.
        var fixed = false
        for index in terms.indices where match.frequencies[index] == 0 {
            guard let word = terms[index].word, word.count >= typoMinimumLength, word.allSatisfy(\.isLetter),
                  let near = nearest(to: word, in: store)
            else { continue }
            terms[index].forms.insert(near)
            fixed = true
        }
        if fixed {
            match = try store.lexicalMatch(terms: terms, kinds: kinds, candidateLimit: candidateLimit)
        }

        let count = Double(match.chunkCount)
        let weights = match.frequencies.map { log(1 + count / Double(1 + $0)) }
        let total = weights.reduce(0, +)
        guard total > 0 else { return [] }
        let scored = match.candidates.enumerated().compactMap { order, hit -> (Double, Int, ChunkHit)? in
            let held = heldTerms(
                terms, in: [hit.itemTitle, hit.heading ?? "", hit.content].joined(separator: "\n"), language: language
            )
            guard !held.isEmpty else { return nil }
            let weight = held.count >= 2 || terms.count == 1 ? 1 : loneWordWeight
            let score = weight * held.reduce(0) { $0 + weights[$1] } / total
            return score >= floor ? (score, order, hit) : nil
        }
        // FTS5's order (BM25) breaks ties.
        return scored.sorted { $0.0 == $1.0 ? $0.1 < $1.1 : $0.0 > $1.0 }.prefix(limit).map(\.2)
    }

    // MARK: - Words

    /// One content word of a question, in every form that may stand for it.
    struct Term: Equatable {
        /// The word as typed (folded).
        let word: String?
        var forms: Set<String>
    }

    static func searchTerms(_ query: String) -> [Term] {
        let language = language(of: query)
        let skip = stopwords.union(otherStopwords[language] ?? [])
        let lemmas = lemmas(of: query, language: language)
        // Where the system knows no dictionary forms, a plural and its singular are spelled out.
        let spellPlurals = !hasLemmas(language)
        var seen = Set<String>()
        var terms: [Term] = []
        for word in words(query) where word.count > 1 && !skip.contains(word) {
            let lemma = lemmas[word] ?? word
            guard !skip.contains(lemma), seen.insert(lemma).inserted else { continue }
            terms.append(Term(word: word, forms: spellPlurals ? numberForms(of: word) : [word, lemma]))
            if terms.count == maxTerms { break }
        }
        return terms
    }

    /// Asked of a plural it must know. The system's own list of what it can do is no guide: inside the app on
    /// the iOS 27.2 Simulator it offered lemmas and returned none.
    static func hasLemmas(_ language: String) -> Bool {
        guard let (plural, singular) = lemmaProbes[language] else { return false }
        return lemmas(of: plural, language: language)[plural] == singular
    }

    private static let lemmaProbes: [String: (String, String)] = [
        "en": ("dogs", "dog"), "de": ("hunde", "hund"), "fr": ("chiens", "chien"), "es": ("perros", "perro"),
        "pt": ("gatos", "gato"),
    ]

    /// A word with its likely plural and singular, by the plain "s" rules of English and the Romance languages.
    /// Only a stand-in for lemmas: an odd extra form matches nothing.
    static func numberForms(of word: String) -> Set<String> {
        var forms: Set<String> = [word, word + "s"]
        let sibilant = ["ches", "shes", "xes", "sses"].contains { word.hasSuffix($0) }
        if word.hasSuffix("ies"), word.count > 4 {
            forms.insert(word.dropLast(3) + "y")
        } else if sibilant {
            forms.insert(String(word.dropLast(2)))
        } else if word.hasSuffix("s"), !word.hasSuffix("ss"), word.count > 3 {
            forms.insert(String(word.dropLast()))
        }
        if word.hasSuffix("y"), word.count > 3 { forms.insert(word.dropLast() + "ies") }
        if ["ch", "sh", "x", "ss"].contains(where: { word.hasSuffix($0) }) { forms.insert(word + "es") }
        return forms
    }

    /// Lowercased, accents off (as FTS5 indexes them), split on anything that isn't a letter or digit.
    static func words(_ text: String) -> [String] {
        text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }
    }

    /// Which of `terms` the passage holds. A term not there as written is looked for among the lemmas of the
    /// passage's words that start as it does; lemmatising whole passages cost 300 ms a question.
    private static func heldTerms(_ terms: [Term], in text: String, language: String) -> [Int] {
        var vocabulary = Set(words(text))
        let starts = Set(
            terms.filter { vocabulary.isDisjoint(with: $0.forms) }.flatMap(\.forms).map { $0.prefix(2) }
        )
        if !starts.isEmpty {
            let near = vocabulary.filter { $0.count > 2 && starts.contains($0.prefix(2)) }.sorted()
            vocabulary.formUnion(lemmas(of: near.joined(separator: ", "), language: language).values)
        }
        return terms.indices.filter { !vocabulary.isDisjoint(with: terms[$0].forms) }
    }

    private static func nearest(to word: String, in store: KnowledgeStore) -> String? {
        let length = word.count
        // A store that cannot list its words only loses the typo fix.
        let vocabulary = (try? store.indexedWords(startingWith: String(word.prefix(1)), lengths: length - 1 ... length + 1)) ?? []
        return vocabulary.sorted().first { $0.count >= 4 && oneSlipApart(word, $0) }
    }

    /// One letter added, dropped or changed, or two neighbours swapped.
    static func oneSlipApart(_ a: String, _ b: String) -> Bool {
        let (short, long) = a.count <= b.count ? (Array(a), Array(b)) : (Array(b), Array(a))
        guard long.count - short.count <= 1, a != b else { return false }
        if short.count == long.count {
            let differ = short.indices.filter { short[$0] != long[$0] }
            if differ.count == 1 { return true }
            return differ.count == 2 && differ[1] == differ[0] + 1
                && short[differ[0]] == long[differ[1]] && short[differ[1]] == long[differ[0]]
        }
        let split = short.indices.first { short[$0] != long[$0] } ?? short.count
        return Array(short[split...]) == Array(long[(split + 1)...])
    }

    /// German, French, Spanish or Portuguese when the recogniser is fairly sure; English otherwise, whose
    /// stop words are always skipped.
    static func language(of text: String) -> String {
        #if canImport(NaturalLanguage)
            let recognizer = NLLanguageRecognizer()
            recognizer.processString(String(text.prefix(600)))
            if let (language, confidence) = recognizer.languageHypotheses(withMaximum: 1).first,
               confidence >= 0.6, otherStopwords[language.rawValue] != nil
            {
                return language.rawValue
            }
        #endif
        return "en"
    }

    /// Tests stand in for the iOS 27.2 Simulator, where the app is told there are dictionary forms and gets none.
    @TaskLocal static var lemmasOff = false

    /// Each word of `text` to its dictionary form, where the system knows one ("dormers" → "dormer").
    static func lemmas(of text: String, language: String) -> [String: String] {
        var found: [String: String] = [:]
        guard !lemmasOff else { return found }
        #if canImport(NaturalLanguage)
            let tagger = NLTagger(tagSchemes: [.lemma])
            tagger.string = text
            let all = text.startIndex ..< text.endIndex
            tagger.setLanguage(NLLanguage(language), range: all)
            tagger.enumerateTags(in: all, unit: .word, scheme: .lemma, options: [.omitWhitespace, .omitPunctuation]) { tag, range in
                if let lemma = tag.flatMap({ words($0.rawValue).first }), let word = words(String(text[range])).first {
                    found[word] = lemma
                }
                return true
            }
        #endif
        return found
    }

    /// The query's content words: lowercased, split on anything that isn't a letter or
    /// digit, stopwords and single characters dropped. Nil when nothing is left.
    static func contentTerms(_ query: String) -> [String]? {
        let words = query.lowercased()
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { $0.count > 1 && !stopwords.contains($0) }
        var seen = Set<String>()
        let terms = words.filter { seen.insert($0).inserted }
        return terms.isEmpty ? nil : terms
    }

    /// A question the web answers (weather, news, prices, scores, "today"): never a
    /// note's to answer, whatever words they share (the ⌘R weather-bug class).
    static func asksForLiveData(_ query: String) -> Bool {
        let words = Set(query.lowercased().components(separatedBy: CharacterSet.alphanumerics.inverted))
        return !words.isDisjoint(with: liveDataWords)
    }

    /// "My" and "our" in the five shipped languages.
    public static func saysItIsTheirs(_ query: String) -> Bool {
        !Set(words(query)).isDisjoint(with: possessives)
    }

    private static let possessives: Set<String> = [
        "my", "our", "mein", "meine", "meinem", "meinen", "meiner", "unser", "unsere", "mon", "ma", "mes",
        "notre", "nos", "mi", "mis", "nuestro", "nuestra", "meu", "meus", "minha", "minhas", "nosso", "nossa",
    ]

    static let liveDataWords: Set<String> = [
        "weather", "forecast", "rain", "temperature", "news", "headlines", "latest", "today", "tonight",
        "tomorrow", "yesterday", "price", "prices", "stock", "stocks", "score", "scores", "current", "currently",
    ]

    /// English function words plus the verbs a question wraps around its subject
    /// ("what did the notes SAY about…", "TELL me…"). Kept short on purpose: a word
    /// missing here only makes the lane stricter.
    static let stopwords: Set<String> = [
        "a", "about", "above", "after", "again", "all", "am", "an", "and", "any", "are", "as", "at",
        "be", "been", "before", "being", "below", "between", "both", "but", "by",
        "can", "could", "did", "do", "does", "doing", "down", "during", "each", "few", "for", "from",
        "further", "had", "has", "have", "having", "he", "her", "here", "hers", "him", "his", "how",
        "i", "if", "in", "into", "is", "it", "its", "just", "me", "more", "most", "my", "no", "nor",
        "not", "now", "of", "off", "on", "once", "only", "or", "other", "our", "ours", "out", "over",
        "own", "same", "she", "should", "so", "some", "such", "than", "that", "the", "their", "them",
        "then", "there", "these", "they", "this", "those", "through", "to", "too", "under", "until",
        "up", "very", "was", "we", "were", "what", "when", "where", "which", "while", "who", "whom",
        "why", "will", "with", "would", "you", "your", "yours",
        "ll", "re", "ve", "don", "doesn", "didn", "isn", "wasn", "aren", "haven",
        "please", "tell", "say", "said", "says", "show", "give", "remind", "know", "think",
        "find", "look", "get", "got", "let", "us", "anything", "something", "thing", "things",
        // Words that name the container, not the subject: "what did my notes say" has no
        // content word, so it must not match every chunk that says "notes".
        "note", "notes", "document", "documents", "doc", "docs", "file", "files", "pdf", "pdfs",
    ]

    /// The function words and question wrappers of the other shipped languages, accents off. Applied only
    /// to a question read as that language ("die", "war" and "hat" are English words too).
    static let otherStopwords: [String: Set<String>] = [
        "de": [
            "aber", "als", "am", "an", "auch", "auf", "aus", "bei", "bin", "bis", "bitte", "da", "das", "dass",
            "dein", "dem", "den", "der", "des", "die", "dies", "diese", "du", "durch", "ein", "eine", "einem",
            "einen", "einer", "er", "es", "fur", "gibt", "habe", "haben", "hat", "ich", "ihr", "im", "in", "ist",
            "kann", "man", "mein", "meine", "meinem", "meinen", "meiner", "mich", "mir", "mit", "muss", "nach",
            "nicht", "noch", "nur", "oder", "sein", "sich", "sie", "sind", "so", "uber", "um", "und", "uns",
            "vom", "von", "vor", "wann", "war", "was", "welche", "welcher", "wenn", "wer", "wie", "wird", "wo",
            "zu", "zum", "zur", "steht", "sagt", "dokument", "dokumente", "datei",
        ],
        "fr": [
            "au", "aux", "avec", "ce", "ces", "cet", "cette", "comment", "combien", "dans", "de", "des", "du",
            "elle", "en", "est", "et", "il", "ils", "je", "la", "le", "les", "leur", "lui", "ma", "mais", "me",
            "mes", "moi", "mon", "ne", "nos", "notre", "nous", "on", "ou", "par", "pas", "pour", "qu", "quand",
            "que", "quel", "quelle", "quels", "qui", "quoi", "sa", "sans", "se", "ses", "son", "sont", "sur",
            "ta", "te", "tes", "toi", "ton", "tu", "un", "une", "vos", "votre", "vous", "ai", "as", "ont", "faut",
            "peut", "puis", "dit", "document", "documents", "fichier",
        ],
        "es": [
            "al", "algo", "como", "con", "cual", "cuales", "cuando", "cuanto", "de", "del", "donde", "el", "ella",
            "en", "es", "esta", "este", "esto", "hay", "la", "las", "le", "les", "lo", "los", "mas", "me", "mi",
            "mis", "muy", "no", "nos", "o", "para", "pero", "por", "puedo", "que", "quien", "se", "ser", "si",
            "sin", "sobre", "son", "su", "sus", "te", "tengo", "tiene", "tu", "tus", "un", "una", "unas", "unos",
            "ya", "yo", "dice", "documento", "documentos", "archivo",
        ],
        "pt": [
            "ao", "aos", "as", "com", "como", "da", "das", "de", "do", "dos", "ela", "ele", "em", "esta", "este",
            "eu", "ha", "isso", "isto", "mais", "mas", "me", "meu", "meus", "minha", "minhas", "na", "nas", "nao",
            "no", "nos", "num", "numa", "onde", "os", "ou", "para", "pela", "pelo", "por", "posso", "qual",
            "quais", "quando", "quanto", "que", "quem", "se", "sem", "ser", "seu", "sua", "tem", "tenho", "um",
            "uma", "voce", "diz", "documento", "documentos", "ficheiro", "arquivo",
        ],
    ]
}
