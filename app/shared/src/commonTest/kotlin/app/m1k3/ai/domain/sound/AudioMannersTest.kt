package app.m1k3.ai.domain.sound

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background support". M1K3 spoke
 * over music, a call or a podcast as if it had the phone to itself: it asked for no audio focus and
 * kept talking when headphones came out. These pin its manners.
 * Confidence: 0.8 on the rules; the release delay is a first guess for sentence gaps.
 */
class AudioMannersTest {
    @Test
    fun `a call or another app taking the audio stops M1K3, a short duck does not`() {
        assertTrue(AudioManners.stopsSpeech(FocusChange.LOSS))
        assertTrue(AudioManners.stopsSpeech(FocusChange.LOSS_TRANSIENT))
        assertFalse(AudioManners.stopsSpeech(FocusChange.LOSS_TRANSIENT_CAN_DUCK), "the system lowers M1K3 itself")
        assertFalse(AudioManners.stopsSpeech(FocusChange.GAIN))
    }

    @Test
    fun `the first sentence asks for the audio, the next ones in the run do not`() {
        val (first, ask1) = FocusLease().started()
        val (second, ask2) = first.ended(nowMs = 1_000).started()

        assertTrue(ask1)
        assertFalse(ask2, "music must not swell back up between two sentences")
        assertTrue(second.held)
    }

    @Test
    fun `the audio is handed back a moment after the last sentence, not at once`() {
        val (speaking, _) = FocusLease().started()
        val done = speaking.ended(nowMs = 1_000)

        assertFalse(done.tick(nowMs = 1_000 + FocusLease.RELEASE_DELAY_MS - 1).second)
        val (after, release) = done.tick(nowMs = 1_000 + FocusLease.RELEASE_DELAY_MS)
        assertTrue(release)
        assertFalse(after.held)
        assertFalse(after.tick(nowMs = 99_000).second, "handed back once")
    }

    @Test
    fun `nothing is handed back while a sentence is still playing`() {
        val (one, _) = FocusLease().started()
        val (two, _) = one.started()
        val oneEnded = two.ended(nowMs = 1_000)

        assertFalse(oneEnded.tick(nowMs = 60_000).second)
    }

    @Test
    fun `after a loss the next sentence asks again`() {
        val (speaking, _) = FocusLease().started()
        val lost = speaking.lost()

        assertFalse(lost.held)
        assertFalse(lost.tick(nowMs = 60_000).second, "nothing to hand back")
        assertTrue(lost.ended(nowMs = 2_000).started().second)
    }

    @Test
    fun `an end with nothing started is ignored`() {
        val lease = FocusLease().ended(nowMs = 1_000)

        assertEquals(0, lease.inFlight)
        assertFalse(lease.tick(nowMs = 60_000).second)
    }

    @Test
    fun `M1K3 lowers its own voice for a short sound and comes back up after`() {
        // Review pass, 2026-12-05: Android does not lower speech for a navigation prompt; it tells
        // the app to. M1K3 had ignored that and talked over it at full volume.
        assertEquals(AudioManners.DUCKED_VOLUME, AudioManners.volumeAfter(FocusChange.LOSS_TRANSIENT_CAN_DUCK))
        assertEquals(1f, AudioManners.volumeAfter(FocusChange.GAIN))
        assertEquals(null, AudioManners.volumeAfter(FocusChange.LOSS), "a stop, not a volume change")
        assertTrue(AudioManners.DUCKED_VOLUME in 0.1f..0.5f)
    }
}
