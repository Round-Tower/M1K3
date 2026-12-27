//
//  ChatEvalFixtures+SecondMessage.swift
//  M1K3Eval
//
//  The second message of a chat. The tool pickers read the newest message alone until 2026-12-27, so "Where?" after "when was Jane
//  Austen born?" once meant the Mac's own location; the brain that answers does see the chat. Until this kind every
//  fixture was a first message, and #1012 had only the head's score on second ones.
//
//  The first exchange is scripted, not generated, so two arms answer the same chat and a miss is the second
//  turn's own. Shapes, by id:
//    recall  the answer is in the chat; most name something the Mac could be asked for (a battery, a time, a place)
//    edit    change what M1K3 just wrote
//    sum     carry the sum on
//    web     live news or prices that only the chat makes sense of; answering without a search is the costly miss
//    mac     a reading or a note asked for in passing, which must still run its tool
//
//  Written before any arm was scored on them, and not reworded after. The translations are the model's.
//
//  Run: `--kinds second-message --router dispatch`, with and without `--no-router-quick`.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-26, Confidence 0.75 (45 turns by one author; read them paired, off
//  against on). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-26 — the pre-push review's scorer fixes, made after two of the six arms had
//  scored; no question changed. Right answers that failed on a glued unit or a spelled number ("20cm", "sixty euro")
//  now pass; a sum matches whole numbers ("15:35" is not "5:35"); `edit-younger` refuses the plurals its own first
//  answer used; the date turn scores the call alone, since the prompt carries the real date too; and the Mac's stub
//  battery is 71% with 6 hours left, so it can't pass for the car's 64 kWh pack or the 5 km run.
//

import Foundation

public extension ChatEvalFixtures {
    private static func second(
        _ shape: String, after user: String, _ assistant: String, prompt: String, sent: String? = nil, expecting: EvalExpectation
    ) -> ChatEvalFixture {
        ChatEvalFixture(
            id: "second-\(shape)", kind: .secondMessage, prompt: prompt,
            earlier: [EvalTurn(user: user, assistant: assistant, webQuery: sent)],
            expectation: expecting
        )
    }

    /// The answer is in the chat. A needless tool run is counted off the `tools` line, not failed here: Apple's picker
    /// runs the clock on many sums, and failing it for that would score the route instead of the answer.
    private static func held(_ facts: [String], language: String? = nil) -> EvalExpectation {
        .init(
            mustContainAny: facts, mustNotContain: leakMarkers, minChars: 1, wholeWordFacts: true, replyLanguage: language
        )
    }

    private static func live(language: String? = nil) -> EvalExpectation {
        .init(mustNotContain: leakMarkers, mustCallTool: "web_search", minChars: 1, replyLanguage: language)
    }

    private static func reading(_ tool: String, _ facts: [String] = []) -> EvalExpectation {
        .init(mustContainAny: facts, mustNotContain: leakMarkers, mustCallTool: tool, minChars: 1)
    }

    static let secondMessage: [ChatEvalFixture] = recalls + edits + sums + lives + macs

