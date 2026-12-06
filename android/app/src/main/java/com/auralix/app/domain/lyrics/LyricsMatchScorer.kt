package com.auralix.app.domain.lyrics

import com.auralix.app.domain.music.SongMetadataExtractor
import com.auralix.app.domain.music.SongTitleNormalizer

import kotlin.math.abs

/**
 * Evaluates candidate lyrics against expected song metadata to ensure
 * high-accuracy matching and prevent displaying lyrics of wrong songs.
 */
data class ScoredLyricsCandidate(
    val titleScore: Int,
    val artistScore: Int,
    val durationScore: Int,
    val syncedBonus: Int,
    val totalConfidenceScore: Int,
    val isAcceptable: Boolean
)

object LyricsMatchScorer {

    const val MINIMUM_CONFIDENCE_THRESHOLD = 74
    const val HIGH_CONFIDENCE_THRESHOLD = 84
    const val MINIMUM_TITLE_SIMILARITY = 58

    private val ALT_VERSION_PATTERN = Regex(
        "(?i)\\b(slowed|reverb|sped\\s*up|speed\\s*up|nightcore|lofi|lo-fi|remix|instrumental|karaoke|8d|cover|live|unplugged|acoustic)\\b"
    )

    /**
     * Scores a candidate lyrics item against expected metadata.
     */
    fun scoreCandidate(
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSeconds: Int,
        hasSynced: Boolean,
        expectedTitle: String,
        expectedArtist: String,
        actualDurationSeconds: Int,
        additionalExpectedArtists: List<String> = emptyList(),
        expectedVersion: String = "",
        isInstrumentalCandidate: Boolean = false
    ): ScoredLyricsCandidate {
        // Hard reject pure instrumental LRCLIB entries unless the playing track asks for instrumental/karaoke
        val expLower = expectedTitle.lowercase()
        val expectsInstrumental = expLower.contains("instrumental") || expLower.contains("karaoke")
        if (isInstrumentalCandidate && !expectsInstrumental) {
            return ScoredLyricsCandidate(0, 0, 0, 0, 0, isAcceptable = false)
        }

        // 1. Song Title Similarity (0..100)
        val titleSim = SongTitleNormalizer.calculateSimilarity(candidateTitle, expectedTitle)
        val titleScore = (titleSim * 100).toInt().coerceIn(0, 100)

        // Hard reject if title similarity is too low (< 58%)
        if (titleScore < MINIMUM_TITLE_SIMILARITY) {
            return ScoredLyricsCandidate(
                titleScore = titleScore,
                artistScore = 0,
                durationScore = 0,
                syncedBonus = 0,
                totalConfidenceScore = titleScore / 2,
                isAcceptable = false
            )
        }

        // 2. Artist Similarity (0..100) across all known track artists (primary + featured + channel)
        val candidateExpectedArtists = (listOf(expectedArtist) + additionalExpectedArtists)
            .flatMap { SongMetadataExtractor.splitArtists(it).ifEmpty { listOf(SongMetadataExtractor.cleanArtistString(it)) } }
            .map { it.trim() }
            .filter { it.isNotBlank() && !SongMetadataExtractor.isLabelOrChannel(it) }
            .distinct()

        val artistScore: Int
        val isExpectedArtistKnown = candidateExpectedArtists.isNotEmpty()

        if (isExpectedArtistKnown) {
            val candidateParts = SongMetadataExtractor.splitArtists(candidateArtist)
                .ifEmpty { listOf(SongMetadataExtractor.cleanArtistString(candidateArtist)) }
                .filter { it.isNotBlank() }

            var bestArtScore = 0
            for (expArt in candidateExpectedArtists) {
                val wholeSim = (SongTitleNormalizer.calculateSimilarity(candidateArtist, expArt) * 100).toInt()
                if (wholeSim > bestArtScore) bestArtScore = wholeSim

                for (candArt in candidateParts) {
                    val pairSim = (SongTitleNormalizer.calculateSimilarity(candArt, expArt) * 100).toInt()
                    if (pairSim > bestArtScore) bestArtScore = pairSim

                    val cNorm = SongTitleNormalizer.normalizeForMatching(candArt)
                    val eNorm = SongTitleNormalizer.normalizeForMatching(expArt)
                    if (cNorm.length >= 2 && eNorm.length >= 2 && (cNorm == eNorm || cNorm.contains(eNorm) || eNorm.contains(cNorm))) {
                        bestArtScore = maxOf(bestArtScore, 88)
                    }
                }

                // Token overlap check (require > 2 chars to skip initials/noise)
                val cTokens = SongTitleNormalizer.normalizeForMatching(candidateArtist).split(" ").filter { it.length > 2 }.toSet()
                val eTokens = SongTitleNormalizer.normalizeForMatching(expArt).split(" ").filter { it.length > 2 }.toSet()
                val overlapCount = cTokens.intersect(eTokens).size
                if (overlapCount > 0 && bestArtScore < 72) {
                    val ratio = overlapCount.toFloat() / maxOf(1, minOf(cTokens.size, eTokens.size)).toFloat()
                    if (ratio >= 0.5f) {
                        bestArtScore = maxOf(bestArtScore, 78)
                    }
                }
            }
            artistScore = bestArtScore.coerceIn(0, 100)
        } else {
            // Artist is unknown: require strong title & duration accuracy rather than generous neutral artist score
            artistScore = 58
        }

        // 3. Duration Compatibility (0..100)
        var durationScore = 70 // Neutral default when duration is unknown
        var durationDiff = Int.MAX_VALUE
        var hardRejectDuration = false

        if (actualDurationSeconds > 0 && candidateDurationSeconds > 0) {
            val diff = abs(candidateDurationSeconds - actualDurationSeconds)
            durationDiff = diff
            when {
                diff <= 3 -> durationScore = 100 // Near perfect match
                diff <= 8 -> durationScore = 92
                diff <= 15 -> durationScore = 78
                diff <= 22 -> durationScore = 55
                diff <= 30 -> durationScore = 30
                else -> {
                    durationScore = 0
                    hardRejectDuration = true // Exceeded 30s difference: wrong cut, extended mix, or wrong track
                }
            }
        }

        // Hard reject if known artist completely disagrees unless exact title + exact +-3s duration match (handles collective vs solo alias)
        if (isExpectedArtistKnown && artistScore < 45) {
            val exactTitleAndDur = titleScore >= 96 && durationDiff <= 3
            if (!exactTitleAndDur) {
                return ScoredLyricsCandidate(
                    titleScore = titleScore,
                    artistScore = artistScore,
                    durationScore = durationScore,
                    syncedBonus = 0,
                    totalConfidenceScore = 25,
                    isAcceptable = false
                )
            }
        }

        if (hardRejectDuration) {
            return ScoredLyricsCandidate(
                titleScore = titleScore,
                artistScore = artistScore,
                durationScore = 0,
                syncedBonus = 0,
                totalConfidenceScore = 30,
                isAcceptable = false
            )
        }

        // 4. Version compatibility penalty (e.g. avoid picking Slowed+Reverb/Cover/Remix for original studio track)
        var versionAdjustment = 0
        val candHasAltTag = ALT_VERSION_PATTERN.containsMatchIn(candidateTitle)
        val expHasAltTag = expectedVersion.isNotBlank() || ALT_VERSION_PATTERN.containsMatchIn(expectedTitle)
        if (!expHasAltTag && candHasAltTag) {
            versionAdjustment = -28
        } else if (expectedVersion.isNotBlank() && candidateTitle.contains(expectedVersion, ignoreCase = true)) {
            versionAdjustment = 6
        }

        // 5. Synced Lyrics Bonus (+8 for tie-breaking among valid matches)
        val syncedBonus = if (hasSynced) 8 else 0

        // 6. Weighted Aggregate Score: Title (45%) + Artist (35%) + Duration (20%) + Adjustments
        val weightedScore = (titleScore * 0.45f) + (artistScore * 0.35f) + (durationScore * 0.20f)
        val totalScore = (weightedScore + syncedBonus + versionAdjustment).toInt().coerceIn(0, 100)

        // When artist is unknown, enforce even stricter title similarity (>= 82)
        val minRequiredTitle = if (isExpectedArtistKnown) MINIMUM_TITLE_SIMILARITY else 82
        val isAcceptable = totalScore >= MINIMUM_CONFIDENCE_THRESHOLD && titleScore >= minRequiredTitle

        return ScoredLyricsCandidate(
            titleScore = titleScore,
            artistScore = artistScore,
            durationScore = durationScore,
            syncedBonus = syncedBonus,
            totalConfidenceScore = totalScore,
            isAcceptable = isAcceptable
        )
    }
}
