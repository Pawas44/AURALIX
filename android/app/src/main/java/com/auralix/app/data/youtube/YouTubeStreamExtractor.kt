package com.auralix.app.data.youtube

import com.auralix.app.data.settings.AppSettingsRepository
import com.auralix.app.domain.repository.AudioStreamExtractor
import com.auralix.app.domain.repository.AudioStreamFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * InnerTube `/youtubei/v1/player` audio stream extraction across ANDROID, IOS, ANDROID_VR, and ANDROID_MUSIC clients.
 */
object YouTubeStreamExtractor : AudioStreamExtractor {

    override suspend fun fetchMuxedFormat(videoId: String): AudioStreamFormat? = fetchMuxedFormat18(videoId)

    override suspend fun fetchBestAudioFormat(videoId: String): AudioStreamFormat? = fetchRealYouTubeAudioFormat(videoId)

    /**
     * Tries to extract a usable stream URL from a `signatureCipher` query string (`s=...&sp=...&url=...`).
     */
    fun parseSignatureCipher(cipherStr: String): String? {
        return try {
            val params = cipherStr.split("&").associate { part ->
                val kv = part.split("=", limit = 2)
                if (kv.size == 2) {
                    URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv[1], "UTF-8")
                } else {
                    kv[0] to ""
                }
            }
            val url = params["url"]
            if (!url.isNullOrBlank() && url.startsWith("http")) url else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Evaluates whether a candidate adaptive audio format should replace [currentBest] under [downloadQuality].
     */
    fun shouldSelectAudioFormat(
        currentBest: AudioStreamFormat?,
        candidateMime: String,
        candidateBitrate: Int,
        downloadQuality: String
    ): Boolean {
        val isMp4 = candidateMime.contains("mp4") || candidateMime.contains("m4a") || candidateMime.contains("aac")
        val currentIsMp4 = currentBest?.mimeType?.let {
            it.contains("mp4") || it.contains("m4a") || it.contains("aac")
        } ?: false

        return when (downloadQuality.lowercase()) {
            "low" -> {
                currentBest == null || (candidateBitrate in 40_000..128_000 && currentBest.bitrate > candidateBitrate)
            }
            "medium" -> {
                currentBest == null || (candidateBitrate in 110_000..192_000)
            }
            else -> {
                when {
                    currentBest == null -> true
                    isMp4 && !currentIsMp4 -> true
                    isMp4 && currentIsMp4 && candidateBitrate > currentBest.bitrate -> true
                    !isMp4 && !currentIsMp4 && candidateBitrate > currentBest.bitrate -> true
                    else -> false
                }
            }
        }
    }

    private fun tryPlayerClient(
        videoId: String,
        clientName: String,
        clientVersion: String,
        clientId: String,
        osName: String,
        osVersion: String,
        deviceMake: String,
        deviceModel: String,
        userAgent: String,
        androidSdkVersion: String? = null,
        connectTimeoutMs: Int = 10000,
        readTimeoutMs: Int = 15000
    ): AudioStreamFormat? {
        var conn: HttpURLConnection? = null
        return try {
            val clientObj = JSONObject().apply {
                put("clientName", clientName)
                put("clientVersion", clientVersion)
                put("clientId", clientId)
                put("osName", osName)
                put("osVersion", osVersion)
                put("deviceMake", deviceMake)
                put("deviceModel", deviceModel)
                put("hl", "en")
                put("gl", "US")
                if (androidSdkVersion != null) put("androidSdkVersion", androidSdkVersion)
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().apply { put("client", clientObj) })
            }
            conn = (URL("https://www.youtube.com/youtubei/v1/player").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                this.connectTimeout = connectTimeoutMs
                this.readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", userAgent)
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode in 200..299) {
                val respText = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(respText)
                val streamingData = root.optJSONObject("streamingData")

                var bestFormat: AudioStreamFormat? = null
                val dlQuality = AppSettingsRepository.downloadQuality.value

                val adaptiveFormats = streamingData?.optJSONArray("adaptiveFormats")
                if (adaptiveFormats != null) {
                    for (i in 0 until adaptiveFormats.length()) {
                        val fmt = adaptiveFormats.optJSONObject(i) ?: continue
                        val mime = fmt.optString("mimeType", "")
                        if (!mime.startsWith("audio/")) continue

                        var audioUrl = fmt.optString("url", "")
                        val bitrate = fmt.optInt("bitrate", 0)
                        val clen = fmt.optLong("contentLength", 0L)

                        if (audioUrl.isBlank()) {
                            val cipher = fmt.optString("signatureCipher", "")
                            if (cipher.isNotBlank()) {
                                audioUrl = parseSignatureCipher(cipher) ?: ""
                            }
                        }

                        if (audioUrl.isNotBlank() && shouldSelectAudioFormat(bestFormat, mime, bitrate, dlQuality)) {
                            bestFormat = AudioStreamFormat(
                                url = audioUrl,
                                contentLength = clen,
                                mimeType = mime,
                                bitrate = bitrate,
                                userAgent = userAgent,
                                clientName = clientName,
                                isMuxed = false
                            )
                        }
                    }
                }

                if (bestFormat == null) {
                    val formats = streamingData?.optJSONArray("formats")
                    if (formats != null) {
                        for (i in 0 until formats.length()) {
                            val fmt = formats.optJSONObject(i) ?: continue
                            val itag = fmt.optInt("itag", 0)
                            var streamUrl = fmt.optString("url", "")
                            if (streamUrl.isBlank()) {
                                val cipher = fmt.optString("signatureCipher", "")
                                if (cipher.isNotBlank()) {
                                    streamUrl = parseSignatureCipher(cipher) ?: ""
                                }
                            }
                            if (streamUrl.isNotBlank() && (itag == 18 || itag == 22)) {
                                bestFormat = AudioStreamFormat(
                                    url = streamUrl,
                                    contentLength = fmt.optLong("contentLength", 0L),
                                    mimeType = fmt.optString("mimeType", "video/mp4"),
                                    bitrate = fmt.optInt("bitrate", 0),
                                    userAgent = userAgent,
                                    clientName = clientName,
                                    isMuxed = true
                                )
                                break
                            }
                        }
                    }
                }

                if (bestFormat != null) {
                    android.util.Log.d(
                        "YouTubeStreamExtractor",
                        "Audio stream found via $clientName for $videoId, isMuxed=${bestFormat.isMuxed}, bitrate=${bestFormat.bitrate}"
                    )
                    return bestFormat
                }
            }
            null
        } catch (e: Exception) {
            android.util.Log.w("YouTubeStreamExtractor", "tryPlayerClient $clientName failed for $videoId: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun fetchMuxedFormat18(videoId: String): AudioStreamFormat? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val clientObj = JSONObject().apply {
                put("clientName", "ANDROID")
                put("clientVersion", "21.03.38")
                put("clientId", "3")
                put("osName", "Android")
                put("osVersion", "14")
                put("hl", "en")
                put("gl", "US")
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().apply { put("client", clientObj) })
            }
            conn = (URL("https://www.youtube.com/youtubei/v1/player").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip")
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode in 200..299) {
                val respText = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(respText)
                val streamingData = root.optJSONObject("streamingData")
                val formats = streamingData?.optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val fmt = formats.optJSONObject(i) ?: continue
                        val itag = fmt.optInt("itag", 0)
                        val url = fmt.optString("url", "")
                        if (url.isNotBlank() && (itag == 18 || itag == 22)) {
                            return@withContext AudioStreamFormat(
                                url = url,
                                contentLength = fmt.optLong("contentLength", 0L),
                                mimeType = fmt.optString("mimeType", "video/mp4"),
                                bitrate = fmt.optInt("bitrate", 0),
                                userAgent = "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip",
                                clientName = "ANDROID",
                                isMuxed = true
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("YouTubeStreamExtractor", "fetchMuxedFormat18 error: ${e.message}")
        } finally {
            conn?.disconnect()
        }
        null
    }

    suspend fun fetchRealYouTubeAudioFormat(videoId: String): AudioStreamFormat? = withContext(Dispatchers.IO) {
        tryPlayerClient(
            videoId = videoId,
            clientName = "ANDROID",
            clientVersion = "21.03.38",
            clientId = "3",
            osName = "Android",
            osVersion = "14",
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            androidSdkVersion = "34",
            userAgent = "com.google.android.youtube/21.03.38 (Linux; U; Android 14) gzip"
        )?.let { return@withContext it }

        tryPlayerClient(
            videoId = videoId,
            clientName = "IOS",
            clientVersion = "21.03.3",
            clientId = "5",
            osName = "iPadOS",
            osVersion = "17.7.10.21H450",
            deviceMake = "Apple",
            deviceModel = "iPad7,6",
            userAgent = "com.google.ios.youtube/21.03.3 (iPad7,6; U; CPU iPadOS 17_7_10 like Mac OS X; en-US)"
        )?.let { return@withContext it }

        tryPlayerClient(
            videoId = videoId,
            clientName = "ANDROID_VR",
            clientVersion = "1.65.10",
            clientId = "28",
            osName = "Android",
            osVersion = "12L",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            androidSdkVersion = "32",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        )?.let { return@withContext it }

        tryPlayerClient(
            videoId = videoId,
            clientName = "ANDROID_MUSIC",
            clientVersion = "7.27.52",
            clientId = "21",
            osName = "Android",
            osVersion = "14",
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            androidSdkVersion = "34",
            userAgent = "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 14; Pixel 8 Build/UQ1A.240605.009) gzip"
        )?.let { return@withContext it }

        android.util.Log.e("YouTubeStreamExtractor", "All audio format clients failed for $videoId")
        null
    }
}
