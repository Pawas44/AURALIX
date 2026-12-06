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
 * Pure state machine managing the playback queue, shuffle ordering,
 * track blocking ("Don't play this"), and recent-play deduplication.
 */
class QueueManager {

    private val lock = Any()

    private val _queueState = MutableStateFlow(PlaybackQueue())
    val queueState: StateFlow<PlaybackQueue> = _queueState.asStateFlow()

    private val _items = MutableStateFlow<List<VideoItem>>(emptyList())
    val items: StateFlow<List<VideoItem>> = _items.asStateFlow()

    private val _isShuffled = MutableStateFlow(false)
    val isShuffled: StateFlow<Boolean> = _isShuffled.asStateFlow()

    private val _isReplenishing = MutableStateFlow(false)
    val isReplenishing: StateFlow<Boolean> = _isReplenishing.asStateFlow()

    private val recentPlayedTrackIds = ConcurrentLinkedDeque<String>()
    private val sessionBlockedIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val sessionBlockedKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun currentItems(): List<VideoItem> = _items.value

    fun currentState(): PlaybackQueue = _queueState.value

    fun setQueue(queue: List<VideoItem>) {
        if (queue.isEmpty()) return
        synchronized(lock) {
            val cleared = if (queue.size > 1) false else _queueState.value.isQueueClearedByUser
            updateState(
                _queueState.value.copy(
                    items = queue,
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
                val radioMode = if (!preserveQueueMode) queue.size <= 1 else currentState.isPersonalizedRadioMode
                if (currentState.isShuffled && queue.size > 1) {
                    val trackIdx = queue.indexOfFirst { it === track || it.id == track.id }.coerceAtLeast(0)
                    val others = queue.filterIndexed { idx, _ -> idx != trackIdx }.shuffled()
                    val shuffled = listOf(queue[trackIdx]) + others
                    updateState(
                        currentState.copy(
                            items = shuffled,
                            unShuffledItems = queue,
                            isPersonalizedRadioMode = radioMode,
                            isQueueClearedByUser = false
                        )
                    )
                } else {
                    updateState(
                        currentState.copy(
                            items = queue,
                            unShuffledItems = emptyList(),
                            isPersonalizedRadioMode = radioMode,
                            isQueueClearedByUser = false
                        )
                    )
                }
            } else if (currentState.items.none { it.id == track.id }) {
                val radioMode = if (!preserveQueueMode) true else currentState.isPersonalizedRadioMode
                updateState(
                    currentState.copy(
                        items = listOf(track),
                        isPersonalizedRadioMode = radioMode
                    )
                )
            }
        }
    }

    fun replaceTrack(oldId: String, newTrack: VideoItem) {
        synchronized(lock) {
            val state = _queueState.value
            val updatedItems = state.items.map { if (it.id == oldId) newTrack else it }
            val updatedUnshuffled = state.unShuffledItems.map { if (it.id == oldId) newTrack else it }
            updateState(state.copy(items = updatedItems, unShuffledItems = updatedUnshuffled))
        }
    }

    fun toggleShuffle(currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            val newState = !state.isShuffled
            if (newState) {
                val queue = state.items
                val shuffled = if (currentTrack != null && queue.size > 1) {
                    val others = queue.filter { it.id != currentTrack.id }.shuffled()
                    listOf(currentTrack) + others
                } else {
                    queue.shuffled()
                }
                updateState(
                    state.copy(
                        items = shuffled,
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
                updateState(
                    state.copy(
                        items = restored,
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
            if (!removed) return

            val updatedUnshuffled = if (state.unShuffledItems.isNotEmpty()) {
                val unQ = state.unShuffledItems.toMutableList()
                removeMatchingTrack(unQ, trackId, activeTrackId)
                unQ
            } else {
                emptyList()
            }
            updateState(state.copy(items = currentQ, unShuffledItems = updatedUnshuffled))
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
            updateState(state.copy(items = currentQ, unShuffledItems = updatedUnshuffled))
        }
    }

    fun clearUpcomingQueue(currentTrack: VideoItem?) {
        synchronized(lock) {
            updateState(
                _queueState.value.copy(
                    items = if (currentTrack != null) listOf(currentTrack) else emptyList(),
                    unShuffledItems = emptyList(),
                    isPersonalizedRadioMode = false,
                    isQueueClearedByUser = true
                )
            )
        }
    }

    /**
     * Inserts [track] immediately after [currentTrack].
     * Returns true if inserted into existing queue, false if caller should start playing [track] as new queue.
     */
    fun playNext(track: VideoItem, currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            if (currentTrack == null || state.items.isEmpty()) {
                updateState(state.copy(isQueueClearedByUser = false))
                return false
            }
            val queue = state.items.toMutableList()
            val curIdx = queue.indexOfFirst { it.id == currentTrack.id }.coerceAtLeast(0)
            for (i in queue.lastIndex downTo curIdx + 1) {
                if (queue[i].id == track.id) queue.removeAt(i)
            }
            val insertIdx = (curIdx + 1).coerceIn(0, queue.size)
            queue.add(insertIdx, track)
            updateState(state.copy(items = queue, isQueueClearedByUser = false))
            return true
        }
    }

    /**
     * Appends [track] to the end of the queue.
     * Returns true if appended (or already present), false if caller should start playing [track] as new queue.
     */
    fun addToQueue(track: VideoItem, currentTrack: VideoItem?): Boolean {
        synchronized(lock) {
            val state = _queueState.value
            if (currentTrack == null || state.items.isEmpty()) {
                updateState(state.copy(isQueueClearedByUser = false))
                return false
            }
            val queue = state.items.toMutableList()
            if (queue.none { it.id == track.id }) {
                queue.add(track)
                updateState(state.copy(items = queue, isQueueClearedByUser = false))
            } else if (state.isQueueClearedByUser) {
                updateState(state.copy(isQueueClearedByUser = false))
            }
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
            val currentQ = state.items.toMutableList()
            currentQ.removeAll { it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key) }

            val updatedUnshuffled = if (state.unShuffledItems.isNotEmpty()) {
                val unQ = state.unShuffledItems.toMutableList()
                unQ.removeAll { it.id == track.id || (key.isNotBlank() && normalizeSongKey(it.title, it.artist) == key) }
                unQ
            } else {
                emptyList()
            }
            updateState(state.copy(items = currentQ, unShuffledItems = updatedUnshuffled))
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

    fun appendReplenishedTracks(tracks: List<VideoItem>): List<VideoItem> {
        synchronized(lock) {
            val state = _queueState.value
            val existingIds = state.items.map { it.id }.toSet()
            val toAdd = tracks.filter { it.id !in existingIds && !isTrackBlocked(it) }
            if (toAdd.isEmpty()) return state.items
            val updated = state.items + toAdd
            updateState(state.copy(items = updated))
            return updated
        }
    }

    fun shouldReplenishFor(currentTrack: VideoItem, isAutoplayEnabled: Boolean): Boolean {
        val state = _queueState.value
        if (state.isQueueClearedByUser || !isAutoplayEnabled || state.isReplenishing) return false
        val idx = state.items.indexOfFirst { it.id == currentTrack.id }
        return if (state.isPersonalizedRadioMode) {
            idx >= 0 && idx >= (state.items.lastIndex - 2).coerceAtLeast(0)
        } else {
            idx >= 0 && idx == state.items.lastIndex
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

    private fun updateState(next: PlaybackQueue) {
        _queueState.value = next
        _items.value = next.items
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
