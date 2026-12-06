package com.auralix.app.data

import com.auralix.app.data.artwork.ArtworkUrlHelper
import com.auralix.app.data.matching.SongMatchingRepository
import com.auralix.app.domain.matching.ImportTrackMeta
import com.auralix.app.domain.repository.SongMatcherRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3FeatureLayerTest {

    @Test
    fun songMatchingRepository_implementsDomainContractAndBuildsStructuredQueries() {
        val repo: SongMatcherRepository = SongMatchingRepository
        assertSame(SongMatchingRepository, com.auralix.app.data.SongMatchingRepository)

        val queries = (repo as SongMatchingRepository).buildSearchQueries(
            ImportTrackMeta(
                spotifyId = "sp123",
                title = "Kesariya (From \"Brahmastra\")",
                artist = "Pritam, Arijit Singh",
                album = "Brahmastra",
                durationSeconds = 268
            )
        )
        assertTrue(queries.isNotEmpty())
        assertEquals("Kesariya Pritam, Arijit Singh", queries.first())
        assertTrue(queries.contains("Kesariya Pritam Official Audio"))
        assertTrue(queries.contains("Kesariya Brahmastra Pritam"))
    }

    @Test
    fun artworkUrlHelper_upgradesSpotifyItunesAndGgphResolutions() {
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273abcdef",
            ArtworkUrlHelper.getHighResArtworkUrl("https://i.scdn.co/image/ab67616d00001e02abcdef")
        )
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/800x800bb.jpg",
            ArtworkUrlHelper.getHighResArtworkUrl("https://is1-ssl.mzstatic.com/image/thumb/Music/100x100bb.jpg")
        )
        assertEquals(
            "https://lh3.googleusercontent.com/xyz=w800-h800-l90-rj",
            ArtworkUrlHelper.getHighResArtworkUrl("https://lh3.googleusercontent.com/xyz=w120-h120-l90-rj?sqp=123")
        )
    }

    @Test
    fun compatibilityFacades_resolveMovedFeatureObjectsIdentically() {
        assertSame(com.auralix.app.data.artwork.ArtworkUrlHelper, com.auralix.app.data.ArtworkUrlHelper)
        assertSame(com.auralix.app.data.auth.SecurityEngine, com.auralix.app.data.SecurityEngine)
        assertSame(com.auralix.app.data.lyrics.TransliterationEngine, com.auralix.app.data.TransliterationEngine)
        assertSame(com.auralix.app.data.settings.AppSettingsRepository, com.auralix.app.data.AppSettingsRepository)
        assertSame(com.auralix.app.data.share.PlaylistShareEngine, com.auralix.app.data.PlaylistShareEngine)
        assertSame(com.auralix.app.data.youtube.YouTubeSyncEngine, com.auralix.app.data.YouTubeSyncEngine)
    }

    @Test
    fun recommendationEngine_initialHomeLoadGuardOnlyReloadsOnAccountChange() {
        val engine = com.auralix.app.recommendation.RecommendationEngine
        assertTrue(engine.needsInitialHomeLoad("acctA:false"))
        engine.markInitialHomeLoaded("acctA:false")

        // Same account/session stays cached across tab switches or track playback
        org.junit.Assert.assertFalse(engine.needsInitialHomeLoad("acctA:false"))

        // Switching Google/Spotify connection requires one fresh load
        assertTrue(engine.needsInitialHomeLoad("acctA:true"))
        engine.markInitialHomeLoaded("acctA:true")
        org.junit.Assert.assertFalse(engine.needsInitialHomeLoad("acctA:true"))
    }

    @Test
    fun youTubeMusicScreen_isSamePlayingTrackMatchesResolvedSpotifyAndTitle() {
        val spotifyMixSong = com.auralix.app.model.VideoItem(
            id = "spotify_4uLU6hMCjMI75M1A2tKUQC",
            title = "Blinding Lights",
            channelName = "The Weeknd",
            channelAvatarUrl = "",
            thumbnailUrl = "",
            views = "Song",
            uploadTime = "",
            duration = "3:20",
            isMusicTrack = true,
            artist = "The Weeknd"
        )
        val resolvedPlaying = spotifyMixSong.copy(
            id = "4NRXx6U8ABQ",
            spotifyTrackId = "4uLU6hMCjMI75M1A2tKUQC",
            matchedYouTubeId = "4NRXx6U8ABQ"
        )
        val otherSong = spotifyMixSong.copy(
            id = "otherTrack01",
            title = "Starboy",
            spotifyTrackId = "different"
        )

        assertTrue(com.auralix.app.ui.screens.isSamePlayingTrack(resolvedPlaying, spotifyMixSong))
        assertTrue(com.auralix.app.ui.screens.isSamePlayingTrack(spotifyMixSong, spotifyMixSong))
        org.junit.Assert.assertFalse(com.auralix.app.ui.screens.isSamePlayingTrack(otherSong, spotifyMixSong))
    }
}
