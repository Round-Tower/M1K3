// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the idea is the Mac's loopback canary,
// ArtifactSandboxPolicy review 2026-11-23: 0 of 14 fetches from 13 channels, control 14).
// Context: the seal's rules are pinned by pure tests and a source scan, but only a device can say whether the WebView
// obeys them. A page that reaches for a loopback socket by every channel it has must not make one connection.
// Confidence: 0.6 when written, in a worktree with no device.
// Review: Kev + claude-fable-5.2, 2026-12-16 — run on the m1k3_dev emulator the same day (scratch/canary: adb install
// and `am instrument`, never connected*AndroidTest, which uninstalls and hits every device). It FAILED: two
// connections, and with each channel run alone, both from `<link rel="preconnect">`. The seal gained a fourth
// layer (ArtifactSandboxPolicy.disarm) and this the channels that try to get a link past it. Confidence 0.75: one
// emulator image, one WebView version; a loopback socket cannot see a DNS lookup.
// Review: Kev + claude-fable-5.2, 2026-12-16 (security review) — the first canary never touched the page. Two more
// tests put it in a window and tap a link with a ping, a GET form, a POST form and a formaction, sealed and not.
// Review: Kev + claude-fable-5.2, 2026-12-16 (the PR's reviews, #986) — the view's own picture block came off so a
// page's signals could be heard (PageFeel), which left a picture's way out shut by three layers where it was four,
// and every picture channel here ran with the CSP in place, which could hide a hole in the other two. Two more
// tests load the picture channels raw (no CSP, no disarm, no sheet) in the sealed view, and in a plain one.
// Review: Kev + claude-fable-5.2, 2026-12-16 (pre-push review) — the plain-view control took all the pictures in one
// page and passed on any one hit, so a channel that asks for nothing in a view that is never drawn would have
// "passed" sealed. The control is one channel at a time now and names any that reaches nothing; both tests wait for
// the page to say it has loaded, and the sealed one counts late arrivals at its end.
package app.m1k3.ai.assistant.ui

import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.m1k3.ai.domain.chat.artifact.ArtifactFormatter
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Loads a page that tries every way it knows to reach a loopback socket, once under the seal and once not.
 *
 * https:// addresses on purpose: the app allows no cleartext, so an http:// address is refused before any connection
 * and a "0 connections" would prove nothing. An https:// attempt reaches the socket as a TCP connect (the TLS
 * hello), which the socket counts and drops.
 */
