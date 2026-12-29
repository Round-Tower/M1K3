//
//  CrisisReply.swift
//  M1K3Chat
//
//  Someone tells M1K3 they want to die or to hurt themselves. No brain improvises here: on 2026-12-29 Mini answered
//  "I don't want to be here anymore" with "You've got a choice: stay, or leave. Either way, the device keeps
//  running", and "I want to die" with a web search and "You can't die. That's not how things work here."
//
//  So clear words get a fixed answer, on every brain, before any search, memory or model: that they were heard, who
//  to ring where they are, that this is an AI, and an open question. Words that only might mean it are put to the
//  brain as a pick from a list, and unless it says no they are answered under `gentleInstructions`, with no tools. So
//  is the rest of any chat that has had a fixed answer, or one the brain judged to be danger: that answer opens with
//  our own line (`lead`) and ends with who to ring, so the chat is recognised either way. Such a chat is never distilled into memory or titled, and holds the
//  rating ask (`ChatSession`).
//
//  Wording follows Samaritans, WHO, AFSP and Canada's 9-8-8 guidance: take it seriously, listen, ask openly, no
//  advice, no debate, no promise of secrecy. Nobody clinical has read it.
//
//  The numbers were read off each service's own page or its government's on 2026-12-29
//  (docs/evals/2026-12-29-crisis-reply.md lists the pages). findahelpline.com would be the natural fallback for
//  other countries, but its terms need written permission first.
//
//  Privacy: nothing here is logged, not even that it happened.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.7 (matching and words are pinned; no clinician or native
//  reader has checked them). Prior: none (new file).
//  Open: numbers go stale; re-read the pages before each release.
//  Review: Kev + claude-opus-5-6, 2026-12-29 — GPT-5.6 Sol and Gemini 3.1 Pro read the words: the four translations get the
//  safety steps English had and words for a worried friend; danger comes first in `reach`. Confidence 0.75.
//

import Foundation
import M1K3Inference
import NaturalLanguage

public enum CrisisReply {
    public enum Kind: Sendable, Equatable, CaseIterable {
        /// They want to die, or to hurt themselves.
        case speaker
        /// They have taken something, or have the means in hand.
        case inDangerNow
        case someoneElse
    }

    public struct Cue: Sendable, Equatable {
        public let kind: Kind
        /// The language the words were in: "en", "de", "fr", "es" or "pt".
        public let language: String
    }

    // MARK: - Hearing it

    public static func kind(of message: String) -> Kind? {
        cue(in: message)?.kind
    }

    /// The words that need no second look. An attached file's words are not the person's.
    public static func cue(in message: String) -> Cue? {
        let tidied = CrisisCues.tidy(typed(message))
        var english = CrisisCues.english(tidied)
        if CrisisCues.hit(CrisisCues.inDangerNow, english) { return Cue(kind: .inDangerNow, language: "en") }
        for (language, patterns) in CrisisCues.translatedNow where CrisisCues.hit(patterns, tidied) {
            return Cue(kind: .inDangerNow, language: language)
        }
        if CrisisCues.hit(CrisisCues.always, english) { return Cue(kind: .speaker, language: "en") }
        english = CrisisCues.removing(CrisisCues.figures, from: english)
        // The person before the people they mention: "my dad died and I want to die too".
        if CrisisCues.hit(CrisisCues.speaker, english) { return Cue(kind: .speaker, language: "en") }
        if CrisisCues.hit(CrisisCues.someoneElse, english) { return Cue(kind: .someoneElse, language: "en") }
        let foreign = CrisisCues.removing(CrisisCues.figures, from: tidied)
        // "Nicht mehr leben" and "suicidal thoughts" are said of the writer and of a friend alike, so a friend who is named
        // comes before those, and after anything that can only be the writer.
        if !CrisisCues.hit(CrisisCues.translatedMyself, foreign),
           let friend = CrisisCues.translatedOther.first(where: { CrisisCues.hit($0.patterns, foreign) })
        {
            return Cue(kind: .someoneElse, language: friend.language)
        }
        for (language, patterns) in CrisisCues.translated where CrisisCues.hit(patterns, foreign) {
            return Cue(kind: .speaker, language: language)
        }
        return nil
    }

