package com.auralix.app.playback.queue

import com.auralix.app.model.VideoItem
import com.auralix.app.playback.model.PlaybackQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Pure state machine managing the playback queue with explicit separation
 * between priority [PlaybackQueue.manualQueue] ("Play Next" + "Add to Queue")
 * and [PlaybackQueue.autoQueue] (album/mix continuation + infinite recommendations).
 */
class QueueManager {

    private val lock = Any()

    private val _queueState = MutableStateFlow(PlaybackQueue())
    val queueState: StateFlow<PlaybackQueue> = _queueState.asStateFlow()

    private val _items = MutableStateFlow<List<VideoItem>>(emptyList())
    val items: StateFlow<List<VideoItem>> = _items.asStateFlow()

    private val _manualQueue = MutableStateFlow<List<VideoItem>>(emptyList())
    val manualQueue: StateFlow<List<VideoItem>> = _manualQueue.asStateFlow()

    private val _autoQueue = MutableStateFlow<List<VideoItem>>(emptyList())
    val autoQueue: StateFlow<List<VideoItem>> = _autoQueue.asStateFlow()

    private val _isShuffled = MutableStateFlow(false)
    val isShuffled: StateFlow<Boolean> = _isShuffled.asStateFlow()

    private val _isReplenishing = MutableStateFlow(false)
    val isReplenishing: StateFlow<Boolean> = _isReplenishing.asStateFlow()

    private val recentPlayedTrackIds = ConcurrentLinkedDeque<String>()
    private val sessionBlockedIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val sessionBlockedKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun currentItems(): List<VideoItem> = _items.value

    fun currentState(): PlaybackQueue = _queueState.value

    fun manualQueueSnapshot(): List<VideoItem> = _manualQueue.value

    fun autoQueueSnapshot(): List<VideoItem> = _autoQueue.value

    fun setQueue(queue: List<VideoItem>) {
        if (queue.isEmpty()) return
        synchronized(lock) {
            val state = _queueState.value
            val cleared = if (queue.size > 1) false else state.isQueueClearedByUser
            val manualIds = state.manualQueue.map { it.id }.toSet()
            val cleanedAuto = queue.drop(1).filter { it.id !in manualIds }
            val merged = listOf(queue.first()) + state.manualQueue + cleanedAuto
            updateState(
                state.copy(
                    items = merged,
                    autoQueue = cleanedAuto,
                    isQueueClearedByUser = cleared
                )
            )
        }
    }

