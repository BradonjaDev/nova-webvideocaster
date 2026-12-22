package dev.bradonja.novacast.playback

import dev.bradonja.novacast.core.CastableMedia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class RepeatMode { OFF, ALL, ONE }

@Serializable
data class QueueEntry(val entryId: String, val media: CastableMedia)

/**
 * [entries] is always in play order. [originalOrder] remembers the order before shuffling so that
 * turning shuffle off puts everything back.
 */
@Serializable
data class QueueState(
    val entries: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val originalOrder: List<String> = emptyList(),
    val autoAdvance: Boolean = true,
) {
    val current: QueueEntry? get() = entries.getOrNull(currentIndex)
    val upcoming: List<QueueEntry> get() = if (currentIndex < 0) entries else entries.drop(currentIndex + 1)
    val hasNext: Boolean get() = entries.isNotEmpty() && (currentIndex < entries.lastIndex || repeat == RepeatMode.ALL)
    val hasPrevious: Boolean get() = currentIndex > 0
    val isEmpty: Boolean get() = entries.isEmpty()
}

/** The playback queue. Independent of playlists: anything can be queued at any time. */
class QueueManager(initial: QueueState = QueueState(), private val random: Random = Random.Default) {
    private val _state = MutableStateFlow(sanitize(initial))
    val state: StateFlow<QueueState> = _state.asStateFlow()

    private var counter = 0L
    private fun entry(media: CastableMedia) = QueueEntry("q${System.nanoTime()}-${counter++}", media)

    /** Replaces the whole queue (e.g. "play this playlist") and returns the entry to start with. */
    @Synchronized
    fun replace(items: List<CastableMedia>, startIndex: Int = 0): QueueEntry? {
        val entries = items.map(::entry)
        if (entries.isEmpty()) {
            _state.value = _state.value.copy(entries = emptyList(), currentIndex = -1, originalOrder = emptyList())
            return null
        }
        val start = startIndex.coerceIn(0, entries.lastIndex)
        var next = _state.value.copy(entries = entries, currentIndex = start, originalOrder = entries.map { it.entryId })
        if (next.shuffle) next = shuffled(next)
        _state.value = next
        return next.current
    }

    /** Puts [media] right after the current item and makes it current. The rest of the queue stays. */
    @Synchronized
    fun playNow(media: CastableMedia): QueueEntry {
        val s = _state.value
        val e = entry(media)
        val at = (s.currentIndex + 1).coerceIn(0, s.entries.size)
        _state.value = s.copy(entries = s.entries.insertAt(at, e), currentIndex = at, originalOrder = s.originalOrder.insertAfter(s.current?.entryId, e.entryId))
        return e
    }

    @Synchronized
    fun playNext(media: CastableMedia): QueueEntry {
        val s = _state.value
        val e = entry(media)
        val at = (s.currentIndex + 1).coerceIn(0, s.entries.size)
        _state.value = s.copy(entries = s.entries.insertAt(at, e), originalOrder = s.originalOrder.insertAfter(s.current?.entryId, e.entryId))
        return e
    }

    @Synchronized
    fun addLast(media: CastableMedia): QueueEntry {
        val s = _state.value
        val e = entry(media)
        _state.value = s.copy(entries = s.entries + e, originalOrder = s.originalOrder + e.entryId)
        return e
    }

    @Synchronized
    fun remove(entryId: String) {
        val s = _state.value
        val index = s.entries.indexOfFirst { it.entryId == entryId }
        if (index < 0) return
        val newIndex = when {
            index < s.currentIndex -> s.currentIndex - 1
            // The item after the removed one becomes "next".
            index == s.currentIndex -> s.currentIndex - 1
            else -> s.currentIndex
        }
        _state.value = s.copy(entries = s.entries.filterNot { it.entryId == entryId }, currentIndex = newIndex, originalOrder = s.originalOrder - entryId)
    }

    /** Moves an entry within play order; the current item keeps playing wherever it lands. */
    @Synchronized
    fun move(from: Int, to: Int) {
        val s = _state.value
        if (from !in s.entries.indices || to !in s.entries.indices || from == to) return
        val currentId = s.current?.entryId
        val list = s.entries.toMutableList().apply { add(to, removeAt(from)) }
        _state.value = s.copy(
            entries = list,
            currentIndex = list.indexOfFirst { it.entryId == currentId },
            originalOrder = if (s.shuffle) s.originalOrder else list.map { it.entryId },
        )
    }

