package com.auralix.app.data.lyrics

import android.content.Context
import com.auralix.app.domain.lyrics.LyricsMatchScorer
import com.auralix.app.domain.lyrics.LyricsProviderManager
import com.auralix.app.domain.lyrics.LyricsQuery
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.lyrics.LyricsRomanizeMode
import com.auralix.app.domain.lyrics.LyricsSearchResultItem
import com.auralix.app.domain.lyrics.LyricsSyncEngine
import com.auralix.app.domain.music.SongMetadataExtractor
import com.auralix.app.domain.music.SongTitleNormalizer
import com.auralix.app.domain.repository.LyricsRepository
import com.auralix.app.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Default implementation of [LyricsRepository] coordinating local cache,
 * domain matching/sync, LRCLIB remote lookup, and YouTube Music native lyrics fallback.
 */
object LyricsRepositoryImpl : LyricsRepository {

    init {
        LyricsSyncEngine.romanizerProvider = { text ->
            if (TransliterationEngine.canRomanize(text)) TransliterationEngine.romanize(text) else ""
        }
    }

    private var appContext: Context? = null
    private val memoryCache = ConcurrentHashMap<String, LyricsResult>()
    private val negativeCache = ConcurrentHashMap.newKeySet<String>()
    private val providerManager = LyricsProviderManager(
        providers = listOf(LRCLIBProvider, YouTubeMusicLyricsProvider)
    )

    fun init(context: Context) {
        appContext = context.applicationContext
        LyricsLocalDataSource.initPrefs(context)
    }

    internal fun buildCacheKey(cleanTitle: String, primaryArtist: String, videoId: String): String {
        return "${cleanTitle.lowercase()}_${primaryArtist.lowercase()}_$videoId"
    }

    override suspend fun getLyrics(track: VideoItem, durationSeconds: Int): LyricsResult? {
        return getLyrics(
            trackTitle = track.title,
            artistName = track.artist,
            durationSeconds = durationSeconds,
            videoId = track.id,
            context = appContext,
            channelName = track.channelName,
            album = track.album
        )
    }

    suspend fun getLyrics(
        trackTitle: String,
        artistName: String,
        durationSeconds: Int = 0,
        videoId: String = "",
        context: Context? = null,
        description: String = "",
        channelName: String = "",
        album: String = ""
    ): LyricsResult? = withContext(Dispatchers.IO) {
        val effectiveContext = context ?: appContext
        val meta = SongMetadataExtractor.extract(
            title = trackTitle,
            rawArtist = artistName,
            description = description,
            album = album,
            channelName = channelName
        )

        val cleanTitle = meta.songTitle
        val primaryArtist = meta.primaryArtist
        val cacheKey = buildCacheKey(cleanTitle, primaryArtist, videoId)

        memoryCache[cacheKey]?.let { cached ->
            return@withContext cached
        }
        if (cacheKey in negativeCache) {
            return@withContext null
        }

        if (effectiveContext != null && videoId.isNotBlank()) {
            val fromDisk = LyricsLocalDataSource.getLyricsFromDisk(effectiveContext, videoId)
            if (fromDisk != null) {
                memoryCache[cacheKey] = fromDisk
                return@withContext fromDisk
            }
        }

        val channelCandidates = if (channelName.isNotBlank() && !SongMetadataExtractor.isLabelOrChannel(channelName)) {
            SongMetadataExtractor.splitArtists(channelName)
        } else emptyList()

        val allArtistsToTry = (listOfNotNull(primaryArtist.takeIf { it.isNotBlank() }) +
            meta.featuredArtists + channelCandidates).distinct()

        val normalizedQueryTitle = SongTitleNormalizer.normalizeForSearch(cleanTitle).ifBlank { cleanTitle }
        val query = LyricsQuery(
            cleanTitle = cleanTitle,
            primaryArtist = primaryArtist,
            allArtistsToTry = allArtistsToTry,
            normalizedQueryTitle = normalizedQueryTitle,
            durationSeconds = durationSeconds,
            videoId = videoId,
            expectedVersion = meta.version
        )

        val resolved = providerManager.resolveLyrics(query)
        if (resolved != null) {
            memoryCache[cacheKey] = resolved
            negativeCache.remove(cacheKey)
            if (effectiveContext != null && videoId.isNotBlank()) {
                LyricsLocalDataSource.saveLyricsToDisk(effectiveContext, videoId, resolved)
            }
            return@withContext resolved
        }

        if (durationSeconds > 10) {
            negativeCache.add(cacheKey)
        }
        return@withContext null
    }

