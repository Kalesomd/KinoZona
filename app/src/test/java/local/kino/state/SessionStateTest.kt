package local.kino.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStateTest {

    @Test
    fun navigationContextClampsScrollAndTruncatesFields() {
        val longUrl = "https://ru7.zona-tv.link/" + "a".repeat(3000)
        val longAnchor = "x".repeat(300)
        val ctx = NavigationContext(longUrl, -50, longAnchor).sanitized()
        assertEquals(0, ctx.scroll)
        assertEquals(2048, ctx.pageUrl!!.length)
        assertEquals(160, ctx.focusAnchor!!.length)
    }

    @Test
    fun playbackResumeAcceptsOnlyFiniteNonNegativeValues() {
        val base = PlaybackSession()
        assertNull(base.withResume(-1.0).resumeSeconds)
        assertNull(base.withResume(Double.NaN).resumeSeconds)
        assertNull(base.withResume(Double.POSITIVE_INFINITY).resumeSeconds)
        assertNull(base.withResume(PlaybackSession.MAX_RESUME_SECONDS + 1).resumeSeconds)
        assertEquals(42.5, base.withResume(42.5).resumeSeconds!!, 0.0001)
        assertEquals(PlaybackSession.MAX_RESUME_SECONDS, base.withResume(PlaybackSession.MAX_RESUME_SECONDS).resumeSeconds!!, 0.0001)
    }

    @Test
    fun scrollClampNeverNegative() {
        assertEquals(0, SessionStore.clampScroll(-10, 100))
        assertEquals(50, SessionStore.clampScroll(50, 100))
        assertEquals(100, SessionStore.clampScroll(500, 100))
        assertEquals(0, SessionStore.clampScroll(500, -1))
    }

    @Test
    fun defaultsReflectIdleSession() {
        val playback = PlaybackSession()
        assertEquals(PlaybackState.IDLE, playback.state)
        assertEquals(InputMode.FOCUS, InputSession().mode)
        assertEquals(0, NavigationContext().scroll)
        assertNull(NavigationContext().focusAnchor)
    }
}
