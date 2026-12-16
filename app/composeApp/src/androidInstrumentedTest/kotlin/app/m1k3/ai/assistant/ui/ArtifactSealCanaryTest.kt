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
}
