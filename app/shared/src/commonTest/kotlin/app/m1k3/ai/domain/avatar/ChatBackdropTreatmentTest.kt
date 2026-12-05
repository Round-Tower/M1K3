package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatBackdropTreatmentTest {
    private fun resolve(
        reading: Boolean = false,
        typing: Boolean = false,
        reduceMotion: Boolean = false,
        lowPower: Boolean = false,
    ) = ChatBackdropTreatment.resolve(
        isReading = reading,
        isTyping = typing,
        reduceMotion = reduceMotion,
        lowPower = lowPower,
    )

    @Test
    fun `at rest the face blooms`() {
        assertEquals(ChatBackdropTreatment.bloom, resolve())
    }

    @Test
    fun `it recedes while the brain is working`() {
        assertEquals(ChatBackdropTreatment.receded, resolve(reading = true))
    }

    @Test
    fun `it recedes while the user is typing`() {
        assertEquals(ChatBackdropTreatment.receded, resolve(typing = true))
    }

    @Test
    fun `low power holds one still treatment whatever else is true`() {
        assertEquals(ChatBackdropTreatment.still, resolve(lowPower = true))
        assertEquals(ChatBackdropTreatment.still, resolve(lowPower = true, reading = true, typing = true))
    }

    @Test
    fun `reduce motion keeps the look and stops the movement`() {
        val calm = resolve(reduceMotion = true)
        assertEquals(ChatBackdropTreatment.bloom.opacity, calm.opacity)
        assertEquals(ChatBackdropTreatment.bloom.blur, calm.blur)
        assertFalse(calm.animatesMotion)
        assertTrue(ChatBackdropTreatment.bloom.animatesMotion)
    }

    @Test
    fun `the values match the iPhone app`() {
        assertEquals(ChatBackdropTreatment(1.0f, 0f, 1.0f, true), ChatBackdropTreatment.bloom)
        assertEquals(ChatBackdropTreatment(0.35f, 8f, 0.97f, false), ChatBackdropTreatment.receded)
        assertEquals(ChatBackdropTreatment(0.45f, 4f, 1.0f, false), ChatBackdropTreatment.still)
    }
}
