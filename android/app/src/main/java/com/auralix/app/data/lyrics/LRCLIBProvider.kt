package com.auralix.app.data.lyrics

import com.auralix.app.domain.lyrics.LyricsMatchScorer
import com.auralix.app.domain.lyrics.LyricsProvider
import com.auralix.app.domain.lyrics.LyricsQuery
import com.auralix.app.domain.lyrics.LyricsResult

/**
 * Primary [LyricsProvider] backed by LRCLIB (`/api/get` and `/api/search`) with
 * exact metadata + duration confidence scoring via [LyricsMatchScorer].
 */
object LRCLIBProvider : LyricsProvider {
    override val id: String = "lrclib"
    override val displayName: String = "LRCLIB"
    override val priority: Int = 1

    override suspend fun fetchLyrics(query: LyricsQuery): LyricsResult? {
        var bestCandidate: LyricsResult? = null
        var bestScore = -1

        val consider: (LyricsResult?) -> Boolean = { cand ->
            if (cand != null) {
                val isBetter = cand.confidenceScore > bestScore ||
                    (cand.confidenceScore == bestScore && cand.isSynced && bestCandidate?.isSynced != true)
                if (isBetter) {
                    bestCandidate = cand
                    bestScore = cand.confidenceScore
                }
                cand.isSynced && cand.confidenceScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD
            } else {
                false
            }
        }

        for (artist in query.allArtistsToTry) {
            val direct = LrcLibRemoteDataSource.tryGetLrc(
                title = query.cleanTitle,
                artist = artist,
                duration = query.durationSeconds,
                additionalExpectedArtists = query.allArtistsToTry,
                expectedVersion = query.expectedVersion.orEmpty()
            )
            if (consider(direct)) return direct

            val structured = LrcLibRemoteDataSource.trySearchLrcStructured(
                cleanTitle = query.cleanTitle,
                artist = artist,
                actualDuration = query.durationSeconds,
                additionalExpectedArtists = query.allArtistsToTry,
                expectedVersion = query.expectedVersion.orEmpty()
            )
            if (consider(structured)) return structured
        }

        for (artist in query.allArtistsToTry) {
            val q = "${query.normalizedQueryTitle} $artist".trim()
            val searched = LrcLibRemoteDataSource.trySearchLrcQuery(
                query = q,
                expectedTitle = query.cleanTitle,
                expectedArtist = artist,
                actualDuration = query.durationSeconds,
                additionalExpectedArtists = query.allArtistsToTry,
                expectedVersion = query.expectedVersion.orEmpty()
            )
            if (consider(searched)) return searched
        }

        if (bestCandidate != null && bestScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD - 4) {
            return bestCandidate
        }

        val titleOnly = LrcLibRemoteDataSource.trySearchLrcQuery(
            query = query.normalizedQueryTitle,
            expectedTitle = query.cleanTitle,
            expectedArtist = query.primaryArtist,
            actualDuration = query.durationSeconds,
            additionalExpectedArtists = query.allArtistsToTry,
            expectedVersion = query.expectedVersion.orEmpty()
        )
        consider(titleOnly)

        return bestCandidate?.takeIf { it.confidenceScore >= LyricsMatchScorer.MINIMUM_CONFIDENCE_THRESHOLD }
    }
}
