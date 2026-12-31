package com.sisland.app.activity

/** Remembers packages from application events, so a focus-only Back/Home still restores the island. */
class ForegroundWindows {
    private val packages = linkedMapOf<Int,String>()
    private var window: Int? = null
    var foreground = ""
        private set
    var revision = 0L
        private set

    fun record(id: Int, pkg: String) {
        if (id<0) return
        packages.remove(id)
        packages[id]=pkg
        if (packages.size>24) packages.remove(packages.keys.first())
    }

    fun sync(focused: Int?) {
        // A transient system window, keyboard or overlay is not an app handoff.
        if (focused!=null) select(focused,packages[focused] ?: foreground)
    }

    fun select(id: Int, pkg: String) {
        val next = id.takeIf { it>=0 } ?: window.takeIf { pkg==foreground }
        if (window==next && foreground==pkg) return
        window=next
        foreground=pkg
        revision++
    }
}
