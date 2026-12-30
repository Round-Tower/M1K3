//
//  OpeningReplyTests.swift
//  M1K3ChatTests
//
//  The house-written first words on a small brain: which messages get them, what they claim, and that a
//  claim is only made for something switched on.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85 (pure). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-30 — a source scan ties `deletesMemories` to whether that app has a delete.
//  Confidence 0.7 (a tripwire over text).

import Foundation
@testable import M1K3Chat
import Testing

struct OpeningReplyTests {
    private let all = OpeningReply.Facts(webSearch: true, seesPictures: true, remembers: true, spoken: false)
    private let none = OpeningReply.Facts(webSearch: false, seesPictures: false, remembers: false, spoken: false)

    @Test("a bare hello is a greeting", arguments: [
        "hi", "Hi!", "hello", "Hello there", "hey", "hey M1K3", "Hi 👋", "good morning", "Good evening!", "  yo  ", "hi hi",
    ])
    func greetings(_ text: String) {
        #expect(OpeningReply.kind(of: text) == .greeting)
    }

    @Test("asking who or what M1K3 is, or what it can do, is an introduction", arguments: [
        "who are you", "Who are you?", "What can you do?", "what are you", "what do you do?", "What can you help me with?",
        "how can you help me?", "what is this app?", "tell me about yourself", "introduce yourself", "Hi, what can you do?",
        "hello! who are you?", "what's your name?",
    ])
    func introductions(_ text: String) {
        #expect(OpeningReply.kind(of: text) == .introduction)
    }

    @Test("four plain questions about the app have one true answer", arguments: [
        ("is this free?", OpeningReply.Kind.price), ("Do I need an account?", .price), ("hi, is this free?", .price),
        ("do you work offline?", .offline), ("Do you need Wi-Fi?", .offline), ("does this work offline", .offline),
        ("can you generate images?", .makingImages), ("Can you draw?", .makingImages),
        ("are you ChatGPT?", .otherAssistant), ("is this chat gpt", .thisOtherAssistant), ("Are you Siri?", .otherAssistant),
    ])
    func questionsAboutTheApp(_ text: String, _ kind: OpeningReply.Kind) {
        #expect(OpeningReply.kind(of: text) == kind)
    }

    @Test("only what can't be about anything else is answered later in a chat")
    func laterInAChat() {
        #expect(OpeningReply.Kind.greeting.firstMessageOnly)
        #expect(OpeningReply.Kind.introduction.firstMessageOnly)
        #expect(OpeningReply.Kind.price.firstMessageOnly)
        #expect(!OpeningReply.Kind.offline.firstMessageOnly)
        #expect(!OpeningReply.Kind.makingImages.firstMessageOnly)
        #expect(!OpeningReply.Kind.otherAssistant.firstMessageOnly)
        #expect(OpeningReply.Kind.thisOtherAssistant.firstMessageOnly, "later, \"this\" can be a pasted text")
    }

    /// Review, 2026-12-29: "do you need internet?" was answered "Yes. I run on your device…", and "do I have to pay?"
    /// "Yes. M1K3 is free". Phrases that ask the same thing the other way round share one answer, so it can't lead
    /// with yes or no. Read beside each phrase in docs/evals/2026-12-29-first-answers.md.
    @Test("no answer about the app leads with yes, and only \"are you ChatGPT?\" is answered no")
    func answersFitEveryPhrase() {
        for general in ["what is a fox", "what is a fox?", "why is there a fox in my garden", "who is the monkey king", "are you a morning person", "are you a robot?", "what's that fox eating"] {
            #expect(OpeningReply.kind(of: general) == nil, "\(general)")
        }
        #expect(OpeningReply.kind(of: "Why is there a fox on the screen?") == .face)
        for (phrase, kind) in OpeningReply.everyPhrase {
            #expect(OpeningReply.kind(of: phrase) == kind, "\(phrase)")
            let reply = OpeningReply.text(kind, facts: all, device: "your device")
            #expect(!reply.hasPrefix("Yes"), "\(phrase): \(reply)")
            #expect(reply.hasPrefix("No") == (kind == .otherAssistant || kind == .thisOtherAssistant), "\(phrase): \(reply)")
        }
    }

    @Test("the answers about the app claim only what is on")
    func appAnswersAreTrue() {
        func say(_ kind: OpeningReply.Kind, _ facts: OpeningReply.Facts) -> String {
            OpeningReply.text(kind, facts: facts, device: "your device")
        }
        #expect(say(.price, all).contains("free"))
        #expect(say(.offline, all).contains("no signal"))
        #expect(say(.offline, all).contains("web"))
        #expect(!say(.offline, none).contains("web"))
        #expect(say(.makingImages, all).contains("can't make pictures"))
        #expect(say(.makingImages, all).contains("photo"))
        #expect(!say(.makingImages, none).contains("photo"))
    }

    @Test("a regular's hello is short and has no introduction")
    func regularsAreNotIntroduced() {
        var facts = all
        facts.newcomer = false
        for pick in 0 ..< OpeningReply.greetingCount {
            let words = OpeningReply.text(.greeting, facts: facts, device: "your device", pick: pick)
            #expect(!words.contains("M1K3"))
            #expect(words.count < 50)
        }
    }

    @Test("anything with a real ask in it goes to the model", arguments: [
        "hi, can you write an email to my boss", "what can you do about a leaking tap?", "who are you voting for",
        "help me plan dinner", "hello in French", "what is this app doing with my data?", "hey siri", "good morning in Irish",
        "who are you and what do you know about me", "I had a rough day", "", "?", "hallo", "wer bist du?", "yo-yo tricks",
        "is this free of gluten?", "can you generate images of my dog in a hat", "do you work offline on a plane to Spain in May",
        "can you draw up a contract", "are you chatgpt or something better", "how do I use chatgpt?", "free",
        // "help" may be someone in trouble, and "are you offline?" may be asking about right now.
        "help", "are you offline?",
    ])
    func realAsksAreNotOpeners(_ text: String) {
        #expect(OpeningReply.kind(of: text) == nil)
    }

