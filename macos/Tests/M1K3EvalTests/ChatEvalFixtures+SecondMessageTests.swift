//
//  ChatEvalFixtures+SecondMessageTests.swift
//  M1K3EvalTests
//
//  Pins the second-message kind: every turn has a chat before it and no other kind does, a fact the chat holds is in
//  that chat and not in the question, and every tool a turn wants or must avoid is one the kind is offered.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-26, Confidence 0.85, Prior: none (new file)
//

@testable import M1K3Eval
import Testing

struct ChatEvalFixturesSecondMessageTests {
    private let all = ChatEvalFixtures.secondMessage

    @Test("the registry hands the kind its own fixtures, last, each id once")
    func registered() {
        #expect(ChatEvalFixtures.fixtures(for: .secondMessage) == all)
        #expect(ChatEvalFixtures.all.last?.kind == .secondMessage)
        #expect(TaskKind.allCases.last == .secondMessage)
        #expect(Set(ChatEvalFixtures.all.map(\.id)).count == ChatEvalFixtures.all.count)
    }

    @Test("every second message has a chat before it, and no other kind does")
    func onlyThisKindHasAChat() {
        for fixture in ChatEvalFixtures.all {
            #expect(fixture.earlier.isEmpty == (fixture.kind != .secondMessage), "\(fixture.id)")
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
