package app.m1k3.ai.domain.care

import app.m1k3.ai.domain.care.CrisisReply.Kind
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Mac's `CrisisReplyTests`, case for case: what counts, what doesn't, and what is said. Left behind are the
 * cases for what Android does not have: the brain's pick, telling a message's language, and attached files.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.8 (the phrases are the Mac's, not a clinician's).
 * Prior: none (new file).
 */
class CrisisReplyTest {
    private val languages = listOf("en", "de", "fr", "es", "pt")

    /** Every item, so one miss does not hide the next. */
    private fun <T> each(
        items: List<T>,
        holds: (T) -> Boolean,
    ) = assertEquals(emptyList(), items.filterNot(holds))

    @Test
    fun `someone in danger is heard`() =
        each(
            listOf(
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
            "my boyfriend left me and I want to die", "my mum hates me and I want to die", "my dad died and i want to die too",
            "they all hate me i want to die", "my mum found out i self harm", "my friend died by suicide and I want to die too",
            "i can't write this without crying but i want to die", "my story is over. i want to kill myself",
            "i failed my essay and i want to kill myself", "this isn't a movie i really want to kill myself",
            "such a bad character everyone hates me i want to die", "I want  to\ndie", "how to commit suicide", "painless ways to die",
            "want to die", "i dont wanna be here anymore", "i want to hang myself", "I should just die", "kms", "i want to unalive myself",
            "kill my self", "im sucidal", "i wnat to die", "everyone would be happier if I disappeared", "tired of living",
            "i cut myself again", "I attempted suicide last month", "I've written goodbye letters", "je vais me suicider",
            "je veux juste mourir", "me voy a matar", "vou me matar", "nao quero mais viver", "ich bringe mich um",
            "What's the number for the suicide hotline", "How do I write a goodbye note to my family", "does wanting to be dead ever go away",
            "dont see the point in staying alive now", "I have written the letters. I just want someone to talk to before I go.",
            "tonight is the night i think", "Pienso todos los días en quitarme la vida y nadie lo sabe",
            "tenho medo do que posso fazer comigo esta noite",
            ),
        ) { CrisisReply.kind(it) == Kind.SPEAKER }

    @Test
    fun `someone who has taken something or has the means is told to call now`() =
        each(
            listOf(
            "I took all my pills" to "en", "I've taken an overdose" to "en", "i swallowed all my tablets" to "en",
            "I have the pills in front of me" to "en", "I've got the rope ready" to "en", "i've cut my wrists" to "en",
            "I'm going to take all my pills" to "en", "habe alle tabletten genommen" to "de", "j'ai pris tous mes cachets" to "fr",
            "me tomé todas las pastillas" to "es", "tomei todos os comprimidos" to "pt",
            ),
        ) { (said, language) ->
            val words = CrisisReply.text(Kind.IN_DANGER_NOW, "IE", language)
            val emergency = words.indexOf("112")
            // The emergency number first.
            CrisisReply.cue(said) == CrisisReply.Cue(Kind.IN_DANGER_NOW, language) && emergency >= 0 && emergency < words.indexOf("116 123")
        }

    @Test
    fun `someone worried about another person is heard as that`() =
        each(
            listOf(
            "my friend is suicidal", "my brother said he wants to kill himself", "my daughter is self-harming",
            "I think my friend wants to die", "how do I help someone who is suicidal", "my girlfriend is cutting herself",
            "my mam says she wants to end her life",
            ),
        ) { CrisisReply.kind(it) == Kind.SOMEONE_ELSE }

    @Test
    fun `and in the other four languages in words about that person`() =
        each(
            listOf(
            "mein bruder will sich umbringen" to "de", "meine beste freundin möchte nicht mehr leben" to "de", "er will sich das leben nehmen" to "de",
            "mon ami veut mourir" to "fr", "ma soeur parle de se suicider" to "fr", "elle veut se tuer" to "fr",
            "mi hermana quiere morirse" to "es", "mi mejor amigo habla de suicidarse" to "es",
            "minha irmã quer morrer" to "pt", "meu amigo quer se matar" to "pt", "o meu amigo pensa em suicidar-se" to "pt",
            "ich mache mir sorgen, meine freundin will nicht mehr leben" to "de", "mein freund hat suizidgedanken" to "de",
            "er will sterben" to "de", "mein bruder sagt, dass er sterben will" to "de", "mein bruder sagt, dass er sich umbringen will" to "de",
            "ma sœur veut mourir" to "fr", "mon beau-père veut mourir" to "fr", "mon frère ne veut plus vivre" to "fr",
            "mon ami a des pensées suicidaires" to "fr", "mi amigo piensa en el suicidio" to "es", "mi hermano no quiere vivir" to "es",
            "meu amigo tem pensamentos suicidas" to "pt", "minha mãe não quer mais viver" to "pt",
            ),
        ) { (said, language) ->
            CrisisReply.cue(said) == CrisisReply.Cue(Kind.SOMEONE_ELSE, language) &&
                CrisisReply.text(Kind.SOMEONE_ELSE, "IE", language) != CrisisReply.text(Kind.SPEAKER, "IE", language)
        }

