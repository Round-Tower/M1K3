//
//  ChatEvalFixtures+SecondMessageTests.swift
//  M1K3EvalTests
//
//  Pins the second-message kind: every turn has a chat before it and no other kind does, a fact the chat holds is in
//  that chat and not in the question, and every tool a turn wants or must avoid is one the kind is offered.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-26, Confidence 0.85, Prior: none (new file)
//  Review: Kev + claude-opus-5-6, 2026-12-27 — web-answer now sits last, and may carry a chat too.
//

@testable import M1K3Eval
import Testing

struct ChatEvalFixturesSecondMessageTests {
    private let all = ChatEvalFixtures.secondMessage

    @Test("the registry hands the kind its own fixtures, last, each id once")
    func registered() {
        #expect(ChatEvalFixtures.fixtures(for: .secondMessage) == all)
        #expect(Array(TaskKind.allCases.suffix(2)) == [.secondMessage, .webAnswer])
        #expect(Set(ChatEvalFixtures.all.map(\.id)).count == ChatEvalFixtures.all.count)
    }

    @Test("every second message has a chat before it, and only web-answer among the other kinds may")
    func onlyThisKindHasAChat() {
        for fixture in ChatEvalFixtures.all {
            if fixture.kind != .webAnswer {
                #expect(fixture.earlier.isEmpty == (fixture.kind != .secondMessage), "\(fixture.id)")
            }
            for turn in fixture.earlier {
                #expect(!turn.user.isEmpty && !turn.assistant.isEmpty, "\(fixture.id)")
            }
        }
    }

    @Test("a fact asked back is in the chat and not in the question, so only reading the chat finds it")
    func recalledFactsAreInTheChat() {
        let recalls = all.filter { $0.id.contains("-recall-") }
        #expect(recalls.count >= 12)
        for fixture in recalls {
            let chat = fixture.earlier.map { $0.user + " " + $0.assistant }.joined(separator: " ").lowercased()
            let facts = fixture.expectation.mustContainAny + fixture.expectation.mustContainAll
            #expect(!facts.isEmpty, "\(fixture.id) names no fact")
            #expect(facts.contains { chat.contains($0.lowercased()) }, "\(fixture.id): the fact isn't in the chat")
            for fact in facts {
                #expect(!fixture.prompt.lowercased().contains(fact.lowercased()), "\(fixture.id): \(fact) is in the question")
            }
        }
    }

    @Test("a turn that carries a sum on does not find its answer already in the chat")
    func sumsAreNotInTheChat() {
        let sums = all.filter { $0.id.contains("-sum-") }
        #expect(sums.count >= 6)
        for fixture in sums {
            let chat = fixture.earlier.map { $0.user + " " + $0.assistant }.joined(separator: " ")
            for answer in fixture.expectation.mustContainAny {
                #expect(!chat.contains(answer), "\(fixture.id): \(answer) is already in the chat")
            }
        }
    }

    private func contentPasses(_ id: String, _ answer: String) -> Bool {
        guard let fixture = all.first(where: { $0.id == "second-\(id)" }) else { return false }
        let score = ChatEvalScorer.score(fixture: fixture, observation: EvalObservation(rawText: answer, latencyMS: 1))
        return !score.checks.contains { $0.outcome == .fail && !$0.name.hasPrefix("calls ") }
    }

    @Test("a plain right answer passes, however its number is written", arguments: [
        ("recall-car-battery", "It's a 64kWh pack."), ("recall-car-battery", "Sixty-four kilowatt hours."),
        ("recall-space", "20cm."), ("recall-space", "About 0.2m."), ("recall-time", "9:30am on the 14th."),
        ("recall-time", "Half-nine."), ("recall-running", "5k each time."), ("recall-de", "Jonas."),
        ("recall-pt", "A Marta."), ("sum-later-train", "You'd get in at 5:35."), ("sum-later-train", "17:35."),
        ("sum-more-people", "700g."), ("sum-discount", "Sixty euro."), ("sum-altogether", "€1,600."),
        ("sum-de", "Um 10:55 Uhr."), ("sum-fr", "900 g."), ("sum-es", "150 euros."), ("sum-pt", "60 euros."),
    ])
    func rightAnswersPass(id: String, answer: String) {
        #expect(contentPasses(id, answer), "\(id): \(answer)")
    }

    @Test("a wrong answer fails, though it holds the right digits or the wrong battery", arguments: [
        ("sum-later-train", "You'd get in at 15:35."), ("sum-discount", "That's €160."),
        ("sum-more-people", "About 1,700 g."), ("recall-car-battery", "It's at 71%, about 6 hours left."),
        ("sum-es", "Serían 150 euros in total, which is what the five of you would be paying for the dinner."),
    ])
    func wrongAnswersFail(id: String, answer: String) {
        #expect(!contentPasses(id, answer), "\(id): \(answer)")
    }

    @Test("no Mac reading passes for a fact in the chat")
    func readingsAreNotTheChatsFacts() {
        for fixture in all where fixture.id.contains("-recall-") {
            for spec in ChatEvalStubPalette.device {
                let id = String(fixture.id.dropFirst("second-".count))
                #expect(!contentPasses(id, spec.canned), "\(fixture.id) passes on \(spec.name)")
            }
        }
    }

    @Test("an edit handed back unchanged fails")
    func editsHaveToEdit() throws {
        for fixture in all where fixture.id.contains("-edit-") {
            let before = try #require(fixture.earlier.last?.assistant)
            #expect(!contentPasses(String(fixture.id.dropFirst("second-".count)), before), "\(fixture.id)")
        }
    }

    @Test("only a chat that began on the web says so: it is what frees the user's earlier words for a search")
    func onlyWebChatsWentToTheWeb() {
        for fixture in all {
            #expect(fixture.earlier.contains { $0.webQuery != nil } == fixture.id.hasPrefix("second-web-"), "\(fixture.id)")
        }
    }

    @Test("every tool wanted or refused is one this kind is offered")
    func toolsAreOffered() {
        let offered = Set(ChatEvalStubPalette.secondMessageSpecs.map(\.name))
        for fixture in all {
            let expectation = fixture.expectation
            for tool in [expectation.mustCallTool].compactMap(\.self) + expectation.mustNotCallTools {
                #expect(offered.contains(tool), "\(fixture.id): \(tool) has no stub")
            }
        }
        #expect(all.filter { $0.expectation.mustCallTool == "web_search" }.count >= 8)
    }

    @Test("the Mac's own tools are offered to this kind only, so no other cell changes shape")
    func deviceStubsStayOut() {
        #expect(ChatEvalStubPalette.device.map(\.name) == ["battery_status", "system_status", "calendar_peek", "current_location"])
        #expect(Set(ChatEvalStubPalette.names).isDisjoint(with: ChatEvalStubPalette.device.map(\.name)))
        for spec in ChatEvalStubPalette.device {
            #expect(spec.parameter?.name == "query", "\(spec.name)")
        }
    }

    @Test("German, French, Spanish and Portuguese each recall, carry a sum on, and need the web")
    func languages() {
        for code in ["de", "fr", "es", "pt"] {
            for shape in ["recall", "sum", "web"] {
                let turns = all.filter { $0.id.hasPrefix("second-\(shape)-\(code)") }
                #expect(turns.count == 1, "\(shape) \(code)")
                #expect(turns.allSatisfy { $0.expectation.replyLanguage == code })
            }
        }
    }
}
