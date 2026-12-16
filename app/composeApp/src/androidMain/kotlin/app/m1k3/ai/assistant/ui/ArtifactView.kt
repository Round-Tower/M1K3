// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: the earlier ArtifactView.kt here (JavaScript on, a `MaAndroid`
// bridge, a CDN idea, no CSP, only top-level navigation blocked; unsigned) is replaced whole, not edited.
// Context: a page the model wrote, perhaps steered by injected text, could send data out with an image address or a
// fetch. It now opens SEALED: no script, no bridge, no network load, every request past ArtifactSandboxPolicy, the
// seal first in the document. Mac twin: macos/M1K3App/ArtifactView.swift (makeSealedWebView).
// Confidence: 0.8 (the rules are pinned by ArtifactSandboxPolicyTest and the source scan; that this WebView obeys
// them is ArtifactSealCanaryTest, instrumented and not run in the worktree that wrote it).
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — the host releases the view (onRelease) and `key(page)` makes a
// new page a new view; safe browsing off for a sealed page; the client's decisions are public to the module for tests.
// Review: Kev + claude-fable-5.2, 2026-12-16 — a tap in a page is felt and heard (Kev: "they should feel alive").
// The page's sheet raises a signal at an address only this view answers (PageFeel); FeltSealedClient hears it on the
// way to the same policy answer as before. No script, no bridge, nothing more let through.
// Review: Kev + claude-fable-5.2, 2026-12-16 (accessibility pass; Kev: "some of the pixel fonts there are too heavy and
// unreadable") — the page is set in the person's reading mode, its text follows the phone's font size, a key press
// counts as a touch for the page's sounds, and a sound still waiting when the view goes is dropped. Not done: a
// TalkBack double tap raises no touch here, so a person using it reads the mark but does not hear it.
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
import app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback
import app.m1k3.ai.assistant.design.tokens.LocalReadingMode
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyMono
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.domain.chat.artifact.ArtifactFormatter
import app.m1k3.ai.domain.chat.artifact.ArtifactHouseStyle
import app.m1k3.ai.domain.chat.artifact.ArtifactSandboxPolicy
import app.m1k3.ai.domain.chat.artifact.PageFeel
import app.m1k3.ai.domain.sound.Touch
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
    // Set for the person who is reading: their reading mode is the page's face, as it is the chat's.
    val mode = LocalReadingMode.current
    val page = remember(source, mode) { runCatching { ArtifactFormatter.formatHTML(source, mode) }.getOrNull() }
    if (page == null) {
        SourceAsText(source, modifier)
        return
    }

    // The host releases the view when it leaves the composition (after it is detached), and a new page is a new view:
    // `key` rebuilds it, where a view built once would keep showing the old page.
    // A tap in the page is felt and heard through the app's own player (PageFeel): the page itself calls nothing.
    val felt = LocalTouchFeedback.current
    key(page) {
        AndroidView(
            factory = { context -> createSealedWebView(context, page, felt) },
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
    /** Plays a touch made inside the page (an answer ticked, a card turned); nothing by default. */
    felt: (Touch) -> Unit = {},
): WebView {
    val signals = PageSignals(felt)
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = false
            blockNetworkLoads = true
            // Not blockNetworkImage: with it on, the engine does not even ask for a picture that is not data:, and
            // the page's own signals (PageFeel) are such asks. A real picture is still refused three times over: by
            // the CSP (img-src), by the answer below, and by blockNetworkLoads. The canary's image channels say so.
            blockNetworkImage = false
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
            // The page's words follow the phone's font size, as the chat's do.
            textZoom = ArtifactHouseStyle.textZoom(context.resources.configuration.fontScale)
        }
        // No link preview or context menu: a long press on a link would offer to open or copy an address the page chose.
        isLongClickable = false
        setOnLongClickListener { true }
        isHapticFeedbackEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

        // When the page was last touched: a signal counts only just after (PageFeel.Gate). The touch is not taken.
        setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN || event.actionMasked == android.view.MotionEvent.ACTION_UP) signals.touched()
            false
        }
        // An answer picked from a keyboard or a switch is a touch too. The key is not taken.
        setOnKeyListener { _, _, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN) signals.touched()
            false
        }
        // A sound gathered but not yet played is dropped when the view leaves the screen (the sheet was closed).
        addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) = signals.quiet()
            },
        )
        webViewClient = FeltSealedClient(signals)
        loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
    }
}

/**
 * The page's signals ([PageFeel]), turned into touches the app plays. A request for one of the sheet's signal
 * addresses arrives on the WebView's own thread; it is counted on the main thread, only just after a touch on the
 * page, and the signals one tap raises are gathered for a moment and played as one.
 */
internal class PageSignals(
    private val felt: (Touch) -> Unit,
    private val now: () -> Long = android.os.SystemClock::uptimeMillis,
) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val gate = PageFeel.Gate()
    private val gathered = mutableListOf<Touch>()

    /** Main thread: the page was touched. */
    fun touched() = gate.touched(now())

    /** Main thread: the view has gone. Nothing still waiting is played. */
    fun quiet() {
        main.removeCallbacksAndMessages(null)
        gathered.clear()
    }

    /** Any thread: the page asked for [url]. Returns whether it was one of the sheet's signals. */
    fun heard(url: String): Boolean {
        val touch = PageFeel.signal(url) ?: return false
        main.post {
            if (!gate.allows(now())) {
                android.util.Log.i("M1K3Page", "unfelt ${touch.name}: no touch just before it")
                return@post
            }
            gathered += touch
            if (gathered.size == 1) {
                main.postDelayed({
                    PageFeel.strongest(gathered)?.let { touch ->
                        // Which of the six it was, and nothing of the page: for reading a log beside what was felt.
                        android.util.Log.i("M1K3Page", "felt ${touch.name}")
                        felt(touch)
                    }
                    gathered.clear()
                }, PageFeel.GATHER_MS)
            }
        }
        return true
    }
}

/** The sealed client for one view: every decision is [SealedWebViewClient]'s; this only listens for the page's signals on the way. */
internal class FeltSealedClient(
    private val signals: PageSignals,
) : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse? {
        val url = request?.url?.toString().orEmpty()
        signals.heard(url)
        // A signal is answered empty like anything else the policy refuses: it never reaches a network.
        return SealedWebViewClient.answerFor(url)
    }

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean = SealedWebViewClient.refusesNavigation(request?.url?.toString().orEmpty())

    override fun onRenderProcessGone(
        view: WebView?,
        detail: android.webkit.RenderProcessGoneDetail?,
    ): Boolean = true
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