    override suspend fun searchAlternativeLyrics(query: String): List<LyricsSearchResultItem> =
        withContext(Dispatchers.IO) {
            LrcLibRemoteDataSource.searchAlternativeLyrics(query)
        }

    override fun getOffsetMs(videoId: String): Long = LyricsLocalDataSource.getOffsetMs(videoId)

    fun setOffsetMs(videoId: String, offsetMs: Long) = LyricsLocalDataSource.setOffsetMs(videoId, offsetMs)

    override fun adjustOffsetMs(videoId: String, deltaMs: Long): Long =
        LyricsLocalDataSource.adjustOffsetMs(videoId, deltaMs)

    override fun resetOffset(videoId: String) = LyricsLocalDataSource.resetOffset(videoId)

    override fun getRomanizeMode(): LyricsRomanizeMode = LyricsLocalDataSource.getRomanizeMode()

    override fun setRomanizeMode(mode: LyricsRomanizeMode) = LyricsLocalDataSource.setRomanizeMode(mode)

    override fun saveCustomLyrics(videoId: String, result: LyricsResult) {
        val ctx = appContext ?: return
        memoryCache.clear()
        negativeCache.clear()
        LyricsLocalDataSource.saveLyricsToDisk(ctx, videoId, result, isUserSelected = true)
    }

    fun saveUserCustomLyrics(context: Context, videoId: String, rawText: String, durationSeconds: Int): LyricsResult {
        val parsedLines = LyricsSyncEngine.parseLrcText(rawText)
        val result = if (parsedLines.isNotEmpty()) {
            LyricsResult(
                lines = parsedLines,
                plainLyrics = rawText,
                isSynced = true,
                isEstimated = false,
                confidenceScore = 100,
                source = "Custom (Synced)"
            )
        } else {
            val durationSynced = LyricsSyncEngine.calculateEstimatedSync(rawText, durationSeconds)
            durationSynced.copy(confidenceScore = 100, source = "Custom (Plain)")
        }
        memoryCache.clear()
        negativeCache.clear()
        LyricsLocalDataSource.saveLyricsToDisk(context, videoId, result, isUserSelected = true)
        return result
    }

    fun parseCustomLrc(synced: String, plain: String): LyricsResult {
        if (synced.isNotBlank()) {
            val lines = LyricsSyncEngine.parseLrcText(synced)
            if (lines.isNotEmpty()) {
                return LyricsResult(
                    lines = lines,
                    plainLyrics = plain,
                    isSynced = true,
                    isEstimated = false,
                    confidenceScore = 100,
                    source = "LRCLIB (Synced)"
                )
            }
        }
        return autoSyncPlainLyrics(plain, 0).copy(source = "LRCLIB (Plain)")
    }

    fun autoSyncPlainLyrics(plain: String, durationSeconds: Int): LyricsResult {
        return LyricsSyncEngine.calculateEstimatedSync(plain, durationSeconds)
    }

    fun saveLyricsToDisk(context: Context, videoId: String, result: LyricsResult, isUserSelected: Boolean = false) {
        LyricsLocalDataSource.saveLyricsToDisk(context, videoId, result, isUserSelected)
    }

    fun getLyricsFromDisk(context: Context, videoId: String): LyricsResult? {
        return LyricsLocalDataSource.getLyricsFromDisk(context, videoId)
    }
}
