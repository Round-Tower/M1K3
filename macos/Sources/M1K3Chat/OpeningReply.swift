//
//  OpeningReply.swift
//  M1K3Chat
//
//  M1K3's first words on a small brain, written by us. On an empty chat Mini has nothing to pick up, and its
//  persona asks it to "pick up one real thread", so it made one up: "hi" drew "You mentioned a task: building
//  something", "who are you" drew "You asked about the book Dracula?" (Dracula is an example in its own
//  instructions), and "What can you do?", the question the app offers a newcomer, named neither voice, files,
//  memory nor the web (docs/evals/2026-12-29-first-answers.md). That is the first thing a new person reads, and
//  86 of 205 installs were deleted the same day (#919).
//
//  Narrow on purpose: the FIRST message of a chat, the WHOLE message, English, one of a closed list. "Hi, can
//  you write…" is a real ask and goes to the model. The persona is untouched: rewording it was tried in
//  November and tripped Apple's guardrail (#775). `EgressDisclosure.answer` on Pocket is the precedent.
//
//  Four more questions are about the app and have one true answer (free, offline, making pictures, "are you
//  ChatGPT?"); Mini got all four wrong or cold in the same sample.
//
//  Every claim is a live fact handed in by the shell: with web search off, the introduction does not mention it.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.75 (matching and claims pinned by OpeningReplyTests;
//  whether a true first answer keeps anyone is unmeasured). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-29 — `.face`: Mini said it had no access to the screen. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `deletesMemories`: the phone said "You can read and delete every memory",
//  and its Memories has no delete. Off unless a shell says so. Confidence 0.85.
//  Open: English only. A German, French, Spanish or Portuguese hello still goes to the model.
//

import Foundation

public enum OpeningReply {
    public enum Kind: Sendable, Equatable {
        case greeting
        case introduction
        /// "is this free?" On Mini it became a web search about English phrasing.
        case price
        /// "do you work offline?" drew "Not exactly. Yes, some of it can.", the answer to a different question.
        case offline
        /// "can you generate images?" drew the wiring decline.
        case makingImages
        /// "are you chatgpt?" and its neighbours.
        case otherAssistant
        case thisOtherAssistant
        /// "why is there a fox on the screen?" Mini has no idea it has a face since its prompt got short (2026-12-29).
        case face

        /// "is this ChatGPT?" can be about a page or a pasted text later in a chat, and so can the kinds below it.
        /// Only a question put to M1K3 itself is answered at any point.
        public var firstMessageOnly: Bool {
            switch self {
            case .greeting, .introduction, .price, .thisOtherAssistant, .face: true
            case .offline, .makingImages, .otherAssistant: false
            }
        }
    }

    /// What the introduction may claim, read when the turn starts.
    public struct Facts: Sendable, Equatable {
        public var webSearch: Bool
        /// The brain answering now can look at a photo.
        public var seesPictures: Bool
        /// Memory capture is on.
        public var remembers: Bool
        /// The app has a way to delete one memory. The Mac's Memories does; the phone's only lists and searches.
        public var deletesMemories: Bool
        /// The reply will be read aloud: sentences, no list.
        public var spoken: Bool
        /// Someone who has hardly used M1K3 yet. A regular's "good morning" gets no introduction.
        public var newcomer: Bool
        /// Mini answers. It is asked how someone is feeling whenever they speak of themselves (`CrisisReply.isPersonal`), it
        /// gets no rules beside the question, and a request for its own instructions is answered for it.
        public var isMini: Bool

        /// Answers a person has had before they stop being a newcomer.
        public static let newcomerTurns = 5

        public init(
            webSearch: Bool, seesPictures: Bool, remembers: Bool, spoken: Bool, newcomer: Bool = true, isMini: Bool = false,
            deletesMemories: Bool = false
        ) {
            self.webSearch = webSearch
            self.seesPictures = seesPictures
            self.remembers = remembers
            self.spoken = spoken
            self.newcomer = newcomer
            self.isMini = isMini
            self.deletesMemories = deletesMemories
        }
    }

    private static let greetings: Set<String> = [
        "hi", "hi there", "hi hi", "hiya", "hello", "hello there", "hey", "hey there", "yo", "howdy",
        "good morning", "good afternoon", "good evening",
    ]

