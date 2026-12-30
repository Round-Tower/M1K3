//
//  DocumentContentsTests.swift
//  M1K3ChatTests
//
//  A question about what is in a document gets its contents, not the list of titles (2026-12-30: "the actions in my
//  planning notes" picked list_documents and Lil made up three actions).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-30, Confidence 0.85. Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `someoneSaid` (#744). Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — (review of the branch) determiners, other people's reports,
//  now-words, the named chunk. Confidence 0.85.

import Foundation
import M1K3Agent
@testable import M1K3Chat
import M1K3Knowledge
import Testing

struct DocumentContentsTests {
    @Test("asking what is inside a document, named or implied", arguments: [
        "What are the actions in my planning notes, as a short list?", "what's in my planning notes",
        "What does the lease say about pets?", "summarise my meeting notes", "what did the call recording say?",
        "read me the budget from the contract", "according to the report, when is it due?",
    ])
    func inside(question: String) {
        #expect(ToolDispatch.asksWhatIsInside(question), Comment(rawValue: question))
    }

    @Test("in the app's other languages, by the plain \"in my notes\"", arguments: [
        "Was steht in meinen Planungsnotizen?", "Qu'est-ce qu'il y a dans mes notes de réunion ?",
        "¿Qué tareas hay en mis notas?", "Quais são as tarefas nas minhas notas?",
    ])
    func insideInTheirs(question: String) {
        #expect(ToolDispatch.asksWhatIsInside(question), Comment(rawValue: question))
    }

    @Test("asking which documents there are", arguments: [
        "Welche Dokumente habe ich?", "Liste de mes notes", "¿Qué documentos tengo?", "Quais notas eu tenho?",
        "What documents do I have?", "list my notes", "show me my files", "what have I saved?",
        "how many documents are in my library?", "which notes do I have?", "what's in my documents?",
        "which documents are in my notes folder?", "list the documents in my notes folder",
        "what are my open todos?", "what did I do today?", "what documents are in my notes folder?",
        // The text is in the message, or it asks how to do something, or about an app.
        "what should I put in my cover letter?", "how do I change the font in my notes app?",
        "Check the grammar in my letter: Dear Ms Byrne, I am writing about the boiler.",
        "Summarise my report: sales rose in the third quarter and fell again after.",
        "what does my calendar say for Friday?", "what does my horoscope say today?",
        // The other languages' ordinary questions.
        "Was steht in den Nachrichten über den Vertrag?", "Wie ändere ich die Schrift in meiner Notizen-App?",
        "Comment changer la police dans mon application de notes ?", "Qu'est-ce qu'il y a dans le contrat social de Rousseau ?",
        "¿Qué pone en el contrato de alquiler según la ley?", "¿Qué debo poner en mi informe?",
        "O que devo colocar no meu relatório?", "Como mudo a letra nas minhas notas?",
    ])
    func list(question: String) {
        #expect(!ToolDispatch.asksWhatIsInside(question), Comment(rawValue: question))
    }

    @Test("only the plain \"what documents do I have?\" is answered by the app", arguments: [
        "What documents do I have?", "which notes do I have?", "list my notes", "show me my files", "what have I saved?",
        "Welche Dokumente habe ich?", "¿Qué documentos tengo?",
    ])
    func plainList(question: String) {
        #expect(ToolDispatch.asksForTheList(question), Comment(rawValue: question))
    }

    @Test("anything narrower, a folder or a count goes to the brain", arguments: [
        "which of my notes mention heat pumps?", "what documents do I have about the lease?", "what's in my planning notes",
        "which notes are the oldest?", "which documents are in my notes folder?", "how many documents do I have?",
        "list the documents in my notes folder",
    ])
    func narrowerList(question: String) {
        #expect(!ToolDispatch.asksForTheList(question), Comment(rawValue: question))
    }

    private func corrected(_ pick: ToolPick, _ question: String) -> ToolPick {
        let palette: [any AgentTool] = [
            "list_documents", "search_knowledge", "recent_activity", "calendar_peek", "web_search",
        ].map { NamedTool(name: $0) }
        return ToolDispatch.contentsCorrected(pick, palette: palette, question: question)
    }

    private static let actions = "What are the actions in my planning notes, as a short list?"
    private static let searched = ToolPick(tool: "search_knowledge", query: "")

    @Test("the list or the activity digest, asked what is in a document, becomes one search of the documents", arguments: [
        ToolPick(tool: "list_documents", query: "", then: [ToolPick(tool: "recent_activity", query: "todos")]),
        ToolPick(tool: "recent_activity", query: "todos"),
        ToolPick(tool: "recent_activity", query: "", then: [ToolPick(tool: "list_documents", query: "")]),
        ToolPick(tool: "list_documents", query: "", then: [ToolPick(tool: "search_knowledge", query: "actions")]),
    ])
    func contentsWin(pick: ToolPick) {
        #expect(corrected(pick, Self.actions) == Self.searched)
    }

    @Test("every other tool picked stays, with its query")
    func theRestStays() {
        let calendar = ToolPick(tool: "calendar_peek", query: "today")
        let question = "What's on my calendar today, and what's in my planning notes?"
        #expect(corrected(ToolPick(tool: "calendar_peek", query: "today", then: [ToolPick(tool: "list_documents", query: "")]), question)
            == ToolPick(tool: "calendar_peek", query: "today", then: [Self.searched]))
        #expect(corrected(ToolPick(tool: "list_documents", query: "", then: [calendar]), question)
            == ToolPick(tool: "search_knowledge", query: "", then: [calendar]))
    }

    @Test("a pick of calendar, web or none is never overridden", arguments: [
        ToolPick(tool: "calendar_peek", query: ""), ToolPick(tool: "web_search", query: "actions"),
        ToolPick(tool: ToolPick.noTool, query: ""), ToolPick(tool: ToolPick.action, query: ""),
    ])
    func neverOverridden(pick: ToolPick) {
        #expect(corrected(pick, Self.actions) == pick)
    }

    @Test("an ask about todos or the day keeps its own tool")
    func ownTools() {
        for question in ["What are my open todos?", "what did I do today?"] {
            let pick = ToolPick(tool: "recent_activity", query: "")
            #expect(corrected(pick, question) == pick, Comment(rawValue: question))
        }
    }
}

