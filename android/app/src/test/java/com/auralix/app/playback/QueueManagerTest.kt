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
}
