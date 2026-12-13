package com.auralix.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auralix.app.data.AlbumDataRepository
import com.auralix.app.data.LyricsEngine
import com.auralix.app.data.LyricsOffsetManager
import com.auralix.app.data.LyricsResult
import com.auralix.app.data.LyricsRomanizeMode
import com.auralix.app.data.LyricsSearchResultItem
import com.auralix.app.data.UserDataRepository
import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem
import com.auralix.app.service.PlaybackController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MusicPlayerUiState(
    val lyricsTrackId: String? = null,
    val lyricsResult: LyricsResult? = null,
    val isLoadingLyrics: Boolean = false,
    val lyricsOffsetMs: Long = 0L,
    val romanizeMode: LyricsRomanizeMode = LyricsRomanizeMode.BOTH,
    val showWrongLyricsDialog: Boolean = false,
    val customLyricsQuery: String = "",
    val isSearchingCustomLyrics: Boolean = false,
    val customLyricsResults: List<LyricsSearchResultItem> = emptyList(),
    val isResolvingAlbum: Boolean = false,
    val unavailableAlbumTrack: VideoItem? = null
)

/**
 * Coordinates business logic for [com.auralix.app.ui.screens.MusicPlayerScreen]:
 * lyrics loading/retry/custom search, offset tuning, romanization mode, album resolution,
 * and playback/library actions without holding Android Views or Context references.
 */
