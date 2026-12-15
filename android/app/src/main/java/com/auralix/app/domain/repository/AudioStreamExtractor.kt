package com.auralix.app.domain.repository

data class AudioStreamFormat(
    val url: String,
    val contentLength: Long,
    val mimeType: String,
    val bitrate: Int,
    val userAgent: String = "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip",
    val clientName: String = "",
    val isMuxed: Boolean = false,
    val referer: String = "",
    val origin: String = ""
)

/**
 * Domain contract for extracting direct playable audio/muxed streams for offline download or Cast.
 */
interface AudioStreamExtractor {
    suspend fun fetchMuxedFormat(videoId: String): AudioStreamFormat?
    suspend fun fetchBestAudioFormat(videoId: String): AudioStreamFormat?
}
