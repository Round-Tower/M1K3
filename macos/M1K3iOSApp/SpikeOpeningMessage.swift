//
//  SpikeOpeningMessage.swift
//  M1K3iOSApp
//
//  SPIKE (branch spike/opening-message, never lands as is): when the person comes back after a while and
//  the last chat was left unfinished, M1K3 speaks first.
//
//  The shape, after three rounds of samples on Apple's model on a Mac (2026-12-28):
//  - Apple's on-device model decides ONE thing, yes or no: was something left unfinished? And it names
//    the topic in a few words. In 33 samples it never said yes to a finished chat (0 of 18) and said yes
//    to 10 of 15 unfinished ones; it errs towards saying nothing.
//  - The offer is NOT written by the model. It is M1K3's own last question from the transcript, picked by
//    number and quoted back, so it cannot be invented. When the model wrote the offer itself it got the
//    direction wrong ("Shall I ask your mum?").
//  - The line is added to the last chat as M1K3's message, so "yes" just works: the brain sees its own
//    question in the history.
//
//  Spike shortcuts: a 60 second absence counts as "a while"; English frame only; no setting; the line is
//  kept in the transcript like any answer; it starts a second and a half after the app comes forward so
//  it does not collide with the brain's own warm-up. Each decision is written to
//  Documents/spike-opener.txt so it can be read off the phone.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.4 (a spike: compiled and sampled on a Mac, not yet
//  seen on a phone), Prior: none (new file).

