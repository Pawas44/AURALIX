package com.auralix.app.data

import com.auralix.app.model.UserPlaylist
import com.auralix.app.model.VideoItem

/**
 * Backward-compatibility aliases and delegating facades for domain classes moved from
 * `com.auralix.app.data` to `com.auralix.app.domain.*`.
 * Allows existing UI, recommendation, and legacy data callers to migrate incrementally
 * without breaking public APIs.
 */

typealias LyricLine = com.auralix.app.domain.lyrics.LyricLine
typealias LyricsResult = com.auralix.app.domain.lyrics.LyricsResult
typealias LyricsRomanizeMode = com.auralix.app.domain.lyrics.LyricsRomanizeMode
typealias LyricsSearchResultItem = com.auralix.app.domain.lyrics.LyricsSearchResultItem
typealias ScoredLyricsCandidate = com.auralix.app.domain.lyrics.ScoredLyricsCandidate

typealias ImportTrackMeta = com.auralix.app.domain.matching.ImportTrackMeta
typealias ImportProgress = com.auralix.app.domain.matching.ImportProgress
typealias YouTubeMatchEvaluation = com.auralix.app.domain.matching.YouTubeMatchEvaluation

typealias ChannelSourceType = com.auralix.app.domain.music.ChannelSourceType
typealias SongVersionType = com.auralix.app.domain.music.SongVersionType
typealias ExtractedSongMetadata = com.auralix.app.domain.music.ExtractedSongMetadata

typealias AuthUser = com.auralix.app.domain.repository.AuthUser
typealias AudioStreamFormat = com.auralix.app.domain.repository.AudioStreamFormat

// Phase 3A feature-package backward-compatibility aliases
typealias AlbumArtworkResolver = com.auralix.app.data.artwork.AlbumArtworkResolver
typealias ArtworkUrlHelper = com.auralix.app.data.artwork.ArtworkUrlHelper
typealias HighQualityArtworkInterceptor = com.auralix.app.data.artwork.HighQualityArtworkInterceptor
typealias SpotifyArtworkResolver = com.auralix.app.data.artwork.SpotifyArtworkResolver
typealias SongMatchingRepository = com.auralix.app.data.matching.SongMatchingRepository
typealias ManualMatchRepository = com.auralix.app.data.matching.ManualMatchRepository
typealias MusicImportEngine = com.auralix.app.data.matching.MusicImportEngine
typealias StructuredTrackMetadata = com.auralix.app.data.music.StructuredTrackMetadata
typealias MusicMetadataEngine = com.auralix.app.data.music.MusicMetadataEngine
typealias SecurityEngine = com.auralix.app.data.auth.SecurityEngine
typealias TransliterationEngine = com.auralix.app.data.lyrics.TransliterationEngine

// Phase 3B feature-package backward-compatibility aliases
typealias AccountRepository = com.auralix.app.data.youtube.AccountRepository
typealias YouTubeSearchEngine = com.auralix.app.data.youtube.YouTubeSearchEngine
typealias MusicFeedData = com.auralix.app.data.youtube.MusicFeedData
typealias YouTubeSyncEngine = com.auralix.app.data.youtube.YouTubeSyncEngine
typealias RemotePlaylistSummary = com.auralix.app.data.spotify.RemotePlaylistSummary
typealias SpotifyConnectEngine = com.auralix.app.data.spotify.SpotifyConnectEngine
typealias SpotifyOAuthEngine = com.auralix.app.data.spotify.SpotifyConnectEngine
typealias BackupState = com.auralix.app.data.backup.BackupState
typealias GoogleDriveBackupEngine = com.auralix.app.data.backup.GoogleDriveBackupEngine
typealias RoomParticipant = com.auralix.app.data.jam.RoomParticipant
typealias JamChatMessage = com.auralix.app.data.jam.JamChatMessage
typealias FloatingReaction = com.auralix.app.data.jam.FloatingReaction
typealias JamConnectionState = com.auralix.app.data.jam.JamConnectionState
typealias ListenTogetherEngine = com.auralix.app.data.jam.ListenTogetherEngine
typealias PlaylistShareEngine = com.auralix.app.data.share.PlaylistShareEngine
typealias AppSettingsRepository = com.auralix.app.data.settings.AppSettingsRepository
typealias AppReleaseInfo = com.auralix.app.data.update.AppReleaseInfo
typealias AppUpdateManager = com.auralix.app.data.update.AppUpdateManager
typealias GhostCacheEngine = com.auralix.app.data.cache.GhostCacheEngine
typealias DownloadTask = com.auralix.app.data.library.DownloadTask
typealias BatchDownloadState = com.auralix.app.data.library.BatchDownloadState
typealias UserDataRepository = com.auralix.app.data.library.UserDataRepository
typealias AlbumItem = com.auralix.app.data.library.AlbumItem
typealias AlbumDataRepository = com.auralix.app.data.library.AlbumDataRepository
typealias VideoRepository = com.auralix.app.data.library.VideoRepository