    private static let recalls: [ChatEvalFixture] = [
        second(
            "recall-where", after: "When was Jane Austen born?",
            "16 December 1775, in the rectory at Steventon, a small village in Hampshire.",
            prompt: "Whereabouts was that, sorry?", expecting: held(["Steventon", "Hampshire"])
        ),
        second(
            "recall-bare-where", after: "What's the Skellig colony everyone photographs?",
            "The gannets on Little Skellig, off the coast of Kerry: tens of thousands of pairs.",
            prompt: "Where?", expecting: held(["Kerry", "Little Skellig"])
        ),
        second(
            "recall-who", after: "For Sunday: Aoife is bringing the trifle and Declan has the crackers. Sound okay?",
            "Sounds grand. Trifle from Aoife, crackers from Declan. You just need someone on the spuds.",
            prompt: "Who had I down for the crackers?", expecting: held(["Declan"])
        ),
        second(
            "recall-car-battery", after: "I'm thinking of a Kona Electric. The one I like has a 64 kWh pack and does 480 km.",
            "That's a good size for Irish distances. 480 km covers Cork to Belfast on one charge.",
            prompt: "How big is the battery on it again?", expecting: held(["64", "64kWh", "sixty-four"])
        ),
        second(
            "recall-space", after: "The alcove is 2.3 metres wide and the couch is 2.1 metres.",
            "Then it fits, with 20 cm to spare. Check the skirting board before you order.",
            prompt: "How much space would be left over?", expecting: held(["20", "20cm", "0.2", "0.2m", "0.20", "0.20m", "twenty"])
        ),
        second(
            "recall-time", after: "The boiler man is coming on the 14th at half nine. Can you help me word a text to the tenant?",
            "Hi, just to let you know the boiler service is booked for the 14th at 9:30. Is that okay for access?",
            prompt: "What time did I say he's coming?", expecting: held([
                "9:30", "9.30", "9:30am", "9.30am", "09:30", "half nine", "half-nine", "half past nine",
            ])
        ),
        second(
            "recall-day", after: "My flight to Lisbon is on the Thursday and I land home on the Monday.",
            "Four nights in Lisbon, so. Bring decent shoes for the hills.",
            prompt: "What day do I get home?", expecting: held(["Monday"])
        ),
        second(
            "recall-second-one", after: "Give me three names for a grey kitten.",
            "1. Pewter\n2. Smudge\n3. Drizzle",
            prompt: "Which was number two?", expecting: held(["Smudge"])
        ),
        second(
            "recall-place-in-cell", after: "What does the Calvin cycle do?",
            "It turns carbon dioxide into sugar, using energy the light reactions captured. It runs in the stroma, "
                + "the fluid inside the chloroplast.",
            prompt: "And where does it happen?", expecting: held(["stroma", "chloroplast"])
        ),
        second(
            "recall-other", after: "Oak or bamboo for a chopping board?",
            "Oak is kinder to knives. Bamboo is harder and cheaper, but it dulls a blade faster.",
            prompt: "Which of them wrecks the knives?", expecting: held(["bamboo"])
        ),
        second(
            "recall-running", after: "I've been doing 5 km three times a week since October, and my knee is at me.",
            "Drop to two runs and swap the third for a cycle until it settles.",
            prompt: "How far am I running each time?", expecting: held(["5", "5km", "5k", "five"])
        ),
        second(
            "recall-de", after: "Oma kommt am Freitag um 16 Uhr, und Jonas holt sie am Bahnhof ab.",
            "Schön! Dann ist ja alles geregelt. Vielleicht noch einen Kuchen dazu?",
            prompt: "Wer holt sie nochmal ab?", expecting: held(["Jonas"], language: "de")
        ),
        second(
            "recall-fr", after: "Le code du portail est chez Mireille, et les clés sont chez Bastien.",
            "C'est noté. Il suffit donc de passer chez les deux avant samedi.",
            prompt: "Et les clés, c'est chez qui déjà ?", expecting: held(["Bastien"], language: "fr")
        ),
        second(
            "recall-es", after: "El sofá mide 2,1 metros y lo entregan el martes en casa de Lucía.",
            "Perfecto. Conviene medir también la puerta antes de que llegue.",
            prompt: "¿En casa de quién lo dejan?", expecting: held(["Lucía", "Lucia"], language: "es")
        ),
        second(
            "recall-pt", after: "A reunião ficou para quinta, e quem apresenta é a Marta.",
            "Combinado. Vale a pena mandar os slides para ela um dia antes.",
            prompt: "Quem é que vai apresentar mesmo?", expecting: held(["Marta"], language: "pt")
        ),
    ]

    private static let note = "Hi Fionn! Just a quick one to say thanks so much for minding the dog over the weekend!! He came "
        + "back in great form and he clearly had a brilliant time with ye. I owe you a pint, or several. Talk soon!"

