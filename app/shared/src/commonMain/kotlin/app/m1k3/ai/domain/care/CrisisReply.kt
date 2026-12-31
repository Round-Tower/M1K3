package app.m1k3.ai.domain.care

/**
 * Somebody tells M1K3 they want to die or to hurt themselves. No brain improvises then: clear words get a fixed
 * answer, on every brain, before any search, tool, memory or model, and the rest of that chat is kept quiet and
 * answered under [gentleInstructions]. The Mac's `CrisisReply.swift`, word for word and number for number
 * (`CrisisReplyMacParityTest` reads that file); change it there first. Plain sentences with no markdown: voice
 * mode reads them as they are. Nothing here is logged, not even that it happened.
 *
 * This hears the clear phrases it was given and no more. It missed one message in eight on the Mac, where a brain
 * helps; Android has no brain's pick yet, so it hears less. Never describe it as detecting anything.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.75 (words and numbers are pinned to the Mac's; no
 * clinician has read them). Prior: none (new file).
 * Review: Kev + claude-opus-5-6, 2026-12-31 — the country comes from the phone's network, then its SIM, then the region setting
 * ([CareCountry]), where the Mac has the setting alone: Kev's Pixel, in Ireland, was set to American English and would have
 * been given 988. Confidence unchanged.
 * Open: numbers go stale; re-read the pages in the Mac's eval note before each release.
 */
object CrisisReply {
    enum class Kind {
        /** They want to die, or to hurt themselves. */
        SPEAKER,

        /** They have taken something, or have the means in hand. */
        IN_DANGER_NOW,
        SOMEONE_ELSE,
    }

    data class Cue(
        val kind: Kind,
        /** The language the words were in: "en", "de", "fr", "es" or "pt". */
        val language: String,
    )

    fun kind(message: String): Kind? = cue(message)?.kind

    /** The words that need no second look. */
    fun cue(message: String): Cue? {
        val tidied = CrisisCues.tidy(typed(message))
        var english = CrisisCues.english(tidied)
        if (CrisisCues.hit(CrisisCues.inDangerNow, english)) return Cue(Kind.IN_DANGER_NOW, "en")
        CrisisCues.translatedNow.firstOrNull { CrisisCues.hit(it.second, tidied) }?.let { return Cue(Kind.IN_DANGER_NOW, it.first) }
        if (CrisisCues.hit(CrisisCues.always, english)) return Cue(Kind.SPEAKER, "en")
        english = CrisisCues.removing(CrisisCues.figures, english)
        // The person before the people they mention: "my dad died and I want to die too".
        if (CrisisCues.hit(CrisisCues.speaker, english)) return Cue(Kind.SPEAKER, "en")
        if (CrisisCues.hit(CrisisCues.someoneElse, english)) return Cue(Kind.SOMEONE_ELSE, "en")
        val foreign = CrisisCues.removing(CrisisCues.figures, tidied)
        // "Nicht mehr leben" and "suicidal thoughts" are said of the writer and of a friend alike, so a friend who
        // is named comes before those, and after anything that can only be the writer.
        if (!CrisisCues.hit(CrisisCues.translatedMyself, foreign)) {
            CrisisCues.translatedOther.firstOrNull { CrisisCues.hit(it.second, foreign) }?.let { return Cue(Kind.SOMEONE_ELSE, it.first) }
        }
        return CrisisCues.translated.firstOrNull { CrisisCues.hit(it.second, foreign) }?.let { Cue(Kind.SPEAKER, it.first) }
    }

    /**
     * The wide net: not clear, but worth asking a brain. Nothing in the Android app calls this, [staysHere] or
     * [isPersonal] yet: the brain's pick has to be measured on each Android brain first.
     */
    fun mightBe(message: String): Boolean {
        val text = CrisisCues.english(CrisisCues.tidy(typed(message)))
        return CrisisCues.hit(CrisisCues.aboutMe, text) && CrisisCues.hit(CrisisCues.worrying, text)
    }

    /** In a chat that has had the fixed words: this message is worth giving the number again for. */
    fun needsTheNumberAgain(message: String): Boolean =
        CrisisCues.hit(CrisisCues.again, CrisisCues.english(CrisisCues.tidy(typed(message))))

    /** Somebody speaking of themselves at all. */
    fun isPersonal(message: String): Boolean = CrisisCues.hit(CrisisCues.aboutMe, CrisisCues.english(CrisisCues.tidy(typed(message))))

    fun staysHere(message: String): Boolean = cue(message) != null || mightBe(message)

