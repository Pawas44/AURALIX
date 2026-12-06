package com.auralix.app

import com.auralix.app.data.ChannelSourceType
import com.auralix.app.data.MusicContentClassifier
import com.auralix.app.data.MusicSourceClassifier
import com.auralix.app.model.AppMode
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBaselineTest {

    @Test
    fun playlist_countsAndCoverFallback_areConsistent() {
        val track = VideoItem(
            id = "dQw4w9WgXcQ",
            title = "Sample Song",
            channelName = "Artist - Topic",
            channelAvatarUrl = "https://example.com/avatar.jpg",
            thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            views = "1M views",
            uploadTime = "1 year ago",
            duration = "3:33",
            isMusicTrack = true,
            artist = "Artist"
        )
        val playlist = UserPlaylist(
            id = "pl_1",
            title = "Favorites",
            videos = listOf(track)
        )

        assertEquals(1, playlist.videoCount)
        assertEquals(track.thumbnailUrl, playlist.coverThumbnailUrl)
        assertEquals(2, AppMode.entries.size)
    }

    @Test
    fun musicContentClassifier_filtersLecturesAndAcceptsOfficialMusic() {
        val lecture = VideoItem(
            id = "abc12345678",
            title = "DBMS Lecture 12 - Normalization Full Course",
            channelName = "Gate Smashers",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "500K",
            uploadTime = "2 years ago",
            duration = "45:00",
            category = "Education"
        )
        val officialSong = VideoItem(
            id = "xyz12345678",
            title = "Midnight Melody",
            channelName = "Artist - Topic",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "10M",
            uploadTime = "1 month ago",
            duration = "3:24",
            isMusicTrack = true,
            artist = "Artist",
            musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
        )

        assertFalse(MusicContentClassifier.isMusicContent(lecture))
        assertTrue(MusicContentClassifier.isMusicContent(officialSong))
        assertEquals(
            ChannelSourceType.TOPIC_CHANNEL,
            MusicSourceClassifier.classifySource("Artist - Topic", "Artist")
        )
    }
}
