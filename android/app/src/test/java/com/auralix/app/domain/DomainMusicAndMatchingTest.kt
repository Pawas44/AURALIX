package com.auralix.app.domain

import com.auralix.app.domain.matching.YouTubeMatchScorer
import com.auralix.app.domain.music.ChannelSourceType
import com.auralix.app.domain.music.MusicContentClassifier
import com.auralix.app.domain.music.MusicSourceClassifier
import com.auralix.app.domain.music.SongMetadataExtractor
import com.auralix.app.domain.music.SongTitleNormalizer
import com.auralix.app.domain.music.SongVersionClassifier
import com.auralix.app.domain.music.SongVersionType
import com.auralix.app.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMusicAndMatchingTest {

    @Test
    fun songTitleNormalizer_stripsVideoFluffAndRecognizesRomanizedVariants() {
        val cleaned = SongTitleNormalizer.normalizeForSearch("Tum Hi Ho (Official Music Video) [4K] #bollywood")
        assertEquals("Tum Hi Ho", cleaned)
        assertTrue(SongTitleNormalizer.calculateSimilarity("Kahani Suno", "Kahaani Sunoo") >= 0.8f)
    }

    @Test
    fun songVersionClassifier_and_metadataExtractor_classifyCorrectly() {
        assertEquals(
            SongVersionType.OFFICIAL_AUDIO,
            SongVersionClassifier.classify("Kesariya (Official Audio)", "Sony Music India")
        )
        assertEquals(
            SongVersionType.LIVE_PERFORMANCE,
            SongVersionClassifier.classify("Believer (Live in Concert)", "ImagineDragons")
        )
        assertEquals(
            ChannelSourceType.OFFICIAL_RECORD_LABEL,
            MusicSourceClassifier.classifySource("T-Series", "Arijit Singh")
        )

        val meta = SongMetadataExtractor.extract(
            title = "Kesariya - Arijit Singh (Slowed & Reverb)",
            rawArtist = "T-Series"
        )
        assertEquals("Slowed + Reverb", meta.version)
        assertTrue(SongMetadataExtractor.isLabelOrChannel("T-Series"))
    }

    @Test
    fun youTubeMatchScorer_prefersOfficialStudioOverLiveCover() {
        val official = VideoItem(
            id = "abcdefghijk",
            title = "Blinding Lights (Official Audio)",
            channelName = "The Weeknd - Topic",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "100M",
            uploadTime = "2y",
            duration = "3:20",
            artist = "The Weeknd"
        )
        val liveCover = VideoItem(
            id = "12345678901",
            title = "Blinding Lights (Live Acoustic Cover)",
            channelName = "Random Fan",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "1K",
            uploadTime = "1y",
            duration = "5:45",
            artist = "Random Fan"
        )

        val liveEval = YouTubeMatchScorer.scoreCandidate(
            candidate = liveCover,
            targetTitle = "Blinding Lights",
            targetArtist = "The Weeknd",
            targetDurationSeconds = 200
        )
        assertFalse(liveEval.isAcceptable)

        val ranked = YouTubeMatchScorer.rankCandidates(
            candidates = listOf(liveCover, official),
            targetTitle = "Blinding Lights",
            targetArtist = "The Weeknd",
            targetDurationSeconds = 200
        )

        assertEquals(1, ranked.size)
        assertEquals("abcdefghijk", ranked.first().candidate.id)
        assertTrue(ranked.first().isAcceptable)
    }

    @Test
    fun musicContentClassifier_communityFilterRejectsVideosButKeepsStudioTracksNamedVideo() {
        val officialAudioWithWordVideo = VideoItem(
            id = "abcdefghijk",
            title = "Video Games",
            channelName = "Lana Del Rey - Topic",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "Song",
            uploadTime = "",
            duration = "4:42",
            isMusicTrack = true,
            artist = "Lana Del Rey",
            musicVideoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        val officialMusicVideo = VideoItem(
            id = "12345678901",
            title = "Blinding Lights (Official Music Video)",
            channelName = "TheWeekndVEVO",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "Video",
            uploadTime = "",
            duration = "4:22",
            isMusicTrack = true,
            artist = "The Weeknd",
            musicVideoType = "MUSIC_VIDEO_TYPE_OMV"
        )
        val ugcVideo = VideoItem(
            id = "zzzzzzzzzzz",
            title = "Fan Video Edit",
            channelName = "Fan Channel",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "Video",
            uploadTime = "",
            duration = "3:10",
            isMusicTrack = false,
            artist = "Someone",
            musicVideoType = "MUSIC_VIDEO_TYPE_UGC"
        )

        val filtered = MusicContentClassifier.filterPlayableAudioTracksOnly(
            listOf(officialAudioWithWordVideo, officialMusicVideo, ugcVideo)
        )
        assertEquals(listOf("abcdefghijk"), filtered.map { it.id })
    }
}