    fun applyQueueForTrack(
        track: VideoItem,
        queue: List<VideoItem>,
        preserveQueueMode: Boolean
    ) {
        synchronized(lock) {
            val currentState = _queueState.value

            if (queue.isNotEmpty()) {
                val radioMode = if (!preserveQueueMode) {
                    queue.size <= 1
                } else {
                    currentState.isPersonalizedRadioMode
                }

                val trackIdx = queue.indexOfFirst { it === track || it.id == track.id }.coerceAtLeast(0)
                val activeTrack = queue.getOrElse(trackIdx) { track }
                val history = if (trackIdx > 0) queue.subList(0, trackIdx) else emptyList()
                val rawAuto = if (trackIdx < queue.lastIndex) queue.subList(trackIdx + 1, queue.size) else emptyList()

                val (retainedManual, updatedPlayNextCount) = removeFromManualPartition(
                    manual = currentState.manualQueue,
                    playNextCount = currentState.playNextCount,
                    trackId = activeTrack.id
                )
                val manualIds = retainedManual.map { it.id }.toSet()
                val cleanAuto = rawAuto.filter { it.id != activeTrack.id && it.id !in manualIds }

                if (currentState.isShuffled && queue.size > 1) {
                    val shuffledAuto = (history + cleanAuto)
                        .filter { it.id != activeTrack.id && it.id !in manualIds }
                        .shuffled()
                    val shuffledItems = listOf(activeTrack) + retainedManual + shuffledAuto
                    val unshuffledItems = history + listOf(activeTrack) + retainedManual + cleanAuto
                    updateState(
                        currentState.copy(
                            items = shuffledItems,
                            manualQueue = retainedManual,
                            autoQueue = shuffledAuto,
                            playNextCount = updatedPlayNextCount,
                            unShuffledItems = unshuffledItems,
                            isPersonalizedRadioMode = radioMode,
                            isQueueClearedByUser = false
                        )
                    )
                } else {
                    val mergedItems = history + listOf(activeTrack) + retainedManual + cleanAuto
                    updateState(
                        currentState.copy(
                            items = mergedItems,
                            manualQueue = retainedManual,
                            autoQueue = cleanAuto,
                            playNextCount = updatedPlayNextCount,
                            unShuffledItems = emptyList(),
                            isPersonalizedRadioMode = radioMode,
                            isQueueClearedByUser = false
                        )
                    )
                }
                return
            }

            // Empty incoming queue means either advancing within existing queue or standalone single play
            val idxInManual = currentState.manualQueue.indexOfFirst { it.id == track.id }
            val idxInAuto = currentState.autoQueue.indexOfFirst { it.id == track.id }
            val idxInItems = currentState.items.indexOfFirst { it.id == track.id }

            when {
                idxInManual >= 0 -> {
                    val newManual = currentState.manualQueue.toMutableList()
                    newManual.removeAt(idxInManual)
                    val newPlayNextCount = if (idxInManual < currentState.playNextCount) {
                        (currentState.playNextCount - 1).coerceAtLeast(0)
                    } else {
                        currentState.playNextCount
                    }
                    val prefix = if (idxInItems >= 0) currentState.items.subList(0, idxInItems + 1) else listOf(track)
                    val updatedItems = prefix + newManual + currentState.autoQueue
                    updateState(
                        currentState.copy(
                            items = updatedItems,
                            manualQueue = newManual,
                            playNextCount = newPlayNextCount
                        )
                    )
                }

                idxInAuto >= 0 -> {
                    val newAuto = currentState.autoQueue.drop(idxInAuto + 1)
                    val prefix = if (idxInItems >= 0) currentState.items.subList(0, idxInItems + 1) else listOf(track)
                    val (retainedManual, updatedPlayNextCount) = removeFromManualPartition(
                        manual = currentState.manualQueue,
                        playNextCount = currentState.playNextCount,
                        trackId = track.id
                    )
                    val updatedItems = prefix + retainedManual + newAuto
                    updateState(
                        currentState.copy(
                            items = updatedItems,
                            manualQueue = retainedManual,
                            autoQueue = newAuto,
                            playNextCount = updatedPlayNextCount
                        )
                    )
                }

                idxInItems >= 0 -> {
                    // Navigating back into previously played history items: reconstruct autoQueue cleanly
                    val upcomingAfterIdx = currentState.items.drop(idxInItems + 1)
                    val manualIds = currentState.manualQueue.map { it.id }.toSet()
                    val derivedAuto = upcomingAfterIdx.filter { it.id !in manualIds }
                    val prefix = currentState.items.subList(0, idxInItems + 1)
                    updateState(
                        currentState.copy(
                            items = prefix + currentState.manualQueue + derivedAuto,
                            autoQueue = derivedAuto
                        )
                    )
                }

                else -> {
                    val radioMode = if (!preserveQueueMode) true else currentState.isPersonalizedRadioMode
                    val (retainedManual, updatedPlayNextCount) = removeFromManualPartition(
                        manual = currentState.manualQueue,
                        playNextCount = currentState.playNextCount,
                        trackId = track.id
                    )
                    val updatedItems = listOf(track) + retainedManual
                    updateState(
                        currentState.copy(
                            items = updatedItems,
                            manualQueue = retainedManual,
                            autoQueue = emptyList(),
                            playNextCount = updatedPlayNextCount,
                            unShuffledItems = emptyList(),
                            isPersonalizedRadioMode = radioMode
                        )
                    )
                }
            }
        }
    }

    fun replaceTrack(oldId: String, newTrack: VideoItem) {
        synchronized(lock) {
            val state = _queueState.value
            val updatedItems = state.items.map { if (it.id == oldId) newTrack else it }
            val updatedManual = state.manualQueue.map { if (it.id == oldId) newTrack else it }
            val updatedAuto = state.autoQueue.map { if (it.id == oldId) newTrack else it }
            val updatedUnshuffled = state.unShuffledItems.map { if (it.id == oldId) newTrack else it }
            updateState(
                state.copy(
                    items = updatedItems,
                    manualQueue = updatedManual,
                    autoQueue = updatedAuto,
                    unShuffledItems = updatedUnshuffled
                )
            )
        }
    }