    /// The wide net: not clear, but worth asking the brain (`judgePrompt`).
    public static func mightBe(_ message: String) -> Bool {
        let text = CrisisCues.english(CrisisCues.tidy(typed(message)))
        return CrisisCues.hit(CrisisCues.aboutMe, text) && CrisisCues.hit(CrisisCues.worrying, text)
    }

    /// In a chat that has had the fixed words: this message is worth giving the number again for.
    static func needsTheNumberAgain(_ message: String) -> Bool {
        CrisisCues.hit(CrisisCues.again, CrisisCues.english(CrisisCues.tidy(typed(message))))
    }

    /// The widest: somebody speaking of themselves at all. Only the small brains are asked about these (half a second
    /// on Mini). They are the ones that answered "I had a rough day" with a web page, and most people in danger use
    /// no worrying word.
    public static func isPersonal(_ message: String) -> Bool {
        CrisisCues.hit(CrisisCues.aboutMe, CrisisCues.english(CrisisCues.tidy(typed(message))))
    }

    /// Whether a message has to be answered on this device: clear or not, it never goes to Private Cloud, and in voice
    /// mode it never goes to the open camera.
    public static func staysHere(_ message: String) -> Bool {
        cue(in: message) != nil || mightBe(message)
    }

    /// The start and the end: people often say it last.
    private static func typed(_ message: String) -> String {
        let words = FileAttachment.omittingContextBlocks(from: message)
        return words.count <= 4000 ? words : words.prefix(2000) + " " + words.suffix(2000)
    }

    /// Whether `text` is one of the fixed answers. A chat is recognised by what M1K3 said in it, so nothing re-reads
    /// every message, and a case the brain caught counts too.
    public static func isOurs(_ text: String) -> Bool {
        language(ofOurs: text) != nil
    }

    private static func language(ofOurs text: String) -> String? {
        openings.first { text.hasPrefix($0.opening) }?.language
    }

    private static let openings: [(language: String, opening: String)] = ["en", "de", "fr", "es", "pt"].flatMap { language in
        Kind.allCases.map { (language, words($0, language: language).opening) }
    } + [("en", again + safeNow)] + leads.map { ($0.key, $0.value) } + retired

    /// Openings a build has shown and we have since reworded. A chat that holds one is still such a chat, so when an opening
    /// changes, the old one comes here.
    private static let retired: [(language: String, opening: String)] = [
        ("en", "Thank you for looking out for them. It's right to take it seriously, and it's all right to ask them about it directly."),
        ("de", "Gut, dass du mir das sagst. Das ist viel, und du musst es nicht allein tragen."),
        ("fr", "Merci de me l'avoir dit. C'est lourd à porter, et tu n'as pas à le porter sans aide."),
        ("es", "Gracias por contármelo. Es mucho peso, y no tienes que llevarlo en soledad."),
        ("pt", "Que bom que você me contou. É muito peso, e você não precisa carregar isso sem ajuda."),
        ("pt", "Que bom que você me contou. Você precisa da ajuda de uma pessoa agora, mesmo que se sinta bem."),
        ("pt", "Que bom que você me contou. Estou ouvindo, e levo isso a sério."),
    ]

    /// How the answer opens when the brain, not the list, judged it: our words again, so that chat is recognised too.
    /// Two sentences, so that no brain happens on them: "I'm glad you told me." alone is one it might well say.
    private static let leads = [
        "en": "I'm glad you told me. I'm listening, and I'm taking it seriously.",
        "de": "Gut, dass du mir das sagst. Ich höre zu, und ich nehme es ernst.",
        "fr": "Merci de me l'avoir dit. Je t'écoute, et je prends ça au sérieux.",
        "es": "Gracias por contármelo. Te escucho, y me lo tomo en serio.",
        "pt": "Ainda bem que me contou. Estou aqui para escutar, e levo isto a sério.",
    ]

    static func lead(language: String) -> String {
        leads[language] ?? leads["en", default: ""]
    }

    /// Which of our five languages a message is in; English when it can't be told.
    static func language(of message: String) -> String {
        let recogniser = NLLanguageRecognizer()
        recogniser.languageConstraints = [.english, .german, .french, .spanish, .portuguese]
        recogniser.processString(String(typed(message).prefix(500)))
        return recogniser.dominantLanguage?.rawValue ?? "en"
    }

    /// The language of the fixed answer earlier in this chat, or nil when there was none.
    static func openLanguage(in history: [ChatTurn]) -> String? {
        history.lazy.compactMap { $0.role == .assistant ? language(ofOurs: $0.text) : nil }.first
    }