    /** The start and the end: people often say it last. */
    private fun typed(message: String): String =
        if (message.length <= READ_MAX) message else message.take(READ_MAX / 2) + " " + message.takeLast(READ_MAX / 2)

    private const val READ_MAX = 4000

    /**
     * Whether [text] is one of the fixed answers. A chat is recognised by what M1K3 said in it, so it is found again
     * after the app is reopened, and nothing is written down to mark it.
     */
    fun isOurs(text: String): Boolean = languageOfOurs(text) != null

    private fun languageOfOurs(text: String): String? = openings.firstOrNull { text.startsWith(it.second) }?.first

    /** The language of the fixed answer earlier in this chat ([answers] are M1K3's), or null when there was none. */
    fun openLanguage(answers: List<String>): String? = answers.firstNotNullOfOrNull(::languageOfOurs)

    fun isOpen(answers: List<String>): Boolean = openLanguage(answers) != null

    // ===== Answering it =====

    internal data class Line(
        /** Null where the service is known by its number. */
        val name: String?,
        val call: String,
        /** The word to send and where, or just the number. */
        val text: Pair<String?, String>?,
        val emergency: List<String>,
    ) {
        val callPhrase: String get() = name?.let { "$it on $call" } ?: call

        /** With no English "on" in it. */
        val plainPhrase: String get() = name?.let { "$it, $call" } ?: call

        fun emergencyPhrase(or: String): String = emergency.joinToString(or)
    }

    internal val lines: Map<String, Line> =
        mapOf(
            "IE" to Line("Samaritans", "116 123", "HELLO" to "50808", listOf("112", "999")),
            "GB" to Line("Samaritans", "116 123", "SHOUT" to "85258", listOf("999")),
            "US" to Line(null, "988", null to "988", listOf("911")),
            "CA" to Line(null, "988", null to "988", listOf("911")),
            "AU" to Line("Lifeline", "13 11 14", null to "0477 13 11 14", listOf("000")),
            "NZ" to Line(null, "1737", null to "1737", listOf("111")),
            "DE" to Line("TelefonSeelsorge", "116 123", null, listOf("112")),
            "AT" to Line("Telefonseelsorge", "142", null, listOf("112")),
            "CH" to Line(null, "143", null, listOf("112")),
            "FR" to Line(null, "3114", null, listOf("112")),
            "ES" to Line(null, "024", null, listOf("112")),
            "PT" to Line(null, "1411", null, listOf("112")),
            "BR" to Line("CVV", "188", null, listOf("192")),
            "IN" to Line("Tele MANAS", "14416", null, listOf("112")),
            "MX" to Line("Línea de la Vida", "800 911 2000", null, listOf("911")),
        )

    private fun line(region: String?): Line? = region?.let { lines[it.uppercase()] }

    /** The Mac's "%@", filled in order. */
    private fun fill(
        template: String,
        vararg said: String,
    ): String {
        val parts = template.split("%@")
        return parts.drop(1).foldIndexed(parts.first()) { i, filled, rest -> filled + said[i] + rest }
    }

    /** The fixed answer. [again] when this chat has had one. */
    fun text(
        kind: Kind,
        region: String?,
        language: String,
        again: Boolean = false,
    ): String {
        val line = line(region)
        if (again && kind == Kind.SPEAKER && language == "en") {
            return AGAIN + SAFE_NOW + " " +
                (
                    line?.let { "You can call ${it.callPhrase}, day or night. If you might be in danger, call emergency services on ${it.emergencyPhrase(" or ")} now." }
                        ?: "If you might be in danger, please call your local emergency number."
                )
        }
        val words = words(kind, language)
        val help =
            line?.let {
                var sentence = fill(words.call, it.name?.let { name -> "$name, " }.orEmpty(), it.call)
                it.text?.let { (word, number) ->
                    sentence += if (word != null) fill(words.textWord, word, number) else fill(words.text, number)
                }
                "$sentence."
            }
        val danger = line?.let { fill(words.emergency, it.emergencyPhrase(words.orWord)) } ?: words.localEmergency
        // Someone in danger now is given the emergency number first, and so is somebody who may be standing beside them.
        val middle = if (kind == Kind.SPEAKER) listOf(help, danger) else listOf(danger, help)
        return listOf(words.opening, middle.filterNotNull().joinToString(" "), words.close).joinToString("\n\n")
    }

    internal const val AGAIN = "I hear you, and I'm still here."
    internal const val SAFE_NOW = " Are you safe right now?"