    private static let introductions: Set<String> = [
        "who are you", "what are you", "what can you do", "what can you do for me", "what do you do",
        "what can you help with", "what can you help me with", "how can you help", "how can you help me",
        "what is this", "what is this app", "what does this app do", "what is m1k3", "who is m1k3",
        "tell me about yourself", "introduce yourself", "what's your name", "what is your name",
    ]

    private static let aboutTheApp: [(Kind, Set<String>)] = [
        (.introduction, introductions),
        (.price, [
            "is this free", "is it free", "is this app free", "are you free", "are you free to use", "is m1k3 free",
            "do i have to pay", "do i need to pay", "how much does this cost", "how much does it cost",
            "how much is this app", "is there a subscription", "do i need an account", "do i need a subscription",
        ]),
        (.offline, [
            "do you work offline", "does this work offline", "does it work offline", "does this app work offline",
            "can you work offline", "can i use you offline", "can i use this offline",
            "do you need internet", "do you need the internet", "do you need wifi", "do you need wi-fi",
            "do you work without internet", "do you work without the internet", "does this need internet",
        ]),
        (.makingImages, [
            "can you generate images", "can you generate pictures", "can you generate an image", "can you make images",
            "can you make pictures", "can you create images", "can you create pictures", "can you draw",
            "can you draw pictures", "do you generate images", "do you make images",
        ]),
        (.otherAssistant, Set(others.map { "are you " + $0 })),
        (.thisOtherAssistant, Set(others.map { "is this " + $0 })),
        (.face, faces),
    ]

    /// Every way to point at it: whichever look is worn, "the animal" and "the thing on the screen" included. "What is a
    /// fox?" is about foxes and is not here.
    private static let faces: Set<String> = {
        let figures = [
            "fox", "animal", "creature", "face", "robot", "gecko", "lizard", "monkey", "colobus", "bird", "sparrow", "squid",
            "octopus", "inkfish", "avatar", "figure", "thing",
        ]
        let places = ["on the screen", "on my screen", "on screen", "in the background", "behind the chat"]
        var phrases: Set = ["what do you look like", "do you have a face", "is that you", "is that your face", "is that you on the screen"]
        for figure in figures {
            let article = "aeiou".contains(figure.prefix(1)) ? "an" : "a"
            for opening in ["why is there \(article)", "what is the", "what's the", "what is that", "what's that", "what is this", "who is the", "who's the"] {
                phrases.formUnion(places.map { "\(opening) \(figure) \($0)" })
            }
            phrases.insert("why is there \(article) \(figure)")
            // "Are you a robot?" asks what M1K3 is, not which picture is its own.
            guard !["robot", "figure", "thing"].contains(figure) else { continue }
            phrases.formUnion(["are you the \(figure)", "are you \(article) \(figure)", "is the \(figure) you", "is that \(figure) you"])
        }
        return phrases
    }()

    private static let others = ["chatgpt", "chat gpt", "gpt", "siri", "gemini", "claude", "alexa", "copilot"]

    /// Every phrase that is answered here, for the test that reads each one beside its answer.
    static var everyPhrase: [(phrase: String, kind: Kind)] {
        greetings.sorted().map { ($0, .greeting) }
            + aboutTheApp.flatMap { kind, phrases in phrases.sorted().map { ($0, kind) } }
    }

    private static func aboutTheApp(_ text: String) -> Kind? {
        aboutTheApp.first { $0.1.contains(text) }?.0
    }

    /// What kind of opener the whole message is, or nil when it asks for something real.
    public static func kind(of message: String) -> Kind? {
        guard message.utf8.count <= 80 else { return nil } // longer than any phrase here, a pasted page included
        let words = words(in: message)
        if let kind = aboutTheApp(words.joined(separator: " ")) { return kind }
        // "hey M1K3" is "hey".
        let bare = words.last == "m1k3" && words.count > 1 ? Array(words.dropLast()) : words
        let text = bare.joined(separator: " ")
        if greetings.contains(text) { return .greeting }
        // "Hi, what can you do?": a hello and then the question.
        for length in 1 ... 2 where bare.count > length && greetings.contains(bare.prefix(length).joined(separator: " ")) {
            if let kind = aboutTheApp(bare.dropFirst(length).joined(separator: " ")) { return kind }
        }
        return nil
    }