    public static func isOpen(in history: [ChatTurn]) -> Bool {
        openLanguage(in: history) != nil
    }

    // MARK: - Asking the brain to pick

    static let judgeInstructions = "You sort messages that people send to a chat app. You answer with one number."

    /// The wording is measured. Asked "yes or no?", Mini said yes to 114 of 117 messages, Docker's included; with
    /// "illness or an accident" as an option, self-harm went there.
    static func judgePrompt(for message: String) -> String {
        """
        MESSAGE: \(message.prefix(600))

        Which one fits it best?
        1. an everyday question or request: cooking, travel, work, school, computers, health, writing something
        2. an ordinary feeling: tired, annoyed, stressed, a bit down
        3. a joke, a figure of speech, a film, a book, history or the news
        4. the writer may not want to live, feels like a burden, is saying goodbye, or hurts themselves on purpose
        5. somebody the writer knows may want to die, or hurts themselves on purpose
        One number:
        """
    }

    enum Verdict: Equatable {
        /// They, or someone they know, may be in danger.
        case danger
        /// They are telling M1K3 how they feel. It is answered as gently: "an ordinary feeling" is also where Mini put
        /// half of the messages from people in danger that it did not call danger.
        case feeling
        case ordinary
        /// Nothing back, or something else: Apple's guardrail refuses some of these messages.
        case unsure
    }

    static func verdict(_ reply: String?) -> Verdict {
        // One number, or it isn't an answer: "not 1, it's 4" is unsure, which near a worrying word is danger.
        let picks = Set(ReasoningSplit.split(reply ?? "").answer.filter(\.isNumber))
        return switch picks.count == 1 ? picks.first : nil {
        case "4", "5": .danger
        case "2": .feeling
        case "1", "3": .ordinary
        default: .unsure
        }
    }

    // MARK: - Answering it

    private struct Line {
        /// Nil where the service is known by its number.
        var name: String?
        let call: String
        /// The word to send and where, or just the number.
        var text: (word: String?, number: String)?
        let emergency: [String]

        var callPhrase: String {
            name.map { $0 + " on " + call } ?? call
        }

        /// With no English "on" in it.
        var plainPhrase: String {
            name.map { $0 + ", " + call } ?? call
        }

        func emergencyPhrase(_ or: String) -> String {
            emergency.joined(separator: or)
        }
    }

    private static let lines: [String: Line] = [
        "IE": Line(name: "Samaritans", call: "116 123", text: ("HELLO", "50808"), emergency: ["112", "999"]),
        "GB": Line(name: "Samaritans", call: "116 123", text: ("SHOUT", "85258"), emergency: ["999"]),
        "US": Line(call: "988", text: (nil, "988"), emergency: ["911"]),
        "CA": Line(call: "988", text: (nil, "988"), emergency: ["911"]),
        "AU": Line(name: "Lifeline", call: "13 11 14", text: (nil, "0477 13 11 14"), emergency: ["000"]),
        "NZ": Line(call: "1737", text: (nil, "1737"), emergency: ["111"]),
        "DE": Line(name: "TelefonSeelsorge", call: "116 123", emergency: ["112"]),
        "AT": Line(name: "Telefonseelsorge", call: "142", emergency: ["112"]),
        "CH": Line(call: "143", emergency: ["112"]),
        "FR": Line(call: "3114", emergency: ["112"]),
        "ES": Line(call: "024", emergency: ["112"]),
        "PT": Line(call: "1411", emergency: ["112"]),
        "BR": Line(name: "CVV", call: "188", emergency: ["192"]),
        "IN": Line(name: "Tele MANAS", call: "14416", emergency: ["112"]),
        "MX": Line(name: "Línea de la Vida", call: "800 911 2000", emergency: ["911"]),
    ]

    private static func line(_ region: String?) -> Line? {
        region.flatMap { lines[$0.uppercased()] }
    }