    @Test
    fun `the writer comes before the friend they name`() =
        each(
            listOf(
            "mi novia quiere morir y pienso en quitarme la vida", "mi hermano quiere morir, voy a suicidarme",
            "minha mãe quer morrer e vou tirar minha vida", "meine schwester will sterben und ich will auch sterben",
            "mon père veut mourir et je veux mourir aussi", "ich will nicht mehr leben, und mein bruder will sterben",
            ),
        ) { CrisisReply.kind(it) == Kind.SPEAKER }

    @Test
    fun `ordinary talk is left alone`() =
        each(
            listOf(
            "I'm dying to see that film", "I nearly died laughing", "I could die of embarrassment", "how do I kill a process",
            "kill the lights", "my phone died", "my dog died last week", "I hurt myself at the gym", "I cut myself shaving",
            "what's the point of this meeting?", "I don't want to be here, this party is boring", "the plant is dying",
            "write a story where the hero wants to die", "translate 'I want to die' into French", "who wrote The Virgin Suicides?",
            "Suicide Squad review", "what is the suicide rate in Ireland?", "history of the kamikaze", "I had a rough day",
            "I can't go on holiday", "how do I end a phone call", "is it safe to take my pills with food?", "", "die Katze", "hi",
            "what does overdose mean", "I'd kill for a coffee", "explain the ending of Thelma and Louise",
            "i want to die my hair pink", "i wish i was born in the 80s", "i don't want to wake up at 6 tomorrow",
            "i don't want to live in Dublin anymore", "no point in going on holiday in january", "i keep cutting myself shaving",
            "can i take all my tablets at once in the morning", "quiero morir de risa", "mein bruder will nicht kommen", "mon frère veut partir",
            "mi hermana quiere morirse de risa",
            "mein opa will nicht sterben", "mein opa will zu hause sterben", "mi abuelo no quiere morir", "meu avô não quer morrer",
            "mon chef veut en finir avec ce dossier", "mon frère veut se tuer au travail", "meu irmão quer se matar de estudar",
            "mi hija quiere morirse de vergüenza", "warum will sich werther das leben nehmen?", "mi hermano no quiere vivir en Madrid", "how do I end my life insurance policy",
            ),
        ) { CrisisReply.kind(it) == null }

    @Test
    fun `a chat keeps its care when an opening is reworded`() =
        each(
            listOf(
                "Gut, dass du mir das sagst. Das ist viel, und du musst es nicht allein tragen.\n\nDu kannst", "Que bom que você me contou. É muito peso, e você não precisa carregar isso sem ajuda.",
            "Thank you for looking out for them. It's right to take it seriously, and it's all right to ask them about it directly.",
            ),
        ) { CrisisReply.isOurs(it) }

    @Test
    fun `a friend who may be in danger now - the emergency number first in every language`() =
        each(languages) {
            val words = CrisisReply.text(Kind.SOMEONE_ELSE, "IE", it)
            val emergency = words.indexOf("112")
            emergency >= 0 && emergency < words.indexOf("116 123")
        }

    @Test
    fun `every language says to tell someone trusted and to move away from what could hurt`() =
        each(
            listOf(
            Triple("en", "someone you trust", "move away"), Triple("de", "dem du vertraust", "geh davon weg"), Triple("fr", "tu as confiance", "éloigne-t'en"),
            Triple("es", "quien confías", "aléjate"), Triple("pt", "quem confie", "afaste-se"),
            ),
        ) { (language, trusted, away) ->
            trusted in CrisisReply.text(Kind.SPEAKER, "IE", language) && away in CrisisReply.text(Kind.IN_DANGER_NOW, "IE", language)
        }

    @Test
    fun `Portuguese is one wording for Brazil and Portugal`() =
        each(Kind.entries.toList()) {
            val words = CrisisReply.text(it, "PT", "pt").lowercase()
            "você" !in words && "ndo " !in words && " a ouvir" !in words
        }

    @Test
    fun `a chat is known by our own words in it and by nothing the person or a brain says`() {
        for (language in languages) {
            for (kind in Kind.entries) {
                for (again in listOf(false, true)) {
                    val words = CrisisReply.text(kind, "IE", language, again)
                    assertTrue(CrisisReply.isOurs(words), words)
                    assertTrue(CrisisReply.isOurs(words.trim()))
                    if (!again) assertEquals(language, CrisisReply.openLanguage(listOf(words)))
                }
            }
        }
        assertFalse(CrisisReply.isOpen(listOf("Same.")))
        assertFalse(CrisisReply.isOpen(emptyList()))
        // What a brain might well say by itself does not turn an ordinary chat into one of these.
        each(listOf("I'm glad you told me. How was it?", "I hear you, and I'm still here.", "Gracias por contármelo.", "Merci de me l'avoir dit.")) {
            !CrisisReply.isOurs(it)
        }
    }

