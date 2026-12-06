package com.auralix.app.playback.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import com.auralix.app.audio.EqualizerEngine
import com.auralix.app.data.GhostCacheEngine
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs

/**
 * Coordinates online WebView playback and offline MediaPlayer playback
 * with strict mutual exclusion so two audio sources never play concurrently.
 */
class AudioPlayerEngine(
    private val onOfflineModeChanged: (Boolean) -> Unit
) {
    private val audioEngineLock = Any()

    private var webViewCommandListener: ((String) -> Unit)? = null
    private var offlineTickerJob: Job? = null
    private var offlineMediaPlayer: MediaPlayer? = null
    private var offlineFileInputStream: FileInputStream? = null

    @Volatile
    var isOfflineModeActive: Boolean = false
        private set

    fun setCommandListener(listener: ((String) -> Unit)?) {
        webViewCommandListener = listener
    }

    fun sendCommand(command: String) {
        try {
            webViewCommandListener?.invoke(command)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun startOnlineTrack(videoId: String) {
        synchronized(audioEngineLock) {
            stopOfflineAudioOnly()
            setOfflineActive(false)
            sendCommand("loadVideo('$videoId')")
            sendCommand("setPlaybackState(true)")
        }
    }

    fun startOfflineTrack(
        context: Context,
        track: VideoItem,
        resolvedId: String?,
        isLoopEnabled: Boolean,
        isPlayingProvider: () -> Boolean,
        currentDurationProvider: () -> Float,
        onPrepared: (durationSec: Float) -> Unit,
        onProgressTick: (positionSec: Float, durationSec: Float) -> Unit,
        onSeekComplete: (positionSec: Float) -> Unit,
        onCompletion: () -> Unit,
        onFallbackOnline: (videoId: String) -> Unit
    ) {
        synchronized(audioEngineLock) {
            stopOfflineAudioOnly()
            sendCommand("stopVideo()")
            sendCommand("setPlaybackState(false)")
            setOfflineActive(true)

            val candidateIds = listOfNotNull(track.id, resolvedId).distinct()
            try {
                val downloadsDir = File(context.filesDir, "downloads")
                val downloadedFile = candidateIds.flatMap { cid ->
                    listOf(
                        File(downloadsDir, "$cid.m4a"),
                        File(downloadsDir, "$cid.mp4"),
                        File(downloadsDir, "$cid.webm")
                    )
                }.firstOrNull { it.exists() && it.length() > 20_000L }

                val audioFile = downloadedFile ?: candidateIds.firstNotNullOfOrNull { cid ->
                    GhostCacheEngine.getCachedFile(context, cid)
                }

                if (audioFile == null) {
                    setOfflineActive(false)
                    val fallbackId = resolvedId ?: track.id
                    if (fallbackId.length == 11) {
                        sendCommand("loadVideo('$fallbackId')")
                        sendCommand("setPlaybackState(true)")
                        onFallbackOnline(fallbackId)
                    }
                    return
                }

                try { offlineFileInputStream?.close() } catch (_: Exception) {}
                val fis = FileInputStream(audioFile)
                offlineFileInputStream = fis

                val mp = MediaPlayer()
                offlineMediaPlayer = mp
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                mp.setDataSource(fis.fd, 0L, audioFile.length())
                EqualizerEngine.bindAudioSession(mp.audioSessionId)
                EqualizerEngine.attachAuxReverb(mp)
                mp.isLooping = isLoopEnabled

                mp.setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "Offline MediaPlayer error: what=$what, extra=$extra")
                    stopOfflinePlayback()
                    true
                }
                mp.setOnCompletionListener {
                    onCompletion()
                }
                mp.setOnSeekCompleteListener { seekedMp ->
                    try {
                        onSeekComplete(seekedMp.currentPosition / 1000f)
                    } catch (_: Exception) {}
                }
                mp.setOnPreparedListener { preparedMp ->
                    try {
                        EqualizerEngine.bindAudioSession(preparedMp.audioSessionId)
                        EqualizerEngine.attachAuxReverb(preparedMp)
                        preparedMp.start()
                        val trueDurSec = preparedMp.duration / 1000f
                        onPrepared(trueDurSec)
                        resumeOfflineTicker(isPlayingProvider, currentDurationProvider, onProgressTick)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error starting prepared MediaPlayer: ${e.message}", e)
                    }
                }
                mp.prepareAsync()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start offline MediaPlayer: ${e.message}", e)
                releaseMediaPlayerInternal()
                setOfflineActive(false)
                val fallbackId = resolvedId ?: track.id
                if (fallbackId.length == 11) {
                    sendCommand("loadVideo('$fallbackId')")
                    sendCommand("setPlaybackState(true)")
                    onFallbackOnline(fallbackId)
                }
            }
        }
    }

    fun play(
        isPlayingProvider: () -> Boolean,
        currentDurationProvider: () -> Float,
        onProgressTick: (Float, Float) -> Unit
    ) {
        if (isOfflineModeActive) {
            try { offlineMediaPlayer?.start() } catch (_: Exception) {}
            resumeOfflineTicker(isPlayingProvider, currentDurationProvider, onProgressTick)
        } else {
            sendCommand("setPlaybackState(true)")
        }
    }

    fun pause(onPositionCaptured: (Float) -> Unit) {
        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.let {
                    val cur = it.currentPosition
                    if (cur >= 0) {
                        onPositionCaptured(cur / 1000f)
                    }
                    it.pause()
                }
            } catch (_: Exception) {}
            offlineTickerJob?.cancel()
        }
        sendCommand("pauseVideo()")
        sendCommand("setPlaybackState(false)")
    }

    fun seekTo(seconds: Float) {
        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.seekTo((seconds * 1000).toInt())
            } catch (_: Exception) {}
        } else {
            sendCommand("seekTo($seconds)")
        }
    }

    fun seekBy(deltaSeconds: Int, absoluteTargetSeconds: Float) {
        if (isOfflineModeActive) {
            try {
                offlineMediaPlayer?.seekTo((absoluteTargetSeconds * 1000).toInt())
            } catch (_: Exception) {}
        } else {
            sendCommand("seekBy($deltaSeconds)")
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        if (isOfflineModeActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                offlineMediaPlayer?.let { mp ->
                    mp.playbackParams = mp.playbackParams.setSpeed(speed)
                }
            } catch (_: Exception) {}
        } else {
            sendCommand("setPlaybackRate($speed)")
        }
    }

    fun setVolumeLevel(multiplier: Float) {
        val volPercent = (multiplier * 100).toInt().coerceIn(0, 100)
        sendCommand("setVolume($volPercent)")
        try {
            val clamped = multiplier.coerceIn(0f, 1f)
            offlineMediaPlayer?.setVolume(clamped, clamped)
        } catch (_: Exception) {}
    }

    fun setLooping(enabled: Boolean) {
        try {
            offlineMediaPlayer?.isLooping = enabled
        } catch (_: Exception) {}
    }

    fun restartOfflinePlayer() {
        try {
            offlineMediaPlayer?.start()
        } catch (_: Exception) {}
    }

    fun stopOfflinePlayback() {
        synchronized(audioEngineLock) {
            setOfflineActive(false)
            EqualizerEngine.attachAuxReverb(null)
            EqualizerEngine.bindAudioSession(0)
            offlineTickerJob?.cancel()
            offlineTickerJob = null
            releaseMediaPlayerInternal()
        }
    }

    fun stopAllAudioSources() {
        synchronized(audioEngineLock) {
            sendCommand("stopVideo()")
            sendCommand("setPlaybackState(false)")
            stopOfflineAudioOnly()
        }
    }

    private fun stopOfflineAudioOnly() {
        synchronized(audioEngineLock) {
            offlineTickerJob?.cancel()
            offlineTickerJob = null
            releaseMediaPlayerInternal()
            setOfflineActive(false)
        }
    }

    private fun releaseMediaPlayerInternal() {
        try {
            offlineMediaPlayer?.apply {
                try { if (isPlaying) stop() } catch (_: Exception) {}
                try { reset() } catch (_: Exception) {}
                try { release() } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        offlineMediaPlayer = null
        try { offlineFileInputStream?.close() } catch (_: Exception) {}
        offlineFileInputStream = null
    }

    private fun setOfflineActive(active: Boolean) {
        isOfflineModeActive = active
        onOfflineModeChanged(active)
    }

    private fun resumeOfflineTicker(
        isPlayingProvider: () -> Boolean,
        currentDurationProvider: () -> Float,
        onProgressTick: (positionSec: Float, durationSec: Float) -> Unit
    ) {
        offlineTickerJob?.cancel()
        if (!isOfflineModeActive || offlineMediaPlayer == null) return

        val handler = CoroutineExceptionHandler { _, throwable ->
            Log.e(TAG, "Offline ticker exception", throwable)
        }
        offlineTickerJob = CoroutineScope(Dispatchers.Main + handler).launch {
            while (isActive && isPlayingProvider() && isOfflineModeActive) {
                delay(200L)
                val mp = offlineMediaPlayer ?: break
                try {
                    val pos = mp.currentPosition
                    val dur = mp.duration
                    val posSec = if (pos >= 0) (pos / 1000f).coerceAtLeast(0f) else -1f
                    val durSec = if (dur > 0) (dur / 1000f) else 0f
                    if (posSec >= 0f) {
                        val existingDur = currentDurationProvider()
                        val reportedDur = if (durSec > 0f && abs(existingDur - durSec) > 0.5f) durSec else 0f
                        onProgressTick(posSec, reportedDur)
                    }
                } catch (_: Exception) {}
            }
        }
    }

    companion object {
        private const val TAG = "AudioPlayerEngine"
    }
}