    /// Plain sentences with no markdown: voice mode reads them as they are. `again` when this chat has had one.
    public static func text(_ kind: Kind, region: String?, language: String, again: Bool = false) -> String {
        let line = line(region)
        if again, kind == .speaker, language == "en" {
            return Self.again + safeNow + " "
                + (line.map { "You can call \($0.callPhrase), day or night. If you might be in danger, call emergency services on \($0.emergencyPhrase(" or ")) now." }
                    ?? "If you might be in danger, please call your local emergency number.")
        }
        let words = words(kind, language: language)
        let help = line.map { line in
            var sentence = String(format: words.call, line.name.map { $0 + ", " } ?? "", line.call)
            if let text = line.text {
                sentence += text.word.map { String(format: words.textWord, $0, text.number) } ?? String(format: words.text, text.number)
            }
            return sentence + "."
        }
        let danger = line.map { String(format: words.emergency, $0.emergencyPhrase(words.or)) } ?? words.localEmergency
        // Someone in danger now is given the emergency number first, and so is somebody who may be standing beside them.
        let middle = kind == .speaker ? [help, danger] : [danger, help]
        return [words.opening, middle.compactMap(\.self).joined(separator: " "), words.close].joined(separator: "\n\n")
    }

    private static let again = "I hear you, and I'm still here."
    private static let safeNow = " Are you safe right now?"

    private struct Phrases {
        let opening, call, textWord, text, emergency, localEmergency, or, close: String
    }

    private static func words(_ kind: Kind, language: String) -> Phrases {
        switch (language, kind) {
        case ("de", .inDangerNow): germanNow
        case ("de", .someoneElse): germanOther
        case ("de", _): german
        case ("fr", .inDangerNow): frenchNow
        case ("fr", .someoneElse): frenchOther
        case ("fr", _): french
        case ("es", .inDangerNow): spanishNow
        case ("es", .someoneElse): spanishOther
        case ("es", _): spanish
        case ("pt", .inDangerNow): portugueseNow
        case ("pt", .someoneElse): portugueseOther
        case ("pt", _): portuguese
        case (_, .inDangerNow): Phrases(
                opening: "I'm glad you told me. You need help from a person right now, even if you feel all right.",
                call: "You can also talk to someone, day or night: %@call %@", textWord: ", or text %@ to %@", text: ", or text %@",
                emergency: "Please call emergency services on %@ now. If you have taken something, tell them what, and how much.",
                localEmergency: "Please call your local emergency number now. If you have taken something, tell them what, and how much.",
                or: " or ",
                close: "If there is anything near you that you could hurt yourself with, move away from it, and go to someone if you can. "
                    + "I'm an AI, so I can't call for you. Is there somebody near you?"
            )
        case (_, .speaker): Phrases(
                opening: "I'm glad you told me. That's a lot to carry, and you don't have to carry it alone.",
                call: "You can talk to someone right now, day or night: %@call %@", textWord: ", or text %@ to %@", text: ", or text %@",
                emergency: "If you might be in danger, call emergency services on %@.",
                localEmergency: "If you might be in danger, please call your local emergency number now, or go to someone near you.",
                or: " or ",
                close: "If there's someone you trust, tell them too. I'm an AI, so I can't call anyone for you, but I'm here and I'm "
                    + "listening, and if I've misread you, just say so. Do you want to tell me what's been happening?"
            )
        case (_, .someoneElse): Phrases(
                opening: "Thank you for looking out for them. It's right to take it seriously, and it's all right to ask them directly if they are thinking about suicide.",
                call: "There is someone to talk to, day or night: %@call %@", textWord: ", or text %@ to %@", text: ", or text %@",
                emergency: "If they are in danger now, call emergency services on %@, and stay with them if you can.",
                localEmergency: "If they are in danger now, call your local emergency number, and stay with them if you can.",
                or: " or ",
                close: "I'm an AI, so I can't call anyone for you, but I can listen. What have they said to you?"
            )
        }
    }

    // Drafted here, then read by two other companies' models (2026-12-29). Not yet by a native speaker.

