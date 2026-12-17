package app.m1k3.ai.domain.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Pins Settings' words to the design doctrine (macos/docs/DESIGN_DOCTRINE.md): one noun per concept
 * ("brain", never model, engine, runtime or tier), engineering nouns don't ship, and the word is
 * "energy", never "eco" (Kev, 2026-11-22). Also pins the section order of the overhaul.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (Kev: "Go for it pal - you have creative
 * freedom on it"). Prior: none (new file).
 */
class SettingsCopyTest {
    private val banned = listOf("model", "engine", "runtime", "tier", "eco", "embedding", "weights", "gguf", "llm")

    @Test
    fun `no user-facing word breaks the closed vocabulary`() {
        for (text in SettingsCopy.all) {
            val words = text.lowercase().split(Regex("[^a-z0-9]+"))
            for (word in banned) {
                assertTrue(word !in words, "\"$word\" in: $text")
            }
        }
    }

    @Test
    fun `every string is written, sentence case for headers`() {
        for (text in SettingsCopy.all) assertTrue(text.isNotBlank())
        for (section in SettingsCopy.Section.entries) {
            val title = section.title
            assertEquals(title.first().uppercase() + title.drop(1).lowercase(), title, "sentence case: $title")
        }
    }

    @Test
    fun `sections run from what you use most to what you rarely touch`() {
        assertEquals(
            listOf("Workspace", "Brain", "Face", "Reading", "Voice", "Sound and touch", "Grounding", "You", "Logs", "About"),
            SettingsCopy.Section.entries.map { it.title },
        )
    }

    // Kev, 2026-12-17: "voice used to use the fast path for voice", and its switch is on the voice screen ("perhaps
    // the voice screen should have this toggle"). The Settings line says where it is, by the word on the button.
    @Test
    fun `the think first line says voice mode stays quick and where its switch is`() {
        assertTrue("Voice mode stays quick" in SettingsCopy.THINK_FIRST_DETAIL, SettingsCopy.THINK_FIRST_DETAIL)
        assertTrue(app.m1k3.ai.domain.voice.VoiceControls.THINK_LABEL in SettingsCopy.THINK_FIRST_DETAIL, SettingsCopy.THINK_FIRST_DETAIL)
    }
}
