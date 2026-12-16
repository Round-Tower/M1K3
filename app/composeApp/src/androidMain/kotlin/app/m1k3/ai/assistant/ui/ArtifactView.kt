// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: the earlier ArtifactView.kt here (JavaScript on, a `MaAndroid`
// bridge, a CDN idea, no CSP, only top-level navigation blocked; unsigned) is replaced whole, not edited.
// Context: a page the model wrote, perhaps steered by injected text, could send data out with an image address or a
// fetch. It now opens SEALED: no script, no bridge, no network load, every request past ArtifactSandboxPolicy, the
// seal first in the document. Mac twin: macos/M1K3App/ArtifactView.swift (makeSealedWebView).
// Confidence: 0.8 (the rules are pinned by ArtifactSandboxPolicyTest and the source scan; that this WebView obeys
// them is ArtifactSealCanaryTest, instrumented and not run in the worktree that wrote it).
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — the host releases the view (onRelease) and `key(page)` makes a
// new page a new view; safe browsing off for a sealed page; the client's decisions are public to the module for tests.
package app.m1k3.ai.assistant.ui

import android.content.Context
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyMono
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.domain.chat.artifact.ArtifactFormatter
import app.m1k3.ai.domain.chat.artifact.ArtifactSandboxPolicy
import java.io.ByteArrayInputStream

/**
 * Shows a model-written page, sealed. The page is UNTRUSTED: JavaScript is off, there is no bridge into it, the view
 * blocks network loads, every request it still makes is answered by [ArtifactSandboxPolicy] (only `about:` and
 * `data:` pass, everything else gets an empty answer and never reaches the network), a tapped link goes nowhere but
 * within the page, and a CSP leads the document ([ArtifactFormatter.formatHTML]).
 *
 * Fails closed: if the page cannot be formatted, its source is shown as text, never as a page.
 *
 * @param source the HTML the model wrote (not yet formatted)
 */
@Composable
fun ArtifactView(
    source: String,
    modifier: Modifier = Modifier,
) {
    val page = remember(source) { runCatching { ArtifactFormatter.formatHTML(source) }.getOrNull() }
    if (page == null) {
        SourceAsText(source, modifier)
        return
    }

    // The host releases the view when it leaves the composition (after it is detached), and a new page is a new view:
    // `key` rebuilds it, where a view built once would keep showing the old page.
    key(page) {
        AndroidView(
            factory = { context -> createSealedWebView(context, page) },
            onRelease = { it.destroy() },
            modifier = modifier,
        )
    }
}

/** What a page that could not be sealed shows: its source, as words. */
@Composable
private fun SourceAsText(
    source: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MaSpacing.md)) {
        SelectionContainer {
            Text(
                text = source,
                style = MaTypography.bodySmall.copy(fontFamily = MaFontFamilyMono),
                color = MaColors.textPrimary(),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }
    }
}

/**
 * The sealed view, with [page] (already through [ArtifactFormatter.formatHTML]) loaded. Not private: the instrumented
 * canary (ArtifactSealCanaryTest) builds the real thing. Call on the main thread.
 */
fun createSealedWebView(
    context: Context,
    page: String,
): WebView =
    WebView(context).apply {
        settings.apply {
            javaScriptEnabled = false
            blockNetworkLoads = true
            blockNetworkImage = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Play Services would look the page up with Google on its own; a sealed page makes no lookup.
            safeBrowsingEnabled = false
        }
        // No link preview or context menu: a long press on a link would offer to open or copy an address the page chose.
        isLongClickable = false
        setOnLongClickListener { true }
        isHapticFeedbackEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

        webViewClient = SealedWebViewClient
        loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
    }

/** Every sub-resource goes past the policy, every navigation too. Stateless, so one instance serves every view. */
internal object SealedWebViewClient : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse? = answerFor(request?.url?.toString().orEmpty())

    /** null lets a request through (only `about:` and `data:`); anything else gets an empty answer and never reaches the network. */
    fun answerFor(url: String): WebResourceResponse? = if (ArtifactSandboxPolicy.allowsRequest(url)) null else emptyResponse()

    /** true = the view does NOT follow it. */
    fun refusesNavigation(url: String): Boolean = !ArtifactSandboxPolicy.allowsNavigation(url)

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean = refusesNavigation(request?.url?.toString().orEmpty())

    /** A dead renderer must not take the app with it; the sheet just shows nothing. */
    override fun onRenderProcessGone(
        view: WebView?,
        detail: android.webkit.RenderProcessGoneDetail?,
    ): Boolean = true

    /** An answer with nothing in it, handed back in place of a request the policy refused, so it never reaches the network. */
    private fun emptyResponse() =
        WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
}
