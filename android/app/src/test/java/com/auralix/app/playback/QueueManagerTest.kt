package com.auralix.app.playback

import com.auralix.app.model.VideoItem
import com.auralix.app.playback.queue.QueueManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueManagerTest {

    private fun track(id: String, title: String = "Song $id", artist: String = "Artist $id") = VideoItem(
        id = id,
        title = title,
        channelName = artist,
        channelAvatarUrl = "",
        thumbnailUrl = "",
        views = "1M",
        uploadTime = "1d",
        duration = "3:20",
        isMusicTrack = true,
        artist = artist
    )

    @Test
    fun shuffleToggle_keepsCurrentTrackFirstAndRestoresOriginalOrder() {
        val manager = QueueManager()
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val d = track("d")

        manager.applyQueueForTrack(b, listOf(a, b, c, d), preserveQueueMode = false)
        assertTrue(manager.toggleShuffle(b))
        assertEquals("b", manager.currentItems().first().id)
        assertEquals(4, manager.currentItems().size)

        assertFalse(manager.toggleShuffle(b))
        assertEquals(listOf("a", "b", "c", "d"), manager.currentItems().map { it.id })
    }

    @Test
    fun playNext_and_addToQueue_preserveOrderWithoutDuplicates() {
        val manager = QueueManager()
        val t1 = track("1")
        val t2 = track("2")
        val t3 = track("3")

        manager.applyQueueForTrack(t1, listOf(t1, t2), preserveQueueMode = false)
        assertTrue(manager.playNext(t3, t1))
        assertEquals(listOf("1", "3", "2"), manager.currentItems().map { it.id })

        // Adding an existing ID does not duplicate it
        assertTrue(manager.addToQueue(t2, t1))
        assertEquals(listOf("1", "3", "2"), manager.currentItems().map { it.id })
    }

    @Test
    fun clearUpcomingQueue_blocksAutoplayAndNextCandidate() {
        val manager = QueueManager()
        val t1 = track("1")
        val t2 = track("2")

        manager.applyQueueForTrack(t1, listOf(t1, t2), preserveQueueMode = false)
        manager.clearUpcomingQueue(t1)

        assertEquals(listOf("1"), manager.currentItems().map { it.id })
        assertFalse(manager.shouldReplenishFor(t1, isAutoplayEnabled = true))
        assertNull(manager.nextTrackCandidate(t1, listOf(t1, t2)))
    }

    @Test
    fun blockTrack_removesMatchingSongVersionsFromQueueAndMarksBlocked() {
        val manager = QueueManager()
        val orig = track("yt1", title = "Blinding Lights (Official Audio)", artist = "The Weeknd")
        val remix = track("yt2", title = "Blinding Lights (Official Video)", artist = "The Weeknd")
        val other = track("yt3", title = "Starboy", artist = "The Weeknd")

        manager.applyQueueForTrack(other, listOf(other, orig, remix), preserveQueueMode = false)
        manager.blockTrack(orig)

        assertEquals(listOf("yt3"), manager.currentItems().map { it.id })
        assertTrue(manager.isTrackBlocked(remix))
        assertFalse(manager.isTrackBlocked(other))
    }

    @Test
    fun moveQueueItem_reordersSafelyAndIgnoresInvalidIndices() {
        val manager = QueueManager()
        val t1 = track("1")
        val t2 = track("2")
        val t3 = track("3")
        manager.applyQueueForTrack(t1, listOf(t1, t2, t3), preserveQueueMode = false)

        manager.moveQueueItem(0, 2)
        assertEquals(listOf("2", "3", "1"), manager.currentItems().map { it.id })

        manager.moveQueueItem(-1, 5)
        assertEquals(listOf("2", "3", "1"), manager.currentItems().map { it.id })
    }

    @Test
    fun addToQueue_playsBeforeAutoRecommendations_andSurvivesReplenishment() {
        val manager = QueueManager()
        val a = track("a", title = "Song A", artist = "Artist A")
        val b = track("b", title = "Song B", artist = "Artist B")
        val c = track("c", title = "Song C", artist = "Artist C")
        val x = track("x", title = "Manual X", artist = "Artist X")
        val y = track("y", title = "Manual Y", artist = "Artist Y")
        val d = track("d", title = "Auto D", artist = "Artist D")

        manager.applyQueueForTrack(a, listOf(a), preserveQueueMode = false)
        assertTrue(manager.currentState().isPersonalizedRadioMode)

        manager.appendReplenishedTracks(listOf(b, c))
        assertEquals(listOf("a", "b", "c"), manager.currentItems().map { it.id })

        assertTrue(manager.addToQueue(x, a))
        assertTrue(manager.addToQueue(y, a))
        // Manual queue items must precede auto recommendations: [a, x, y, b, c]
        assertEquals(listOf("a", "x", "y", "b", "c"), manager.currentItems().map { it.id })

        // Replenishing again (even trying to re-suggest X) must append D after B, C without touching X, Y
        manager.appendReplenishedTracks(listOf(x, b, d))
        assertEquals(listOf("a", "x", "y", "b", "c", "d"), manager.currentItems().map { it.id })
        assertEquals(listOf("x", "y"), manager.manualQueueSnapshot().map { it.id })
        assertEquals(listOf("b", "c", "d"), manager.autoQueueSnapshot().map { it.id })
    }

    @Test
    fun playNext_preservesSequentialOrderAheadOfAddToQueue_andConsumesOnAdvance() {
        val manager = QueueManager()
        val a = track("a")
        val b = track("b")
        val p1 = track("p1")
        val p2 = track("p2")
        val x = track("x")

        manager.applyQueueForTrack(a, listOf(a), preserveQueueMode = false)
        manager.appendReplenishedTracks(listOf(b))
        assertTrue(manager.addToQueue(x, a))
        assertTrue(manager.playNext(p1, a))
        assertTrue(manager.playNext(p2, a))

        assertEquals(listOf("a", "p1", "p2", "x", "b"), manager.currentItems().map { it.id })

        // Advancing to p1 removes only p1 from manual queue while keeping p2, x ahead of b
        manager.applyQueueForTrack(p1, emptyList(), preserveQueueMode = false)
        assertEquals(listOf("p2", "x"), manager.manualQueueSnapshot().map { it.id })
        assertEquals(listOf("b"), manager.autoQueueSnapshot().map { it.id })

        manager.clearManualQueue(p1)
        assertTrue(manager.manualQueueSnapshot().isEmpty())
        assertEquals(listOf("b"), manager.autoQueueSnapshot().map { it.id })
    }

    @Test
    fun infiniteQueue_replenishesProactivelyWhenAutoQueueLow() {
        val manager = QueueManager()
        val a = track("a")
        val b = track("b")
        val x = track("x")

        manager.applyQueueForTrack(a, listOf(a), preserveQueueMode = false)
        assertTrue(manager.shouldReplenishFor(a, isAutoplayEnabled = true))

        assertTrue(manager.addToQueue(x, a))
        // Even with manual item X waiting, autoQueue is still empty -> prefetch next recommendations now
        assertTrue(manager.shouldReplenishFor(a, isAutoplayEnabled = true))

        manager.appendReplenishedTracks(listOf(b))
        assertEquals(listOf("a", "x", "b"), manager.currentItems().map { it.id })
    }
}
