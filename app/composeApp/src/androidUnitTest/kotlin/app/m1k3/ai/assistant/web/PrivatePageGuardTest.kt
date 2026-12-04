package app.m1k3.ai.assistant.web

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivatePageGuardTest {
    private val lookups = mutableListOf<String>()

    private fun guard(answers: Map<String, List<String>?> = emptyMap()) =
        PrivatePageGuard { host ->
            lookups += host
            if (host in answers) answers[host] else listOf("93.184.216.34")
        }

    @Test
    fun `a public https page may load`() =
        runTest {
            assertTrue(guard().allows("https://en.wikipedia.org/wiki/Fox"))
        }

    @Test
    fun `a redirect or link into the local network may not`() =
        runTest {
            val guard = guard(mapOf("router.example" to listOf("192.168.1.1")))
            assertFalse(guard.allows("https://192.168.1.1/admin"))
            assertFalse(guard.allows("https://router.example/"))
            assertFalse(guard.allows("http://example.com/"))
            assertFalse(guard.allows("intent://scan/#Intent;end"))
        }

    @Test
    fun `a host is looked up once for the life of the page`() =
        runTest {
            val guard = guard()
            guard.allows("https://example.com/a")
            guard.allows("https://example.com/b")
            guard.allows("https://EXAMPLE.com/c")

            assertEquals(listOf("example.com"), lookups)
        }

    @Test
    fun `a host that was refused stays refused and one that passed still needs https`() =
        runTest {
            val guard = guard(mapOf("bad.example" to listOf("10.0.0.1")))
            assertFalse(guard.allows("https://bad.example/"))
            assertFalse(guard.allows("https://bad.example/again"))
            assertEquals(listOf("bad.example"), lookups)
            assertTrue(guard.allows("https://example.com/"))
            assertFalse(guard.allows("http://example.com/"))
        }

    @Test
    fun `a lookup that failed refuses this once and is tried again next time`() =
        runTest {
            var answer: List<String>? = null
            val guard = PrivatePageGuard { answer }

            assertFalse(guard.allows("https://slow.example/a.png"))
            answer = listOf("93.184.216.34")

            assertTrue(guard.allows("https://slow.example/b.png"))
        }

    @Test
    fun `what a page asks for follows the same rules`() {
        val guard = guard(mapOf("lan.example" to listOf("10.0.0.7")))
        assertTrue(guard.allowsSubresource("https://cdn.example/app.js"))
        assertTrue(guard.allowsSubresource("data:image/png;base64,AAAA"))
        assertFalse(guard.allowsSubresource("https://lan.example/probe.png"))
        assertFalse(guard.allowsSubresource("https://127.0.0.1:8080/probe"))
        assertFalse(guard.allowsSubresource("http://example.com/old.js"))
        assertFalse(guard.allowsSubresource("file:///data/data/app.m1k3/databases/m1k3.db"))
    }

    @Test
    fun `a page that keeps sending the viewer somewhere else is stopped`() {
        val guard = guard()
        repeat(PrivatePageGuard.MAX_HOPS) { assertTrue(guard.mayFollow(), "hop $it") }
        assertFalse(guard.mayFollow())

        guard.pageSettled()

        assertTrue(guard.mayFollow())
    }
}
