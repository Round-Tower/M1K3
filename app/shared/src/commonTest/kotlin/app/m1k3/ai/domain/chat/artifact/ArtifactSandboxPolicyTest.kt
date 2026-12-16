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
    // ===== The CSP, exactly the Mac's =====

    @Test
    fun `the CSP is the Mac one word for word`() {
        assertEquals(
            "default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; connect-src 'none'",
            ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY,
        )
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
            ArtifactSandboxPolicy.cspMetaTag + "\n" + ArtifactSandboxPolicy.dnsPrefetchOffMetaTag,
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
}
