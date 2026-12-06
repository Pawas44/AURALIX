package com.auralix.app.data

import android.content.Context
import com.auralix.app.data.lyrics.LyricsRepositoryImpl
import com.auralix.app.domain.lyrics.LyricsResult
import com.auralix.app.domain.music.SongMetadataExtractor

/**
 * Backward-compatible facade over [LyricsRepositoryImpl] and [SongMetadataExtractor].
 */
object LyricsEngine {

    fun isGenericOrLabel(name: String): Boolean {
        return SongMetadataExtractor.isLabelOrChannel(name)
    }

    fun extractCandidateArtists(title: String, artist: String, description: String = ""): List<String> {
        val metadata = SongMetadataExtractor.extract(title = title, rawArtist = artist, description = description)
        val list = mutableListOf<String>()
        if (metadata.primaryArtist.isNotBlank()) list.add(metadata.primaryArtist)
        list.addAll(metadata.featuredArtists)
        return list.distinct()
    }

    fun extractBestArtist(title: String, artist: String, description: String = ""): String {
        return SongMetadataExtractor.extract(title = title, rawArtist = artist, description = description).primaryArtist
    }

    fun splitArtists(raw: String): List<String> {
        return SongMetadataExtractor.splitArtists(raw)
    }

    fun cleanTrackNameRaw(name: String): String {
        return SongMetadataExtractor.extract(title = name).songTitle
    }

    fun cleanArtistRaw(name: String): String {
        return SongMetadataExtractor.cleanArtistString(name)
    }

    fun getLyricsFromDisk(context: Context, videoId: String): LyricsResult? {
        return LyricsRepositoryImpl.getLyricsFromDisk(context, videoId)
    }

    fun saveLyricsToDisk(context: Context, videoId: String, result: LyricsResult, isUserSelected: Boolean = false) {
        LyricsRepositoryImpl.saveLyricsToDisk(context, videoId, result, isUserSelected)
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
    ): LyricsResult? {
        return LyricsRepositoryImpl.getLyrics(
            trackTitle = trackTitle,
            artistName = artistName,
            durationSeconds = durationSeconds,
            videoId = videoId,
            context = context,
            description = description,
            channelName = channelName,
            album = album
        )
    }

    fun saveUserCustomLyrics(context: Context, videoId: String, rawText: String, durationSeconds: Int): LyricsResult {
        return LyricsRepositoryImpl.saveUserCustomLyrics(context, videoId, rawText, durationSeconds)
    }

    fun parseCustomLrc(synced: String, plain: String): LyricsResult {
        return LyricsRepositoryImpl.parseCustomLrc(synced, plain)
    }

    fun autoSyncPlainLyrics(plain: String, durationSeconds: Int): LyricsResult {
        return LyricsRepositoryImpl.autoSyncPlainLyrics(plain, durationSeconds)
    }
}
