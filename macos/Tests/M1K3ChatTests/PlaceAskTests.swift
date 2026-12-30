//
//  PlaceAskTests.swift
//  M1K3ChatTests
//
//  A weather question with no place, none from the chat and location off is asked for one, not searched (2026-12-30:
//  "will it rain tomorrow?" searched with no place and answered for a random town, 10 of 10 on the phone).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-30, Confidence 0.85. Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-30 — temperature with and without a weather cue. Confidence 0.9.

@testable import M1K3Chat
import M1K3Inference
import Testing

struct PlaceAskTests {
    private static let placeless = [
        "will it rain tomorrow?", "what's the weather tomorrow?", "what is the weather?", "Will it rain today", "Do I need an umbrella today?",
        "what's the weather like?", "weather forecast for the weekend", "is it going to be windy tonight?", "weather",
        "regnet es morgen?", "wie wird das Wetter heute?", "va-t-il pleuvoir demain ?", "¿va a llover mañana?",
        "vai chover amanhã?", "is it raining?", "what temperature is it outside?",
        "what's the temperature outside?", "what temperature will it be tomorrow?", "wie ist die Temperatur heute?",
        "quelle température fera-t-il demain ?", "¿qué temperatura hará mañana?", "qual a temperatura amanhã?",
    ]

    /// A word the rule doesn't know may be a place, so the question is left as it was.
    private static let theRest = [
        "will it rain in Cork tomorrow?", "weather Dingle", "is it raining there?", "what's the weather at my mum's?",
        "and tomorrow?", "I like rain", "what's the difference between weather and climate?",
        "write a poem about rain", "what's the weather and what's on my calendar?", "regnet es morgen in Hamburg?",
        "what time is it?", "rain rain go away",
        // Definitions and the room, not the sky.
        "what is rain?", "what is snow?", "how cold is snow?", "¿qué es la lluvia?", "was ist Regen?",
        "what is a storm?", "what temperature is it in here?",
        "what is weather?", "what is a weather forecast?", "what is an umbrella for?",
        // A temperature with no day or "outside" may be the Mac's own.
        "what's the temperature now?", "what's the temperature of my Mac?", "is the temperature ok?",
        "what is the temperature?", "wie ist die Temperatur jetzt?", "quelle est la température ?",
        "¿cuál es la temperatura ahora?", "qual é a temperatura agora?", "is it hot in here?",
    ]

    @Test("a weather question made of nothing but weather and time words names no place", arguments: placeless)
    func noPlace(question: String) {
        #expect(PlaceAsk.namesNoPlace(question), Comment(rawValue: question))
    }

    @Test("anything else is left alone", arguments: theRest)
    func left(question: String) {
        #expect(!PlaceAsk.namesNoPlace(question), Comment(rawValue: question))
    }

    @Test("the line asks for the question again with the place, in the message's language")
    func theLine() {
        #expect(PlaceAsk.line(for: "will it rain tomorrow?")
            == "Which town? Ask me again with the place, like \"will it rain in Cork tomorrow?\"")
        #expect(PlaceAsk.line(for: "wird es morgen den ganzen Tag regnen?") == PlaceAsk.lines["de"])
        #expect(Set(PlaceAsk.lines.keys) == ["en", "de", "fr", "es", "pt"])
    }
}
