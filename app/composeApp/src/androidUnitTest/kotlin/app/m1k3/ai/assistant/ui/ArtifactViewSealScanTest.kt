// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the idiom is the Mac's
// ArtifactViewSealScanTests.swift).
// Context: ArtifactView.kt is WebView code with no pure seam, so the seal is pinned by what its source says. The rule
// decisions are pinned in ArtifactSandboxPolicyTest; this pins that the view USES them, and that the settings that
// would un-seal it (JavaScript, a bridge, network loads) are not there. Coarse tripwires on spelling; the behaviour
// itself is ArtifactSealCanaryTest (instrumented, device-only). Confidence: 0.7.
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — the scans pin the exact forms, not just that a word appears
// somewhere, and the view's lifecycle and Play Services' own lookup (safe browsing off). The client's decisions are
// tested directly in SealedWebViewClientTest.
package app.m1k3.ai.assistant.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArtifactViewSealScanTest {
    /** The view's source with its comment lines removed, so a word in a doc comment cannot satisfy or trip a scan. */
    private val source: String by lazy {
        val relative = "src/androidMain/kotlin/app/m1k3/ai/assistant/ui/ArtifactView.kt"
        val file = listOf(File(relative), File("composeApp/$relative")).firstOrNull { it.isFile }
            ?: error("ArtifactView.kt moved: cwd=${File(".").absolutePath}")
        val text = file.readLines()
            .filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") || it.trim().startsWith("/*") }
            .joinToString("\n")
        assertTrue(text.isNotBlank(), "scan read an empty file")
        text
    }

    @Test
    fun `scripts stay off and there is no bridge into the page`() {
        assertTrue("javaScriptEnabled = false" in source)
        assertFalse("javaScriptEnabled = true" in source)
        assertFalse("setJavaScriptEnabled" in source)
        assertFalse("SetJavaScriptEnabled" in source)
        assertFalse("addJavascriptInterface" in source)
        assertFalse("JavascriptInterface" in source)
        assertFalse("MaAndroid" in source)
        assertFalse("evaluateJavascript" in source)
    }

    @Test
    fun `network loads are blocked by the view and every request goes past the policy`() {
        assertTrue("blockNetworkLoads = true" in source)
        assertFalse("blockNetworkLoads = false" in source)
        assertTrue("shouldInterceptRequest" in source)
        assertTrue("ArtifactSandboxPolicy.allowsRequest(" in source)
    }

    @Test
    fun `navigation is judged by the tested policy`() {
        assertTrue("shouldOverrideUrlLoading" in source)
        assertTrue("ArtifactSandboxPolicy.allowsNavigation(" in source)
    }

    @Test
    fun `files, content, storage, cache and location are off`() {
        for (line in listOf(
            "allowFileAccess = false", "allowContentAccess = false", "domStorageEnabled = false",
            "cacheMode = WebSettings.LOAD_NO_CACHE", "setGeolocationEnabled(false)",
        )) assertTrue(line in source, "missing: $line")
        assertFalse("allowFileAccess = true" in source)
        assertFalse("domStorageEnabled = true" in source)
    }

    @Test
    fun `the page is loaded as a string with no base address, never as a URL`() {
        assertTrue("loadDataWithBaseURL(null" in source)
        assertEquals(1, source.split("loadDataWithBaseURL(").size - 1, "exactly one load")
        assertFalse("loadUrl(" in source, "the preview loads a string, never a URL")
    }

    @Test
    fun `only the formatted page is ever loaded, and a formatting failure shows text not a page`() {
        val format = source.indexOf("ArtifactFormatter.formatHTML(")
        val load = source.indexOf("loadDataWithBaseURL(")
        assertTrue(format in 0 until load, "format must come before the load")
        assertTrue("loadDataWithBaseURL(null, page" in source, "the load takes the formatted page")
        assertFalse("loadDataWithBaseURL(null, source" in source)
        assertTrue("runCatching" in source || "catch" in source, "a formatting failure is caught")
        assertTrue("SourceAsText" in source, "and shows the source as text")
    }

    // ===== Review round 2: the exact forms, the formatted page, the lifecycle =====

    @Test
    fun `the client answers through the policy in the exact forms that matter`() {
        assertTrue("= !ArtifactSandboxPolicy.allowsNavigation(" in source, "navigation: true must mean refused")
        assertTrue("if (ArtifactSandboxPolicy.allowsRequest(url)) null else" in source, "a refused request gets an empty answer")
        assertFalse("allowsRequest(url)) emptyResponse() else null" in source)
    }

    @Test
    fun `the view is built from the formatted page, never from the raw source`() {
        assertTrue("val page = remember(source, mode) { runCatching { ArtifactFormatter.formatHTML(source, mode) }.getOrNull() }" in source)
        assertTrue("createSealedWebView(context, page, felt)" in source)
        assertFalse("createSealedWebView(context, source" in source)
        assertFalse("loadDataWithBaseURL(null, source" in source)
    }

    // Accessibility pass, 2026-12-16: the page is the reader's, set in their face and at their size.
    @Test
    fun `the page is set in the person's reading mode and at the phone's font size`() {
        assertTrue("val mode = LocalReadingMode.current" in source)
        assertTrue("textZoom = ArtifactHouseStyle.textZoom(context.resources.configuration.fontScale)" in source)
    }

    @Test
    fun `a key press counts as a touch for the page's sounds - and neither it nor a touch is taken from the page`() {
        assertTrue("setOnKeyListener" in source)
        assertEquals(2, Regex("""signals\.touched\(\)\n\s+false\n""").findAll(source).count(), "both listeners pass the event on")
    }

    @Test
    fun `a sound still waiting when the view goes is dropped`() {
        assertTrue("override fun onViewDetachedFromWindow(v: View) = signals.quiet()" in source)
        assertTrue("main.removeCallbacksAndMessages(null)" in source)
    }

    @Test
    fun `a view is released by the host that built it, and a new page gets a new view`() {
        assertTrue("onRelease = { it.destroy() }" in source)
        assertTrue("key(page)" in source)
        assertFalse("DisposableEffect" in source, "no separate effect that can destroy a view still attached")
    }

    @Test
    fun `play services makes no lookup of its own for a sealed page`() {
        assertTrue("safeBrowsingEnabled = false" in source)
        assertFalse("safeBrowsingEnabled = true" in source)
    }

    // Kev, 2026-12-16: pages "should feel alive". A tap in a page is felt through a signal the page's sheet raises
    // (PageFeel), heard on the way past and answered like any other refused request: nothing new gets through.
    @Test
    fun `hearing a page's signal lets nothing more through - every answer is still the policy's`() {
        assertTrue("signals.heard(url)" in source)
        assertTrue("return SealedWebViewClient.answerFor(url)" in source, "a signal is answered by the same policy as anything else")
        assertTrue("webViewClient = FeltSealedClient(signals)" in source)
        // The page's touches are watched, never taken, and no script or bridge was added to carry a signal.
        assertTrue(Regex("""setOnTouchListener \{ _, event ->\n[^\n]*signals\.touched\(\)\n\s+false\n\s+\}""").containsMatchIn(source.replace("\r", "")), "the touch listener must not take the touch")
        assertFalse("addJavascriptInterface" in source)
        assertFalse("javaScriptEnabled = true" in source)
    }
}