/// Which kept chunk a question is about.
struct NamedDocumentTests {
    private func kept(_ title: String, _ text: String) -> [ChunkHit] {
        [ChunkHit(chunkID: UUID(), itemID: UUID(), itemTitle: title, kind: .document, heading: nil, content: text)]
    }

    @Test("the document the question names is the one kept")
    func named() {
        let lease = kept("Apartment lease", "The tenant may keep one cat.")
        for question in ["What does the lease say about pets?", "what does my lease say about pets?",
                         "What does the document say about pets?"]
        {
            #expect(AgentRAGResponder.staysWithTheDocument(question, chunks: lease), Comment(rawValue: question))
        }
        // Their own word for it, found in the text of a file with another name.
        #expect(AgentRAGResponder.staysWithTheDocument("what does my lease say about pets?",
                                                       chunks: kept("Scan 0012", "This lease runs for a year.")))
    }

    /// #744: the question names no document, only the person whose words the note holds.
    @Test("what someone the person takes notes from said, when the kept note holds them and the subject")
    func someoneSaid() {
        let notes = kept("Lair — planning notes", "Architect: Niamh, who does conservation work. Call, Tuesday. Keep the "
            + "original roofline. The conservation officer flagged dormers. The BBC and the reviews are not about pets.")
        for question in ["what did the architect say about the roofline?", "What did the conservation officer flag about dormers?",
                         "what did my architect say?"]
        {
            #expect(AgentRAGResponder.staysWithTheDocument(question, chunks: notes), Comment(rawValue: question))
        }
        for question in [
            "what did the architect say about the budget?", "what did the surveyor say about the roofline?",
            "what did the BBC say about pets?", "what does the architect say about roofline regulations?",
            "what did the architect say about the roofline today?", "what did the reviews say about pets?",
        ] {
            #expect(!AgentRAGResponder.staysWithTheDocument(question, chunks: notes), Comment(rawValue: question))
        }
    }

    @Test("the determiner next to the noun names the document, not the one that opens the phrase", arguments: [
        "What's the rent in my lease?", "What's the deposit in my lease?", "what are the actions in my notes?",
    ])
    func nearestDeterminer(question: String) {
        let chunks = kept("Apartment lease notes", "Rent and deposit. Actions.")
        #expect(AgentRAGResponder.staysWithTheDocument(question, chunks: chunks), Comment(rawValue: question))
    }

    @Test("in English, a question that names no document of the person's holds none", arguments: [
        "According to Daft's report, what is the average rent in Cork?",
        "According to a recent report, how many homes are vacant?", "Summarise a report on Irish housing",
    ])
    func noDocumentOfTheirs(question: String) {
        let chunks = kept("Apartment lease", "A report on rent and homes.")
        #expect(!AgentRAGResponder.staysWithTheDocument(question, chunks: chunks), Comment(rawValue: question))
    }

    @Test("the other languages' \"my\" forms still hold")
    func theirsInAnotherLanguage() {
        #expect(AgentRAGResponder.staysWithTheDocument("Was steht in meinem Mietvertrag?", chunks: kept("Mietvertrag", "Katzen.")))
    }

    @Test("the named document's own text is what goes in the prompt, even when it was kept second")
    func theNamedOne() {
        let chunks = kept("Sales report", "Widgets rose.") + kept("Apartment lease", String(repeating: "Cats allowed. ", count: 90))
        let text = AgentRAGResponder.keptDocumentText("what does my lease say about pets?", chunks: chunks)
        #expect(text.hasPrefix("[Apartment lease]"))
        #expect(text.hasSuffix("Cats allowed. "), "one whole chunk at least")
        #expect(!text.contains("Widgets"))
    }

    @Test("an everyday word the router reads as \"now\" is no wish for the web", arguments: [
        "what's the price in my lease?", "what does my lease say about notice today?", "what news does my lease mention?",
    ])
    func nowWordsStayHome(question: String) {
        let chunks = kept("Apartment lease", "Price, notice and news.")
        #expect(!ToolDispatch.wantsTheWebToo(question), Comment(rawValue: question))
        _ = chunks
    }

    @Test("another document, none at all, or a wish for the web doesn't hold it")
    func notNamed() {
        let lease = kept("Apartment lease", "The tenant may keep one cat. A report is owed yearly.")
        for question in ["what does the report say about inflation?", "what does the weather report say for Cork?",
                         "what do my planning notes say?", "what does my lease say about pets, and is that legal?",
                         "look up what my lease says online"]
        {
            #expect(!AgentRAGResponder.staysWithTheDocument(question, chunks: lease), Comment(rawValue: question))
        }
        #expect(!AgentRAGResponder.staysWithTheDocument("what does my lease say?", chunks: []))
    }
}

private struct NamedTool: AgentTool {
    let name: String
    var description: String {
        name
    }

    var parameters: [ToolParameter] {
        []
    }

    func execute(input _: [String: String]) async throws -> ToolResult {
        ToolResult(output: "")
    }
}