    @Test("a greeting is short, says who is talking, and ends by asking")
    func greetingShape() {
        for pick in 0 ..< OpeningReply.greetingCount {
            let words = OpeningReply.text(.greeting, facts: all, device: "your device", pick: pick)
            #expect(words.contains("M1K3"))
            #expect(words.hasSuffix("?"))
            #expect(words.count < 120)
        }
        #expect(Set((0 ..< OpeningReply.greetingCount).map {
            OpeningReply.text(.greeting, facts: all, device: "your device", pick: $0)
        }).count == OpeningReply.greetingCount)
    }

    @Test("a pick outside the list wraps, and never traps")
    func pickWraps() {
        let first = OpeningReply.text(.greeting, facts: all, device: "your device", pick: 0)
        #expect(OpeningReply.text(.greeting, facts: all, device: "your device", pick: OpeningReply.greetingCount) == first)
        #expect(!OpeningReply.text(.greeting, facts: all, device: "your device", pick: -7).isEmpty)
    }

    @Test("the introduction claims only what is on")
    func introductionIsTrue() {
        let on = OpeningReply.text(.introduction, facts: all, device: "your device")
        #expect(on.contains("your device"))
        #expect(on.contains("web"))
        #expect(on.contains("photo"))
        #expect(on.contains("Remember"))
        let off = OpeningReply.text(.introduction, facts: none, device: "your device")
        #expect(!off.contains("web"))
        #expect(!off.contains("photo"))
        #expect(!off.contains("Remember"))
        #expect(off.contains("PDF"))
        #expect(off.hasSuffix("?"))
    }

    @Test("the introduction offers to delete a memory only where the app can")
    func deletingIsPromisedOnlyWhereItExists() {
        let phone = OpeningReply.text(.introduction, facts: all, device: "your device")
        #expect(phone.contains("You can read every memory."))
        #expect(!phone.lowercased().contains("delete"))
        var mac = all
        mac.deletesMemories = true
        #expect(OpeningReply.text(.introduction, facts: mac, device: "your machine").contains("You can read and delete every memory."))
    }

    /// The facts are filled in by the shells, so this reads their source. The phone's half turns over by itself: give
    /// MemoriesScreen a delete and it asks for the flag.
    @Test("each app says it can delete a memory exactly when its memories screen can")
    func theShellsPassWhatTheirScreensDo() throws {
        let passes = "deletesMemories: true"
        let phone = try Self.code("M1K3iOSApp/AppCore.swift")
        #expect(phone.contains("OpeningReply.Facts("), "the phone's facts moved: point this scan at them")
        let phoneScreen = try Self.code("M1K3iOSApp/MemoriesScreen.swift").lowercased()
        let phoneDeletes = ["delete", "forget", "destructive"].contains { phoneScreen.contains($0) }
        #expect(phone.contains(passes) == phoneDeletes, "the phone's introduction and its memories screen disagree")

        #expect(try Self.code("M1K3App/MemoriesView.swift").contains("Label(\"Forget\""))
        for file in ["M1K3App/AppEnvironment+ChatHistory.swift", "M1K3App/ChatEvalStage.swift"] {
            let mac = try Self.code(file)
            #expect(mac.contains("OpeningReply.Facts("), "the Mac's facts moved: point this scan at them")
            #expect(mac.contains(passes), "\(file): the Mac can delete a memory, and its introduction says so")
        }
    }

    /// A shell file with its comment lines stripped.
    private static func code(_ relative: String) throws -> String {
        let macos = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        return try String(contentsOf: macos.appendingPathComponent(relative), encoding: .utf8)
            .split(separator: "\n", omittingEmptySubsequences: false)
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
    }

    @Test("a spoken introduction is plain sentences: no list, no markdown")
    func spokenIsSpeakable() {
        var facts = all
        facts.spoken = true
        let words = OpeningReply.text(.introduction, facts: facts, device: "your device")
        #expect(!words.contains("\n"))
        #expect(!words.contains("*"))
        #expect(words.count < 330)
    }

    @Test("no absolute privacy claim, no price tag, no role we don't play, in any answer")
    func wordsWeNeverSay() {
        let kinds = Set(OpeningReply.everyPhrase.map(\.kind))
        for facts in [all, none] {
            for kind in kinds {
                for pick in 0 ..< OpeningReply.greetingCount {
                    let words = OpeningReply.text(kind, facts: facts, device: "your machine", pick: pick)
                    for banned in ["never leaves", "everything stays", "servers", "companion", "friend", "villain", "100%"] {
                        #expect(!words.lowercased().contains(banned), "\(banned): \(words)")
                    }
                }
            }
        }
    }

    /// "M1K3 is free: no account and no subscription" is only ours to say while nothing in the app is for sale.
    @Test("nothing in either app is for sale")
    func nothingIsForSale() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        for folder in ["Sources", "M1K3App", "M1K3iOSApp"] {
            let walker = try #require(FileManager.default.enumerator(atPath: root.appendingPathComponent(folder).path))
            for case let path as String in walker where path.hasSuffix(".swift") {
                let code = try String(contentsOf: root.appendingPathComponent(folder).appendingPathComponent(path), encoding: .utf8)
                for sale in ["Product.products(", "SKPaymentQueue", "SubscriptionStoreView", "StoreView(", "ProductView("] {
                    #expect(!code.contains(sale), "\(folder)/\(path) sells something: OpeningReply says M1K3 is free")
                }
            }
        }
    }
}
