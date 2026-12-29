package com.sisland.app.state

import com.sisland.app.activity.ActivityPolicy

/** One entry per active notification, in posting order. Never retain the notification or its text. */
class NoticeShelf {
    private val active = linkedMapOf<String, String>()

    fun update(key: String, pkg: String?, options: Options): Boolean {
        if (pkg == null || pkg == ActivityPolicy.SYSTEM_UI || ActivityPolicy.excluded(pkg) ||
            Privacy.sensitive(pkg) || options.blocked(pkg)) return active.remove(key) != null
        if (active[key] == pkg) return false
        active[key] = pkg
        return true
    }

    fun icons(options: Options, locked: Boolean): List<String> {
        if (locked || !options.cleanStatus) return emptyList()
        return active.values.toList().asReversed().asSequence()
            .filterNot { options.blocked(it) }.distinct().take(2).toList()
    }
    fun clear() = active.clear()
}
