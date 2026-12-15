package com.auralix.app.data

import com.auralix.app.data.auth.AuthRemoteDataSource
import com.auralix.app.data.lyrics.LyricsRepositoryImpl
import com.auralix.app.data.youtube.YouTubeBotGuardRuntime
import com.auralix.app.data.youtube.YouTubeStreamExtractor
import com.auralix.app.domain.repository.AudioStreamFormat
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2DataSourcesTest {

    @Test
    fun youTubeStreamExtractor_parsesSignatureCipherAndSelectsBestQuality() {
        val cipher = "s=abc123&sp=sig&url=https%3A%2F%2Fexample.com%2Faudio%3Fitag%3D140"
        val url = YouTubeStreamExtractor.parseSignatureCipher(cipher)
        assertEquals("https://example.com/audio?itag=140", url)
        assertNull(YouTubeStreamExtractor.parseSignatureCipher("s=abc&url=ftp%3A%2F%2Finvalid"))

        val webmHigh = AudioStreamFormat(
            url = "https://example.com/webm",
            contentLength = 1000L,
            mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 160_000,
            userAgent = "UA",
            clientName = "ANDROID",
            isMuxed = false
        )
        // High quality prefers mp4/m4a over webm even when webm bitrate is slightly higher
        assertTrue(
            YouTubeStreamExtractor.shouldSelectAudioFormat(
                currentBest = webmHigh,
                candidateMime = "audio/mp4; codecs=\"mp4a.40.2\"",
                candidateBitrate = 128_000,
                downloadQuality = "High"
            )
        )
        // Low quality prefers lower bitrate inside 40k-128k range
        assertTrue(
            YouTubeStreamExtractor.shouldSelectAudioFormat(
                currentBest = webmHigh,
                candidateMime = "audio/webm",
                candidateBitrate = 64_000,
                downloadQuality = "Low"
            )
        )
        assertFalse(
            YouTubeStreamExtractor.shouldSelectAudioFormat(
                currentBest = AudioStreamFormat("u", 10L, "audio/mp4", 64_000, "UA", "IOS", false),
                candidateMime = "audio/mp4",
                candidateBitrate = 128_000,
                downloadQuality = "Low"
            )
        )
    }

    @Test
    fun lyricsRepositoryImpl_parsesCustomSyncedAndPlainLrc() {
        val synced = LyricsRepositoryImpl.parseCustomLrc(
            synced = "[00:05.00]Hello world\n[00:10.00]Second line",
            plain = "Hello world\nSecond line"
        )
        assertTrue(synced.isSynced)
        assertEquals("LRCLIB (Synced)", synced.source)
        assertEquals(2, synced.lines.size)

        val plain = LyricsRepositoryImpl.parseCustomLrc(
            synced = "",
            plain = "Line one\nLine two"
        )
        assertFalse(plain.isSynced)
        assertEquals("LRCLIB (Plain)", plain.source)
        assertEquals("tum hi ho_arijit singh_vid123", LyricsRepositoryImpl.buildCacheKey("Tum Hi Ho", "Arijit Singh", "vid123"))
    }

    @Test
    fun authRemoteDataSource_encryptsHwidDeterministicallyAndMapsErrors() {
        val enc1 = AuthRemoteDataSource.encryptClientString("android_12345", "abcd1234")
        val enc2 = AuthRemoteDataSource.encryptClientString("android_12345", "abcd1234")
        assertEquals(enc1, enc2)
        assertNotEquals("android_12345", enc1)
        assertEquals("Please update AURALIX to continue.", AuthRemoteDataSource.mapServerErrorMessage("found_update"))
        assertEquals("Your subscription has expired.", AuthRemoteDataSource.mapServerErrorMessage("Subscription expired"))
    }

    @Test
    fun youTubeBotGuardRuntime_descramblesWaaChallengeAndBuildsSolvedUrl() {
        val original = """["bfkj",["vm_script"],null,"h1","prog","trayride"]"""
        val rawBytes = original.toByteArray(Charsets.UTF_8)
        val scrambled = ByteArray(rawBytes.size) { idx ->
            ((rawBytes[idx].toInt() and 0xFF) - 97).toByte()
        }
        val b64 = Base64.getEncoder().encodeToString(scrambled)
        assertEquals(original, YouTubeBotGuardRuntime.descrambleWaaChallenge(b64))
        assertNull(YouTubeBotGuardRuntime.descrambleWaaChallenge(""))

        val rawUrl = "https://rr1.googlevideo.com/videoplayback?expire=9999&sparams=expire%2Cei&n=OLDNVAL&c=WEB_REMIX"
        val solved = YouTubeBotGuardRuntime.buildSolvedStreamUrl(
            rawUrl = rawUrl,
            spParam = "sig",
            solvedSig = "SOLVEDSIG==",
            solvedN = "NEWNVAL",
            poToken = "POT_TOKEN_123"
        )
        assertTrue(solved.contains("sparams=expire%2Cei"))
        assertTrue(solved.contains("n=NEWNVAL"))
        assertFalse(solved.contains("OLDNVAL"))
        assertTrue(solved.contains("sig=SOLVEDSIG%3D%3D"))
        assertTrue(solved.contains("pot=POT_TOKEN_123"))

        val mobileDefault = AudioStreamFormat(
            url = "https://example.com/m4a",
            contentLength = 100L,
            mimeType = "audio/mp4",
            bitrate = 128_000
        )
        assertEquals("", mobileDefault.referer)
        assertEquals("", mobileDefault.origin)
    }
}