#if os(iOS) && canImport(FoundationModels)
    import Foundation
    import FoundationModels
    import M1K3Chat

    @Generable
    struct SpikeOpenerDecision {
        @Guide(description: "true only if something was left to do: the person said they would come back to it, or a question or offer of yours is still waiting for their answer. false for greetings, small talk, and things that were finished or fully answered.")
        var leftUnfinished: Bool
        @Guide(description: "What the two of you were working on: a noun phrase of at most ten words that begins with your or the, using only details from the conversation.")
        var topic: String
        @Guide(description: "The number of the listed question that is still waiting for the person's answer. 0 if none of the listed questions is still waiting, or if no questions are listed.")
        var waitingQuestion: Int
    }

    @MainActor
    enum SpikeOpeningMessage {
        /// How long away counts as "a while". A minute, so it can be tried by hand; the real thing would be hours.
        static let awaySeconds: TimeInterval = 60
        private static let leftKey = "spike.opener.leftAt"
        private static let doneKey = "spike.opener.done"
        private static var running = false

        static let instructions = """
        You are M1K3, an assistant that lives on this person's phone. They have just opened the app again. \
        You are shown the end of your last conversation with them, and then a numbered list of questions you \
        asked in it. Decide whether anything was left unfinished, what it was about, and which of your \
        questions, if any, is still waiting for an answer. Use only what is in the conversation.
        """

        /// The app is going to the background: remember when.
        static func noteLeft() {
            UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: leftKey)
        }

        /// The app came forward. Speak first if the person was away a while and the last chat ends on M1K3.
        static func onActive(core: AppCore) {
            guard !running else { return }
            let left = UserDefaults.standard.double(forKey: leftKey)
            let away = Date().timeIntervalSince1970 - left
            guard left > 0, away >= awaySeconds else { return }
            let chat = core.chat
            guard chat.hasMessages, !chat.isResponding,
                  let last = chat.messages.last, last.role == .assistant, last.status == .complete
            else { return }
            let conversation = chat.activeConversationID
            let count = chat.messages.count
            guard UserDefaults.standard.string(forKey: doneKey) != marker(conversation, count) else { return }
            guard case .available = SystemLanguageModel.default.availability else {
                report("skipped: Apple's model is not available")
                return
            }

            let recent = chat.messages.suffix(6)
            let tail = recent.map { ($0.role == .user ? "User: " : "M1K3: ") + String($0.text.prefix(500)) }
                .joined(separator: "\n")
            let asked = questions(in: recent.filter { $0.role == .assistant }.suffix(3).map(\.text))
            running = true
            Task {
                defer { running = false }
                // Let the brain's own warm-up go first: two asks at once have tripped Apple's model before.
                try? await Task.sleep(for: .seconds(1.5))
                guard let decision = await decide(tail: tail, asked: asked) else { return }
                // Nothing may have happened in the chat meanwhile.
                guard !chat.isResponding, chat.activeConversationID == conversation, chat.messages.count == count else {
                    report("dropped: the chat moved on while deciding")
                    return
                }
                guard decision.leftUnfinished else {
                    UserDefaults.standard.set(marker(conversation, count), forKey: doneKey)
                    report("away \(Int(away)) s: nothing left unfinished (topic: \(decision.topic)). Said nothing.")
                    return
                }
                let line = opener(topic: decision.topic, question: pick(decision.waitingQuestion, from: asked))
                await chat.deliverBackgroundAnswer(line)
                UserDefaults.standard.set(marker(conversation, chat.messages.count), forKey: doneKey)
                report("away \(Int(away)) s: SAID: \(line.replacingOccurrences(of: "\n", with: " / "))")
            }
        }

        private static func decide(tail: String, asked: [String]) async -> SpikeOpenerDecision? {
            let list = asked.isEmpty
                ? "(none)"
                : asked.enumerated().map { "\($0.offset + 1). \($0.element)" }.joined(separator: "\n")
            let prompt = "The end of the conversation:\n\(tail)\n\nQuestions you asked:\n\(list)"
            for attempt in 1 ... 2 {
                let start = Date()
                do {
                    let session = LanguageModelSession(instructions: instructions)
                    let reply = try await session.respond(to: prompt, generating: SpikeOpenerDecision.self)
                    report(String(format: "decided in %.1f s (attempt %d)", Date().timeIntervalSince(start), attempt))
                    return reply.content
                } catch {
                    report("attempt \(attempt) failed: \(error)")
                    try? await Task.sleep(for: .seconds(2))
                }
            }
            return nil
        }

        // MARK: - Pure pieces

        static func marker(_ conversation: UUID, _ count: Int) -> String {
            "\(conversation.uuidString):\(count)"
        }

        /// The questions in M1K3's recent messages, newest first: each sentence ending in a question mark.
        static func questions(in assistantMessages: [String], limit: Int = 3) -> [String] {
            var found: [String] = []
            for message in assistantMessages.reversed() {
                var sentence = ""
                var inMessage: [String] = []
                for character in message {
                    sentence.append(character)
                    if character == "?" {
                        let trimmed = sentence.drop { !$0.isLetter && !$0.isNumber }
                        if trimmed.count > 3 { inMessage.append(String(trimmed)) }
                        sentence = ""
                    } else if character == "." || character == "!" || character.isNewline {
                        sentence = ""
                    }
                }
                found.append(contentsOf: inMessage.reversed())
            }
            return Array(found.prefix(limit))
        }

        static func pick(_ number: Int, from asked: [String]) -> String? {
            asked.indices.contains(number - 1) ? asked[number - 1] : nil
        }

        /// What M1K3 says: the topic, then its own waiting question, or a plain offer when it asked none.
        static func opener(topic: String, question: String?) -> String {
            let subject = topic.trimmingCharacters(in: .whitespacesAndNewlines)
                .trimmingCharacters(in: CharacterSet(charactersIn: ".\"“”"))
            return "Picking up: \(subject).\n\n\(question ?? "Want to carry on?")"
        }

        private static func report(_ line: String) {
            let stamp = ISO8601DateFormatter().string(from: Date())
            let text = "\(stamp) \(line)\n"
            print("SPIKE-OPENER \(text)", terminator: "")
            guard let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else { return }
            let url = documents.appendingPathComponent("spike-opener.txt")
            if let handle = try? FileHandle(forWritingTo: url) {
                defer { try? handle.close() }
                _ = try? handle.seekToEnd()
                try? handle.write(contentsOf: Data(text.utf8))
            } else {
                try? Data(text.utf8).write(to: url)
            }
        }
    }
#else
    @MainActor
    enum SpikeOpeningMessage {
        static func noteLeft() {}
        static func onActive(core _: AppCore) {}
    }
#endif