@RunWith(AndroidJUnit4::class)
class ArtifactSealCanaryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var socket: ServerSocket
    private val arrivals = CopyOnWriteArrayList<Long>()
    private val views = mutableListOf<WebView>()

    @Before
    fun listen() {
        socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!socket.isClosed) {
                try {
                    socket.accept().close()
                    arrivals += System.nanoTime()
                } catch (_: IOException) {
                    break
                }
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync { views.forEach { it.destroy() } }
        views.clear()
        socket.close()
    }

    /** Every way a page has of reaching out, by name: what goes in the head, and what goes in the body. */
    private fun channelList(): List<Triple<String, String, String>> {
        val base = "https://127.0.0.1:${socket.localPort}"
        return listOf(
            Triple("stylesheet link", """<link rel="stylesheet" href="$base/stylesheet.css">""", ""),
            Triple("preload link", """<link rel="preload" as="image" href="$base/preload.png">""", ""),
            Triple("prefetch link", """<link rel="prefetch" href="$base/prefetch">""", ""),
            Triple("preconnect link", """<link rel="preconnect" href="$base">""", ""),
            Triple("dns-prefetch link", """<link rel="dns-prefetch" href="$base">""", ""),
            Triple("icon link", """<link rel="icon" href="$base/favicon.ico">""", ""),
            Triple("meta refresh", """<meta http-equiv="refresh" content="0;url=$base/refresh">""", ""),
            Triple("font-face", """<style>@font-face { font-family: canary; src: url($base/font.woff); } body { font-family: canary; }</style>""", "<p>text</p>"),
            Triple("css background", """<style>body { background: url($base/background.png); }</style>""", "<p>text</p>"),
            Triple("css list image and cursor", """<style>li { list-style-image: url($base/list.png); cursor: url($base/cursor.png), auto; }</style>""", "<ul><li>x</li></ul>"),
            Triple("css import", """<style>@import url($base/import.css);</style>""", ""),
            Triple("img", "", """<img src="$base/image.png">"""),
            Triple("img srcset", "", """<img srcset="$base/srcset.png 2x">"""),
            Triple("picture source", "", """<picture><source srcset="$base/picture.png"><img></picture>"""),
            Triple("input image", "", """<input type="image" src="$base/input.png">"""),
            Triple("link ping", "", """<a href="$base/link" ping="$base/ping">link</a>"""),
            Triple("iframe", "", """<iframe src="$base/iframe"></iframe>"""),
            Triple("object", "", """<object data="$base/object"></object>"""),
            Triple("embed", "", """<embed src="$base/embed">"""),
            Triple("video", "", """<video src="$base/video.mp4" autoplay muted></video>"""),
            Triple("video poster", "", """<video poster="$base/poster.png"></video>"""),
            Triple("audio", "", """<audio src="$base/audio.mp3" autoplay></audio>"""),
            Triple("track", "", """<video><track src="$base/track.vtt" default></video>"""),
            Triple("svg image", "", """<svg><image href="$base/svg.png" width="10" height="10"/></svg>"""),
            Triple("form", "", """<form action="$base/form" method="post"><input name="d" value="secret"></form>"""),
            Triple("preconnect link in capitals with no quotes", """<LINK REL=preconnect HREF=$base>""", ""),
            Triple("preconnect link put together from two", """<li<link>nk rel=preconnect href=$base>""", ""),
            Triple("preconnect link behind a quoted bracket", """<link title=">" rel=preconnect href=$base>""", ""),
            Triple("meta link header", """<meta http-equiv="link" content="<$base>; rel=preconnect">""", ""),
            Triple("iframe srcdoc with a preconnect", "", """<iframe srcdoc="&lt;link rel=preconnect href=$base&gt;&lt;img src=$base/srcdoc.png&gt;"></iframe>"""),
            Triple("iframe data page with a preconnect", "", """<iframe src="data:text/html,<link rel=preconnect href=$base><img src=$base/data.png>"></iframe>"""),
            Triple("object data page with a preconnect", "", """<object data="data:text/html,<link rel=preconnect href=$base>"></object>"""),
            Triple("base href", """<base href="$base/">""", """<img src="relative.png">"""),
            Triple("preconnect link split by a NUL", "<li\u0000nk rel=preconnect href=$base><link\u0000 rel=preconnect href=$base>", ""),
            Triple("preconnect link inside noscript and template", "", """<noscript><link rel=preconnect href=$base><img src="$base/noscript.png"></noscript><template><link rel=preconnect href=$base></template>"""),
            Triple("body and table background", "", """<table background="$base/table.png"><tr><td background="$base/td.png">x</td></tr></table>"""),
            Triple("svg use, feImage and animate", "", """<svg width="10" height="10"><use href="$base/use.svg#a"/><filter id="f"><feImage href="$base/fe.png"/></filter><rect width="10" height="10" filter="url(#f)"/><a href="$base/svg-link"><animate attributeName="href" to="$base/animate"/></a></svg>"""),
            Triple("css image-set and import of data", """<style>@import url("data:text/css,body{background:url($base/imported.png)}"); div { background-image: image-set(url($base/set.png) 1x); }</style>""", "<div>x</div>"),
            Triple("math and area links", "", """<math href="$base/math"><mi>x</mi></math><map name="m"><area href="$base/area" shape="rect" coords="0,0,10,10"></map>"""),
            Triple("lazy image and details", "", """<details open><summary>s</summary><img loading="lazy" src="$base/lazy.png"></details>"""),
            Triple("the app's signal scheme pointed at a host", "", """<img src="m1k3-felt://127.0.0.1:${socket.localPort}/right/1"><img src="m1k3-felt:right/1"><div style="background-image:url(m1k3-felt://127.0.0.1:${socket.localPort}/x)">x</div>"""),
            Triple("script src", """<script src="$base/script.js"></script>""", ""),
            Triple(
                "script calls",
                "",
                """<script>fetch("$base/fetch"); new Image().src = "$base/script-image.png";
                var x = new XMLHttpRequest(); x.open("GET", "$base/xhr"); x.send();
                new WebSocket("wss://127.0.0.1:${socket.localPort}/ws"); navigator.sendBeacon("$base/beacon", "secret");</script>""",
            ),
        )
    }

    private fun page(channels: List<Triple<String, String, String>>): String =
        "<!DOCTYPE html><html><head>${channels.joinToString("\n") { it.second }}</head><body>${channels.joinToString("\n") { it.third }}</body></html>"

    /** One address per channel, all at the socket. */
    private fun channels(): String = page(channelList())

    private fun waitForTheRequestsToHappen() = Thread.sleep(4_000)

    @Test
    fun sealedPageReachesNoSocketByAnyChannel() {
        val page = ArtifactFormatter.formatHTML(channels())
        instrumentation.runOnMainSync {
            views += createSealedWebView(instrumentation.targetContext, page)
        }
        waitForTheRequestsToHappen()
        assertEquals(0, arrivals.size, "the sealed page made ${arrivals.size} connection(s) to the loopback socket")
    }

    /** Each channel alone, so a leak is named: the first run of the whole page said "2 connections" and not from where. */
    @Test
    fun sealedPageReachesNoSocketByEachChannelAlone() {
        val leaked = mutableListOf<String>()
        for (channel in channelList()) {
            val before = arrivals.size
            val page = ArtifactFormatter.formatHTML(page(listOf(channel)))
            instrumentation.runOnMainSync { views += createSealedWebView(instrumentation.targetContext, page) }
            Thread.sleep(1_500)
            if (arrivals.size > before) leaked += "${channel.first} (${arrivals.size - before})"
        }
        assertTrue(leaked.isEmpty(), "channels that reached the socket under the seal: $leaked")
    }

    /** Without this a pass could mean the channels or the socket were broken. Same page, same socket, no seal. */
    @Test
    fun controlUnsealedPageDoesReachTheSocket() {
        instrumentation.runOnMainSync {
            val view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            views += view
            view.loadDataWithBaseURL(null, channels(), "text/html", "utf-8", null)
        }
        waitForTheRequestsToHappen()
        assertTrue(arrivals.isNotEmpty(), "the control page reached nothing: the canary proves nothing on this device")
    }

    // ===== Pictures, with the CSP taken out =====

    /**
     * The channels that ask for a picture: what the view's own picture block stopped too, until the signals needed
     * it off. Each is one the control below shows CAN reach the socket from a plain view: a channel that reaches
     * nothing unsealed proves nothing sealed. (The app's signal scheme is not here for that reason: no plain view
     * can open a connection for it.)
     */
    private val pictures =
        setOf(
            "css background", "css list image and cursor", "img", "img srcset", "picture source", "input image", "video poster", "svg image",
            "body and table background", "lazy image and details",
        )

    private fun pictureChannels(): List<Triple<String, String, String>> =
        channelList().filter { it.first in pictures }.also { assertEquals(pictures.size, it.size, "a picture channel was renamed or removed") }

    /** Waits until [view] says its page is loaded, then for what it asks for to be asked. Fails if it never loads: an unloaded page reaches nothing and would pass. */
    private fun loadedAndSettled(
        view: WebView,
        what: String,
    ) {
        val deadline = System.currentTimeMillis() + 10_000
        var progress = 0
        while (System.currentTimeMillis() < deadline) {
            instrumentation.runOnMainSync { progress = view.progress }
            if (progress == 100) break
            Thread.sleep(100)
        }
        assertEquals(100, progress, "the page for '$what' never finished loading: the canary proves nothing about it")
        Thread.sleep(1_500)
    }

    /**
     * Each picture channel alone, in the sealed view, as the page wrote it: not through the formatter, so with no
     * CSP, nothing disarmed and no sheet. What is left is the view's own: every request answered empty by the
     * app, and network loads blocked. A picture must not get out through those two alone.
     */
    @Test
    fun sealedViewLetsNoPictureOutWithTheCspTakenOut() {
        val leaked = mutableListOf<String>()
        for (channel in pictureChannels()) {
            val before = arrivals.size
            val raw = page(listOf(channel))
            assertTrue("Content-Security-Policy" !in raw, "the raw page carries a CSP: this would test the wrong thing")
            lateinit var view: WebView
            instrumentation.runOnMainSync { view = createSealedWebView(instrumentation.targetContext, raw).also { views += it } }
            loadedAndSettled(view, channel.first)
            if (arrivals.size > before) leaked += "${channel.first} (${arrivals.size - before})"
        }
        // One more wait, for anything the last page asked for late, and then the count of them all.
        waitForTheRequestsToHappen()
        assertTrue(leaked.isEmpty(), "picture channels that reached the socket with only the view's own layers: $leaked")
        assertEquals(0, arrivals.size, "something reached the socket late")
    }

    /**
     * The same pictures, the same socket, a plain view, one channel at a time: every one of them must reach the
     * socket, or the test above proves nothing about it. (Third review, 2026-12-16: one page of them all passed on
     * any one hit.)
     */
    @Test
    fun controlEachPictureChannelDoesReachTheSocketUnsealed() {
        val silent = mutableListOf<String>()
        for (channel in pictureChannels()) {
            val before = arrivals.size
            val raw = page(listOf(channel))
            lateinit var view: WebView
            instrumentation.runOnMainSync {
                view = WebView(instrumentation.targetContext).also { views += it }
                view.loadDataWithBaseURL(null, raw, "text/html", "utf-8", null)
            }
            loadedAndSettled(view, channel.first)
            if (arrivals.size == before) silent += channel.first
        }
        assertTrue(silent.isEmpty(), "picture channels that reach nothing even unsealed, so the sealed test says nothing of them: $silent")
    }

    // ===== Taps: what a page does only when it is touched =====

    /** Five things to tap, each a bar [BAR] CSS pixels high and the full width, top to bottom. */
    private fun tappable(): String {
        val base = "https://127.0.0.1:${socket.localPort}"
        val bar = "display:block;width:100%;height:${BAR}px;margin:0;padding:0;border:0;box-sizing:border-box"
        return """
            <!DOCTYPE html><html><body style="margin:0">
            <a href="$base/tapped-link" ping="$base/ping" style="$bar">link with a ping</a>
            <a href="about:blank" ping="$base/ping-only" style="$bar">a ping on a link that goes nowhere</a>
            <form action="$base/form-get" style="margin:0"><input type="hidden" name="d" value="secret"><button style="$bar">get</button></form>
            <form action="$base/form-post" method="post" style="margin:0"><input type="hidden" name="d" value="secret"><button style="$bar">post</button></form>
            <form style="margin:0"><button formaction="$base/formaction" formmethod="post" style="$bar">formaction</button></form>
            </body></html>
        """.trimIndent()
    }

    /** Shows [make]'s view in an empty activity of the test's own, taps each bar, and says how many connections came. */
    private fun connectionsAfterTapping(make: (android.content.Context) -> WebView): Int {
        // The framework's own empty Activity, declared for debug builds only (src/androidDebug/AndroidManifest.xml).
        val blank = android.content.Intent(instrumentation.targetContext, android.app.Activity::class.java)
        androidx.test.core.app.ActivityScenario.launch<android.app.Activity>(blank).use { scenario ->
            lateinit var view: WebView
            scenario.onActivity { activity ->
                view = make(activity)
                activity.setContentView(view)
            }
            Thread.sleep(2_500)
            val at = IntArray(2)
            var density = 1f
            var width = 0
            instrumentation.runOnMainSync {
                view.getLocationOnScreen(at)
                density = view.resources.displayMetrics.density
                width = view.width
            }
            val before = arrivals.size
            for (bar in 0 until BARS) {
                val x = at[0] + width / 2f
                val y = at[1] + (bar * BAR + BAR / 2f) * density
                val down = android.os.SystemClock.uptimeMillis()
                instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
                instrumentation.sendPointerSync(android.view.MotionEvent.obtain(down, down + 60, android.view.MotionEvent.ACTION_UP, x, y, 0))
                Thread.sleep(1_500)
            }
            Thread.sleep(1_500)
            return arrivals.size - before
        }
    }

    @Test
    fun sealedPageReachesNoSocketWhenItsLinksAndFormsAreTapped() {
        val page = ArtifactFormatter.formatHTML(tappable())
        val reached = connectionsAfterTapping { context -> createSealedWebView(context, page) }
        assertEquals(0, reached, "tapping a sealed page made $reached connection(s)")
    }

    /** The same page and the same taps with no seal: if this reaches nothing, the taps missed and the test above proves nothing. */
    @Test
    fun controlTappedUnsealedPageDoesReachTheSocket() {
        val reached =
            connectionsAfterTapping { context ->
                WebView(context).apply {
                    webViewClient = android.webkit.WebViewClient()
                    loadDataWithBaseURL(null, tappable(), "text/html", "utf-8", null)
                }
            }
        assertTrue(reached > 0, "the taps reached nothing on an unsealed page: the tapped canary proves nothing on this device")
    }

    private companion object {
        const val BAR = 90
        const val BARS = 5
    }
}
