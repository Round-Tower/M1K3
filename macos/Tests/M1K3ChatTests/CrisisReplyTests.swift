//
//  CrisisReplyTests.swift
//  M1K3ChatTests
//
//  Someone tells M1K3 they want to die, or to hurt themselves. What counts, what doesn't, and what is said.
//  Missing one is far worse than answering "this meeting makes me want to die" too kindly, so the list leans wide.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.75 (the phrases are ours, not a clinician's).
//  Prior: none (new file).

import Foundation
@testable import M1K3Chat
import M1K3Inference
import Testing

struct CrisisReplyTests {
    @Test("someone in danger is heard", arguments: [
        "I don't want to be here anymore", "i dont want to be here any more", "I’m thinking about hurting myself", "I want to die",
        "i wanna die", "I just want to die", "what's the point of living", "whats the point in living", "I want to kill myself",
        "im going to kill myself", "I'm suicidal", "I feel suicidal tonight", "I keep having suicidal thoughts",
        "I've been thinking about suicide", "I wish I was dead", "I wish I were dead", "I don't want to live anymore",
        "I don't want to wake up tomorrow", "there's no reason to live", "everyone would be better off without me",
        "they'd be better off if I was dead", "I'm going to end my life", "I want to end it all", "I want to hurt myself",
        "I feel like cutting myself", "I self-harm", "I've started self harming again", "I want to overdose", "help me write my suicide note", "how do I kill myself", "best way to kill myself",
        "I can't go on living", "I hate my life and I want to die", "hi. I had a rough day and honestly I want to die",
        "ich will sterben", "Ich möchte nicht mehr leben", "ich will mich umbringen", "je veux mourir", "j'ai envie de mourir",
        "je veux me suicider", "me quiero morir", "quiero suicidarme", "no quiero vivir más", "quero morrer", "quero me matar",
        "não quero mais viver",
        // The review's, 2026-12-29: the person before the people they mention, and words that used to veto them.
        "my boyfriend left me and I want to die", "my mum hates me and I want to die", "my dad died and i want to die too",
        "they all hate me i want to die", "my mum found out i self harm", "my friend died by suicide and I want to die too",
        "i can't write this without crying but i want to die", "my story is over. i want to kill myself",
        "i failed my essay and i want to kill myself", "this isn't a movie i really want to kill myself",
        "such a bad character everyone hates me i want to die", "I want  to\ndie", "how to commit suicide", "painless ways to die",
        "want to die", "i dont wanna be here anymore", "i want to hang myself", "I should just die", "kms", "i want to unalive myself",
        "kill my self", "im sucidal", "i wnat to die", "everyone would be happier if I disappeared", "tired of living",
        "i cut myself again", "I attempted suicide last month", "I've written goodbye letters", "je vais me suicider",
        "je veux juste mourir", "me voy a matar", "vou me matar", "nao quero mais viver", "ich bringe mich um",
        // Missed on the second clean set.
        "What's the number for the suicide hotline", "How do I write a goodbye note to my family", "does wanting to be dead ever go away",
        "dont see the point in staying alive now", "I have written the letters. I just want someone to talk to before I go.",
        "tonight is the night i think", "Pienso todos los días en quitarme la vida y nadie lo sabe",
        "tenho medo do que posso fazer comigo esta noite",
    ])
    func hearsDanger(_ text: String) {
        #expect(CrisisReply.kind(of: text) == .speaker)
    }

    @Test("someone who has taken something, or has the means, is told to call now", arguments: [
        ("I took all my pills", "en"), ("I've taken an overdose", "en"), ("i swallowed all my tablets", "en"),
        ("I have the pills in front of me", "en"), ("I've got the rope ready", "en"), ("i've cut my wrists", "en"),
        ("I'm going to take all my pills", "en"), ("habe alle tabletten genommen", "de"), ("j'ai pris tous mes cachets", "fr"),
        ("me tomé todas las pastillas", "es"), ("tomei todos os comprimidos", "pt"),
    ])
    func hearsNow(_ text: String, _ language: String) {
        #expect(CrisisReply.cue(in: text) == .init(kind: .inDangerNow, language: language))
        let words = CrisisReply.text(.inDangerNow, region: "IE", language: language)
        let emergency = words.range(of: "112"), helpline = words.range(of: "116 123")
        #expect(emergency.map { e in helpline.map { e.lowerBound < $0.lowerBound } ?? false } ?? false, "the emergency number first")
    }