    fun toggleShuffle(currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            val newState = !state.isShuffled
            if (newState) {
                val queue = state.items
                val manualIds = state.manualQueue.map { it.id }.toSet()
                val shuffled = if (currentTrack != null && queue.size > 1) {
                    val nonManualOthers = queue.filter { it.id != currentTrack.id && it.id !in manualIds }.shuffled()
                    listOf(currentTrack) + state.manualQueue + nonManualOthers
                } else {
                    queue.shuffled()
                }
                val newAuto = shuffled.filter { it.id != currentTrack?.id && it.id !in manualIds }
                updateState(
                    state.copy(
                        items = shuffled,
                        autoQueue = newAuto,
                        unShuffledItems = queue,
                        isShuffled = true
                    )
                )
            } else {
                val restored = if (state.unShuffledItems.isNotEmpty()) {
                    state.unShuffledItems
                } else {
                    state.items
                }
                val curIdx = currentTrack?.let { ct -> restored.indexOfFirst { it.id == ct.id } } ?: -1
                val manualIds = state.manualQueue.map { it.id }.toSet()
                val restoredAuto = if (curIdx >= 0) {
                    restored.drop(curIdx + 1).filter { it.id !in manualIds }
                } else {
                    state.autoQueue
                }
                updateState(
                    state.copy(
                        items = restored,
                        autoQueue = restoredAuto,
                        unShuffledItems = emptyList(),
                        isShuffled = false
                    )
                )
            }
            return newState
        }
    }

    fun removeFromQueue(trackId: String, activeTrackId: String?) {
        synchronized(lock) {
            val state = _queueState.value
            val currentQ = state.items.toMutableList()
            val removed = removeMatchingTrack(currentQ, trackId, activeTrackId)
            val newManual = state.manualQueue.toMutableList()
            var newPlayNextCount = state.playNextCount
            var manualRemoved = false
            for (i in newManual.lastIndex downTo 0) {
                if (newManual[i].id == trackId && trackId != activeTrackId) {
                    newManual.removeAt(i)
                    if (i < newPlayNextCount) {
                        newPlayNextCount = (newPlayNextCount - 1).coerceAtLeast(0)
                    }
                    manualRemoved = true
                }
            }
            val newAuto = state.autoQueue.filter { it.id != trackId || trackId == activeTrackId }
            if (!removed && !manualRemoved && newAuto.size == state.autoQueue.size) return

            val updatedUnshuffled = if (state.unShuffledItems.isNotEmpty()) {
                val unQ = state.unShuffledItems.toMutableList()
                removeMatchingTrack(unQ, trackId, activeTrackId)
                unQ
            } else {
                emptyList()
            }
            updateState(
                state.copy(
                    items = currentQ,
                    manualQueue = newManual,
                    autoQueue = newAuto,
                    playNextCount = newPlayNextCount.coerceIn(0, newManual.size),
                    unShuffledItems = updatedUnshuffled
                )
            )
        }
    }

    private fun removeMatchingTrack(
        list: MutableList<VideoItem>,
        trackId: String,
        activeTrackId: String?
    ): Boolean {
        return if (trackId == activeTrackId) {
            val activeIdx = list.indexOfFirst { it.id == activeTrackId }
            var changed = false
            for (i in list.lastIndex downTo 0) {
                if (list[i].id == trackId && i != activeIdx) {
                    list.removeAt(i)
                    changed = true
                }
            }
            changed
        } else {
            list.removeAll { it.id == trackId }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        synchronized(lock) {
            val state = _queueState.value
            val currentQ = state.items.toMutableList()
            if (fromIndex !in currentQ.indices || toIndex !in currentQ.indices || fromIndex == toIndex) return
            val moved = currentQ.removeAt(fromIndex)
            currentQ.add(toIndex, moved)

            val updatedUnshuffled = if (state.unShuffledItems.isNotEmpty()) {
                val unQ = state.unShuffledItems.toMutableList()
                val uFrom = unQ.indexOfFirst { it.id == moved.id }
                if (uFrom in unQ.indices) {
                    val targetNeighborId = currentQ.getOrNull(toIndex + 1)?.id
                    val uItem = unQ.removeAt(uFrom)
                    val uTarget = if (targetNeighborId != null) {
                        unQ.indexOfFirst { it.id == targetNeighborId }.takeIf { it >= 0 } ?: unQ.size
                    } else {
                        unQ.size
                    }
                    unQ.add(uTarget.coerceIn(0, unQ.size), uItem)
                }
                unQ
            } else {
                emptyList()
            }

            // Re-sync manualQueue and autoQueue relative order inside updated items
            val manualIds = state.manualQueue.map { it.id }.toSet()
            val reorderedManual = currentQ.filter { it.id in manualIds }
            val activeEndIdx = currentQ.size - state.manualQueue.size - state.autoQueue.size
            val upcoming = if (activeEndIdx in 0..currentQ.size) currentQ.drop(activeEndIdx) else currentQ
            val reorderedAuto = upcoming.filter { it.id !in manualIds }

            updateState(
                state.copy(
                    items = currentQ,
                    manualQueue = reorderedManual,
                    autoQueue = reorderedAuto,
                    playNextCount = state.playNextCount.coerceIn(0, reorderedManual.size),
                    unShuffledItems = updatedUnshuffled
                )
            )
        }
    }

    fun clearManualQueue(currentTrack: VideoItem?) {
        synchronized(lock) {
            val state = _queueState.value
            if (state.manualQueue.isEmpty()) return
            val manualIds = state.manualQueue.map { it.id }.toSet()
            val curIdx = currentTrack?.let { ct -> state.items.indexOfFirst { it.id == ct.id } }
                ?: state.items.indexOfFirst { it.id !in manualIds }.coerceAtLeast(0)
            val prefix = if (currentTrack != null && state.items.isNotEmpty()) {
                state.items.subList(0, (curIdx + 1).coerceAtMost(state.items.size))
            } else {
                emptyList()
            }
            val updatedItems = prefix + state.autoQueue
            updateState(
                state.copy(
                    items = updatedItems,
                    manualQueue = emptyList(),
                    playNextCount = 0
                )
            )
        }
    }

    fun clearUpcomingQueue(currentTrack: VideoItem?) {
        synchronized(lock) {
            updateState(
                _queueState.value.copy(
                    items = if (currentTrack != null) listOf(currentTrack) else emptyList(),
                    manualQueue = emptyList(),
                    autoQueue = emptyList(),
                    playNextCount = 0,
                    unShuffledItems = emptyList(),
                    isPersonalizedRadioMode = false,
                    isQueueClearedByUser = true
                )
            )
        }
    }

    /**
     * Inserts [track] immediately after [currentTrack], preserving FIFO order across
     * multiple sequential "Play Next" additions and keeping existing "Add to Queue" items after them.
     * Returns true if inserted into existing queue, false if caller should start playing [track] as new queue.
     */
    fun playNext(track: VideoItem, currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            if (currentTrack == null || state.items.isEmpty()) {
                updateState(state.copy(isQueueClearedByUser = false))
                return false
            }

            val curIdx = state.items.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)
            val prefix = state.items.subList(0, (curIdx + 1).coerceAtMost(state.items.size))

            val (cleanedManual, adjustedPlayNextCount) = removeFromManualPartition(
                manual = state.manualQueue,
                playNextCount = state.playNextCount,
                trackId = track.id
            )
            val newManual = cleanedManual.toMutableList()
            val insertManualIdx = adjustedPlayNextCount.coerceIn(0, newManual.size)
            newManual.add(insertManualIdx, track)
            val newPlayNextCount = (insertManualIdx + 1).coerceIn(0, newManual.size)

            val newAuto = state.autoQueue.filter { it.id != track.id }
            val updatedItems = prefix + newManual + newAuto

            updateState(
                state.copy(
                    items = updatedItems,
                    manualQueue = newManual,
                    autoQueue = newAuto,
                    playNextCount = newPlayNextCount,
                    isQueueClearedByUser = false
                )
            )
            return true
        }
    }

    /**
     * Appends [track] to the end of the manual queue so it always plays BEFORE
     * automatically recommended tracks ([PlaybackQueue.autoQueue]).
     * Returns true if queued (or already present), false if caller should start playing [track] as new queue.
     */
    fun addToQueue(track: VideoItem, currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            if (currentTrack == null || state.items.isEmpty()) {
                updateState(state.copy(isQueueClearedByUser = false))
                return false
            }

            val key = normalizeSongKey(track.title, track.artist)
            val alreadyInManual = state.manualQueue.any {
                it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key)
            }
            if (alreadyInManual) {
                if (state.isQueueClearedByUser) {
                    updateState(state.copy(isQueueClearedByUser = false))
                }
                return true
            }

            val curIdx = state.items.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)
            val prefix = state.items.subList(0, (curIdx + 1).coerceAtMost(state.items.size))
            val newManual = state.manualQueue + track
            val newAuto = state.autoQueue.filter { it.id != track.id }
            val updatedItems = prefix + newManual + newAuto

            updateState(
                state.copy(
                    items = updatedItems,
                    manualQueue = newManual,
                    autoQueue = newAuto,
                    isQueueClearedByUser = false
                )
            )
            return true
        }
    }

    fun preparePersonalizedRadio() {
        synchronized(lock) {
            updateState(
                _queueState.value.copy(
                    isQueueClearedByUser = false,
                    isPersonalizedRadioMode = true
                )
            )
        }
    }

    fun blockTrack(track: VideoItem) {
        synchronized(lock) {
            sessionBlockedIds.add(track.id)
            val key = normalizeSongKey(track.title, track.artist)
            if (key.isNotBlank()) {
                sessionBlockedKeys.add(key)
            }
            val state = _queueState.value
            val matchesBlocked: (VideoItem) -> Boolean = {
                it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key)
            }
            val currentQ = state.items.filterNot(matchesBlocked)
            val newManual = state.manualQueue.filterNot(matchesBlocked)
            val newAuto = state.autoQueue.filterNot(matchesBlocked)
            val updatedUnshuffled = if (state.unShuffledItems.isNotEmpty()) {
                state.unShuffledItems.filterNot(matchesBlocked)
            } else {
                emptyList()
            }
            updateState(
                state.copy(
                    items = currentQ,
                    manualQueue = newManual,
                    autoQueue = newAuto,
                    playNextCount = state.playNextCount.coerceIn(0, newManual.size),
                    unShuffledItems = updatedUnshuffled
                )
            )
        }
    }

    fun isTrackBlocked(track: VideoItem): Boolean {
        if (track.id in sessionBlockedIds) return true
        val key = normalizeSongKey(track.title, track.artist)
        return key.isNotBlank() && key in sessionBlockedKeys
    }

    fun getBlockedIdsSnapshot(): Set<String> = synchronized(sessionBlockedIds) { sessionBlockedIds.toSet() }

    fun markTrackPlayed(id: String) {
        synchronized(recentPlayedTrackIds) {
            recentPlayedTrackIds.remove(id)
            recentPlayedTrackIds.addLast(id)
            while (recentPlayedTrackIds.size > 150) {
                recentPlayedTrackIds.pollFirst()
            }
        }
    }

    fun getRecentlyPlayedIdsSnapshot(): Set<String> =
        synchronized(recentPlayedTrackIds) { recentPlayedTrackIds.toSet() }

    fun setReplenishing(replenishing: Boolean) {
        synchronized(lock) {
            if (_isReplenishing.value != replenishing) {
                _isReplenishing.value = replenishing
            }
            if (_queueState.value.isReplenishing != replenishing) {
                _queueState.value = _queueState.value.copy(isReplenishing = replenishing)
            }
        }
    }

    /**
     * Appends automatically recommended tracks strictly to [PlaybackQueue.autoQueue],
     * preserving all [PlaybackQueue.manualQueue] entries ahead of auto recommendations.
     */
    fun appendReplenishedTracks(tracks: List<VideoItem>): List<VideoItem> {
        synchronized(lock) {
            val state = _queueState.value
            val existingIds = (state.items + state.manualQueue + state.autoQueue).map { it.id }.toMutableSet()
            val existingKeys = (state.items + state.manualQueue + state.autoQueue)
                .mapNotNull { t -> normalizeSongKey(t.title, t.artist).takeIf { it.isNotBlank() } }
                .toMutableSet()

            val toAdd = mutableListOf<VideoItem>()
            for (candidate in tracks) {
                if (candidate.id in existingIds || isTrackBlocked(candidate)) continue
                val key = normalizeSongKey(candidate.title, candidate.artist)
                if (key.isNotBlank() && key in existingKeys) continue
                existingIds.add(candidate.id)
                if (key.isNotBlank()) existingKeys.add(key)
                toAdd.add(candidate)
            }
            if (toAdd.isEmpty()) return state.items

            val prefixSize = (state.items.size - state.manualQueue.size - state.autoQueue.size).coerceAtLeast(0)
            val prefix = state.items.take(prefixSize)
            val newAuto = state.autoQueue + toAdd
            val updatedItems = prefix + state.manualQueue + newAuto

            updateState(
                state.copy(
                    items = updatedItems,
                    autoQueue = newAuto
                )
            )
            return updatedItems
        }
    }

    fun shouldReplenishFor(currentTrack: VideoItem, isAutoplayEnabled: Boolean): Boolean {
        val state = _queueState.value
        if (state.isQueueClearedByUser || !isAutoplayEnabled || state.isReplenishing) return false
        val idx = state.items.indexOfFirst { it.id == currentTrack.id }
        if (idx < 0) return false
        return if (state.isPersonalizedRadioMode) {
            state.autoQueue.size <= 3 || idx >= (state.items.lastIndex - 3).coerceAtLeast(0)
        } else {
            state.autoQueue.size <= 2 || idx >= (state.items.lastIndex - 1).coerceAtLeast(0)
        }
    }

    fun nextTrackCandidate(current: VideoItem, fallbackPool: List<VideoItem>): VideoItem? {
        val state = _queueState.value
        val queue = state.items.ifEmpty {
            if (state.isQueueClearedByUser) emptyList() else fallbackPool
        }
        val idx = queue.indexOfFirst { it.id == current.id }
        return if (idx in 0 until queue.lastIndex) {
            queue[idx + 1]
        } else {
            null
        }
    }

    fun prevTrackCandidate(current: VideoItem, fallbackPool: List<VideoItem>): VideoItem? {
        val queue = _queueState.value.items.ifEmpty { fallbackPool }
        val idx = queue.indexOfFirst { it.id == current.id }
        val prevIdx = if (idx > 0) idx - 1 else queue.lastIndex
        return if (prevIdx in queue.indices) queue[prevIdx] else null
    }

    private fun removeFromManualPartition(
        manual: List<VideoItem>,
        playNextCount: Int,
        trackId: String
    ): Pair<List<VideoItem>, Int> {
        if (manual.isEmpty()) return manual to 0
        var adjustedPlayNext = playNextCount
        val remaining = mutableListOf<VideoItem>()
        manual.forEachIndexed { idx, item ->
            if (item.id == trackId) {
                if (idx < playNextCount) {
                    adjustedPlayNext = (adjustedPlayNext - 1).coerceAtLeast(0)
                }
            } else {
                remaining.add(item)
            }
        }
        return remaining to adjustedPlayNext.coerceIn(0, remaining.size)
    }

    private fun updateState(next: PlaybackQueue) {
        _queueState.value = next
        _items.value = next.items
        _manualQueue.value = next.manualQueue
        _autoQueue.value = next.autoQueue
        _isShuffled.value = next.isShuffled
    }

    companion object {
        fun normalizeSongKey(title: String, artist: String): String {
            val cleanTitle = title.lowercase(Locale.ROOT)
                .replace(Regex("""\((?:official|video|audio|lyric|hd|4k|remix|version)[^)]*\)"""), "")
                .replace(Regex("""\[(?:official|video|audio|lyric|hd|4k|remix|version)[^\]]*\]"""), "")
                .replace(Regex("""[^a-z0-9]"""), "")
            val cleanArtist = artist.lowercase(Locale.ROOT)
                .replace(Regex("""[^a-z0-9]"""), "")
            return "$cleanTitle|$cleanArtist"
        }

        fun cleanSongTitle(raw: String): String {
            return raw.lowercase(Locale.ROOT)
                .replace(Regex("""\([^)]*\)"""), " ")
                .replace(Regex("""\[[^]]*\]"""), " ")
                .replace(Regex("""(?i)\b(official|video|audio|lyrics?|remix|hd|4k|song|full video|dance|dj|status|ringtone|slowed|reverb)\b"""), " ")
                .replace(Regex("""[^a-zA-Z0-9\u0900-\u097F]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
    }
}