class MusicPlayerViewModel(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scopeOverride: CoroutineScope? = null,
    private val fetchLyrics: suspend (VideoItem, Int, Context?) -> LyricsResult? = { track, durSec, ctx ->
        LyricsEngine.getLyrics(
            trackTitle = track.originalTitle.ifBlank { track.title },
            artistName = track.originalArtist.ifBlank { track.artist },
            durationSeconds = durSec,
            videoId = track.id,
            context = ctx,
            description = track.description,
            channelName = track.channelName,
            album = track.album
        )
    },
    private val searchAlternativeLyricsFn: suspend (String) -> List<LyricsSearchResultItem> = { query ->
        LyricsOffsetManager.searchAlternativeLyrics(query)
    },
    private val parseCustomLrcFn: (String, String) -> LyricsResult = { synced, plain ->
        LyricsEngine.parseCustomLrc(synced, plain)
    },
    private val saveCustomLyricsFn: (Context?, String, LyricsResult) -> Unit = { ctx, id, res ->
        if (ctx != null) LyricsEngine.saveLyricsToDisk(ctx, id, res, isUserSelected = true)
    },
    private val getOffsetFn: (String) -> Long = { id -> LyricsOffsetManager.getOffsetMs(id) },
    private val adjustOffsetFn: (String, Long) -> Long = { id, delta -> LyricsOffsetManager.adjustOffsetMs(id, delta) },
    private val resetOffsetFn: (String) -> Unit = { id -> LyricsOffsetManager.resetOffset(id) },
    private val getRomanizeModeFn: () -> LyricsRomanizeMode = { LyricsOffsetManager.getRomanizeMode() },
    private val setRomanizeModeFn: (LyricsRomanizeMode) -> Unit = { mode -> LyricsOffsetManager.setRomanizeMode(mode) },
    private val extractBestArtistFn: (VideoItem) -> String = { track ->
        LyricsEngine.extractBestArtist(
            title = track.title,
            artist = track.artist.ifBlank { track.channelName },
            description = track.description
        )
    },
    private val cleanTrackNameFn: (String) -> String = { title ->
        LyricsEngine.cleanTrackNameRaw(title).ifBlank { title }
    },
    private val resolveAlbumFn: suspend (VideoItem) -> UserPlaylist? = { track ->
        val resolved = AlbumDataRepository.resolveAlbumForTrack(track)
        resolved?.let { AlbumDataRepository.toUserPlaylist(it) }
    }
) : ViewModel() {

    @Suppress("unused")
    constructor() : this(ioDispatcher = Dispatchers.IO)

    private val _uiState = MutableStateFlow(
        MusicPlayerUiState(romanizeMode = safeGetRomanizeMode())
    )
    val uiState: StateFlow<MusicPlayerUiState> = _uiState.asStateFlow()

    private val activeScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private var lyricsJob: Job? = null
    private var albumJob: Job? = null
    private var customSearchJob: Job? = null

    private fun safeGetRomanizeMode(): LyricsRomanizeMode {
        return try {
            getRomanizeModeFn()
        } catch (_: Exception) {
            LyricsRomanizeMode.BOTH
        }
    }

    fun initLyricsPrefs(context: Context) {
        LyricsOffsetManager.init(context)
        _uiState.value = _uiState.value.copy(romanizeMode = safeGetRomanizeMode())
    }

    fun loadLyricsForTrack(
        track: VideoItem,
        durationSeconds: Int,
        context: Context?
    ) {
        val currentState = _uiState.value
        if (currentState.lyricsTrackId == track.id && (currentState.isLoadingLyrics || currentState.lyricsResult != null)) {
            return
        }
        lyricsJob?.cancel()
        val offset = try {
            getOffsetFn(track.id)
        } catch (_: Exception) {
            0L
        }
        _uiState.value = _uiState.value.copy(
            lyricsTrackId = track.id,
            lyricsOffsetMs = offset,
            isLoadingLyrics = true,
            lyricsResult = null
        )

        lyricsJob = activeScope.launch {
            val result = try {
                withContext(ioDispatcher) {
                    fetchLyrics(track, durationSeconds, context)
                }
            } catch (_: Exception) {
                null
            }
            if (_uiState.value.lyricsTrackId == track.id) {
                _uiState.value = _uiState.value.copy(
                    lyricsResult = result,
                    isLoadingLyrics = false
                )
            }
        }
    }

    fun retryLyricsIfDurationLoaded(
        track: VideoItem,
        durationSeconds: Float,
        context: Context?
    ) {
        val state = _uiState.value
        if (durationSeconds <= 15f || state.isLoadingLyrics || state.lyricsResult != null) return

        lyricsJob?.cancel()
        _uiState.value = state.copy(isLoadingLyrics = true)
        lyricsJob = activeScope.launch {
            val result = try {
                withContext(ioDispatcher) {
                    fetchLyrics(track, durationSeconds.toInt(), context)
                }
            } catch (_: Exception) {
                null
            }
            if (_uiState.value.lyricsTrackId == track.id) {
                _uiState.value = _uiState.value.copy(
                    lyricsResult = result,
                    isLoadingLyrics = false
                )
            }
        }
    }

    fun cycleRomanizeMode(): LyricsRomanizeMode {
        val nextMode = when (_uiState.value.romanizeMode) {
            LyricsRomanizeMode.BOTH -> LyricsRomanizeMode.ROMANIZED
            LyricsRomanizeMode.ROMANIZED -> LyricsRomanizeMode.NATIVE
            LyricsRomanizeMode.NATIVE -> LyricsRomanizeMode.BOTH
        }
        setRomanizeModeFn(nextMode)
        _uiState.value = _uiState.value.copy(romanizeMode = nextMode)
        return nextMode
    }

    fun adjustLyricsOffset(trackId: String, deltaMs: Long) {
        val updated = adjustOffsetFn(trackId, deltaMs)
        _uiState.value = _uiState.value.copy(lyricsOffsetMs = updated)
    }

    fun resetLyricsOffset(trackId: String) {
        resetOffsetFn(trackId)
        _uiState.value = _uiState.value.copy(lyricsOffsetMs = 0L)
    }

    fun openWrongLyricsDialog(track: VideoItem) {
        val bestArtist = extractBestArtistFn(track)
        val cleanTitle = cleanTrackNameFn(track.title)
        val initialQuery = if (bestArtist.isNotBlank()) "$cleanTitle $bestArtist".trim() else cleanTitle
        _uiState.value = _uiState.value.copy(
            customLyricsQuery = initialQuery,
            showWrongLyricsDialog = true
        )
        searchAlternativeLyrics(initialQuery)
    }

    fun openManualLyricsSearch(initialQuery: String) {
        _uiState.value = _uiState.value.copy(
            customLyricsQuery = initialQuery,
            showWrongLyricsDialog = true
        )
    }

    fun updateCustomLyricsQuery(query: String) {
        _uiState.value = _uiState.value.copy(customLyricsQuery = query)
    }

    fun searchAlternativeLyrics(query: String) {
        if (query.isBlank()) return
        customSearchJob?.cancel()
        _uiState.value = _uiState.value.copy(isSearchingCustomLyrics = true)
        customSearchJob = activeScope.launch {
            val results = try {
                withContext(ioDispatcher) {
                    searchAlternativeLyricsFn(query)
                }
            } catch (_: Exception) {
                emptyList()
            }
            _uiState.value = _uiState.value.copy(
                customLyricsResults = results,
                isSearchingCustomLyrics = false
            )
        }
    }

    fun selectCustomLyrics(
        context: Context?,
        trackId: String,
        item: LyricsSearchResultItem
    ) {
        val parsed = parseCustomLrcFn(item.syncedLyrics, item.plainLyrics)
        saveCustomLyricsFn(context, trackId, parsed)
        _uiState.value = _uiState.value.copy(
            lyricsResult = parsed,
            showWrongLyricsDialog = false
        )
    }

    fun closeWrongLyricsDialog() {
        _uiState.value = _uiState.value.copy(
            showWrongLyricsDialog = false,
            customLyricsResults = emptyList()
        )
    }

    fun openAlbumForTrack(
        track: VideoItem,
        onAlbumResolved: ((UserPlaylist) -> Unit)?
    ) {
        albumJob?.cancel()
        _uiState.value = _uiState.value.copy(isResolvingAlbum = true)
        albumJob = activeScope.launch {
            val playlist = try {
                withContext(ioDispatcher) {
                    resolveAlbumFn(track)
                }
            } catch (_: Exception) {
                null
            }
            _uiState.value = _uiState.value.copy(isResolvingAlbum = false)
            if (playlist != null && onAlbumResolved != null) {
                onAlbumResolved(playlist)
            } else {
                _uiState.value = _uiState.value.copy(unavailableAlbumTrack = track)
            }
        }
    }

    fun cancelAlbumResolution() {
        albumJob?.cancel()
        _uiState.value = _uiState.value.copy(isResolvingAlbum = false)
    }

    fun dismissUnavailableAlbum() {
        _uiState.value = _uiState.value.copy(unavailableAlbumTrack = null)
    }

    fun likeTrack(track: VideoItem): Boolean {
        return UserDataRepository.likeTrack(track)
    }

    fun toggleLike(track: VideoItem) {
        UserDataRepository.toggleLiked(track)
    }

    fun downloadTrack(context: Context, track: VideoItem) {
        UserDataRepository.startDownload(context, track)
    }

    fun toggleShuffle() {
        PlaybackController.toggleShuffle()
    }

    fun toggleLoop() {
        PlaybackController.toggleLoop()
    }

    fun seekTo(seconds: Float) {
        PlaybackController.seekTo(seconds)
    }

    fun replenishQueueIfNeeded(track: VideoItem) {
        if (!PlaybackController.isOfflineModeActive) {
            PlaybackController.replenishQueueIfNeeded(track)
        }
    }

    fun playTrackFromCarousel(track: VideoItem, queue: List<VideoItem>) {
        PlaybackController.playTrack(track, queue, preserveQueueMode = true)
    }

    fun clearSleepTimer() {
        PlaybackController.setSleepTimer(null)
    }
}