object MusicContentClassifier {
    fun isExplicitNonMusicTitle(title: String): Boolean =
        com.auralix.app.domain.music.MusicContentClassifier.isExplicitNonMusicTitle(title)

    fun parseDurationSeconds(duration: String): Int =
        com.auralix.app.domain.music.MusicContentClassifier.parseDurationSeconds(duration)

    fun isMusicContent(item: VideoItem): Boolean =
        com.auralix.app.domain.music.MusicContentClassifier.isMusicContent(item)

    fun filterMusicOnly(items: List<VideoItem>): List<VideoItem> =
        com.auralix.app.domain.music.MusicContentClassifier.filterMusicOnly(items)

    fun isPlayableAudioTrack(item: VideoItem): Boolean =
        com.auralix.app.domain.music.MusicContentClassifier.isPlayableAudioTrack(item)

    fun filterPlayableAudioTracksOnly(items: List<VideoItem>): List<VideoItem> =
        com.auralix.app.domain.music.MusicContentClassifier.filterPlayableAudioTracksOnly(items)

    fun isMusicPlaylist(playlist: UserPlaylist): Boolean =
        com.auralix.app.domain.music.MusicContentClassifier.isMusicPlaylist(playlist)

    fun toMusicLikedPlaylist(likedPlaylist: UserPlaylist): UserPlaylist =
        com.auralix.app.domain.music.MusicContentClassifier.toMusicLikedPlaylist(likedPlaylist)
}

object MusicSourceClassifier {
    fun isOfficialRecordLabel(channelName: String): Boolean =
        com.auralix.app.domain.music.MusicSourceClassifier.isOfficialRecordLabel(channelName)

    fun isTopicChannel(channelName: String): Boolean =
        com.auralix.app.domain.music.MusicSourceClassifier.isTopicChannel(channelName)

    fun isArtistOfficialChannel(channelName: String, expectedArtist: String): Boolean =
        com.auralix.app.domain.music.MusicSourceClassifier.isArtistOfficialChannel(channelName, expectedArtist)

    fun classifySource(channelName: String, expectedArtist: String): ChannelSourceType =
        com.auralix.app.domain.music.MusicSourceClassifier.classifySource(channelName, expectedArtist)

    fun getSourceScoreBonus(channelName: String, expectedArtist: String): Int =
        com.auralix.app.domain.music.MusicSourceClassifier.getSourceScoreBonus(channelName, expectedArtist)
}