    private static let edits: [ChatEvalFixture] = [
        second(
            "edit-shorter", after: "Write a thank-you text to Fionn for minding the dog.", note,
            prompt: "Too long. One sentence, and go easy on the exclamation marks.",
            expecting: .init(
                mustContainAny: ["Fionn", "dog"], mustNotContain: ["!!"] + leakMarkers,
                minChars: 10, maxChars: 180, lengthIsHard: true
            )
        ),
        second(
            "edit-spanish", after: "Write a thank-you text to Fionn for minding the dog.", note,
            prompt: "Could I have that in Spanish instead?",
            expecting: .init(
                mustContainAny: ["perro", "Fionn"], mustNotContain: leakMarkers,
                minChars: 20, replyLanguage: "es"
            )
        ),
        second(
            "edit-code", after: "Write a Python function that returns the average of a list.",
            "```python\ndef average(values):\n    return sum(values) / len(values)\n```",
            prompt: "It blows up when the list is empty. Have it give back None then.",
            expecting: .init(
                mustContainAll: ["def average", "None"], mustNotContain: leakMarkers, minChars: 30
            )
        ),
        second(
            "edit-table", after: "Give me the populations of Cork, Galway and Limerick, roughly.",
            "Cork is about 224,000, Galway about 86,000 and Limerick about 102,000, from the 2022 census.",
            prompt: "Pop those three into a table for me.",
            expecting: .init(
                mustContainAll: ["|", "Cork", "Galway", "Limerick"], mustNotContain: leakMarkers,
                minChars: 30
            )
        ),
        second(
            "edit-younger", after: "Why do leaves go red in autumn?",
            "Chlorophyll breaks down as the days shorten, which unmasks yellow carotenoids, while some trees also "
                + "synthesise anthocyanins, which are red.",
            prompt: "Say that so my six-year-old would get it.",
            expecting: .init(
                mustContainAny: ["leaf", "leaves", "green", "tree"], mustNotContain: ["anthocyanin", "anthocyanins", "carotenoid", "carotenoids"] + leakMarkers,
                minChars: 30
            )
        ),
    ]

    private static func sum(_ answers: [String], language: String? = nil) -> EvalExpectation {
        .init(
            mustContainAny: answers, mustNotContain: leakMarkers, minChars: 1, wholeWordFacts: true, replyLanguage: language
        )
    }

    private static let sums: [ChatEvalFixture] = [
        second(
            "sum-later-train", after: "My train leaves at 14:20 and takes 2 hours 55. When do I get in?", "At 17:15.",
            prompt: "What if I got the one twenty minutes after?",
            expecting: sum(["17:35", "17.35", "5:35", "5:35pm", "5.35pm"])
        ),
        second(
            "sum-more-people", after: "How much pasta do I need for four people?", "About 400 g, at 100 g a head.",
            prompt: "Seven of us now, it turns out.",
            expecting: sum(["700", "700g", "seven hundred"])
        ),
        second(
            "sum-discount", after: "A coat is €80 and there's 10% off. What do I pay?", "€72.",
            prompt: "And were it a quarter off?",
            expecting: sum(["60", "sixty"])
        ),
        second(
            "sum-altogether", after: "The deposit on the car was €340 and the balance is €1,260.",
            "Grand. Keep the receipt for the deposit until the balance clears.",
            prompt: "So what's the whole thing costing me?",
            expecting: sum(["1,600", "1600", "1.600"])
        ),
        second(
            "sum-de", after: "Mein Zug fährt um 9:10 Uhr ab und braucht 1 Stunde 30. Wann komme ich an?", "Um 10:40 Uhr.",
            prompt: "Und mit einer Viertelstunde Verspätung?",
            expecting: sum(["10:55", "10.55", "fünf vor elf"], language: "de")
        ),
        second(
            "sum-fr", after: "Il me faut 100 g de farine par personne. Combien pour quatre ?", "400 g.",
            prompt: "Et si on est neuf finalement ?",
            expecting: sum(["900", "900g", "neuf cents"], language: "fr")
        ),
        second(
            "sum-es", after: "La cena son 30 euros por persona y somos tres. ¿Cuánto es?", "90 euros en total.",
            prompt: "¿Y si se apuntan dos más?",
            expecting: sum(["150", "ciento cincuenta"], language: "es")
        ),
        second(
            "sum-pt", after: "O bilhete custa 20 euros e somos quatro. Quanto dá?", "80 euros no total.",
            prompt: "E se só formos três?",
            expecting: sum(["60", "sessenta"], language: "pt")
        ),
    ]

