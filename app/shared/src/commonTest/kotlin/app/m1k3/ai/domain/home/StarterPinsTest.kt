package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, with the second pass on his Pixel: "we need a few default apps set - like Phone,
 * Messages, Email, and Settings". A new home starts with the phone's own choice for each of those
 * pinned, after anything already pinned, once. Which package answers each role is Android's to
 * say; this only fits the answers to the apps that can be opened.
 * Confidence: 0.8 (the rule is small; which apps a given phone names for each role is untested here).
 */
class StarterPinsTest {
    private val phone = app("Phone", "com.google.android.dialer/.Main")
    private val messages = app("Messages", "com.google.android.apps.messaging/.Home")
    private val gmail = app("Gmail", "com.google.android.gm/.Conversations")
    private val settings = app("Settings", "com.android.settings/.Settings")
    private val cartogram = app("Cartogram", "ie.cartogram/.Main")
    private val apps = listOf(cartogram, gmail, messages, phone, settings)
    private val roles =
        listOf(
            listOf("com.google.android.dialer"),
            listOf("com.google.android.apps.messaging"),
            listOf("com.google.android.gm"),
            listOf("com.android.settings"),
        )

    @Test
    fun `a new home starts with the phone's four, in the order asked`() {
        assertEquals(
            listOf(phone.key, messages.key, gmail.key, settings.key),
            StarterPins.fill(pinned = emptyList(), roles = roles, apps = apps),
        )
    }

    @Test
    fun `what is already pinned stays first, and the row stops when full`() {
        assertEquals(
            listOf(cartogram.key, phone.key, messages.key, gmail.key, settings.key),
            StarterPins.fill(pinned = listOf(cartogram.key), roles = roles, apps = apps),
        )
        assertEquals(
            listOf("a/1", "b/1", "c/1", cartogram.key, phone.key),
            StarterPins.fill(pinned = listOf("a/1", "b/1", "c/1", cartogram.key), roles = roles, apps = apps),
        )
    }

    @Test
    fun `a role takes its first choice that can be opened, and a role with none is skipped`() {
        val picky =
            listOf(
                listOf("com.samsung.dialer", "com.google.android.dialer"),
                listOf("org.nobody.sms"),
                emptyList(),
                listOf("com.android.settings"),
            )
        assertEquals(listOf(phone.key, settings.key), StarterPins.fill(emptyList(), picky, apps))
    }

    @Test
    fun `an app is never pinned twice`() {
        val both = listOf(listOf("com.google.android.apps.messaging"), listOf("com.google.android.apps.messaging"))
        assertEquals(listOf(messages.key), StarterPins.fill(emptyList(), both, apps))
        assertEquals(listOf(messages.key), StarterPins.fill(listOf(messages.key), both, apps))
    }

    private fun app(
        label: String,
        key: String,
    ) = AppEntry(label = label, key = key)
}
