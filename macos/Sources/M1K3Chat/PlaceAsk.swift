//
//  PlaceAsk.swift
//  M1K3Chat
//
//  "Will it rain tomorrow?" with location off went to the web with no place and came back as some other town's weather
//  (10 of 10 on the phone, Mini, 2026-12-30). Such a question is answered with one line asking for it again with the
//  place in it, and nothing is searched.
//
//  Nothing is carried between turns, on purpose. A first cut joined the reply to the question, which lost the crisis
//  cue of "I can't go on" typed next, and stayed quiet when the chat held a town the search then went out without.
//
//  The rule is a closed list: a question names no place only when EVERY word in it is weather or time talk, and it
//  says when or what is coming ("what is rain?" doesn't). A town, "my mum's", "there" or any word not listed leaves
//  the turn as it was, so a miss costs the old behaviour and never stops someone who said where. No challenger pass
//  and no blind set yet.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-30, Confidence 0.8 (the word lists are one author's; the German, French,
//  Spanish and Portuguese lines are owed a native read). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-30 — (#1055 follow-up) a temperature needs a day, a time of day or
//  "outside": "what's the temperature now?" may mean the Mac's. German, Spanish and Portuguese temperature words
//  added. Confidence 0.8.
//

import Foundation

enum PlaceAsk {
    /// The line, in the app's languages. Any other language gets the English.
    static let lines = [
        "en": "Which town? Ask me again with the place, like \"will it rain in Cork tomorrow?\"",
        "de": "Für welchen Ort? Frag mich noch einmal mit dem Ort, zum Beispiel „Regnet es morgen in Köln?“",
        "fr": "Quelle ville ? Repose-moi la question avec le lieu, par exemple « va-t-il pleuvoir demain à Lyon ? »",
        "es": "¿Qué ciudad? Pregúntamelo otra vez con el lugar, por ejemplo «¿va a llover mañana en Madrid?»",
        "pt": "Qual cidade? Pergunte de novo com o lugar, por exemplo \"vai chover amanhã no Porto?\"",
    ]

    static func line(for question: String) -> String {
        AppLines.line(lines, for: question)
    }

    static func namesNoPlace(_ question: String) -> Bool {
        let words = ToolGroupRouter.words(question.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil))
            .map(String.init)
        guard words.contains(where: weather.contains), words.allSatisfy({ weather.contains($0) || filler.contains($0) }),
              words.contains(where: ahead.contains),
              !isDefinition(words),
              // A temperature alone may be the Mac's own: it needs a day, a time of day or "outside". "Now" isn't one.
              !words.filter(weather.contains).allSatisfy(temperature.contains) || words.contains(where: clearlyWeather.contains),
              // The room, not the sky.
              !words.joined(separator: " ").contains("in here")
        else { return false }
        // "I like rain tonight" is made of listed words too, and asks nothing.
        return question.contains("?") || words.first.map(openers.contains) == true || words.contains(where: forecasts.contains)
    }

    /// "What is a weather forecast?", "what is weather?", "what is an umbrella for?". "What is the weather?" is not.
    private static func isDefinition(_ words: [String]) -> Bool {
        words.joined(separator: " ").range(
            of: #"^what (is|s) ((a|an) .*|(weather|rain|snow)( for)?$)"#, options: .regularExpression
        ) != nil
    }

    private static func set(_ words: String) -> Set<String> {
        Set(words.split(separator: " ").map(String.init))
    }

    private static let forecasts = set("weather forecast wetter meteo")

    private static let temperature = set("temperature temperatur temperatura")

    private static let clearlyWeather = set(
        "outside today tonight tomorrow morning afternoon evening night weekend "
            + "monday tuesday wednesday thursday friday saturday sunday "
            + "draussen heute morgen wochenende nachmittag abend dehors aujourd demain soir matin "
            + "fuera hoy manana noche tarde semana fora hoje amanha noite"
    )

    private static let weather = forecasts.union(temperature).union(set(
        "rain raining rainy rains snow snowing snowy umbrella sunny windy storm stormy "
            + "regnet regnen regen schnee schneit vorhersage regenschirm sonnig "
            + "pleuvoir pleut pluie neige neiger parapluie "
            + "llover llovera llueve lluvia nieve nevara paraguas chover chove chuva neve"
    ))

    /// What makes it about the sky now or soon, not about what a word means.
    private static let ahead = forecasts.union(set(
        "today tonight tomorrow morning afternoon evening night week weekend later now outside will going gonna "
            + "monday tuesday wednesday thursday friday saturday sunday raining rainy snowing snowy sunny windy stormy umbrella "
            + "heute morgen wochenende nachmittag abend draussen wird regnet regnen schneit "
            + "demain aujourd soir matin pleuvoir pleut va "
            + "hoy manana noche tarde semana llover llovera llueve nevara hara hoje amanha noite vai chover chove"
    ))

    private static let filler = set(
        "what s is the will it be going to gonna like today tonight tomorrow morning afternoon evening night week weekend "
            + "next this on for in a an do does did i need should bring take out outside here later now of and or how "
            + "hot cold warm much any some me my please check tell give can you could would get "
            + "monday tuesday wednesday thursday friday saturday sunday "
            + "wie ist das es wird heute morgen am wochenende nachmittag abend brauche ich einen den ganzen tag draussen "
            + "gibt die der "
            + "va t il y aura la le demain aujourd hui ce soir matin end est que ai je besoin d un une "
            + "hoy manana esta noche tarde necesito el como sera fin de semana hara "
            + "vai hoje amanha preciso um o fim estar qual cual quelle fera welche sein"
    )

    private static let openers = set("will is does do did should can could what how any check tell give")
}
