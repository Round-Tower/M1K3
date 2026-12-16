// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: pins the seal a model-written page opens under on Android (port of the Mac's
// ArtifactSandboxPolicyTests); a typo here must fail a test, not quietly un-seal the preview.
// Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArtifactSandboxPolicyTest {
    // ===== The CSP: the Mac's, and what the Mac's leaves to default-src =====

    @Test
    fun `the CSP opens with the Mac one word for word - and only tightens after it`() {
        // The Mac's, with one source more: a picture may be asked for at the app's own signal scheme ([PageFeel]),
        // which is on no network and is answered empty by the view.
        val macs = "default-src 'none'; img-src data: m1k3-felt:; style-src 'unsafe-inline'; font-src data:; connect-src 'none'"
        assertTrue(ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY.startsWith("$macs; "))
        val added = ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY.removePrefix("$macs; ").split("; ")
        assertTrue(added.all { it.endsWith(" 'none'") }, "a directive added after the Mac's lets something in: $added")
    }

    @Test
    fun `the CSP seals the egress the request filter does not see`() {
        val csp = ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY
        assertTrue("connect-src 'none'" in csp)
        assertTrue("default-src 'none'" in csp)
    }

    @Test
    fun `the CSP meta is a well-formed http-equiv element`() {
        val tag = ArtifactSandboxPolicy.cspMetaTag
        assertTrue("http-equiv=\"Content-Security-Policy\"" in tag)
        assertTrue(ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY in tag)
    }

    @Test
    fun `the seal head is the CSP then DNS prefetch off`() {
        assertEquals(
            "<meta http-equiv=\"x-dns-prefetch-control\" content=\"off\">",
            ArtifactSandboxPolicy.dnsPrefetchOffMetaTag,
        )
        assertEquals(
            ArtifactSandboxPolicy.cspMetaTag + "\n" + ArtifactSandboxPolicy.dnsPrefetchOffMetaTag + "\n" + ArtifactSandboxPolicy.viewportMetaTag,
            ArtifactSandboxPolicy.sealHead,
        )
    }

    // ===== Requests: only the inert schemes =====

    @Test
    fun `about and data requests are allowed`() {
        assertTrue(ArtifactSandboxPolicy.allowsRequest("about:blank"))
        assertTrue(ArtifactSandboxPolicy.allowsRequest("data:image/png;base64,AAAA"))
        assertTrue(ArtifactSandboxPolicy.allowsRequest("DATA:text/plain,hi"))
        assertTrue(ArtifactSandboxPolicy.allowsRequest("About:blank"))
    }

    @Test
    fun `every network, file and app scheme is refused as a request`() {
        val refused = listOf(
            "http://127.0.0.1:8080/x", "https://example.com/x.png", "file:///data/data/app.m1k3/databases/m1k3.db",
            "ftp://x/y", "javascript:alert(1)", "ws://x", "wss://x", "blob:https://x/uuid",
            "content://app.m1k3.provider/x", "intent://scan/#Intent;end", "android-app://x", "filesystem:https://x/t/y",
            "//evil.example/x.png", "relative.png", "/abs.png", "", "   ", "data", "about",
        )
        for (url in refused) assertFalse(ArtifactSandboxPolicy.allowsRequest(url), "should refuse: '$url'")
    }

    @Test
    fun `padding and hidden characters cannot disguise a scheme`() {
        // Browsers drop leading blanks and any tab or newline inside a URL before reading the scheme.
        assertFalse(ArtifactSandboxPolicy.allowsRequest("  https://x/"))
        assertFalse(ArtifactSandboxPolicy.allowsRequest("ht\ttps://x/"))
        assertFalse(ArtifactSandboxPolicy.allowsRequest("java\nscript:alert(1)"))
        assertFalse(ArtifactSandboxPolicy.allowsRequest("\u0000https://x/"))
        assertFalse(ArtifactSandboxPolicy.allowsRequest("data\u0000:x"))
        assertTrue(ArtifactSandboxPolicy.allowsRequest("  data:text/plain,x"))
    }

    // ===== Navigation: only in-page =====

    @Test
    fun `in-page and about navigation is allowed`() {
        assertTrue(ArtifactSandboxPolicy.allowsNavigation("about:blank"))
        assertTrue(ArtifactSandboxPolicy.allowsNavigation("about:blank#top"))
        assertTrue(ArtifactSandboxPolicy.allowsNavigation("#section"))
        assertTrue(ArtifactSandboxPolicy.allowsNavigation(""))
    }

    @Test
    fun `a top-level data navigation is refused - a fresh document with no CSP of ours`() {
        assertFalse(ArtifactSandboxPolicy.allowsNavigation("data:text/html,<script>x</script>"))
        assertFalse(ArtifactSandboxPolicy.allowsNavigation("DATA:text/html,x"))
    }

    @Test
    fun `network and local-file navigation is refused`() {
        for (url in listOf(
            "http://x/", "https://x/", "file:///etc/hosts", "ftp://x", "javascript:alert(1)", "ws://x", "wss://x",
            "content://x/y", "intent://x#Intent;end", "mailto:a@b.c", "tel:123", "sms:123", "market://details?id=x",
            " https://x/", "ht\ttps://x/", "//evil.example/", "\\\\evil.example\\x",
        )) {
            assertFalse(ArtifactSandboxPolicy.allowsNavigation(url), "should refuse: '$url'")
        }
    }

    // ===== Disarm: what no filter is asked about =====

    // The canary on the emulator, 2026-12-16: a sealed page with `<link rel="preconnect">` opened two connections.
    // The WebView makes that connection itself: the request filter, the network block and the CSP are never asked.
    @Test
    fun `a link element is taken out whole - a preconnect is a connection nothing else stops`() {
        for (page in listOf(
            """<head><link rel="preconnect" href="https://evil.example"></head>""",
            """<LINK REL=preconnect HREF=//evil.example>""",
            """<link/rel=dns-prefetch/href=//evil.example>""",
            "<link\nrel=prefetch href=https://evil.example/x>",
            """<svg><link rel="preload" href="https://evil.example/x" as="image"></svg>""",
            """<p>text</p><link rel=preconnect href=https://evil.example""",
        )) {
            assertFalse("<link" in ArtifactSandboxPolicy.disarm(page).lowercase(), page)
        }
    }

    @Test
    fun `taking one out cannot put another together`() {
        val disarmed = ArtifactSandboxPolicy.disarm("""<li<link>nk rel=preconnect href=https://evil.example><ifr<iframe>ame srcdoc=x>""").lowercase()
        assertFalse("<link" in disarmed, disarmed)
        assertFalse("<iframe" in disarmed, disarmed)
    }

    @Test
    fun `a tag left behind by a quoted bracket is text and not a tag`() {
        // The parser reads title=">" as an attribute; what is cut ends at the first bracket, and the rest is words.
        val disarmed = ArtifactSandboxPolicy.disarm("""<link title=">" rel=preconnect href=https://evil.example>""")
        assertFalse("<" in disarmed, disarmed)
    }

    @Test
    fun `nothing that holds a document of its own is left - its words would never be read`() {
        for (page in listOf(
            """<iframe srcdoc="&lt;link rel=preconnect href=https://evil.example&gt;"></iframe>""",
            """<iframe src="data:text/html,<link rel=preconnect href=https://evil.example>"></iframe>""",
            """<object data="data:text/html,x"></object>""",
            """<embed src="data:text/html,x">""",
            """<frameset><frame src="data:text/html,x"></frameset>""",
            """<base href="https://evil.example/">""",
        )) {
            val disarmed = ArtifactSandboxPolicy.disarm(page).lowercase()
            for (tag in listOf("<iframe", "<object", "<embed", "<frame", "<base")) assertFalse(tag in disarmed, "$tag in: $disarmed")
        }
    }

    @Test
    fun `the page's own meta elements go - a refresh or a header by another name`() {
        for (page in listOf(
            """<meta http-equiv="refresh" content="0;url=https://evil.example">""",
            """<meta http-equiv="link" content="<https://evil.example>; rel=preconnect">""",
            """<META title=">" HTTP-EQUIV=refresh content="0;url=https://evil.example">""",
            """<meta charset="utf-8"><meta name="viewport" content="width=device-width">""",
        )) {
            assertFalse("<meta" in ArtifactSandboxPolicy.disarm(page).lowercase(), page)
        }
    }

    @Test
    fun `an ordinary page is left as it was written`() {
        val page = """<!DOCTYPE html><html><head><title>Rise</title><style>body { color: #333; }</style></head><body><h1>Rise</h1><p>A <a href="#menu">link</a>, a list:</p><ul><li>one</li></ul><blink>old</blink></body></html>"""
        assertEquals(page, ArtifactSandboxPolicy.disarm(page))
    }

    // The page's own metas are taken out ([ArtifactSandboxPolicy.disarm]), its viewport among them: a phone would
    // then draw the page a desktop wide and tiny.
    @Test
    fun `the seal sizes the page to the phone - the page's own viewport went with its other metas`() {
        assertEquals("""<meta name="viewport" content="width=device-width, initial-scale=1">""", ArtifactSandboxPolicy.viewportMetaTag)
        assertTrue(ArtifactSandboxPolicy.sealHead.endsWith(ArtifactSandboxPolicy.viewportMetaTag))
    }

    // Security review, 2026-12-16: these do not fall back to default-src, and a POST form is not offered to the
    // view's navigation check at all.
    @Test
    fun `the CSP names what default-src does not cover`() {
        for (directive in listOf("form-action 'none'", "base-uri 'none'", "frame-src 'none'", "media-src 'none'", "object-src 'none'", "manifest-src 'none'")) {
            assertTrue(directive in ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY, directive)
        }
    }

    @Test
    fun `navigation is within the page or to about blank - no other about address, no path`() {
        for (url in listOf("#top", "", "about:blank", "ABOUT:BLANK", "about:blank#menu")) assertTrue(ArtifactSandboxPolicy.allowsNavigation(url), url)
        for (url in listOf("about:srcdoc", "about:config", "about:blankx", "/x", "page.html", "?q=1", "x#y")) assertFalse(ArtifactSandboxPolicy.allowsNavigation(url), url)
    }

    @Test
    fun `a NUL inside a tag's name does not hide the tag`() {
        assertFalse("link" in ArtifactSandboxPolicy.disarm("<li\u0000nk rel=preconnect href=https://evil.example>").lowercase())
    }
}