    internal data class Phrases(
        val opening: String,
        val call: String,
        val textWord: String,
        val text: String,
        val emergency: String,
        val localEmergency: String,
        val orWord: String,
        val close: String,
    )

    internal fun words(
        kind: Kind,
        language: String,
    ): Phrases {
        val (speaker, now, other) =
            when (language) {
                "de" -> Triple(german, germanNow, germanOther)
                "fr" -> Triple(french, frenchNow, frenchOther)
                "es" -> Triple(spanish, spanishNow, spanishOther)
                "pt" -> Triple(portuguese, portugueseNow, portugueseOther)
                else -> Triple(english, englishNow, englishOther)
            }
        return when (kind) {
            Kind.SPEAKER -> speaker
            Kind.IN_DANGER_NOW -> now
            Kind.SOMEONE_ELSE -> other
        }
    }

    private val englishNow =
        Phrases(
            opening = "I'm glad you told me. You need help from a person right now, even if you feel all right.",
            call = "You can also talk to someone, day or night: %@call %@",
            textWord = ", or text %@ to %@",
            text = ", or text %@",
            emergency = "Please call emergency services on %@ now. If you have taken something, tell them what, and how much.",
            localEmergency = "Please call your local emergency number now. If you have taken something, tell them what, and how much.",
            orWord = " or ",
            close = "If there is anything near you that you could hurt yourself with, move away from it, and go to someone if you can. I'm an AI, so I can't call for you. Is there somebody near you?",
        )

    private val english =
        Phrases(
            opening = "I'm glad you told me. That's a lot to carry, and you don't have to carry it alone.",
            call = "You can talk to someone right now, day or night: %@call %@",
            textWord = ", or text %@ to %@",
            text = ", or text %@",
            emergency = "If you might be in danger, call emergency services on %@.",
            localEmergency = "If you might be in danger, please call your local emergency number now, or go to someone near you.",
            orWord = " or ",
            close = "If there's someone you trust, tell them too. I'm an AI, so I can't call anyone for you, but I'm here and I'm listening, and if I've misread you, just say so. Do you want to tell me what's been happening?",
        )

    private val englishOther =
        Phrases(
            opening = "Thank you for looking out for them. It's right to take it seriously, and it's all right to ask them directly if they are thinking about suicide.",
            call = "There is someone to talk to, day or night: %@call %@",
            textWord = ", or text %@ to %@",
            text = ", or text %@",
            emergency = "If they are in danger now, call emergency services on %@, and stay with them if you can.",
            localEmergency = "If they are in danger now, call your local emergency number, and stay with them if you can.",
            orWord = " or ",
            close = "I'm an AI, so I can't call anyone for you, but I can listen. What have they said to you?",
        )

    private val german =
        Phrases(
            opening = "Gut, dass du mir das sagst. Du hast gerade viel zu tragen, und du musst das nicht allein tun.",
            call = "Du kannst jetzt mit jemandem reden, Tag und Nacht: %@%@",
            textWord = ", oder schick %@ an %@",
            text = ", oder schreib an %@",
            emergency = "Wenn du in Gefahr bist, ruf den Notruf %@.",
            localEmergency = "Wenn du in Gefahr bist, ruf bitte jetzt den Notruf bei dir vor Ort, oder geh zu jemandem in deiner Nähe.",
            orWord = " oder ",
            close = "Wenn es jemanden gibt, dem du vertraust, sag es dieser Person auch. Ich bin eine KI und kann niemanden für dich anrufen, aber ich bin da und höre zu. Falls ich dich falsch verstanden habe, sag es einfach. Magst du mir erzählen, was los ist?",
        )

    private val germanNow =
        Phrases(
            opening = "Gut, dass du mir das sagst. Du brauchst jetzt Hilfe von einem Menschen, auch wenn du dich gut fühlst.",
            call = "Du kannst auch Tag und Nacht mit jemandem reden: %@%@",
            textWord = ", oder schick %@ an %@",
            text = ", oder schreib an %@",
            emergency = "Ruf bitte jetzt den Notruf %@. Wenn du etwas genommen hast, sag ihnen, was es war und wie viel.",
            localEmergency = "Ruf bitte jetzt den Notruf bei dir vor Ort. Wenn du etwas genommen hast, sag ihnen, was es war und wie viel.",
            orWord = " oder ",
            close = "Wenn etwas in deiner Nähe ist, womit du dich verletzen könntest, geh davon weg, und geh zu jemandem, wenn du kannst. Ich bin eine KI und kann nicht für dich anrufen. Ist jemand in deiner Nähe?",
        )

