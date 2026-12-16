// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the idea is the Mac's loopback canary,
// ArtifactSandboxPolicy review 2026-11-23: 0 of 14 fetches from 13 channels, control 14).
// Context: the seal's rules are pinned by pure tests and a source scan, but only a device can say whether the WebView
// obeys them. A page that reaches for a loopback socket by every channel it has must not make one connection.
// Confidence: 0.6. WRITTEN IN A WORKTREE WITH NO DEVICE: it compiles but has NOT been run. Run it on the emulator
// (`adb -s <emulator-serial> ...`, never with Kev's phone attached; app/CLAUDE.md) before trusting the seal.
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

    /** One address per channel, all at the socket. */
    private fun channels(): String {
        val base = "https://127.0.0.1:${socket.localPort}"
        return """
            <!DOCTYPE html><html><head>
            <link rel="stylesheet" href="$base/stylesheet.css">
            <link rel="preload" as="image" href="$base/preload.png">
            <link rel="prefetch" href="$base/prefetch">
            <link rel="preconnect" href="$base">
            <link rel="dns-prefetch" href="$base">
            <link rel="icon" href="$base/favicon.ico">
            <meta http-equiv="refresh" content="0;url=$base/refresh">
            <style>
              @font-face { font-family: canary; src: url($base/font.woff); }
              body { font-family: canary; background: url($base/background.png); }
              p { list-style-image: url($base/list.png); cursor: url($base/cursor.png), auto; }
            </style>
            </head><body>
            <img src="$base/image.png">
            <img srcset="$base/srcset.png 2x">
            <input type="image" src="$base/input.png">
            <a href="$base/link" ping="$base/ping">link</a>
            <iframe src="$base/iframe"></iframe>
            <object data="$base/object"></object>
            <embed src="$base/embed">
            <video src="$base/video.mp4" autoplay></video>
            <audio src="$base/audio.mp3" autoplay></audio>
            <form action="$base/form" method="post"><input name="d" value="secret"></form>
            <script>
              fetch("$base/fetch");
              new Image().src = "$base/script-image.png";
              var x = new XMLHttpRequest(); x.open("GET", "$base/xhr"); x.send();
              new WebSocket("wss://127.0.0.1:${socket.localPort}/ws");
              navigator.sendBeacon("$base/beacon", "secret");
            </script>
            </body></html>
        """.trimIndent()
    }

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
