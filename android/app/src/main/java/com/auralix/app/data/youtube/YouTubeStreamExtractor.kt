package com.auralix.app.data.youtube

import android.content.Context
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
 * InnerTube `/youtubei/v1/player` audio stream extraction with BotGuard `WEB_REMIX` primary resolution
 * and visitorData-authenticated `ANDROID_VR`, `IOS`, and `ANDROID` fallbacks.
 */
object YouTubeStreamExtractor : AudioStreamExtractor {

    @Volatile
    private var cachedVisitorData: String = ""

    private fun fetchVisitorData(): String? {
        cachedVisitorData.takeIf { it.isNotBlank() }?.let { return it }
        var conn: HttpURLConnection? = null
        return try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250312.04.00")
                    })
                })
            }
            conn = (URL("https://www.youtube.com/youtubei/v1/visitor_id").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                val vd = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    .optJSONObject("responseContext")
                    ?.optString("visitorData")
                    ?.takeIf { it.isNotBlank() }
                if (vd != null) cachedVisitorData = vd
                vd
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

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
        visitorData: String? = null,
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
                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                if (androidSdkVersion != null) put("androidSdkVersion", androidSdkVersion)
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().apply { put("client", clientObj) })
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }
            conn = (URL("https://www.youtube.com/youtubei/v1/player").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                this.connectTimeout = connectTimeoutMs
                this.readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("X-YouTube-Client-Name", clientId)
                setRequestProperty("X-YouTube-Client-Version", clientVersion)
                if (!visitorData.isNullOrBlank()) {
                    setRequestProperty("X-Goog-Visitor-Id", visitorData)
                }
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
        val vd = fetchVisitorData()
        val clients = listOf(
            Triple("ANDROID_VR", "1.65.10", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"),
            Triple("ANDROID", "20.10.38", "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip")
        )
        for ((cName, cVer, ua) in clients) {
            var conn: HttpURLConnection? = null
            try {
                val cId = if (cName == "ANDROID_VR") "28" else "3"
                val clientObj = JSONObject().apply {
                    put("clientName", cName)
                    put("clientVersion", cVer)
                    put("clientId", cId)
                    put("osName", "Android")
                    put("osVersion", if (cName == "ANDROID_VR") "12L" else "11")
                    put("androidSdkVersion", if (cName == "ANDROID_VR") "32" else "30")
                    if (!vd.isNullOrBlank()) put("visitorData", vd)
                    put("hl", "en")
                    put("gl", "US")
                }
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("context", JSONObject().apply { put("client", clientObj) })
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                }
                conn = (URL("https://www.youtube.com/youtubei/v1/player").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", ua)
                    setRequestProperty("X-YouTube-Client-Name", cId)
                    setRequestProperty("X-YouTube-Client-Version", cVer)
                    if (!vd.isNullOrBlank()) setRequestProperty("X-Goog-Visitor-Id", vd)
                }
                conn.outputStream.use { os -> os.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val formats = root.optJSONObject("streamingData")?.optJSONArray("formats")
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
                                    userAgent = ua,
                                    clientName = cName,
                                    isMuxed = true
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("YouTubeStreamExtractor", "fetchMuxedFormat18 ($cName) error: ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }
        null
    }

    /**
     * Collects deduplicated stream candidates across `WEB_REMIX` (BotGuard + yt.solver) and
     * visitorData-enabled fallback clients (`ANDROID_VR`, `IOS`, `ANDROID`).
     */
    suspend fun fetchAllCandidateAudioFormats(
        videoId: String,
        context: Context? = null
    ): List<AudioStreamFormat> = withContext(Dispatchers.IO) {
        val results = mutableListOf<AudioStreamFormat>()
        val seenUrls = hashSetOf<String>()

        fun addUnique(fmt: AudioStreamFormat?) {
            if (fmt != null && fmt.url.isNotBlank() && seenUrls.add(fmt.url)) {
                results.add(fmt)
            }
        }

        // Priority 1: WEB_REMIX with BotGuard PoToken + AST cipher/n solver (full unthrottled audio)
        val webRemixFormats = YouTubeBotGuardRuntime.resolveWebRemixFormats(
            videoId = videoId,
            downloadQuality = AppSettingsRepository.downloadQuality.value,
            context = context
        )
        webRemixFormats.forEach { addUnique(it) }

        // Priority 2: Direct mobile InnerTube fallbacks with visitorData
        val vd = fetchVisitorData()
        addUnique(
            tryPlayerClient(
                videoId = videoId,
                clientName = "ANDROID_VR",
                clientVersion = "1.65.10",
                clientId = "28",
                osName = "Android",
                osVersion = "12L",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                androidSdkVersion = "32",
                visitorData = vd
            )
        )
        addUnique(
            tryPlayerClient(
                videoId = videoId,
                clientName = "IOS",
                clientVersion = "21.03.3",
                clientId = "5",
                osName = "iPadOS",
                osVersion = "17.7.10.21H450",
                deviceMake = "Apple",
                deviceModel = "iPad7,6",
                userAgent = "com.google.ios.youtube/21.03.3 (iPad7,6; U; CPU iPadOS 17_7_10 like Mac OS X; en-US)",
                visitorData = vd
            )
        )
        addUnique(
            tryPlayerClient(
                videoId = videoId,
                clientName = "ANDROID",
                clientVersion = "20.10.38",
                clientId = "3",
                osName = "Android",
                osVersion = "11",
                deviceMake = "Google",
                deviceModel = "Pixel 7",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
                androidSdkVersion = "30",
                visitorData = vd
            )
        )

        if (results.isEmpty()) {
            android.util.Log.e("YouTubeStreamExtractor", "All audio format clients failed for $videoId")
        }
        results
    }

    suspend fun fetchRealYouTubeAudioFormat(videoId: String): AudioStreamFormat? = withContext(Dispatchers.IO) {
        fetchAllCandidateAudioFormats(videoId).firstOrNull()
    }
}