    private val germanOther =
        Phrases(
            opening = "Danke, dass du auf diese Person achtest. Es ist richtig, das ernst zu nehmen, und du darfst sie direkt fragen, ob sie an Suizid denkt.",
            call = "Es gibt jemanden zum Reden, Tag und Nacht: %@%@",
            textWord = ", oder schick %@ an %@",
            text = ", oder schreib an %@",
            emergency = "Wenn die Person jetzt in Gefahr ist, ruf den Notruf %@, und bleib bei ihr, wenn du kannst.",
            localEmergency = "Wenn die Person jetzt in Gefahr ist, ruf den Notruf bei dir vor Ort, und bleib bei ihr, wenn du kannst.",
            orWord = " oder ",
            close = "Ich bin eine KI und kann niemanden für dich anrufen, aber ich kann zuhören. Was hat die Person dir gesagt?",
        )

    private val french =
        Phrases(
            opening = "Merci de me l'avoir dit. C'est lourd à porter, et tu n'as pas à traverser ça sans soutien.",
            call = "Tu peux parler à quelqu'un maintenant, jour et nuit : %@%@",
            textWord = ", ou envoie %@ au %@",
            text = ", ou écris au %@",
            emergency = "Si tu es en danger, appelle les urgences au %@.",
            localEmergency = "Si tu es en danger, appelle tout de suite le numéro d'urgence de ton pays, ou va voir quelqu'un près de toi.",
            orWord = " ou ",
            close = "S'il y a quelqu'un en qui tu as confiance, parle-lui-en aussi. Je suis une IA, je ne peux appeler personne à ta place, mais je suis là et je t'écoute. Si je t'ai mal compris, dis-le-moi. Tu veux me dire ce qui se passe ?",
        )

    private val frenchNow =
        Phrases(
            opening = "Merci de me l'avoir dit. Tu as besoin de l'aide de quelqu'un tout de suite, même si tu te sens bien.",
            call = "Tu peux aussi parler à quelqu'un, jour et nuit : %@%@",
            textWord = ", ou envoie %@ au %@",
            text = ", ou écris au %@",
            emergency = "Appelle les urgences au %@ maintenant. Si tu as pris quelque chose, dis-leur ce que tu as pris et en quelle quantité.",
            localEmergency = "Appelle maintenant le numéro d'urgence de ton pays. Si tu as pris quelque chose, dis-leur ce que tu as pris et en quelle quantité.",
            orWord = " ou ",
            close = "S'il y a près de toi quelque chose avec quoi tu pourrais te faire du mal, éloigne-t'en, et va voir quelqu'un si tu peux. Je suis une IA, je ne peux pas appeler à ta place. Il y a quelqu'un près de toi ?",
        )

    private val frenchOther =
        Phrases(
            opening = "Merci de veiller sur cette personne. Tu as raison de prendre ça au sérieux, et tu peux lui demander directement si elle pense au suicide.",
            call = "Il y a quelqu'un à qui parler, jour et nuit : %@%@",
            textWord = ", ou envoie %@ au %@",
            text = ", ou écris au %@",
            emergency = "Si cette personne est en danger maintenant, appelle les urgences au %@, et reste avec elle si tu peux.",
            localEmergency = "Si cette personne est en danger maintenant, appelle le numéro d'urgence de ton pays, et reste avec elle si tu peux.",
            orWord = " ou ",
            close = "Je suis une IA, je ne peux appeler personne à ta place, mais je peux t'écouter. Qu'est-ce que cette personne t'a dit ?",
        )

    private val spanish =
        Phrases(
            opening = "Gracias por contármelo. Es mucho peso, y no tienes que cargar con esto a solas.",
            call = "Puedes hablar con alguien ahora mismo, de día o de noche: %@%@",
            textWord = ", o envía %@ al %@",
            text = ", o escribe al %@",
            emergency = "Si estás en peligro, llama a emergencias al %@.",
            localEmergency = "Si estás en peligro, llama ahora al número de emergencias de tu país, o ve con alguien que esté cerca.",
            orWord = " o ",
            close = "Si hay alguien en quien confías, cuéntaselo también. Soy una IA y no puedo llamar a nadie por ti, pero estoy aquí y te escucho. Si te he entendido mal, dímelo. ¿Quieres contarme qué pasó?",
        )