    /// Lowercased words; punctuation and emoji split them and are dropped, except a hyphen or apostrophe inside
    /// a word, so "yo-yo" is never "yo yo".
    private static func words(in message: String) -> [String] {
        message.lowercased()
            .split { !($0.isLetter || $0.isNumber || $0 == "-" || $0 == "'" || $0 == "’") }
            .map(String.init)
    }

    public static let greetingCount = 3

    /// The words. `device` is `HostPlatform.yourDevice` ("your device", "your machine"); `pick` chooses a greeting,
    /// so two first hellos need not read the same. An answer about the app is a statement, never a "yes" or "no"
    /// lead: "do you work offline?" and "do you need internet?" share one, and so do "is it free?" and "do I have
    /// to pay?".
    public static func text(_ kind: Kind, facts: Facts, device: String, pick: Int = 0) -> String {
        switch kind {
        case .greeting:
            let words = facts.newcomer ? [
                "Hi, I'm M1K3. I run on \(device). What's on your mind?",
                "Hello, M1K3 here. Ask me anything, or hand me something to read. Where shall we start?",
                "Hey, I'm M1K3. A question, an idea, a bit of writing: what can I do for you?",
            ] : ["Hi again. What's on your mind?", "Hello. What are we doing today?", "Hey. Where shall we start?"]
            return words[((pick % words.count) + words.count) % words.count]
        case .introduction:
            return facts.spoken ? spokenIntroduction(facts, device: device) : introduction(facts, device: device)
        case .price:
            // Free in the live store on 2026-12-29 (itunes.apple.com/lookup, six countries) and nothing in the app is
            // for sale: `nothingIsForSale` fails the day something is, and this line goes with it.
            return "M1K3 is free: no account and no subscription. What can I do for you?"
        case .offline:
            // True because the shell hands facts over only for a brain on this device (never Home or Private Cloud).
            return "I work with no signal, because my brain runs on \(device)."
                + (facts.webSearch ? " Looking something up on the web needs a connection." : "")
        case .makingImages:
            return "I can't make pictures."
                + (facts.seesPictures ? " I can look at a photo you add and tell you about it," : " I can read a file you add,")
                + " and I can write, explain and plan. What are you working on?"
        case .face:
            // True of every look: `AvatarState` drives each one through listening, thinking and speaking.
            return "The figure on the screen is me. It moves as I listen, think and talk, and you can pick another look in Settings."
        case .otherAssistant, .thisOtherAssistant:
            return "No, I'm M1K3. The brain answering you now runs on \(device). What can I do for you?"
        }
    }

    private static func introduction(_ facts: Facts, device: String) -> String {
        var lines = [
            "**Talk it through.** Type, or switch to voice and I'll answer out loud.",
            "**Write and explain.** An email, an idea, some homework, a bit of code.",
            facts.seesPictures
                ? "**Read things for you.** Add a PDF or a photo and ask me about it."
                : "**Read things for you.** Add a PDF or a text file and ask me about it.",
        ]
        if facts.webSearch { lines.append("**Look things up** on the web, when you're online.") }
        if facts.remembers {
            lines.append("**Remember what you tell me.** You can read\(facts.deletesMemories ? " and delete" : "") every memory.")
        }
        return "I'm M1K3, an AI that runs on \(device). I can:\n\n"
            + lines.map { "- " + $0 }.joined(separator: "\n")
            + "\n\nWhat would you like to start with?"
    }

    private static func spokenIntroduction(_ facts: Facts, device: String) -> String {
        var can = ["talk things through", "help you write", facts.seesPictures ? "read a PDF or a photo" : "read a PDF"]
        if facts.webSearch { can.append("look things up on the web") }
        let last = can.removeLast()
        return "I'm M1K3, an AI that runs on \(device). I can \(can.joined(separator: ", ")) and \(last)."
            + (facts.remembers ? " I'll remember what you tell me, too." : "")
            + " What would you like to start with?"
    }
}
