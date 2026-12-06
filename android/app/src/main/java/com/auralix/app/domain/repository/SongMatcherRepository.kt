package com.auralix.app.domain.repository

import com.auralix.app.domain.matching.ImportTrackMeta
import com.auralix.app.domain.matching.YouTubeMatchEvaluation
import com.auralix.app.model.VideoItem

/**
 * Domain contract for resolving external tracks (Spotify / Apple / Amazon / text)
 * to playable YouTube video candidates.
 */
interface SongMatcherRepository {
    suspend fun resolveTrack(target: ImportTrackMeta): VideoItem?
    suspend fun searchAndRankCandidates(target: ImportTrackMeta): List<YouTubeMatchEvaluation>
}
