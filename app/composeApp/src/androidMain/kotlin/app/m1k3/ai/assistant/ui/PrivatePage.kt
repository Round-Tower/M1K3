package app.m1k3.ai.assistant.ui

import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.m1k3.ai.assistant.web.HostLookup
import app.m1k3.ai.assistant.web.PrivatePageGuard
import app.m1k3.ai.domain.tools.web.WebAddressPolicy
import app.m1k3.ai.domain.tools.web.WebGrounding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

/**
 * A web page, opened because a person tapped a source under an answer, in a
 * view that keeps nothing: no cookies, no site storage, no cache, no history,
 * no saved forms, and all of it cleared again when the page closes. The page
 * cannot reach files, the camera, the microphone or the location, cannot open
 * other apps, and cannot load anything from this device or this network
 * ([PrivatePageGuard]). The Mac app's rule for its private web view.
 *
 * Scripts run (most pages are blank without them); nothing in the app is
 * exposed to them. Google's Safe Browsing check is WebView's default and is
 * left on.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. Kev asked for
 * "Browser integraion for testing"; reading that as this viewer is mine. Seen
 * on an emulator, not yet on a phone. Not covered: a web socket (WebView does
 * not offer it to the request callback), and a name that changes what it
 * resolves to between our lookup and the page's. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later), after two independent reads (security, code review) —
 * a page that keeps sending the viewer on is stopped after twenty hops (each
 * hop is loaded afresh, which restarts WebView's own count). Also not covered,
 * and now said: a preconnect or DNS prefetch, and where an image or script
 * request is redirected to. Turning cookies off is app-wide, not per view.
 */
@Composable
fun PrivatePage(
    url: String,
    onClose: () -> Unit,
) {
    var decision by remember(url) { mutableStateOf<WebAddressPolicy.Decision?>(null) }
    LaunchedEffect(url) { decision = WebAddressPolicy.decide(url, WebAddressPolicy.Asked.USER_TAP, HostLookup::addresses) }
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableStateOf(0) }
    var showing by remember(url) { mutableStateOf(url) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler {
            val view = webView
            if (view != null && view.canGoBack()) view.goBack() else onClose()
        }
        Surface(modifier = Modifier.fillMaxSize().testTag("private_page"), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = feel(onClick = onClose)) { Icon(Icons.Outlined.Close, contentDescription = "Close page") }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = WebGrounding.host(showing).ifEmpty { "Web page" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Private page. Nothing is kept.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (decision is WebAddressPolicy.Decision.Open) {
                        IconButton(
                            onClick = feel {
                                // The person's own browser, by their tap: it keeps what it keeps.
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(showing)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            },
                        ) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in your browser") }
                    }
                }
                if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                when (val now = decision) {
                    null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    is WebAddressPolicy.Decision.Refused ->
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(now.reason.line, style = MaterialTheme.typography.bodyLarge)
                        }
                    is WebAddressPolicy.Decision.Open -> {
                        val scope = rememberCoroutineScope()
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                privateWebView(
                                    WebView(ctx),
                                    scope = scope,
                                    onProgress = { progress = it },
                                    onShowing = { showing = it },
                                ).also {
                                    webView = it
                                    it.loadUrl(now.url)
                                }
                            },
                            onRelease = { view ->
                                webView = null
                                forget(view)
                            },
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun privateWebView(
    view: WebView,
    scope: CoroutineScope,
    onProgress: (Int) -> Unit,
    onShowing: (String) -> Unit,
): WebView {
    val guard = PrivatePageGuard()
    val cookies = CookieManager.getInstance()
    cookies.setAcceptCookie(false)
    cookies.setAcceptThirdPartyCookies(view, false)
    view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = false
        @Suppress("DEPRECATION")
        databaseEnabled = false
        cacheMode = WebSettings.LOAD_NO_CACHE
        @Suppress("DEPRECATION")
        saveFormData = false
        allowFileAccess = false
        allowContentAccess = false
        setGeolocationEnabled(false)
        mediaPlaybackRequiresUserGesture = true
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    }
    view.isSaveEnabled = false
    // A download would write a file the page chose: none are taken.
    view.setDownloadListener { _, _, _, _, _ -> }
    view.webViewClient =
        object : WebViewClient() {
            /**
             * Link taps and redirects in the page itself. Each is stopped, checked
             * (which may need a name lookup, and this is the main thread), and
             * loaded afresh only if it passes. A form post is lost that way; this
             * is a viewer for reading a source, not for signing in.
             */
            override fun shouldOverrideUrlLoading(
                web: WebView,
                request: WebResourceRequest,
            ): Boolean {
                if (!request.isForMainFrame) return false
                val target = request.url.toString()
                scope.launch { if (guard.mayFollow() && guard.allows(target)) web.loadUrl(target) }
                return true
            }

            /** Everything the page asks for. Runs off the main thread, so the check may wait on a lookup. */
            override fun shouldInterceptRequest(
                web: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = if (guard.allowsSubresource(request.url.toString())) null else refused()

            override fun onPageStarted(
                web: WebView,
                url: String,
                favicon: android.graphics.Bitmap?,
            ) = onShowing(url)

            override fun onPageFinished(
                web: WebView,
                url: String,
            ) = guard.pageSettled()
        }
    view.webChromeClient =
        object : WebChromeClient() {
            override fun onProgressChanged(
                web: WebView,
                newProgress: Int,
            ) = onProgress(newProgress)

            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback,
            ) = callback.invoke(origin, false, false)
        }
    return view
}

private fun refused(): WebResourceResponse = WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))

/** Closing the page: stop it, and clear everything a page could have left. */
private fun forget(view: WebView) {
    view.stopLoading()
    view.loadUrl("about:blank")
    view.clearHistory()
    view.clearCache(true)
    view.clearFormData()
    WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies(null)
    view.destroy()
}