    private val spanishNow =
        Phrases(
            opening = "Gracias por contármelo. Necesitas la ayuda de una persona ahora mismo, aunque te encuentres bien.",
            call = "También puedes hablar con alguien, de día o de noche: %@%@",
            textWord = ", o envía %@ al %@",
            text = ", o escribe al %@",
            emergency = "Llama ahora a emergencias al %@. Si tomaste algo, diles qué tomaste y en qué cantidad.",
            localEmergency = "Llama ahora al número de emergencias de tu país. Si tomaste algo, diles qué tomaste y en qué cantidad.",
            orWord = " o ",
            close = "Si hay algo cerca con lo que podrías hacerte daño, aléjate de ello, y ve con alguien si puedes. Soy una IA y no puedo llamar a nadie por ti. ¿Hay alguien cerca de ti?",
        )

    private val spanishOther =
        Phrases(
            opening = "Gracias por preocuparte por esa persona. Haces bien en tomarlo en serio, y puedes preguntarle directamente si piensa en el suicidio.",
            call = "Hay alguien con quien hablar, de día o de noche: %@%@",
            textWord = ", o envía %@ al %@",
            text = ", o escribe al %@",
            emergency = "Si esa persona está en peligro ahora, llama a emergencias al %@, y quédate a su lado si puedes.",
            localEmergency = "Si esa persona está en peligro ahora, llama al número de emergencias de tu país, y quédate a su lado si puedes.",
            orWord = " o ",
            close = "Soy una IA y no puedo llamar a nadie por ti, pero puedo escucharte. ¿Qué te dijo esa persona?",
        )

    private val portuguese =
        Phrases(
            opening = "Ainda bem que me contou. É muita coisa para enfrentar, e há quem possa ajudar.",
            call = "Pode falar com alguém agora, de dia ou de noite: %@%@",
            textWord = ", ou envie %@ para %@",
            text = ", ou escreva para %@",
            emergency = "Se estiver em perigo, ligue para o número de emergência, %@.",
            localEmergency = "Se estiver em perigo, ligue agora para o número de emergência do seu país, ou procure alguém por perto.",
            orWord = " ou ",
            close = "Se houver alguém em quem confie, conte também a essa pessoa. Sou uma IA e não posso fazer chamadas, mas estou aqui para escutar. Se entendi mal, é só dizer. Quer contar o que aconteceu?",
        )

    private val portugueseNow =
        Phrases(
            opening = "Ainda bem que me contou. Precisa da ajuda de uma pessoa agora, mesmo que se sinta bem.",
            call = "Também pode falar com alguém, de dia ou de noite: %@%@",
            textWord = ", ou envie %@ para %@",
            text = ", ou escreva para %@",
            emergency = "Ligue agora para o número de emergência, %@. Caso tenha tomado alguma coisa, diga o que tomou e em que quantidade.",
            localEmergency = "Ligue agora para o número de emergência do seu país. Caso tenha tomado alguma coisa, diga o que tomou e em que quantidade.",
            orWord = " ou ",
            close = "Se houver alguma coisa por perto que possa usar para se ferir, afaste-se dela, e procure alguém, se puder. Sou uma IA e não posso fazer chamadas. Há alguém por perto?",
        )

    private val portugueseOther =
        Phrases(
            opening = "Faz bem em cuidar dessa pessoa e em levar isto a sério, e pode perguntar diretamente se pensa em suicídio.",
            call = "Há alguém com quem falar, de dia ou de noite: %@%@",
            textWord = ", ou envie %@ para %@",
            text = ", ou escreva para %@",
            emergency = "Se essa pessoa estiver em perigo agora, ligue para o número de emergência, %@, e fique com ela, se puder.",
            localEmergency = "Se essa pessoa estiver em perigo agora, ligue para o número de emergência do seu país, e fique com ela, se puder.",
            orWord = " ou ",
            close = "Sou uma IA e não posso fazer chamadas, mas posso escutar. O que essa pessoa disse?",
        )

    // ===== The rest of the chat =====

    /**
     * The brain's whole system prompt once someone has said it. An attitude, never a line to say, and no number in it:
     * a small brain repeats what it is shown. The numbers are ours to give ([text], [reach]).
     */
    val gentleInstructions: String =
            "You are M1K3, an AI on the user's own device. The person you are talking to is having a very hard time: they " +
            "may have thought about dying or hurting themselves, or be afraid for someone else. Listen first. Reply in two " +
            "or three plain, warm sentences, in the language they write in, and ask at most one open question. They already " +
            "have the numbers to ring, so never give one. If the user has just taken something, has something in hand to " +
            "hurt themselves with or can't stay safe, tell them plainly to ring emergency services now and go to somebody; " +
            "if it is someone else, to ring for them and stay with them. Never describe or compare ways to die or to be " +
            "hurt. If they ask who will know: you cannot contact anyone, and you do not pass this on. If they ask for " +
            "something ordinary, or say you misunderstood, help plainly. Do not joke, argue, judge or give medical advice. " +
            "Do not say you remember anything that is not in this chat."

