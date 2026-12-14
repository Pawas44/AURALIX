package com.auralix.app.playback

import com.auralix.app.model.VideoItem
import com.auralix.app.playback.engine.PlaybackSessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionManagerTest {

    private fun track(id: String = "abc12345678") = VideoItem(
        id = id,
        title = "Track",
        channelName = "Artist",
        channelAvatarUrl = "",
        thumbnailUrl = "",
        views = "1M",
        uploadTime = "1d",
        duration = "3:00",
        isMusicTrack = true,
        artist = "Artist"
    )

    @Test
    fun seekDebounce_rejectsStalePreSeekTicksAndAcceptsTargetTick() {
        var now = 10_000L
        val session = PlaybackSessionManager(clockMs = { now })
        session.onTrackStarted(track(), 180f)

        val target = session.prepareSeekTo(90f)
        assertEquals(90f, target, 0.01f)

        now += 500L
        assertFalse(session.acceptOnlineProgress(current = 12f, duration = 180f))
        assertEquals(90f, session.currentTimeSeconds.value, 0.01f)

        now += 300L
        assertTrue(session.acceptOnlineProgress(current = 90.5f, duration = 180f))
        assertEquals(90.5f, session.currentTimeSeconds.value, 0.01f)
    }

    @Test
    fun trackChangeDebounce_ignoresStaleResumeProgressAndTransientPause() {
        var now = 20_000L
        val session = PlaybackSessionManager(clockMs = { now })
        session.onTrackStarted(track("trackA12345"), 200f)

        now += 1_000L
        assertTrue(session.shouldIgnoreTransientPlayerPause(playing = false))
        assertFalse(session.acceptOnlineProgress(current = 120f, duration = 200f))

        now += 2_000L
        assertFalse(session.shouldIgnoreTransientPlayerPause(playing = false))
        assertTrue(session.acceptOnlineProgress(current = 3.0f, duration = 200f))
    }

    @Test
    fun isSongFinished_and_durationParsing_workAccurately() {
        var now = 50_000L
        val session = PlaybackSessionManager(clockMs = { now })
        val dur = PlaybackSessionManager.parseDurationSeconds("3:20")
        assertEquals(200f, dur, 0.01f)
        assertEquals(3725f, PlaybackSessionManager.parseDurationSeconds("1:02:05"), 0.01f)
        assertEquals(0f, PlaybackSessionManager.parseDurationSeconds("bad"), 0.01f)
        assertEquals(0f, PlaybackSessionManager.parseDurationSeconds("45"), 0.01f)

        session.onTrackStarted(track(), dur)
        session.setPositionAndDuration(100f, 200f)
        assertFalse(session.isSongFinished())

        session.setPositionAndDuration(194f, 200f)
        assertTrue(session.isSongFinished())
        assertEquals("2m 05s", PlaybackSessionManager.formatSleepTimerRemaining(125))
    }
}
