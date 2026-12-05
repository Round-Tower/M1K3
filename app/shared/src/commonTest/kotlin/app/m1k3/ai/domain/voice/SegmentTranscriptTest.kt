package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev's Pixel showed every spoken word twice in voice mode. Android's partials are the
 * whole segment so far, and the loop appended each one to what it already held.
 * Confidence: 0.9
 */
class SegmentTranscriptTest {
    @Test
    fun `a growing partial replaces the one before it`() {
        val t = SegmentTranscript()
        t.partial("what")
        t.partial("what is")
        assertEquals("what is the time", t.partial("what is the time"))
    }

    @Test
    fun `a finished segment is kept and the next one follows it`() {
        val t = SegmentTranscript()
        t.partial("hello")
        t.commit("hello there")
        t.partial("how")
        assertEquals("hello there how are you", t.partial("how are you"))
    }

    @Test
    fun `a segment cut short keeps what it last heard`() {
        val t = SegmentTranscript()
        t.partial("turn on the")
        t.commitLive()
        assertEquals("turn on the torch", t.partial("torch"))
    }

    @Test
    fun `an empty final or partial changes nothing`() {
        val t = SegmentTranscript()
        t.commit("hi")
        t.partial("")
        assertEquals("hi", t.commit("  "))
    }

    @Test
    fun `reset forgets the turn`() {
        val t = SegmentTranscript()
        t.commit("old words")
        t.reset()
        assertEquals("new", t.partial("new"))
    }
}