    @Synchronized
    fun jumpTo(entryId: String): QueueEntry? {
        val s = _state.value
        val index = s.entries.indexOfFirst { it.entryId == entryId }
        if (index < 0) return null
        _state.value = s.copy(currentIndex = index)
        return s.entries[index]
    }

    /**
     * Advances the queue. [userInitiated] distinguishes the skip button from a video that ended:
     * repeat-one only applies to the latter.
     */
    @Synchronized
    fun next(userInitiated: Boolean): QueueEntry? {
        val s = _state.value
        if (s.entries.isEmpty()) return null
        if (!userInitiated) {
            if (!s.autoAdvance) return null
            if (s.repeat == RepeatMode.ONE && s.current != null) return s.current
        }
        val nextIndex = s.currentIndex + 1
        if (nextIndex <= s.entries.lastIndex) {
            _state.value = s.copy(currentIndex = nextIndex)
            return s.entries[nextIndex]
        }
        if (s.repeat != RepeatMode.ALL) return null
        var wrapped = s.copy(currentIndex = 0)
        if (s.shuffle && s.entries.size > 1) wrapped = shuffled(wrapped.copy(currentIndex = -1)).copy(currentIndex = 0)
        _state.value = wrapped
        return wrapped.current
    }

    @Synchronized
    fun previous(): QueueEntry? {
        val s = _state.value
        if (s.currentIndex <= 0) return null
        _state.value = s.copy(currentIndex = s.currentIndex - 1)
        return _state.value.current
    }

    @Synchronized
    fun setShuffle(enabled: Boolean) {
        val s = _state.value
        if (s.shuffle == enabled) return
        _state.value = if (enabled) shuffled(s.copy(shuffle = true)) else {
            val byId = s.entries.associateBy { it.entryId }
            val restored = s.originalOrder.mapNotNull(byId::get) + s.entries.filter { it.entryId !in s.originalOrder }
            s.copy(shuffle = false, entries = restored, currentIndex = restored.indexOfFirst { it.entryId == s.current?.entryId })
        }
    }

    @Synchronized
    fun cycleRepeat() {
        val s = _state.value
        _state.value = s.copy(repeat = RepeatMode.entries[(s.repeat.ordinal + 1) % RepeatMode.entries.size])
    }

    @Synchronized
    fun setAutoAdvance(enabled: Boolean) { _state.value = _state.value.copy(autoAdvance = enabled) }

    /** Nothing is playing any more, but the queue itself is kept. */
    @Synchronized
    fun clearCurrent() { _state.value = _state.value.copy(currentIndex = -1) }

    @Synchronized
    fun clear() { _state.value = _state.value.copy(entries = emptyList(), currentIndex = -1, originalOrder = emptyList()) }

    /** Updates the stored media of an entry, e.g. after a refreshed stream URL. */
    @Synchronized
    fun update(entryId: String, transform: (CastableMedia) -> CastableMedia) {
        val s = _state.value
        _state.value = s.copy(entries = s.entries.map { if (it.entryId == entryId) it.copy(media = transform(it.media)) else it })
    }

    /** Shuffles everything after the current item; the current one stays where it is. */
    private fun shuffled(s: QueueState): QueueState {
        val head = s.entries.take(s.currentIndex + 1)
        val tail = s.entries.drop(s.currentIndex + 1).shuffled(random)
        return s.copy(entries = head + tail)
    }

    private fun sanitize(s: QueueState): QueueState {
        val index = if (s.currentIndex in s.entries.indices) s.currentIndex else -1
        val ids = s.entries.map { it.entryId }
        return s.copy(currentIndex = index, originalOrder = s.originalOrder.filter { it in ids }.ifEmpty { ids })
    }

    private fun <T> List<T>.insertAt(index: Int, item: T): List<T> = toMutableList().apply { add(index.coerceIn(0, size), item) }

    private fun List<String>.insertAfter(anchor: String?, id: String): List<String> {
        val at = anchor?.let(::indexOf) ?: -1
        return if (at < 0) this + id else insertAt(at + 1, id)
    }
}
