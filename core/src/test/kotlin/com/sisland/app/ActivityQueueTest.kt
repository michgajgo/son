package com.sisland.app

import com.sisland.app.activity.*
import org.junit.Assert.*
import org.junit.Test

class ActivityQueueTest {
    private val queue = Kind.entries.reversed().fold(ActivityQueue()) { q, kind ->
        q.put(LiveItem(kind.name, kind, (10 - kind.ordinal).toLong()))
    }
    @Test fun reverseInsertionStillRespectsPriority() {
        assertEquals(listOf(Kind.CALL, Kind.TIMER, Kind.PROGRESS, Kind.MEDIA, Kind.NOTICE), queue.ordered.map { it.kind })
        assertEquals(Mode.Triple, queue.mode)
        assertEquals(3, queue.visible.size)
    }
    @Test fun callRemainsPinnedAcrossWraparound() {
        val next = queue.swipe(1)
        assertEquals(listOf(Kind.CALL, Kind.PROGRESS, Kind.MEDIA), next.visible.map { it.kind })
        assertEquals(queue.visible, next.swipe(-1).visible)
        assertEquals(Kind.NOTICE, queue.swipe(-1).visible[1].kind)
        assertEquals(listOf(Kind.TIMER, Kind.PROGRESS, Kind.MEDIA), next.remove("CALL").visible.map { it.kind })
    }
    @Test fun stableUpdateAndRichSecondary() {
        val two = ActivityQueue().put(LiveItem("a",Kind.TIMER,0)).put(LiveItem("b",Kind.TIMER,0))
        val updated = two.put(LiveItem("b",Kind.TIMER,20,222))
        assertEquals(Mode.DualRich, updated.mode)
        assertEquals(listOf("a","b"), updated.visible.map { it.key })
        assertEquals(0L, updated.visible.last().started)
        assertEquals(222, updated.visible.last().remainingSec)
    }
    @Test fun sameKeyNeverDuplicatesOrResetsScroll() {
        val browsing = queue.swipe(1)
        val update = browsing.put(LiveItem("MEDIA",Kind.MEDIA,200))
        assertEquals(browsing, update)
        assertEquals(5, update.ordered.size)
    }
}