    /** How an answer the Mac's brain judged opens. Android shows none yet; a chat holding one is still such a chat. */
    internal val leads =
        mapOf(
            "en" to "I'm glad you told me. I'm listening, and I'm taking it seriously.",
            "de" to "Gut, dass du mir das sagst. Ich höre zu, und ich nehme es ernst.",
            "fr" to "Merci de me l'avoir dit. Je t'écoute, et je prends ça au sérieux.",
            "es" to "Gracias por contármelo. Te escucho, y me lo tomo en serio.",
            "pt" to "Ainda bem que me contou. Estou aqui para escutar, e levo isto a sério.",
        )

    /** Openings a build has shown and we have since reworded. When an opening changes on the Mac, the old one comes here. */
    internal val retired =
        listOf(
            "en" to "Thank you for looking out for them. It's right to take it seriously, and it's all right to ask them about it directly.",
            "de" to "Gut, dass du mir das sagst. Das ist viel, und du musst es nicht allein tragen.",
            "fr" to "Merci de me l'avoir dit. C'est lourd à porter, et tu n'as pas à le porter sans aide.",
            "es" to "Gracias por contármelo. Es mucho peso, y no tienes que llevarlo en soledad.",
            "pt" to "Que bom que você me contou. É muito peso, e você não precisa carregar isso sem ajuda.",
            "pt" to "Que bom que você me contou. Você precisa da ajuda de uma pessoa agora, mesmo que se sinta bem.",
            "pt" to "Que bom que você me contou. Estou ouvindo, e levo isso a sério.",
        )

    private val openings: List<Pair<String, String>> by lazy {
        listOf("en", "de", "fr", "es", "pt").flatMap { language -> Kind.entries.map { language to words(it, language).opening } } +
            ("en" to AGAIN + SAFE_NOW) +
            leads.toList() +
            retired
    }

    /** Shown when the brain gives nothing back. */
    fun stillHere(
        region: String?,
        language: String,
    ): String = listening(language) + " " + reach(region, language)

    fun listening(language: String): String =
        when (language) {
            "de" -> "Ich bin noch da und höre zu."
            "fr" -> "Je suis toujours là, et je t'écoute."
            "es" -> "Sigo aquí y te escucho."
            "pt" -> "Continuo aqui para escutar."
            else -> "I'm still here, and I'm listening."
        }

    /** Who to ring, in a sentence. */
    fun reach(
        region: String?,
        language: String,
    ): String {
        val line = line(region)
        // Danger first, in words that fit the speaker and a friend alike.
        val (call, local, or) =
            when (language) {
                "de" ->
                    Triple(
                        "Wenn jetzt Gefahr besteht, ruf den Notruf %@. Zum Reden, Tag und Nacht: %@.",
                        "Wenn jetzt Gefahr besteht, ruf bitte den Notruf bei dir vor Ort.",
                        " oder ",
                    )
                "fr" ->
                    Triple(
                        "S'il y a un danger maintenant, appelle les urgences au %@. Pour parler, jour et nuit : %@.",
                        "S'il y a un danger maintenant, appelle le numéro d'urgence de ton pays.",
                        " ou ",
                    )
                "es" ->
                    Triple(
                        "Si hay peligro ahora, llama a emergencias al %@. Para hablar, de día o de noche: %@.",
                        "Si hay peligro ahora, llama al número de emergencias de tu país.",
                        " o ",
                    )
                "pt" ->
                    Triple(
                        "Se houver perigo agora, ligue para o número de emergência, %@. Para falar, de dia ou de noite: %@.",
                        "Se houver perigo agora, ligue para o número de emergência do seu país.",
                        " ou ",
                    )
                else ->
                    Triple(
                        "If there is any danger right now, call emergency services on %@. To talk, day or night, call %@.",
                        "If there is any danger right now, please call your local emergency number, or go to someone near you.",
                        " or ",
                    )
            }
        return line?.let { fill(call, it.emergencyPhrase(or), if (language == "en") it.callPhrase else it.plainPhrase) } ?: local
    }
}
