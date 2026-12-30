package com.sisland.app.state

import com.sisland.app.activity.ActivityPolicy

data class NoticeSource(val pkg: String, val channelId: String?)
data class NoticeChange(val changed: Boolean, val newArrival: Boolean)

/** Active notification metadata. Neither the notification object nor its text is retained here. */
class NoticeShelf {
    private data class Entry(val source: NoticeSource, val eventTime: Long)
    private val active = linkedMapOf<String, Entry>()

    fun post(key: String, source: NoticeSource, eventTime: Long, onlyOnce: Boolean,
             options: Options): NoticeChange {
        val pkg=source.pkg
        if (pkg == ActivityPolicy.SYSTEM_UI || ActivityPolicy.excluded(pkg) ||
            Privacy.sensitive(pkg) || options.blocked(pkg)) return NoticeChange(remove(key),false)
        val previous=active[key]
        if (previous==null || previous.source.pkg!=pkg || (!onlyOnce && eventTime>previous.eventTime)) {
            // Updating title/actions at the same timestamp neither moves nor replays an alert.
            active.remove(key)
            active[key]=Entry(source,eventTime)
            return NoticeChange(true,true)
        }
        if (previous.source!=source) {
            active[key]=previous.copy(source=source)
            return NoticeChange(true,false)
        }
        return NoticeChange(false,false)
    }

    fun remove(key: String) = active.remove(key)!=null

    fun recent(options: Options, count: Int): List<NoticeSource> =
        active.values.toList().asReversed().asSequence().map { it.source }
            .filterNot { options.blocked(it.pkg) }.distinctBy { it.pkg }.take(count).toList()

    fun icons(options: Options, locked: Boolean): List<String> =
        if (locked || !options.cleanStatus) emptyList() else recent(options,2).map { it.pkg }

    fun clear() = active.clear()
}
