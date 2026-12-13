package com.auralix.app.domain

import com.auralix.app.domain.lyrics.LyricLine
import com.auralix.app.domain.lyrics.LyricsMatchScorer
import com.auralix.app.domain.lyrics.LyricsProvider
import com.auralix.app.domain.lyrics.LyricsProviderManager
import com.auralix.app.domain.lyrics.LyricsQuery
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsSyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsDomainTest {

    @Test
    fun lyricsSyncEngine_parsesLrcTimestampsAndIgnoresHeaderTags() {
        val lrc = """
            [ar:Artist Name]
            [ti:Song Title]
            [00:12.50]First line here
            [00:05.00]Earlier line
        """.trimIndent()

        LyricsSyncEngine.romanizerProvider = { "" }
        val lines = LyricsSyncEngine.parseLrcText(lrc)
        assertEquals(2, lines.size)
        assertEquals(5000L, lines[0].timestampMs)
        assertEquals("Earlier line", lines[0].text)
        assertEquals(12500L, lines[1].timestampMs)
    }

    @Test
    fun lyricsSyncEngine_estimatesPacingForPlainLyricsWhenDurationValid() {
        val plain = "Line one\nLine two\n\nChorus line one\nChorus line two"
        val result = LyricsSyncEngine.calculateEstimatedSync(plain, durationSeconds = 180)

        assertTrue(result.isSynced)
        assertTrue(result.isEstimated)
        assertEquals(4, result.lines.size)
        assertTrue(result.lines[0].timestampMs >= 6000L)
        assertTrue(result.lines.last().timestampMs < 180_000L)
    }

    @Test
    fun lyricsMatchScorer_acceptsExactMatchAndRejectsDurationMismatchOrInstrumental() {
        val good = LyricsMatchScorer.scoreCandidate(
            candidateTitle = "Midnight City",
            candidateArtist = "M83",
            candidateDurationSeconds = 243,
            hasSynced = true,
            expectedTitle = "Midnight City",
            expectedArtist = "M83",
            actualDurationSeconds = 244
        )
        assertTrue(good.isAcceptable)
        assertTrue(good.totalConfidenceScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD)

        val instrumental = LyricsMatchScorer.scoreCandidate(
            candidateTitle = "Midnight City",
            candidateArtist = "M83",
            candidateDurationSeconds = 243,
            hasSynced = true,
            expectedTitle = "Midnight City",
            expectedArtist = "M83",
            actualDurationSeconds = 244,
            isInstrumentalCandidate = true
        )
        assertFalse(instrumental.isAcceptable)

        val wrongDuration = LyricsMatchScorer.scoreCandidate(
            candidateTitle = "Midnight City",
            candidateArtist = "M83",
            candidateDurationSeconds = 360,
            hasSynced = true,
            expectedTitle = "Midnight City",
            expectedArtist = "M83",
            actualDurationSeconds = 244
        )
        assertFalse(wrongDuration.isAcceptable)
    }

    @Test
    fun lyricsProviderManager_prefersSyncedOverPlainAndRejectsLowConfidence() = runBlocking {
        LyricsSyncEngine.romanizerProvider = { "" }
        val plainProvider = object : LyricsProvider {
            override val id = "plain"
            override val displayName = "PlainTest"
            override val priority = 1
            override suspend fun fetchLyrics(query: LyricsQuery) = LyricsResult(
                lines = emptyList(),
                plainLyrics = "Line one\nLine two",
                isSynced = false,
                confidenceScore = 88,
                source = "PlainTest"
            )
        }
        val syncedProvider = object : LyricsProvider {
            override val id = "synced"
            override val displayName = "SyncedTest"
            override val priority = 2
            override suspend fun fetchLyrics(query: LyricsQuery) = LyricsResult(
                lines = listOf(LyricLine(1000L, "Line one")),
                plainLyrics = "Line one\nLine two",
                isSynced = true,
                isEstimated = false,
                confidenceScore = 92,
                source = "LRCLIB (Synced)"
            )
        }
        val badMatchProvider = object : LyricsProvider {
            override val id = "bad"
            override val displayName = "BadTest"
            override val priority = 1
            override suspend fun fetchLyrics(query: LyricsQuery) = LyricsResult(
                lines = listOf(LyricLine(1000L, "Wrong Song")),
                plainLyrics = "Wrong Song",
                isSynced = true,
                confidenceScore = 40,
                source = "Bad"
            )
        }

        val query = LyricsQuery("Midnight City", "M83", listOf("M83"), "midnight city", 240, "abcdefghijk")
        val resolvedSynced = LyricsProviderManager(listOf(plainProvider, syncedProvider)).resolveLyrics(query)
        assertEquals("LRCLIB (Synced)", resolvedSynced?.source)
        assertTrue(resolvedSynced?.isSynced == true)

        val resolvedEstimated = LyricsProviderManager(listOf(plainProvider)).resolveLyrics(query)
        assertTrue(resolvedEstimated?.isSynced == true)
        assertTrue(resolvedEstimated?.isEstimated == true)

        val rejected = LyricsProviderManager(listOf(badMatchProvider)).resolveLyrics(query)
        assertNull(rejected)
    }
}