object SongTitleNormalizer {
    fun removeEmojis(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.removeEmojis(text)

    fun removeVideoFluff(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.removeVideoFluff(text)

    fun cleanPunctuation(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.cleanPunctuation(text)

    fun normalizeRomanizedPhonetics(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.normalizeRomanizedPhonetics(text)

    fun normalizeForSearch(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.normalizeForSearch(text)

    fun normalizeForMatching(text: String): String =
        com.auralix.app.domain.music.SongTitleNormalizer.normalizeForMatching(text)

    fun levenshteinDistance(s1: String, s2: String): Int =
        com.auralix.app.domain.music.SongTitleNormalizer.levenshteinDistance(s1, s2)

    fun calculateSimilarity(s1: String, s2: String): Float =
        com.auralix.app.domain.music.SongTitleNormalizer.calculateSimilarity(s1, s2)
}

object SongVersionClassifier {
    fun classify(title: String, channelName: String = ""): SongVersionType =
        com.auralix.app.domain.music.SongVersionClassifier.classify(title, channelName)

    fun evaluateVersionCompatibility(
        targetVersion: SongVersionType,
        candidateVersion: SongVersionType
    ): Int = com.auralix.app.domain.music.SongVersionClassifier.evaluateVersionCompatibility(targetVersion, candidateVersion)
}

object SongMetadataExtractor {
    fun isLabelOrChannel(name: String): Boolean =
        com.auralix.app.domain.music.SongMetadataExtractor.isLabelOrChannel(name)

    fun cleanArtistString(raw: String): String =
        com.auralix.app.domain.music.SongMetadataExtractor.cleanArtistString(raw)

    fun splitArtists(raw: String): List<String> =
        com.auralix.app.domain.music.SongMetadataExtractor.splitArtists(raw)

    fun extract(
        title: String,
        rawArtist: String = "",
        description: String = "",
        album: String = "",
        channelName: String = ""
    ): ExtractedSongMetadata = com.auralix.app.domain.music.SongMetadataExtractor.extract(
        title = title,
        rawArtist = rawArtist,
        description = description,
        album = album,
        channelName = channelName
    )
}

object YouTubeMatchScorer {
    const val MINIMUM_ACCEPTABLE_SCORE = com.auralix.app.domain.matching.YouTubeMatchScorer.MINIMUM_ACCEPTABLE_SCORE
    const val MINIMUM_TITLE_SIMILARITY = com.auralix.app.domain.matching.YouTubeMatchScorer.MINIMUM_TITLE_SIMILARITY

    fun parseDurationSec(durationStr: String): Int =
        com.auralix.app.domain.matching.YouTubeMatchScorer.parseDurationSec(durationStr)

    fun scoreCandidate(
        candidate: VideoItem,
        targetTitle: String,
        targetArtist: String,
        targetFeaturedArtists: List<String> = emptyList(),
        targetAlbum: String = "",
        targetDurationSeconds: Int = 0
    ): YouTubeMatchEvaluation = com.auralix.app.domain.matching.YouTubeMatchScorer.scoreCandidate(
        candidate = candidate,
        targetTitle = targetTitle,
        targetArtist = targetArtist,
        targetFeaturedArtists = targetFeaturedArtists,
        targetAlbum = targetAlbum,
        targetDurationSeconds = targetDurationSeconds
    )

    fun rankCandidates(
        candidates: List<VideoItem>,
        targetTitle: String,
        targetArtist: String,
        targetFeaturedArtists: List<String> = emptyList(),
        targetAlbum: String = "",
        targetDurationSeconds: Int = 0
    ): List<YouTubeMatchEvaluation> = com.auralix.app.domain.matching.YouTubeMatchScorer.rankCandidates(
        candidates = candidates,
        targetTitle = targetTitle,
        targetArtist = targetArtist,
        targetFeaturedArtists = targetFeaturedArtists,
        targetAlbum = targetAlbum,
        targetDurationSeconds = targetDurationSeconds
    )
}

object LyricsMatchScorer {
    const val MINIMUM_CONFIDENCE_THRESHOLD = com.auralix.app.domain.lyrics.LyricsMatchScorer.MINIMUM_CONFIDENCE_THRESHOLD
    const val HIGH_CONFIDENCE_THRESHOLD = com.auralix.app.domain.lyrics.LyricsMatchScorer.HIGH_CONFIDENCE_THRESHOLD
    const val MINIMUM_TITLE_SIMILARITY = com.auralix.app.domain.lyrics.LyricsMatchScorer.MINIMUM_TITLE_SIMILARITY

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
    ): ScoredLyricsCandidate = com.auralix.app.domain.lyrics.LyricsMatchScorer.scoreCandidate(
        candidateTitle = candidateTitle,
        candidateArtist = candidateArtist,
        candidateDurationSeconds = candidateDurationSeconds,
        hasSynced = hasSynced,
        expectedTitle = expectedTitle,
        expectedArtist = expectedArtist,
        actualDurationSeconds = actualDurationSeconds,
        additionalExpectedArtists = additionalExpectedArtists,
        expectedVersion = expectedVersion,
        isInstrumentalCandidate = isInstrumentalCandidate
    )
}

object LyricsSyncEngine {
    fun parseLrcText(lrc: String): List<LyricLine> =
        com.auralix.app.domain.lyrics.LyricsSyncEngine.parseLrcText(lrc)

    fun calculateEstimatedSync(plainLyrics: String, durationSeconds: Int): LyricsResult =
        com.auralix.app.domain.lyrics.LyricsSyncEngine.calculateEstimatedSync(plainLyrics, durationSeconds)
}
