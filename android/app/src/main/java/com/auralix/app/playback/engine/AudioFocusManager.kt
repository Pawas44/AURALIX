package com.auralix.app.playback.engine

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages system audio focus, Bluetooth/becoming-noisy disconnects,
 * and active phone-call polling so playback pauses cleanly during interruptions.
 */
class AudioFocusManager(
    private val isPlayingProvider: () -> Boolean,
    private val isOfflineModeProvider: () -> Boolean,
    private val onPlayRequested: () -> Unit,
    private val onPauseRequested: (fromUser: Boolean) -> Unit
) {
    private var appContext: Context? = null
    private var isNoisyReceiverRegistered = false
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var callMonitorJob: Job? = null

    @Volatile
    private var resumeOnFocusGain = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val am = audioManager ?: appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val inCall = isInCallMode(am)

        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPlayingProvider()) {
                    resumeOnFocusGain = true
                    onPauseRequested(false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (inCall) {
                    if (isPlayingProvider()) {
                        resumeOnFocusGain = true
                        onPauseRequested(false)
                    }
                } else if (isOfflineModeProvider()) {
                    resumeOnFocusGain = false
                    onPauseRequested(true)
                }
                // Online WebView playback intentionally ignores non-call AUDIOFOCUS_LOSS
                // because Chromium requests focus for its own audio element.
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    onPlayRequested()
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == AudioManager.ACTION_AUDIO_BECOMING_NOISY ||
                action == BluetoothDevice.ACTION_ACL_DISCONNECTED
            ) {
                onPauseRequested(true)
            }
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        registerNoisyReceiver()
        startCallMonitor()
    }

    fun clearPendingResume() {
        resumeOnFocusGain = false
    }

    fun requestAudioFocus(): Boolean {
        val ctx = appContext ?: return true
        if (audioManager == null) {
            audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }
        val am = audioManager ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val playbackAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(playbackAttributes)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            true
        }
    }

    fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (_: Exception) {
        }
    }

    private fun registerNoisyReceiver() {
        val ctx = appContext ?: return
        if (isNoisyReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            ContextCompat.registerReceiver(
                ctx,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isNoisyReceiverRegistered = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startCallMonitor() {
        callMonitorJob?.cancel()
        callMonitorJob = CoroutineScope(Dispatchers.Default).launch {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@launch
            var wasInCall = false
            while (isActive) {
                delay(500L)
                val inCall = isInCallMode(am)
                if (inCall && !wasInCall) {
                    wasInCall = true
                    if (isPlayingProvider()) {
                        resumeOnFocusGain = true
                        onPauseRequested(false)
                    }
                } else if (!inCall && wasInCall) {
                    wasInCall = false
                    if (resumeOnFocusGain) {
                        resumeOnFocusGain = false
                        onPlayRequested()
                    }
                }
            }
        }
    }

    private fun isInCallMode(am: AudioManager?): Boolean {
        if (am == null) return false
        return am.mode == AudioManager.MODE_IN_CALL ||
            am.mode == AudioManager.MODE_RINGTONE ||
            am.mode == AudioManager.MODE_IN_COMMUNICATION ||
            am.mode == AudioManager.MODE_CALL_SCREENING
    }
}
