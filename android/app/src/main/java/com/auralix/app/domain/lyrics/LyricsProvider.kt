package com.auralix.app.domain.lyrics

/**
 * Normalized lookup query shared across lyrics providers so candidates from
 * different sources can be scored against identical expected song metadata.
 */
data class LyricsQuery(
    val cleanTitle: String,
    val primaryArtist: String,
    val allArtistsToTry: List<String>,
    val normalizedQueryTitle: String,
    val durationSeconds: Int,
    val videoId: String,
    val expectedVersion: String? = null
)

/**
 * Contract for any standalone lyrics provider (e.g., LRCLIB, YouTube Music official lyrics).
 */
interface LyricsProvider {
    val id: String
    val displayName: String
    val priority: Int

    suspend fun fetchLyrics(query: LyricsQuery): LyricsResult?
}

/**
 * Orchestrates multiple [LyricsProvider] implementations using strict match-confidence
 * validation, synced-lyrics preference, and duration-estimated plain fallback.
 */
class LyricsProviderManager(
    providers: List<LyricsProvider>
) {
    private val orderedProviders = providers.sortedBy { it.priority }

    suspend fun resolveLyrics(query: LyricsQuery): LyricsResult? {
        var bestCandidate: LyricsResult? = null

        for (provider in orderedProviders) {
            val candidate = try {
                provider.fetchLyrics(query)
            } catch (_: Exception) {
                null
            } ?: continue

            if (candidate.confidenceScore < LyricsMatchScorer.MINIMUM_CONFIDENCE_THRESHOLD) {
                continue
            }

            if (candidate.isSynced &&
                !candidate.isEstimated &&
                candidate.confidenceScore >= LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD
            ) {
                return candidate
            }

            val currentBest = bestCandidate
            val isBetter = currentBest == null ||
                (candidate.isSynced && !candidate.isEstimated && (!currentBest.isSynced || currentBest.isEstimated)) ||
                (candidate.isSynced == currentBest.isSynced && candidate.confidenceScore > currentBest.confidenceScore) ||
                (!currentBest.isSynced && candidate.confidenceScore >= currentBest.confidenceScore + 4)

            if (isBetter) {
                bestCandidate = candidate
            }
        }

        val winner = bestCandidate ?: return null
        return if (!winner.isSynced && winner.plainLyrics.isNotBlank()) {
            val estimated = LyricsSyncEngine.calculateEstimatedSync(winner.plainLyrics, query.durationSeconds)
            val baseSource = winner.source.substringBefore(" (Estimated)").ifBlank { "Lyrics" }
            estimated.copy(
                confidenceScore = winner.confidenceScore,
                source = "$baseSource (Estimated)"
            )
        } else {
            winner
        }
    }
}
