package com.auralix.app.ui.viewmodel

import com.auralix.app.data.LyricLine
import com.auralix.app.data.LyricsResult
import com.auralix.app.data.LyricsRomanizeMode
import com.auralix.app.data.LyricsSearchResultItem
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPlayerViewModelTest {

    private val immediateScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun sampleTrack(id: String = "vid12345678") = VideoItem(
        id = id,
        title = "Sample Track",
        channelName = "Sample Artist",
        channelAvatarUrl = "",
        thumbnailUrl = "",
        views = "1M",
        uploadTime = "1d",
        duration = "3:30",
        isMusicTrack = true,
        artist = "Sample Artist"
    )

    @Test
    fun loadAndRetryLyrics_populatesStateOnlyWhenNeeded() = runBlocking {
        var fetchCalls = 0
        val expected = LyricsResult(
            lines = listOf(LyricLine(0L, "Hello world")),
            plainLyrics = "Hello world",
            isSynced = true
        )
        val vm = MusicPlayerViewModel(
            ioDispatcher = Dispatchers.Unconfined,
            scopeOverride = immediateScope,
            fetchLyrics = { _, dur, _ ->
                fetchCalls++
                if (dur > 15) expected else null
            },
            getOffsetFn = { 250L },
            getRomanizeModeFn = { LyricsRomanizeMode.BOTH }
        )

        val track = sampleTrack()
        vm.loadLyricsForTrack(track, durationSeconds = 0, context = null)
        assertEquals(1, fetchCalls)
        assertNull(vm.uiState.value.lyricsResult)
        assertEquals(250L, vm.uiState.value.lyricsOffsetMs)

        // Retry succeeds once duration > 15f
        vm.retryLyricsIfDurationLoaded(track, durationSeconds = 210f, context = null)
        assertEquals(2, fetchCalls)
        assertEquals(expected, vm.uiState.value.lyricsResult)

        // Further retry does not refetch since lyricsResult is already present
        vm.retryLyricsIfDurationLoaded(track, durationSeconds = 210f, context = null)
        assertEquals(2, fetchCalls)
    }

    @Test
    fun cycleRomanizeMode_and_offsetAdjustments_updateUiState() {
        var storedMode = LyricsRomanizeMode.BOTH
        var storedOffset = 0L
        val vm = MusicPlayerViewModel(
            ioDispatcher = Dispatchers.Unconfined,
            scopeOverride = immediateScope,
            getRomanizeModeFn = { storedMode },
            setRomanizeModeFn = { storedMode = it },
            getOffsetFn = { storedOffset },
            adjustOffsetFn = { _, delta ->
                storedOffset += delta
                storedOffset
            },
            resetOffsetFn = { storedOffset = 0L }
        )

        assertEquals(LyricsRomanizeMode.ROMANIZED, vm.cycleRomanizeMode())
        assertEquals(LyricsRomanizeMode.NATIVE, vm.cycleRomanizeMode())
        assertEquals(LyricsRomanizeMode.BOTH, vm.cycleRomanizeMode())

        vm.adjustLyricsOffset("id1", -500L)
        assertEquals(-500L, vm.uiState.value.lyricsOffsetMs)
        vm.resetLyricsOffset("id1")
        assertEquals(0L, vm.uiState.value.lyricsOffsetMs)
    }

    @Test
    fun wrongLyricsDialog_searchesAndAppliesSelectedLyrics() = runBlocking {
        val searchItem = LyricsSearchResultItem(
            id = 42L,
            trackName = "Sample Track",
            artistName = "Sample Artist",
            durationSeconds = 210,
            isSynced = true,
            syncedLyrics = "[00:01.00]Line 1",
            plainLyrics = "Line 1"
        )
        val parsed = LyricsResult(
            lines = listOf(LyricLine(1000L, "Line 1")),
            plainLyrics = "Line 1",
            isSynced = true,
            source = "Custom LRCLIB"
        )
        var savedId: String? = null
        val vm = MusicPlayerViewModel(
            ioDispatcher = Dispatchers.Unconfined,
            scopeOverride = immediateScope,
            getRomanizeModeFn = { LyricsRomanizeMode.BOTH },
            extractBestArtistFn = { "Sample Artist" },
            cleanTrackNameFn = { "Sample Track" },
            searchAlternativeLyricsFn = { listOf(searchItem) },
            parseCustomLrcFn = { _, _ -> parsed },
            saveCustomLyricsFn = { _, id, _ -> savedId = id }
        )

        vm.openWrongLyricsDialog(sampleTrack())
        assertTrue(vm.uiState.value.showWrongLyricsDialog)
        assertEquals("Sample Track Sample Artist", vm.uiState.value.customLyricsQuery)
        assertEquals(listOf(searchItem), vm.uiState.value.customLyricsResults)

        vm.selectCustomLyrics(context = null, trackId = "vid12345678", item = searchItem)
        assertFalse(vm.uiState.value.showWrongLyricsDialog)
        assertEquals(parsed, vm.uiState.value.lyricsResult)
        assertEquals("vid12345678", savedId)
    }

    @Test
    fun openAlbumForTrack_handlesResolvedAndUnavailableAlbums() = runBlocking {
        val albumPlaylist = UserPlaylist(id = "OLAK_1", title = "Test Album")
        var resolveNull = false
        val vm = MusicPlayerViewModel(
            ioDispatcher = Dispatchers.Unconfined,
            scopeOverride = immediateScope,
            getRomanizeModeFn = { LyricsRomanizeMode.BOTH },
            resolveAlbumFn = { if (resolveNull) null else albumPlaylist }
        )

        var delivered: UserPlaylist? = null
        vm.openAlbumForTrack(sampleTrack()) { delivered = it }
        assertFalse(vm.uiState.value.isResolvingAlbum)
        assertEquals(albumPlaylist, delivered)
        assertNull(vm.uiState.value.unavailableAlbumTrack)

        resolveNull = true
        val track = sampleTrack("missing1234")
        vm.openAlbumForTrack(track) { }
        assertFalse(vm.uiState.value.isResolvingAlbum)
        assertEquals(track, vm.uiState.value.unavailableAlbumTrack)

        vm.dismissUnavailableAlbum()
        assertNull(vm.uiState.value.unavailableAlbumTrack)
    }

    @Test
    fun loadLyricsForTrack_preservesLoadedLyricsWhenReinvokedForSameTrack() = runBlocking {
        var fetchCalls = 0
        val expected = LyricsResult(
            lines = listOf(LyricLine(0L, "Steady chorus")),
            plainLyrics = "Steady chorus",
            isSynced = true
        )
        val vm = MusicPlayerViewModel(
            ioDispatcher = Dispatchers.Unconfined,
            scopeOverride = immediateScope,
            fetchLyrics = { _, _, _ ->
                fetchCalls++
                expected
            },
            getOffsetFn = { 0L },
            getRomanizeModeFn = { LyricsRomanizeMode.BOTH }
        )

        val track = sampleTrack("trackA12345")
        vm.loadLyricsForTrack(track, durationSeconds = 180, context = null)
        assertEquals(1, fetchCalls)
        assertEquals(expected, vm.uiState.value.lyricsResult)

        // Second invocation for same track ID (e.g., recomposition) must not clear or re-fetch
        vm.loadLyricsForTrack(track, durationSeconds = 180, context = null)
        assertEquals(1, fetchCalls)
        assertEquals(expected, vm.uiState.value.lyricsResult)
        assertFalse(vm.uiState.value.isLoadingLyrics)
    }
}
