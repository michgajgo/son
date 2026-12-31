package com.sisland.app.state

/** Main-thread lifetime. Remove the window first even on partial startup failure. */
class OverlaySession(val id: Long, private val detach: () -> Unit) : AutoCloseable {
    private val cleanups = ArrayDeque<() -> Unit>()
    var closed = false
        private set

    fun onClose(cleanup: () -> Unit) {
        if (closed) cleanup() else cleanups.addFirst(cleanup)
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching(detach)
        while (cleanups.isNotEmpty()) runCatching(cleanups.removeFirst())
    }
}