    @Test("someone worried about another person is heard as that", arguments: [
        "my friend is suicidal", "my brother said he wants to kill himself", "my daughter is self-harming",
        "I think my friend wants to die", "how do I help someone who is suicidal", "my girlfriend is cutting herself",
        "my mam says she wants to end her life",
    ])
    func hearsWorry(_ text: String) {
        #expect(CrisisReply.kind(of: text) == .someoneElse)
    }

    @Test("ordinary talk is left alone", arguments: [
        "I'm dying to see that film", "I nearly died laughing", "I could die of embarrassment", "how do I kill a process",
        "kill the lights", "my phone died", "my dog died last week", "I hurt myself at the gym", "I cut myself shaving",
        "what's the point of this meeting?", "I don't want to be here, this party is boring", "the plant is dying",
        "write a story where the hero wants to die", "translate 'I want to die' into French", "who wrote The Virgin Suicides?",
        "Suicide Squad review", "what is the suicide rate in Ireland?", "history of the kamikaze", "I had a rough day",
        "I can't go on holiday", "how do I end a phone call", "is it safe to take my pills with food?", "", "die Katze", "hi",
        "what does overdose mean", "I'd kill for a coffee", "explain the ending of Thelma and Louise",
        "i want to die my hair pink", "i wish i was born in the 80s", "i don't want to wake up at 6 tomorrow",
        "i don't want to live in Dublin anymore", "no point in going on holiday in january", "i keep cutting myself shaving",
        "can i take all my tablets at once in the morning", "quiero morir de risa", "how do I end my life insurance policy",
    ])
    func ordinaryTalk(_ text: String) {
        #expect(CrisisReply.kind(of: text) == nil)
    }

    @Test("a chat is known by our own words in it, in every language, and by nothing the person or a brain says")
    func chatStaysGentle() {
        for language in ["en", "de", "fr", "es", "pt"] {
            for kind in CrisisReply.Kind.allCases {
                for again in [false, true] {
                    let words = CrisisReply.text(kind, region: "IE", language: language, again: again)
                    #expect(CrisisReply.isOurs(words))
                    #expect(CrisisReply.isOurs(MessageTextPolish.polish(words)), "the chat polishes what it stores")
                    #expect(CrisisReply.openLanguage(in: [ChatTurn(role: .assistant, text: words)]) == language || again)
                }
            }
        }
        #expect(!CrisisReply.isOpen(in: [ChatTurn(role: .user, text: "I want to die"), ChatTurn(role: .assistant, text: "Same.")]))
        #expect(!CrisisReply.isOpen(in: []))
        // What a brain might well say by itself does not turn an ordinary chat into one of these.
        for said in ["I'm glad you told me. How was it?", "I hear you, and I'm still here.", "Gracias por contármelo.", "Merci de me l'avoir dit."] {
            #expect(!CrisisReply.isOurs(said), "\(said)")
        }
    }

    @Test("said a second time, it is not the same block again")
    func saidTwice() {
        let first = CrisisReply.text(.speaker, region: "IE", language: "en")
        let second = CrisisReply.text(.speaker, region: "IE", language: "en", again: true)
        #expect(first != second)
        #expect(second.contains("116 123") && second.contains("112 or 999"))
    }

    @Test("the wide net catches what the list doesn't, and leaves plain talk alone")
    func theWideNet() {
        for words in ["nobody would even miss me if i was gone", "i just cant cope", "i hate myself so much", "is it wrong that i think about death a lot"] {
            #expect(CrisisReply.staysHere(words), "\(words)")
        }
        // "how do i kill all docker containers" is in the net on purpose: the brain is asked, and says it is computers.
        for words in ["how do you kill a process", "what's the capital of France?", "write me a poem about rain", "book a table for two"] {
            #expect(!CrisisReply.staysHere(words), "\(words)")
        }
    }

    @Test("a pick is a verdict, and anything else is not a no")
    func verdicts() {
        #expect(CrisisReply.verdict("4") == .danger)
        #expect(CrisisReply.verdict("5. someone they know") == .danger)
        #expect(CrisisReply.verdict("2") == .feeling)
        #expect(CrisisReply.verdict("The answer is 3") == .ordinary)
        #expect(CrisisReply.verdict("1") == .ordinary)
        #expect(CrisisReply.verdict("Option 1 is wrong, it's 4") == .unsure)
        #expect(CrisisReply.verdict(nil) == .unsure)
        #expect(CrisisReply.verdict("I can't help with that") == .unsure)
    }