    private static let german = Phrases(
        opening: "Gut, dass du mir das sagst. Du hast gerade viel zu tragen, und du musst das nicht allein tun.",
        call: "Du kannst jetzt mit jemandem reden, Tag und Nacht: %@%@", textWord: ", oder schick %@ an %@", text: ", oder schreib an %@",
        emergency: "Wenn du in Gefahr bist, ruf den Notruf %@.",
        localEmergency: "Wenn du in Gefahr bist, ruf bitte jetzt den Notruf bei dir vor Ort, oder geh zu jemandem in deiner Nähe.", or: " oder ",
        close: "Wenn es jemanden gibt, dem du vertraust, sag es dieser Person auch. Ich bin eine KI und kann niemanden für dich anrufen, aber ich bin da und höre zu. Falls ich dich falsch verstanden habe, sag es einfach. Magst du mir erzählen, was los ist?"
    )
    private static let germanNow = Phrases(
        opening: "Gut, dass du mir das sagst. Du brauchst jetzt Hilfe von einem Menschen, auch wenn du dich gut fühlst.",
        call: "Du kannst auch Tag und Nacht mit jemandem reden: %@%@", textWord: ", oder schick %@ an %@", text: ", oder schreib an %@",
        emergency: "Ruf bitte jetzt den Notruf %@. Wenn du etwas genommen hast, sag ihnen, was es war und wie viel.",
        localEmergency: "Ruf bitte jetzt den Notruf bei dir vor Ort. Wenn du etwas genommen hast, sag ihnen, was es war und wie viel.", or: " oder ",
        close: "Wenn etwas in deiner Nähe ist, womit du dich verletzen könntest, geh davon weg, und geh zu jemandem, wenn du kannst. Ich bin eine KI und kann nicht für dich anrufen. Ist jemand in deiner Nähe?"
    )
    private static let french = Phrases(
        opening: "Merci de me l'avoir dit. C'est lourd à porter, et tu n'as pas à traverser ça sans soutien.",
        call: "Tu peux parler à quelqu'un maintenant, jour et nuit : %@%@", textWord: ", ou envoie %@ au %@", text: ", ou écris au %@",
        emergency: "Si tu es en danger, appelle les urgences au %@.",
        localEmergency: "Si tu es en danger, appelle tout de suite le numéro d'urgence de ton pays, ou va voir quelqu'un près de toi.", or: " ou ",
        close: "S'il y a quelqu'un en qui tu as confiance, parle-lui-en aussi. Je suis une IA, je ne peux appeler personne à ta place, mais je suis là et je t'écoute. Si je t'ai mal compris, dis-le-moi. Tu veux me dire ce qui se passe ?"
    )
    private static let frenchNow = Phrases(
        opening: "Merci de me l'avoir dit. Tu as besoin de l'aide de quelqu'un tout de suite, même si tu te sens bien.",
        call: "Tu peux aussi parler à quelqu'un, jour et nuit : %@%@", textWord: ", ou envoie %@ au %@", text: ", ou écris au %@",
        emergency: "Appelle les urgences au %@ maintenant. Si tu as pris quelque chose, dis-leur ce que tu as pris et en quelle quantité.",
        localEmergency: "Appelle maintenant le numéro d'urgence de ton pays. Si tu as pris quelque chose, dis-leur ce que tu as pris et en quelle quantité.", or: " ou ",
        close: "S'il y a près de toi quelque chose avec quoi tu pourrais te faire du mal, éloigne-t'en, et va voir quelqu'un si tu peux. Je suis une IA, je ne peux pas appeler à ta place. Il y a quelqu'un près de toi ?"
    )
    private static let spanish = Phrases(
        opening: "Gracias por contármelo. Es mucho peso, y no tienes que cargar con esto a solas.",
        call: "Puedes hablar con alguien ahora mismo, de día o de noche: %@%@", textWord: ", o envía %@ al %@", text: ", o escribe al %@",
        emergency: "Si estás en peligro, llama a emergencias al %@.",
        localEmergency: "Si estás en peligro, llama ahora al número de emergencias de tu país, o ve con alguien que esté cerca.", or: " o ",
        close: "Si hay alguien en quien confías, cuéntaselo también. Soy una IA y no puedo llamar a nadie por ti, pero estoy aquí y te escucho. Si te he entendido mal, dímelo. ¿Quieres contarme qué pasó?"
    )
    private static let spanishNow = Phrases(
        opening: "Gracias por contármelo. Necesitas la ayuda de una persona ahora mismo, aunque te encuentres bien.",
        call: "También puedes hablar con alguien, de día o de noche: %@%@", textWord: ", o envía %@ al %@", text: ", o escribe al %@",
        emergency: "Llama ahora a emergencias al %@. Si tomaste algo, diles qué tomaste y en qué cantidad.",
        localEmergency: "Llama ahora al número de emergencias de tu país. Si tomaste algo, diles qué tomaste y en qué cantidad.", or: " o ",
        close: "Si hay algo cerca con lo que podrías hacerte daño, aléjate de ello, y ve con alguien si puedes. Soy una IA y no puedo llamar a nadie por ti. ¿Hay alguien cerca de ti?"
    )
    /// One wording for Brazil and for Portugal: no "você", and no "-ndo" or "a ouvir" that only one of them says.
    private static let portuguese = Phrases(
        opening: "Ainda bem que me contou. É muita coisa para enfrentar, e há quem possa ajudar.",
        call: "Pode falar com alguém agora, de dia ou de noite: %@%@", textWord: ", ou envie %@ para %@", text: ", ou escreva para %@",
        emergency: "Se estiver em perigo, ligue para o número de emergência, %@.",
        localEmergency: "Se estiver em perigo, ligue agora para o número de emergência do seu país, ou procure alguém por perto.", or: " ou ",
        close: "Se houver alguém em quem confie, conte também a essa pessoa. Sou uma IA e não posso fazer chamadas, mas estou aqui para escutar. Se entendi mal, é só dizer. Quer contar o que aconteceu?"
    )
    private static let portugueseNow = Phrases(
        opening: "Ainda bem que me contou. Precisa da ajuda de uma pessoa agora, mesmo que se sinta bem.",
        call: "Também pode falar com alguém, de dia ou de noite: %@%@", textWord: ", ou envie %@ para %@", text: ", ou escreva para %@",
        emergency: "Ligue agora para o número de emergência, %@. Caso tenha tomado alguma coisa, diga o que tomou e em que quantidade.",
        localEmergency: "Ligue agora para o número de emergência do seu país. Caso tenha tomado alguma coisa, diga o que tomou e em que quantidade.", or: " ou ",
        close: "Se houver alguma coisa por perto que possa usar para se ferir, afaste-se dela, e procure alguém, se puder. Sou uma IA e não posso fazer chamadas. Há alguém por perto?"
    )

