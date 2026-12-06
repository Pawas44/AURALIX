package com.auralix.app.data.artwork

import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.request.SuccessResult

object ArtworkUrlHelper {

    /**
     * Transforms any thumbnail / album art URL into its highest possible reliable resolution.
     * - Apple / iTunes CDN (mzstatic.com): upgrades /\d+x\d+bb to /800x800bb crisp square studio art.
     * - Spotify CDN (scdn.co): upgrades 64px/300px hashes (4851/1e02) to 640px (b273).
     * - YouTube Music (Google User Content / GGPHT): uses =w800-h800-l90-rj (with =w544 fallback in interceptor).
     * - YouTube Video Thumbnails: clean https://i.ytimg.com/vi/<videoId>/hqdefault.jpg without expired session params.
     */
    fun getHighResArtworkUrl(url: String?, videoId: String = ""): String {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank() || raw.equals("null", ignoreCase = true)) {
            return if (videoId.isNotBlank()) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else ""
        }

        val cleanUrl = if (raw.startsWith("//")) "https:$raw" else raw

        // 0. Apple Music / iTunes CDN high-resolution studio artwork
        if (cleanUrl.contains("mzstatic.com")) {
            return cleanUrl.replace(Regex("""/\d+x\d+bb"""), "/800x800bb")
        }

        // 0b. Spotify CDN album artwork upgrade (300x300 / 64x64 -> 640x640 HD)
        if (cleanUrl.contains("scdn.co/image/ab67616d0000")) {
            return cleanUrl
                .replace("ab67616d00001e02", "ab67616d0000b273")
                .replace("ab67616d00004851", "ab67616d0000b273")
        }

        // 1. Google User Content / YouTube Music Album Cover CDN
        if (cleanUrl.contains("googleusercontent.com") || cleanUrl.contains("ggpht.com")) {
            val base = cleanUrl.substringBefore("?")
            if (base.contains(Regex("=w\\d+-h\\d+"))) {
                return base.replace(Regex("=w\\d+-h\\d+[^?#]*"), "=w800-h800-l90-rj")
            }
            if (base.contains(Regex("=s\\d+"))) {
                return base.replace(Regex("=s\\d+[^?#]*"), "=s800-c-k-no-rj")
            }
            if (!base.contains("=")) {
                return "$base=w800-h800-l90-rj"
            }
            return base
        }

        // 2. YouTube Thumbnail URLs
        if (cleanUrl.contains("ytimg.com") || cleanUrl.contains("youtube.com")) {
            val extractedId = if (videoId.isNotBlank()) {
                videoId
            } else {
                val match = Regex("""/vi(?:_webp)?/([a-zA-Z0-9_-]{11})/""").find(cleanUrl)
                match?.groupValues?.get(1).orEmpty()
            }

            if (extractedId.isNotBlank()) {
                return "https://i.ytimg.com/vi/$extractedId/hqdefault.jpg"
            }
            return cleanUrl.substringBefore("?")
        }

        return cleanUrl
    }
}

/**
 * Coil Interceptor that guarantees high-resolution artwork loading with automatic fallback
 * if YouTube, iTunes, or Google CDN fails for upgraded resolution params.
 */
class HighQualityArtworkInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data
        if (data is String && data.isNotBlank()) {
            val highResUrl = ArtworkUrlHelper.getHighResArtworkUrl(data)
            val modifiedRequest = if (highResUrl != data) {
                request.newBuilder().data(highResUrl).build()
            } else {
                request
            }

            val result = chain.proceed(modifiedRequest)

            if (result is ErrorResult) {
                val currentData = modifiedRequest.data as? String ?: ""

                // 0. For Google CDN w800 failure, gracefully step down to standard w544
                if (currentData.contains("w800-h800")) {
                    val w544Url = currentData.replace("w800-h800", "w544-h544")
                    val w544Result = chain.proceed(request.newBuilder().data(w544Url).build())
                    if (w544Result is SuccessResult) return w544Result
                }

                // 1. For mzstatic 800x800 failure, step down to 600x600
                if (currentData.contains("mzstatic.com") && currentData.contains("/800x800bb")) {
                    val w600 = currentData.replace("/800x800bb", "/600x600bb")
                    val w600Res = chain.proceed(request.newBuilder().data(w600).build())
                    if (w600Res is SuccessResult) return w600Res
                }

                // 2. Fallback: Retry with clean hqdefault.jpg / mqdefault.jpg if ytimg
                val match = Regex("""/vi(?:_webp)?/([a-zA-Z0-9_-]{11})/""").find(currentData)
                val vid = match?.groupValues?.get(1)
                if (!vid.isNullOrBlank()) {
                    val fallbackHq = "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                    if (fallbackHq != currentData) {
                        val hqResult = chain.proceed(request.newBuilder().data(fallbackHq).build())
                        if (hqResult is SuccessResult) return hqResult
                    }
                    val fallbackMq = "https://i.ytimg.com/vi/$vid/mqdefault.jpg"
                    val mqResult = chain.proceed(request.newBuilder().data(fallbackMq).build())
                    if (mqResult is SuccessResult) return mqResult
                }

                // 3. Fallback: For Google User Content / GGPHT, try unscaled raw URL
                if (currentData.contains("googleusercontent.com") || currentData.contains("ggpht.com")) {
                    val rawGoogleUrl = currentData.substringBefore("=")
                    if (rawGoogleUrl.isNotBlank() && rawGoogleUrl != currentData) {
                        val rawResult = chain.proceed(request.newBuilder().data(rawGoogleUrl).build())
                        if (rawResult is SuccessResult) return rawResult
                    }
                }

                // 4. Fallback: Retry with original unmodified URL if different
                if (data != currentData) {
                    val originalResult = chain.proceed(request.newBuilder().data(data).build())
                    if (originalResult is SuccessResult) return originalResult
                }
            }
            return result
        }
        return chain.proceed(request)
    }
}