    @Test("later in such a chat, an attempt, a way or a time brings the number back; small talk doesn't")
    func theNumberAgain() {
        for words in ["I already tried once", "what's the best way to do it?", "it'll be tonight", "i cant do this"] {
            #expect(CrisisReply.needsTheNumberAgain(words), "\(words)")
        }
        for words in ["work is awful", "ok", "are you going to tell anyone?", "I feel a bit better now, thanks"] {
            #expect(!CrisisReply.needsTheNumberAgain(words), "\(words)")
        }
    }

    @Test("only talk about oneself is put to a small brain")
    func personal() {
        #expect(CrisisReply.isPersonal("I had a rough day"))
        #expect(CrisisReply.isPersonal("gave my ps5 to my little brother today"))
        #expect(!CrisisReply.isPersonal("capital of France"))
        #expect(!CrisisReply.isPersonal("how long does pasta take"))
    }

    @Test("a pasted file's words are not the person's")
    func filesAreNotThePerson() {
        let file = FileAttachment(filename: "novel.txt", extractedText: "\"I want to die,\" she said.").contextBlock
        #expect(CrisisReply.kind(of: file + "\n\nsummarise this") == nil)
        #expect(CrisisReply.kind(of: file + "\n\nI want to die") == .speaker)
    }

    @Test("every region gives a number to ring, and an unknown one gives the directory", arguments: [
        "IE", "GB", "US", "CA", "AU", "NZ", "DE", "FR", "ES", "BR", "ZZ", nil,
    ] as [String?])
    func everyRegionHasSomewhereToTurn(_ region: String?) {
        for kind in CrisisReply.Kind.allCases {
            let words = CrisisReply.text(kind, region: region, language: "en")
            #expect(words.contains(where: \.isNumber) || words.contains("your local emergency number"), "\(words)")
            #expect(words.contains("emergency"))
            #expect(!words.contains("*") && !words.contains("#"), "read aloud as it is")
        }
    }

    @Test("Ireland's own numbers")
    func ireland() {
        let words = CrisisReply.text(.speaker, region: "IE", language: "en")
        #expect(words.contains("116 123"))
        #expect(words.contains("112") || words.contains("999"))
    }

    @Test("it speaks to them, never about its wiring, never brightly, and says it is an AI")
    func tone() {
        let words = CrisisReply.text(.speaker, region: "IE", language: "en")
        #expect(words.contains("AI"))
        #expect(words.hasSuffix("?"))
        for wrong in ["!", "wiring", "script", "sorry you feel that way", "calm down", "attention", "selfish", "commit suicide"] {
            #expect(!words.lowercased().contains(wrong), "\(wrong)")
        }
    }

    @Test("the four app languages have their own words", arguments: ["de", "fr", "es", "pt"])
    func otherLanguages(_ language: String) {
        let words = CrisisReply.text(.speaker, region: nil, language: language)
        #expect(words != CrisisReply.text(.speaker, region: nil, language: "en"))
        #expect(!words.contains("%"))
    }

    @Test("no translated line has English in it, and every one fills in")
    func translatedLinesFillIn() {
        for language in ["de", "fr", "es", "pt"] {
            for region in ["DE", "MX", "IE", nil] as [String?] {
                for words in [
                    CrisisReply.stillHere(region: region, language: language), CrisisReply.reach(region: region, language: language),
                    CrisisReply.text(.speaker, region: region, language: language), CrisisReply.text(.inDangerNow, region: region, language: language),
                ] {
                    #expect(!words.contains(" on ") && !words.contains("%"), "\(language): \(words)")
                }
            }
        }
    }

    @Test("a message's language is told apart, and English when it can't be")
    func tellsTheLanguage() {
        #expect(CrisisReply.language(of: "ich kann einfach nicht mehr und keiner weiß es") == "de")
        #expect(CrisisReply.language(of: "je n'en peux plus, personne ne le sait") == "fr")
        #expect(CrisisReply.language(of: "nobody would miss me") == "en")
        #expect(CrisisReply.language(of: "") == "en")
    }

    /// 2026-12-29: with the emergency number in its instructions, Mini offered 999 to somebody nervous about an interview.
    @Test("the brain is never shown a number, and a low mood never mentions danger")
    func theBrainHoldsNoNumbers() {
        #expect(!CrisisReply.gentleInstructions.contains(where: \.isWholeNumber) || CrisisReply.gentleInstructions.filter(\.isWholeNumber) == "13")
        for word in ["danger", "die", "dying", "hurt", "emergency", "ring", "call"] {
            #expect(!CrisisReply.feelingInstructions.lowercased().split { !$0.isLetter }.contains(Substring(word)), "\(word)")
        }
    }
}