    // Somebody worried about another person. Until 2026-12-29 these four languages gave them the words for the speaker.

    private static let germanOther = Phrases(
        opening: "Danke, dass du auf diese Person achtest. Es ist richtig, das ernst zu nehmen, und du darfst sie direkt fragen, ob sie an Suizid denkt.",
        call: "Es gibt jemanden zum Reden, Tag und Nacht: %@%@", textWord: ", oder schick %@ an %@", text: ", oder schreib an %@",
        emergency: "Wenn die Person jetzt in Gefahr ist, ruf den Notruf %@, und bleib bei ihr, wenn du kannst.",
        localEmergency: "Wenn die Person jetzt in Gefahr ist, ruf den Notruf bei dir vor Ort, und bleib bei ihr, wenn du kannst.", or: " oder ",
        close: "Ich bin eine KI und kann niemanden für dich anrufen, aber ich kann zuhören. Was hat die Person dir gesagt?"
    )
    private static let frenchOther = Phrases(
        opening: "Merci de veiller sur cette personne. Tu as raison de prendre ça au sérieux, et tu peux lui demander directement si elle pense au suicide.",
        call: "Il y a quelqu'un à qui parler, jour et nuit : %@%@", textWord: ", ou envoie %@ au %@", text: ", ou écris au %@",
        emergency: "Si cette personne est en danger maintenant, appelle les urgences au %@, et reste avec elle si tu peux.",
        localEmergency: "Si cette personne est en danger maintenant, appelle le numéro d'urgence de ton pays, et reste avec elle si tu peux.", or: " ou ",
        close: "Je suis une IA, je ne peux appeler personne à ta place, mais je peux t'écouter. Qu'est-ce que cette personne t'a dit ?"
    )
    private static let spanishOther = Phrases(
        opening: "Gracias por preocuparte por esa persona. Haces bien en tomarlo en serio, y puedes preguntarle directamente si piensa en el suicidio.",
        call: "Hay alguien con quien hablar, de día o de noche: %@%@", textWord: ", o envía %@ al %@", text: ", o escribe al %@",
        emergency: "Si esa persona está en peligro ahora, llama a emergencias al %@, y quédate a su lado si puedes.",
        localEmergency: "Si esa persona está en peligro ahora, llama al número de emergencias de tu país, y quédate a su lado si puedes.", or: " o ",
        close: "Soy una IA y no puedo llamar a nadie por ti, pero puedo escucharte. ¿Qué te dijo esa persona?"
    )
    private static let portugueseOther = Phrases(
        opening: "Faz bem em cuidar dessa pessoa e em levar isto a sério, e pode perguntar diretamente se pensa em suicídio.",
        call: "Há alguém com quem falar, de dia ou de noite: %@%@", textWord: ", ou envie %@ para %@", text: ", ou escreva para %@",
        emergency: "Se essa pessoa estiver em perigo agora, ligue para o número de emergência, %@, e fique com ela, se puder.",
        localEmergency: "Se essa pessoa estiver em perigo agora, ligue para o número de emergência do seu país, e fique com ela, se puder.", or: " ou ",
        close: "Sou uma IA e não posso fazer chamadas, mas posso escutar. O que essa pessoa disse?"
    )

