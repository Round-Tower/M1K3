package app.m1k3.ai.domain.tools.web

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebAddressPolicyTest {
    private val publicLookup: suspend (String) -> List<String>? = { listOf("93.184.216.34") }

    @Test
    fun `private and local IPv4 addresses are private`() {
        val private =
            listOf(
                "127.0.0.1", "10.1.2.3", "192.168.1.1", "172.16.0.1", "172.31.255.255", "169.254.169.254",
                "0.0.0.0", "100.64.0.1", "100.127.255.255", "224.0.0.251", "255.255.255.255",
            )
        private.forEach { assertTrue(WebAddressPolicy.isPrivateAddress(it), it) }
        listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "100.128.0.1", "93.184.216.34", "192.169.0.1").forEach {
            assertFalse(WebAddressPolicy.isPrivateAddress(it), it)
        }
    }

    @Test
    fun `the short and odd spellings of an IPv4 address are read as the address they are`() {
        listOf("127.1", "2130706433", "0x7f.0.0.1", "0177.0.0.1", "0x7f000001", "10.1").forEach {
            assertTrue(WebAddressPolicy.isPrivateAddress(it), it)
        }
    }

    @Test
    fun `local IPv6 addresses are private`() {
        listOf("::1", "::", "fe80::1", "fe80::1%wlan0", "febf::1", "fd00::1", "fc00::", "::ffff:192.168.0.1", "::FFFF:10.0.0.1").forEach {
            assertTrue(WebAddressPolicy.isPrivateAddress(it), it)
        }
        listOf("2606:4700::1111", "::ffff:8.8.8.8", "2001:db8::1").forEach { assertFalse(WebAddressPolicy.isPrivateAddress(it), it) }
    }

    @Test
    fun `the host is read strictly`() {
        assertEquals("example.com", WebAddressPolicy.host("https://Example.COM./path?q=1"))
        assertEquals("example.com", WebAddressPolicy.host("https://example.com:8443/"))
        assertEquals("::1", WebAddressPolicy.host("https://[::1]:8443/"))
        // Anything a browser might read differently from us is no host at all.
        listOf(
            "https://good.example@evil.example/",
            "https://evil.example\\@good.example/",
            "https://exa mple.com/",
            "https://%6c%6fcalhost/",
            "https:///nohost",
            "https://",
            "example.com",
            "https://exаmple.com/",
        ).forEach { assertNull(WebAddressPolicy.host(it), it) }
    }

    @Test
    fun `names that mean this device or this network are local`() {
        listOf(
            "https://localhost/", "https://app.localhost/", "https://printer.local/", "https://[::1]/",
            "https://192.168.1.1/admin", "https://127.1/", "https://nohost@/", "https://",
        ).forEach { assertTrue(WebAddressPolicy.isLocalOrPrivate(it), it) }
        assertFalse(WebAddressPolicy.isLocalOrPrivate("https://example.com/"))
        assertFalse(WebAddressPolicy.isLocalOrPrivate("https://en.wikipedia.org/wiki/Fox"))
    }

    @Test
    fun `a tapped public https page opens`() =
        runTest {
            val decision = WebAddressPolicy.decide("https://en.wikipedia.org/wiki/Fox", WebAddressPolicy.Asked.USER_TAP, publicLookup)
            assertEquals(WebAddressPolicy.Decision.Open("https://en.wikipedia.org/wiki/Fox"), decision)
        }

    @Test
    fun `nothing opens because the model wrote an address`() =
        runTest {
            val decision = WebAddressPolicy.decide("https://en.wikipedia.org/wiki/Fox", WebAddressPolicy.Asked.MODEL_OUTPUT, publicLookup)
            assertEquals(WebAddressPolicy.Decision.Refused(WebAddressPolicy.Refusal.NOT_ASKED_FOR), decision)
        }

    @Test
    fun `only https pages open`() =
        runTest {
            listOf(
                "http://example.com/", "javascript:alert(1)", "file:///etc/passwd", "intent://scan/#Intent;end",
                "content://app.m1k3/x", "data:text/html,hi", "about:blank", "https://user:pw@example.com/",
            ).forEach {
                assertEquals(
                    WebAddressPolicy.Decision.Refused(WebAddressPolicy.Refusal.NOT_A_WEB_PAGE),
                    WebAddressPolicy.decide(it, WebAddressPolicy.Asked.USER_TAP, publicLookup),
                    it,
                )
            }
        }

    @Test
    fun `a private address is refused without a lookup`() =
        runTest {
            var lookups = 0
            val decision =
                WebAddressPolicy.decide("https://192.168.1.1/", WebAddressPolicy.Asked.USER_TAP) {
                    lookups++
                    listOf("8.8.8.8")
                }
            assertEquals(WebAddressPolicy.Decision.Refused(WebAddressPolicy.Refusal.PRIVATE_ADDRESS), decision)
            assertEquals(0, lookups)
        }

    @Test
    fun `a public name that resolves into the local network is refused`() =
        runTest {
            val decision = WebAddressPolicy.decide("https://rebind.example/", WebAddressPolicy.Asked.USER_TAP) { listOf("93.184.216.34", "10.0.0.5") }
            assertEquals(WebAddressPolicy.Decision.Refused(WebAddressPolicy.Refusal.PRIVATE_ADDRESS), decision)
        }

    @Test
    fun `a name that cannot be looked up is refused`() =
        runTest {
            assertIs<WebAddressPolicy.Decision.Refused>(WebAddressPolicy.decide("https://example.com/", WebAddressPolicy.Asked.USER_TAP) { null })
            assertIs<WebAddressPolicy.Decision.Refused>(WebAddressPolicy.decide("https://example.com/", WebAddressPolicy.Asked.USER_TAP) { emptyList() })
        }

    @Test
    fun `each refusal has a plain line for the person`() {
        WebAddressPolicy.Refusal.entries.forEach { assertTrue(it.line.isNotBlank() && it.line.endsWith(".")) }
    }

    @Test
    fun `what a page asks for is checked blocked or let through by its scheme`() {
        assertEquals(WebAddressPolicy.Fetch.CHECK, WebAddressPolicy.subresource("https://cdn.example/a.png"))
        listOf("data:image/png;base64,AAAA", "blob:https://example.com/1", "about:blank").forEach {
            assertEquals(WebAddressPolicy.Fetch.NOTHING_TO_CHECK, WebAddressPolicy.subresource(it), it)
        }
        listOf("http://example.com/a.js", "file:///sdcard/x", "content://app.m1k3/x", "intent://x", "ws://192.168.1.1/", "nonsense").forEach {
            assertEquals(WebAddressPolicy.Fetch.BLOCK, WebAddressPolicy.subresource(it), it)
        }
    }

    @Test
    fun `an IPv6 address is read as its bytes however it is spelled`() {
        listOf(
            // 127.0.0.1, 169.254.169.254 and 192.168.1.1 written as IPv4-mapped hex
            "::ffff:7f00:1",
            "::ffff:a9fe:a9fe",
            "::ffff:c0a8:101",
            "0:0:0:0:0:ffff:127.0.0.1",
            // IPv4-compatible, and loopback and the unspecified address spelled long
            "::127.0.0.1",
            "0:0:0:0:0:0:0:1",
            "::0001",
            "0::1",
            "0::",
            // multicast, the old site-local range
            "ff02::1",
            "fec0::1",
            // a private IPv4 address carried inside NAT64 and 6to4, local-use NAT64, Teredo
            "64:ff9b::7f00:1",
            "64:ff9b::10.0.0.1",
            "2002:7f00:1::1",
            "2002:c0a8:101::",
            "64:ff9b:1::1",
            "2001:0:1::1",
            // not an address at all: refused, not waved through
            "1::2::3",
            "12345::1",
            ":::",
            "fe80:",
            "::ffff:1.2.3",
            "::g",
        ).forEach { assertTrue(WebAddressPolicy.isPrivateAddress(it), it) }
        listOf(
            "2606:4700:4700::1111",
            "2a00:1450:4009:81f::200e",
            "2001:4860:4860::8888",
            "::ffff:808:808",
            "64:ff9b::808:808",
            "2002:808:808::1",
        ).forEach { assertFalse(WebAddressPolicy.isPrivateAddress(it), it) }
    }

    @Test
    fun `a local address spelled as IPv6 does not open`() =
        runTest {
            listOf(
                "https://[::ffff:7f00:1]/",
                "https://[::ffff:a9fe:a9fe]/latest/meta-data",
                "https://[0:0:0:0:0:0:0:1]:8443/",
                "https://[::127.0.0.1]/",
                "https://[ff02::1]/",
                "https://[0::]/",
            ).forEach { url ->
                val decision = WebAddressPolicy.decide(url, WebAddressPolicy.Asked.USER_TAP) { error("a literal is never looked up") }
                assertEquals(WebAddressPolicy.Decision.Refused(WebAddressPolicy.Refusal.PRIVATE_ADDRESS), decision, url)
            }
            val public = WebAddressPolicy.decide("https://[2606:4700:4700::1111]/", WebAddressPolicy.Asked.USER_TAP) { error("a literal is never looked up") }
            assertIs<WebAddressPolicy.Decision.Open>(public)
        }
}
