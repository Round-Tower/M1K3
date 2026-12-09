package app.m1k3.ai.assistant.eval

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "let's do lookthrough on LiteRT". The look probe is how a picture
 * through LiteRT is timed and weighed on a phone; the spike wrote its one line of JSON by hand,
 * and an answer with a quote or a new line in it broke the line.
 * Confidence: 0.85 (pure).
 */
class LookProbeTest {
    @Test
    fun `no look extra is no probe`() {
        assertNull(LookProbeRequest.fromExtras(look = null, out = "/e/out.json", backend = null, ask = null, media = null))
    }

    @Test
    fun `a probe needs somewhere to write`() {
        assertNull(LookProbeRequest.fromExtras(look = "/e/cat.jpg", out = null, backend = null, ask = null, media = null))
    }

    @Test
    fun `the defaults are a picture on the CPU with the stock question`() {
        val request = LookProbeRequest.fromExtras(look = "/e/cat.jpg", out = "/e/out.json", backend = null, ask = null, media = null)!!
        assertFalse(request.gpu)
        assertTrue(request.media)
        assertEquals(LookProbeRequest.DEFAULT_ASK, request.ask)
        assertEquals(listOf("/e/cat.jpg", "/e/out.json"), request.paths)
    }

    @Test
    fun `the backend, the question and text-only are read from the launch`() {
        val request = LookProbeRequest.fromExtras(look = "/e/cat.jpg", out = "/e/out.json", backend = "GPU", ask = "How many?", media = false)!!
        assertTrue(request.gpu)
        assertFalse(request.media)
        assertEquals("How many?", request.ask)
    }

    @Test
    fun `the encoders can be loaded and left unused, which is how their cost is told from a look's`() {
        val unused = LookProbeRequest.fromExtras(look = "/e/cat.jpg", out = "/e/out.json", backend = null, ask = null, media = true, show = false)!!
        assertTrue(unused.media)
        assertFalse(unused.show)
        // Without the encoders there is nothing to show a picture to.
        assertFalse(LookProbeRequest.fromExtras("/e/cat.jpg", "/e/out.json", null, null, media = false, show = true)!!.show)
        assertTrue(LookProbeRequest.fromExtras("/e/cat.jpg", "/e/out.json", null, null, media = null)!!.show)
    }

    @Test
    fun `a look waits for its encoders as the app does, and only the weighing cell loads them with the model`() {
        fun probe(
            media: Boolean?,
            show: Boolean?,
        ) = LookProbeRequest.fromExtras("/e/cat.jpg", "/e/out.json", null, null, media = media, show = show)!!
        assertFalse(probe(media = null, show = null).encodersAtLoad)
        assertTrue(probe(media = true, show = false).encodersAtLoad)
        assertFalse(probe(media = false, show = false).encodersAtLoad)
    }

    @Test
    fun `a question is cut to a length a person would type`() {
        val request = LookProbeRequest.fromExtras(look = "/e/cat.jpg", out = "/e/out.json", backend = null, ask = "x".repeat(5_000), media = null)!!
        assertEquals(LookProbeRequest.MAX_ASK_CHARS, request.ask.length)
    }

    @Test
    fun `a file too large to be a picture or a clip is not read`() {
        // From the pre-push security read: the launch names the file, and it is read whole.
        assertTrue(LookProbeRequest.fitsInMemory(3_017))
        assertTrue(LookProbeRequest.fitsInMemory(LookProbeRequest.MAX_MEDIA_BYTES))
        assertFalse(LookProbeRequest.fitsInMemory(LookProbeRequest.MAX_MEDIA_BYTES + 1))
        assertFalse(LookProbeRequest.fitsInMemory(0))
    }

    @Test
    fun `what was said survives quotes, slashes and new lines`() {
        val result =
            LookProbeResult(
                media = true,
                backend = "gpu",
                loadMs = 2900,
                firstMs = 640,
                totalMs = 4100,
                pssLoadedKb = 2_900_000,
                pssAfterKb = 3_000_000,
                said = "A \"red\" bike\\path.\nTwo wheels.",
            )
        val parsed = Json.parseToJsonElement(result.toJson()).jsonObject
        assertEquals("A \"red\" bike\\path.\nTwo wheels.", parsed["said"]!!.jsonPrimitive.content)
        assertEquals("look", parsed["probe"]!!.jsonPrimitive.content)
        assertEquals("true", parsed["show"]!!.jsonPrimitive.content)
        assertEquals(2900L, parsed["loadMs"]!!.jsonPrimitive.content.toLong())
        assertFalse(result.toJson().contains('\n'))
    }

    @Test
    fun `a failure says what failed and nothing else`() {
        val failed = LookProbeResult.failed(media = true, backend = "cpu", error = IllegalStateException("no \"file\"\nhere"))
        val parsed = Json.parseToJsonElement(failed.toJson()).jsonObject
        assertEquals("IllegalStateException: no \"file\" here", parsed["error"]!!.jsonPrimitive.content)
        assertNull(failed.said)
    }

    @Test
    fun `the line for the log carries the numbers and never what was said`() {
        val result = LookProbeResult(media = true, backend = "gpu", loadMs = 1, firstMs = 2, totalMs = 3, pssLoadedKb = 4, pssAfterKb = 5, said = "a letter addressed to someone")
        assertFalse(result.logLine().contains("letter"))
        assertTrue(result.logLine().contains("loadMs=1"))
    }

    @Test
    fun `the load a first look pays and the second ask are reported beside the first`() {
        val result =
            LookProbeResult(
                media = true,
                backend = "gpu",
                loadMs = 3100,
                reloadMs = 3300,
                firstMs = 7400,
                totalMs = 9700,
                againFirstMs = 4100,
                againTotalMs = 6400,
            )
        val parsed = Json.parseToJsonElement(result.toJson()).jsonObject
        assertEquals(3300L, parsed["reloadMs"]!!.jsonPrimitive.content.toLong())
        assertEquals(4100L, parsed["againFirstMs"]!!.jsonPrimitive.content.toLong())
        assertEquals(6400L, parsed["againTotalMs"]!!.jsonPrimitive.content.toLong())
        assertTrue(result.logLine().contains("reloadMs=3300"))
        assertTrue(result.logLine().contains("againFirstMs=4100"))
    }
}
