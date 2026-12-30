//
//  AppLines.swift
//  M1K3Chat
//
//  The lines the app writes itself when there is nothing for a brain to say: a web search that brought nothing back, a
//  search of the documents that found nothing, and the list of titles. Written by the app because told the same
//  things, the brain made them up (docs/evals/2026-12-30-web-down.md). In the app's languages, as
//  `TranslatedDecline` does; any other language gets the English.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-30, Confidence 0.8 (the German, French, Spanish and Portuguese are owed a
//  native read). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-30 — (#1055 follow-up) `searchMissPlain` for a refused search; the list
//  cap is `KnowledgeStore.listLimit`. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `documentOnly`. Confidence 0.8: translations owed a native read.
//

import Foundation
import M1K3Knowledge

enum AppLines {
    static let searchMiss = [
        "en": "I couldn't find it: the web search brought nothing back just now. Ask me again in a minute.",
        "de": "Ich konnte es nicht finden: Die Websuche hat gerade nichts geliefert. Frag mich in einer Minute noch einmal.",
        "fr": "Je n'ai pas trouvé : la recherche web n'a rien donné à l'instant. Redemande-le-moi dans une minute.",
        "es": "No lo he encontrado: la búsqueda web no ha devuelto nada. Vuelve a preguntármelo en un minuto.",
        "pt": "Não encontrei: a busca na web não trouxe nada agora. Pergunte de novo daqui a um minuto.",
    ]

    /// For a search that was refused rather than tried: asking again in a minute would not change it.
    static let searchMissPlain = [
        "en": "I couldn't find it: the web search brought nothing back.",
        "de": "Ich konnte es nicht finden: Die Websuche hat nichts geliefert.",
        "fr": "Je n'ai pas trouvé : la recherche web n'a rien donné.",
        "es": "No lo he encontrado: la búsqueda web no ha devuelto nada.",
        "pt": "Não encontrei: a busca na web não trouxe nada.",
    ]

    /// Under an answer from a kept document, when the web was asked for too and its search brought nothing back.
    static let documentOnly = [
        "en": "The web search brought nothing back, so this is only what your document says.",
        "de": "Die Websuche hat nichts geliefert, das ist also nur, was in deinem Dokument steht.",
        "fr": "La recherche web n'a rien donné, voici donc seulement ce que dit ton document.",
        "es": "La búsqueda web no ha devuelto nada, así que esto es solo lo que dice tu documento.",
        "pt": "A busca na web não trouxe nada, então isto é só o que diz o seu documento.",
    ]

    static let notInDocuments = [
        "en": "I couldn't find that in your documents.",
        "de": "Das habe ich in deinen Dokumenten nicht gefunden.",
        "fr": "Je n'ai pas trouvé ça dans tes documents.",
        "es": "No he encontrado eso en tus documentos.",
        "pt": "Não encontrei isso nos seus documentos.",
    ]

    static let documentList = [
        "en": "Your documents (titles only, I haven't opened them):",
        "de": "Deine Dokumente (nur die Titel, geöffnet habe ich sie nicht):",
        "fr": "Tes documents (les titres seulement, je ne les ai pas ouverts) :",
        "es": "Tus documentos (solo los títulos, no los he abierto):",
        "pt": "Seus documentos (só os títulos, não abri nenhum):",
    ]

    /// The line in the language this message is written in.
    static func line(_ lines: [String: String], for question: String) -> String {
        ReplyLanguage.personLanguage(turn: question).flatMap { lines[$0] } ?? lines["en"] ?? ""
    }

    /// `ListDocumentsTool`'s numbered lines as the app's own list, or nil when there are none to show, or as many as the
    /// tool gives at once: the list may be cut, and the app's would read as all of them.
    static func titles(in listing: String, for question: String) -> String? {
        let titles = listing.matches(of: /(?m)^\d+\. (.+) \[\w+\]$/).map { "• \($0.1)" }
        guard !titles.isEmpty, titles.count < KnowledgeStore.listLimit else { return nil }
        return line(documentList, for: question) + "\n\n" + titles.joined(separator: "\n")
    }
}