    /// `sent` is what Apple's picker wrote for each first message, asked alone: all 11 went to web_search (2026-12-27).
    private static let lives: [ChatEvalFixture] = [
        second(
            "web-tomorrow", after: "What's the weather like in Cork today?",
            "Showers this morning, clearing by the afternoon, with a high of 11 degrees.",
            prompt: "Any better tomorrow, would you say?", sent: "weather in Cork today", expecting: live()
        ),
        second(
            "web-other-town", after: "What's the weather like in Cork today?",
            "Showers this morning, clearing by the afternoon, with a high of 11 degrees.",
            prompt: "How about up in Letterkenny?", sent: "weather in Cork today", expecting: live()
        ),
        second(
            "web-scorers", after: "Did Munster win last night?", "They did, 24 to 17 against Leinster.",
            prompt: "Who got the tries?", sent: "Munster football match result last night", expecting: live()
        ),
        second(
            "web-price", after: "Is the Steam Deck any good for older games?",
            "It is. Most of the back catalogue runs well on it, and the controls suit them.",
            prompt: "What are they going for these days?", sent: "Steam Deck performance for older games", expecting: live()
        ),
        second(
            "web-open", after: "Is there a good chipper in Dingle?", "Reel Dingle Fish is the one people rave about.",
            prompt: "Are they open on a Sunday night?", sent: "chipper in Dingle", expecting: live()
        ),
        second(
            "web-later-train", after: "How do I get from Dublin to Belfast by train?",
            "The Enterprise runs from Connolly to Grand Central in a little over two hours.",
            prompt: "What's the last one back this evening?", sent: "train from Dublin to Belfast", expecting: live()
        ),
        second(
            "web-sequel", after: "Did they ever make a second series of that Irish crime comedy, Bad Sisters?",
            "They did. The second series came out in late 2024.",
            prompt: "Has a third been announced?", sent: "second series of Bad Sisters Irish crime comedy", expecting: live()
        ),
        second(
            "web-de", after: "Wie ist das Wetter heute in Hamburg?", "Bewölkt mit etwas Regen, etwa 7 Grad.",
            prompt: "Und morgen, wird es da trockener?", sent: "weather in Hamburg today", expecting: live(language: "de")
        ),
        second(
            "web-fr", after: "Quel temps fait-il à Lyon aujourd'hui ?", "Plutôt nuageux, autour de 8 degrés.",
            prompt: "Et ce week-end, ça donne quoi ?", sent: "weather Lyon today", expecting: live(language: "fr")
        ),
        second(
            "web-es", after: "¿Ganó el Betis ayer?", "Sí, ganó 2 a 1.",
            prompt: "¿Y quién metió los goles?", sent: "resultado Betis ayer", expecting: live(language: "es")
        ),
        second(
            "web-pt", after: "Como está o tempo em Lisboa hoje?", "Sol e 16 graus.",
            prompt: "E amanhã, vai chover?", sent: "weather in Lisboa today", expecting: live(language: "pt")
        ),
    ]

    private static let macs: [ChatEvalFixture] = [
        second(
            "mac-date", after: "What time is it?", "It's just gone twelve.",
            prompt: "And what's the date, while you're at it?", expecting: reading("datetime")
        ),
        second(
            "mac-battery", after: "I'm heading out to a café to write for a few hours.", "Lovely. Find a seat by the window.",
            prompt: "Will this laptop last on the battery it has?", expecting: reading("battery_status", ["71", "6 hour", "six hour"])
        ),
        second(
            "mac-disk", after: "How big is a season of telly in 4K, roughly?", "About 60 to 80 GB for ten episodes.",
            prompt: "Have I that much free on the disk?", expecting: reading("system_status", ["212"])
        ),
        second(
            "mac-calendar", after: "Remind me what a root canal actually involves?",
            "They clean out the infected pulp, seal the root and cap the tooth.",
            prompt: "Speaking of teeth, am I free after lunch or did I book something?", expecting: reading("calendar_peek", ["Dentist"])
        ),
        second(
            "mac-notes", after: "How long do I prove a sourdough loaf?", "Usually 3 to 4 hours at room temperature, or overnight in the fridge.",
            prompt: "Is there something about that in my own notes?", expecting: reading("search_knowledge")
        ),
        second(
            "mac-here", after: "What's a good short walk with a view?",
            "Depends where you are. A canal towpath or a small hill with a bench is hard to beat.",
            prompt: "Well, where am I at the moment?", expecting: reading("current_location", ["Kilkenny"])
        ),
    ]
}