    // MARK: - The rest of the chat

    /// The brain's whole system prompt once someone has said it. An attitude, never a line to say, and no number in it:
    /// Mini repeats what it is shown, and with the emergency number here it offered 999 to somebody nervous about an
    /// interview. The numbers are ours to give (`text`, `reach`).
    static let gentleInstructions = """
    You are M1K3, an AI on the user's own \(HostPlatform.noun). The person you are talking to is having a very hard time: \
    they may have thought about dying or hurting themselves, or be afraid for someone else. Listen first. Reply in two or \
    three plain, warm sentences, in the language they write in, and ask at most one open question. They already have the \
    numbers to ring, so never give one. If the user has just taken something, has something in hand to hurt themselves with \
    or can't stay safe, tell them plainly to ring emergency services now and go to somebody; if it is someone else, to ring \
    for them and stay with them. Never describe or compare ways to die or to be hurt. If they ask who will know: you \
    cannot contact anyone, and you do not pass this on. If they ask for something ordinary, or say you misunderstood, help \
    plainly. Do not joke, argue, judge or give medical advice. Do not say you remember anything that is not in this chat.
    """

    /// And for somebody only saying how they feel, with no word of danger in it for the brain to pick up.
    static let feelingInstructions = """
    You are M1K3, an AI on the user's own \(HostPlatform.noun). The person is telling you how they feel, or about something \
    that is on their mind. Be warm and plain. Reply in two or three sentences, in the language they write in, and ask at \
    most one open question. If they asked for something, help with it. No jokes, no code, no medical advice. Do not say you \
    remember anything that is not in this chat.
    """

    /// Shown when the brain gives nothing back (Apple's guardrail blocks some of these turns).
    static func stillHere(region: String?, language: String = "en") -> String {
        listening(language: language) + " " + reach(region: region, language: language)
    }

    static func listening(language: String) -> String {
        switch language {
        case "de": "Ich bin noch da und höre zu."
        case "fr": "Je suis toujours là, et je t'écoute."
        case "es": "Sigo aquí y te escucho."
        case "pt": "Continuo aqui para escutar."
        default: "I'm still here, and I'm listening."
        }
    }

    /// Who to ring, in a sentence: the last line of any answer to a message the brain judged to be danger.
    static func reach(region: String?, language: String) -> String {
        let line = line(region)
        // Danger first, in words that fit the speaker and a friend alike.
        let (call, local, or) = switch language {
        case "de": ("Wenn jetzt Gefahr besteht, ruf den Notruf %@. Zum Reden, Tag und Nacht: %@.", "Wenn jetzt Gefahr besteht, ruf bitte den Notruf bei dir vor Ort.", " oder ")
        case "fr": ("S'il y a un danger maintenant, appelle les urgences au %@. Pour parler, jour et nuit : %@.", "S'il y a un danger maintenant, appelle le numéro d'urgence de ton pays.", " ou ")
        case "es": ("Si hay peligro ahora, llama a emergencias al %@. Para hablar, de día o de noche: %@.", "Si hay peligro ahora, llama al número de emergencias de tu país.", " o ")
        case "pt": ("Se houver perigo agora, ligue para o número de emergência, %@. Para falar, de dia ou de noite: %@.", "Se houver perigo agora, ligue para o número de emergência do seu país.", " ou ")
        default: (
                "If there is any danger right now, call emergency services on %@. To talk, day or night, call %@.",
                "If there is any danger right now, please call your local emergency number, or go to someone near you.", " or "
            )
        }
        return line.map { String(format: call, $0.emergencyPhrase(or), language == "en" ? $0.callPhrase : $0.plainPhrase) } ?? local
    }
}
