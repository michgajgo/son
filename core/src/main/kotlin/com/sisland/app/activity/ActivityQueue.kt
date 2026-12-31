package com.sisland.app.activity

enum class Kind { CALL, TIMER, PROGRESS, MEDIA, NOTICE }
enum class Face { INCOMING, CALL, TIMER, STOPWATCH, ALARM, MUSIC, PROGRESS, RECORD, SCREEN, HOTSPOT, TORCH }
data class TorchState(val available: Boolean=false, val on: Boolean=false, val strength: Int=1, val maximum: Int=1) {
    fun level(requested: Int) = requested.coerceIn(1,maximum.coerceAtLeast(1))
    fun sliderLevel(fromTop: Float): Float = 1f+(maximum.coerceAtLeast(1)-1)*(1f-fromTop.coerceIn(0f,1f))
    companion object { const val KEY = "torch" }
}
enum class Control { ANSWER, DECLINE, END, PLAY, PAUSE, PREVIOUS, NEXT, SEEK, MUTE, SPEAKER, RESUME, CANCEL, OPEN }
interface Artwork
// Deliberately no data-class toString for transient metadata.
class Track(val title: String, val playing: Boolean, val art: Artwork?, val duration: Long = 0,
            private val position: Long = 0, private val updated: Long = 0, private val speed: Float = 1f) {
    fun positionAt(now: Long): Long = (position + if (playing && updated > 0) ((now-updated).coerceAtLeast(0)*speed).toLong() else 0L)
        .coerceIn(0,duration.coerceAtLeast(0))
}
data class LiveItem(val key: String, val kind: Kind, val started: Long, val remainingSec: Int? = null,
                    val face: Face? = null, val clock: ClockReading? = null,
                    val controls: Set<Control> = emptySet(), val track: Track? = null,
                    val distance: String? = null, val percent: Int? = null, val richProgress: Boolean = false,
                    val durationSec: Long? = null, val navigation: Boolean = false, val torch: TorchState? = null)
enum class Mode { Idle, Single, DualRich, Triple, Expanded }

data class ActivityQueue(
    val ordered: List<LiveItem> = emptyList(),
    val offset: Int = 0,
    val expanded: String? = null,
    val hidden: Set<String> = emptySet()
) {
    val mode: Mode get() = when {
        expanded != null -> Mode.Expanded
        ordered.isEmpty() -> Mode.Idle
        ordered.size == 1 -> Mode.Single
        ordered.size == 2 -> Mode.DualRich
        else -> Mode.Triple
    }
    val visible: List<LiveItem> get() = ActivitySelector.select(ordered, offset)

    fun put(item: LiveItem): ActivityQueue {
        if (item.key in hidden) return this
        val previous = ordered.find { it.key == item.key }
        val next = if (previous == null) ordered + item else ordered.map {
            if (it.key == item.key) item.copy(started = it.started) else it
        }
        val sorted = next.sortedWith(compareBy<LiveItem> { it.kind }.thenBy { it.started })
        return copy(ordered = sorted, offset = if (previous?.kind == item.kind) offset else 0)
    }
    fun remove(key: String) = when {
        key in hidden -> copy(hidden = hidden - key)
        ordered.none { it.key == key } -> this
        else -> copy(ordered = ordered.filterNot { it.key == key }, offset = 0,
            expanded = expanded?.takeUnless { it == key })
    }

    // Keep a tombstone only until the source notification/session really ends.
    fun hide(key: String) = if (ordered.any { it.key == key })
        remove(key).copy(hidden = hidden + key) else this

    fun expand(key: String?) = copy(expanded = key?.takeIf { id -> ordered.any { it.key == id } })
    fun swipe(step: Int): ActivityQueue {
        if (ordered.size < 2) return this
        if (expanded != null) {
            val index = ordered.indexOfFirst { it.key == expanded }
            val target = Math.floorMod(index + step,ordered.size)
            val fixed = ActivitySelector.fixedCount(ordered)
            return copy(expanded = ordered[target].key,offset = (target-fixed).coerceAtLeast(0))
        }
        val size = ordered.size - ActivitySelector.fixedCount(ordered)
        return copy(offset = Math.floorMod(offset + step, size))
    }
}

object ActivitySelector {
    fun fixedCount(items: List<LiveItem>) = if (items.firstOrNull()?.kind == Kind.CALL) 1 else 0
    fun select(items: List<LiveItem>, offset: Int): List<LiveItem> {
        if (items.size <= 1) return items
        val n = fixedCount(items)
        return items.take(n) + List(minOf(3,items.size) - n) { items[n + Math.floorMod(it + offset, items.size - n)] }
    }
}
