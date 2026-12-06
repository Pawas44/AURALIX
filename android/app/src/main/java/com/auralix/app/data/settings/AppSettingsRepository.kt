package com.auralix.app.data.settings

import android.content.Context
import android.content.SharedPreferences
import com.auralix.app.service.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppSettingsRepository {
    private const val PREFS_NAME = "auralix_app_settings"
    private const val KEY_AUTOPLAY = "autoplay"
    private const val KEY_DONT_REPEAT = "dont_repeat_suggestions"
    private const val KEY_STREAMING_QUALITY = "streaming_quality"
    private const val KEY_DOWNLOAD_QUALITY = "download_quality"
    private const val KEY_VOLUME_LEVELING = "volume_leveling"
    private const val KEY_SLEEP_TIMER_FADE_OUT = "sleep_timer_fade_out"

    private var prefs: SharedPreferences? = null

    val isAutoplay: StateFlow<Boolean> get() = PlaybackController.isAutoplayEnabled

    private val _dontRepeatSuggestions = MutableStateFlow(true)
    val dontRepeatSuggestions: StateFlow<Boolean> = _dontRepeatSuggestions.asStateFlow()

    private val _streamingQuality = MutableStateFlow("Lossless")
    val streamingQuality: StateFlow<String> = _streamingQuality.asStateFlow()

    private val _downloadQuality = MutableStateFlow("High")
    val downloadQuality: StateFlow<String> = _downloadQuality.asStateFlow()

    private val _volumeLeveling = MutableStateFlow("Normal")
    val volumeLeveling: StateFlow<String> = _volumeLeveling.asStateFlow()

    private val _sleepTimerFadeOut = MutableStateFlow(true)
    val isSleepTimerFadeOut: StateFlow<Boolean> = _sleepTimerFadeOut.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val ap = sp.getBoolean(KEY_AUTOPLAY, true)
        PlaybackController.setAutoplay(ap)

        _dontRepeatSuggestions.value = sp.getBoolean(KEY_DONT_REPEAT, true)
        _streamingQuality.value = sp.getString(KEY_STREAMING_QUALITY, "Lossless") ?: "Lossless"
        _downloadQuality.value = sp.getString(KEY_DOWNLOAD_QUALITY, "High") ?: "High"
        _volumeLeveling.value = sp.getString(KEY_VOLUME_LEVELING, "Normal") ?: "Normal"
        _sleepTimerFadeOut.value = sp.getBoolean(KEY_SLEEP_TIMER_FADE_OUT, true)
        applyStreamingQuality(_streamingQuality.value)
        val savedVideoQuality = sp.getString("playback_video_quality", "Auto (1080p)") ?: "Auto (1080p)"
        PlaybackController.setPlaybackQuality(savedVideoQuality)
        applyVolumeLeveling(_volumeLeveling.value)
    }

    fun setAutoplay(enabled: Boolean) {
        PlaybackController.setAutoplay(enabled)
        prefs?.edit()?.putBoolean(KEY_AUTOPLAY, enabled)?.apply()
    }

    fun setDontRepeatSuggestions(enabled: Boolean) {
        _dontRepeatSuggestions.value = enabled
        prefs?.edit()?.putBoolean(KEY_DONT_REPEAT, enabled)?.apply()
    }

    fun setStreamingQuality(quality: String) {
        _streamingQuality.value = quality
        prefs?.edit()?.putString(KEY_STREAMING_QUALITY, quality)?.apply()
        applyStreamingQuality(quality)
    }

    private fun applyStreamingQuality(quality: String) {
        if (prefs?.contains("playback_video_quality") != true) {
            when (quality.lowercase()) {
                "low" -> PlaybackController.setPlaybackQuality("360p")
                "medium" -> PlaybackController.setPlaybackQuality("480p")
                "high" -> PlaybackController.setPlaybackQuality("720p")
                else -> PlaybackController.setPlaybackQuality("Auto (1080p)")
            }
        }
    }

    fun setVideoResolutionQuality(quality: String) {
        prefs?.edit()?.putString("playback_video_quality", quality)?.apply()
        PlaybackController.setPlaybackQuality(quality)
    }

    fun setDownloadQuality(quality: String) {
        _downloadQuality.value = quality
        prefs?.edit()?.putString(KEY_DOWNLOAD_QUALITY, quality)?.apply()
    }

    fun setVolumeLeveling(level: String) {
        _volumeLeveling.value = level
        prefs?.edit()?.putString(KEY_VOLUME_LEVELING, level)?.apply()
        applyVolumeLeveling(level)
    }

    fun setSleepTimerFadeOut(enabled: Boolean) {
        _sleepTimerFadeOut.value = enabled
        prefs?.edit()?.putBoolean(KEY_SLEEP_TIMER_FADE_OUT, enabled)?.apply()
    }

    private fun applyVolumeLeveling(level: String) {
        when (level.lowercase()) {
            "off" -> PlaybackController.setVolumeLevel(1.0f)
            "quiet" -> PlaybackController.setVolumeLevel(0.72f)
            "normal" -> PlaybackController.setVolumeLevel(0.88f)
            "loud" -> PlaybackController.setVolumeLevel(1.0f)
        }
    }
}
