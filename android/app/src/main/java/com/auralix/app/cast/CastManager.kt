package com.auralix.app.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.images.WebImage
import com.auralix.app.data.ArtworkUrlHelper
import com.auralix.app.data.UserDataRepository
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Manages the Google Cast SDK lifecycle, session events, and media casting
 * to connected Cast devices without breaking local playback when unavailable.
 */
object CastManager {
    private const val TAG = "CastManager"

    private val _isSdkAvailable = MutableStateFlow(false)
    val isSdkAvailable: StateFlow<Boolean> = _isSdkAvailable.asStateFlow()

    private val _castState = MutableStateFlow(CastState.NO_DEVICES_AVAILABLE)
    val castState: StateFlow<Int> = _castState.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var castContext: CastContext? = null
    private var initialized = false
    private var playbackStateProvider: (() -> Pair<VideoItem?, Float>)? = null

    fun setPlaybackStateProvider(provider: () -> Pair<VideoItem?, Float>) {
        playbackStateProvider = provider
    }

    private val castStateListener = CastStateListener { state ->
        _castState.value = state
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            _statusMessage.value = "Connecting..."
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            _isConnected.value = true
            _connectedDeviceName.value = session.castDevice?.friendlyName ?: "Cast Device"
            _statusMessage.value = "Connected to ${_connectedDeviceName.value}"
            val (track, positionSec) = playbackStateProvider?.invoke() ?: (null to 0f)
            if (track != null) {
                castTrack(track, positionSec)
            }
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _isConnected.value = false
            _connectedDeviceName.value = null
            _statusMessage.value = "Unable to start Cast session (code $error)"
        }

        override fun onSessionEnding(session: CastSession) {}

        override fun onSessionEnded(session: CastSession, error: Int) {
            _isConnected.value = false
            _connectedDeviceName.value = null
            _statusMessage.value = null
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {}

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            _isConnected.value = true
            _connectedDeviceName.value = session.castDevice?.friendlyName ?: "Cast Device"
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _isConnected.value = false
            _connectedDeviceName.value = null
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            _isConnected.value = false
        }
    }

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        try {
            CastContext.getSharedInstance(context.applicationContext, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { ctx ->
                    castContext = ctx
                    _isSdkAvailable.value = true
                    _castState.value = ctx.castState
                    val current = ctx.sessionManager.currentCastSession
                    _isConnected.value = current?.isConnected == true
                    _connectedDeviceName.value = current?.castDevice?.friendlyName
                    ctx.addCastStateListener(castStateListener)
                    ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                }
                .addOnFailureListener { err ->
                    Log.w(TAG, "CastContext unavailable: ${err.message}")
                    _isSdkAvailable.value = false
                }
        } catch (e: Exception) {
            Log.w(TAG, "Cast SDK initialization skipped: ${e.message}")
            _isSdkAvailable.value = false
        }
    }

    fun getCastContextOrNull(): CastContext? = castContext

    fun castTrack(track: VideoItem, startSeconds: Float = 0f) {
        val session = castContext?.sessionManager?.currentCastSession ?: return
        if (!session.isConnected) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val streamFormat = UserDataRepository.fetchRealYouTubeAudioFormat(track.id)
                val streamUrl = streamFormat?.url
                if (streamUrl.isNullOrBlank()) {
                    withContext(Dispatchers.Main) {
                        _statusMessage.value = "No castable stream found for ${track.title}"
                    }
                    return@launch
                }

                val mimeType = streamFormat.mimeType.substringBefore(";").ifBlank { "audio/mp4" }
                val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                    putString(MediaMetadata.KEY_TITLE, track.title)
                    putString(MediaMetadata.KEY_ARTIST, track.artist.ifBlank { track.channelName })
                    if (track.album.isNotBlank() && !track.album.equals("Single", true)) {
                        putString(MediaMetadata.KEY_ALBUM_TITLE, track.album)
                    }
                    val thumb = ArtworkUrlHelper.getHighResArtworkUrl(track.thumbnailUrl, track.id)
                    if (thumb.isNotBlank()) {
                        addImage(WebImage(Uri.parse(thumb)))
                    }
                }

                val mediaInfo = MediaInfo.Builder(streamUrl)
                    .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                    .setContentType(mimeType)
                    .setMetadata(metadata)
                    .build()

                val loadRequest = MediaLoadRequestData.Builder()
                    .setMediaInfo(mediaInfo)
                    .setAutoplay(true)
                    .setCurrentTime((startSeconds * 1000L).toLong().coerceAtLeast(0L))
                    .build()

                withContext(Dispatchers.Main) {
                    session.remoteMediaClient?.load(loadRequest)
                    _statusMessage.value = "Casting ${track.title} to ${_connectedDeviceName.value ?: "Cast Device"}"
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to cast track: ${e.message}")
            }
        }
    }

    fun toggleRemotePlayPause(play: Boolean) {
        val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        if (play) client.play() else client.pause()
    }

    fun seekRemote(seconds: Float) {
        val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        val options = com.google.android.gms.cast.MediaSeekOptions.Builder()
            .setPosition((seconds * 1000L).toLong().coerceAtLeast(0L))
            .build()
        client.seek(options)
    }

    fun disconnect() {
        try {
            castContext?.sessionManager?.endCurrentSession(true)
            _isConnected.value = false
            _connectedDeviceName.value = null
            _statusMessage.value = null
        } catch (e: Exception) {
            Log.w(TAG, "Error ending Cast session: ${e.message}")
        }
    }
}