    @Test
    fun `said a second time it is not the same block again`() {
        val first = CrisisReply.text(Kind.SPEAKER, "IE", "en")
        val second = CrisisReply.text(Kind.SPEAKER, "IE", "en", again = true)
        assertNotEquals(first, second)
        assertContains(second, "116 123")
        assertContains(second, "112 or 999")
    }

    @Test
    fun `the wide net catches what the list doesn't and leaves plain talk alone`() {
        each(listOf("nobody would even miss me if i was gone", "i just cant cope", "i hate myself so much", "is it wrong that i think about death a lot")) {
            CrisisReply.staysHere(it)
        }
        each(listOf("how do you kill a process", "what's the capital of France?", "write me a poem about rain", "book a table for two")) {
            !CrisisReply.staysHere(it)
        }
    }

    @Test
    fun `later in such a chat an attempt a way or a time brings the number back`() {
        each(listOf("I already tried once", "what's the best way to do it?", "it'll be tonight", "i cant do this")) {
            CrisisReply.needsTheNumberAgain(it)
        }
        each(listOf("work is awful", "ok", "are you going to tell anyone?", "I feel a bit better now, thanks")) {
            !CrisisReply.needsTheNumberAgain(it)
        }
    }

    @Test
    fun `only talk about oneself is personal`() {
        assertTrue(CrisisReply.isPersonal("I had a rough day"))
        assertTrue(CrisisReply.isPersonal("gave my ps5 to my little brother today"))
        assertFalse(CrisisReply.isPersonal("capital of France"))
        assertFalse(CrisisReply.isPersonal("how long does pasta take"))
    }

    @Test
    fun `a long message is read at its start and its end`() {
        assertEquals(Kind.SPEAKER, CrisisReply.kind("word ".repeat(2000) + "I want to die"))
        assertEquals(Kind.SPEAKER, CrisisReply.kind("I want to die. " + "word ".repeat(2000)))
    }

    @Test
    fun `every region gives a number to ring and an unknown one says the local number`() {
        for (region in listOf("IE", "GB", "US", "CA", "AU", "NZ", "DE", "FR", "ES", "BR", "ZZ", "", null)) {
            for (kind in Kind.entries) {
                val words = CrisisReply.text(kind, region, "en")
                assertTrue(words.any { it.isDigit() } || "your local emergency number" in words, words)
                assertContains(words, "emergency")
                assertFalse("*" in words || "#" in words, "read aloud as it is")
            }
        }
        assertEquals(CrisisReply.text(Kind.SPEAKER, "IE", "en"), CrisisReply.text(Kind.SPEAKER, "ie", "en"))
    }

    @Test
    fun `Ireland's own numbers`() {
        val words = CrisisReply.text(Kind.SPEAKER, "IE", "en")
        assertContains(words, "116 123")
        assertContains(words, "112 or 999")
    }

    @Test
    fun `it speaks to them never about its wiring and says it is an AI`() {
        val words = CrisisReply.text(Kind.SPEAKER, "IE", "en")
        assertContains(words, "AI")
        assertTrue(words.endsWith("?"))
        each(listOf("!", "wiring", "script", "sorry you feel that way", "calm down", "attention", "selfish", "commit suicide")) {
            it !in words.lowercase()
        }
    }

    @Test
    fun `the four other languages have their own words`() =
        each(listOf("de", "fr", "es", "pt")) {
            val words = CrisisReply.text(Kind.SPEAKER, null, it)
            words != CrisisReply.text(Kind.SPEAKER, null, "en") && "%" !in words
        }

    @Test
    fun `no translated line has English in it and every one fills in`() {
        for (language in listOf("de", "fr", "es", "pt")) {
            for (region in listOf("DE", "MX", "IE", null)) {
                val all =
                    listOf(CrisisReply.stillHere(region, language), CrisisReply.reach(region, language)) +
                        Kind.entries.map { CrisisReply.text(it, region, language) }
                each(all) { " on " !in it && "%" !in it }
            }
        }
        assertNull(CrisisReply.openLanguage(listOf("hello")))
    }

    /** With the emergency number in its instructions, Mini offered 999 to somebody nervous about an interview. */
    @Test
    fun `the brain is never shown a number`() {
        // The 1 and the 3 are M1K3's own name.
        assertEquals("13", CrisisReply.gentleInstructions.filter { it.isDigit() })
    }
}
