package com.sisland.app.state

import com.sisland.app.activity.*

/** Timing and geometry in the reference's 393-point portrait coordinate system. */
fun Int.bannerRange() = coerceIn(2000,8000)
fun Mini.dwell(o: Options): Long = when (this) {
    Mini.NOTICE -> o.noticeMs.bannerRange().toLong()
    Mini.TORCH_ON,Mini.TORCH_OFF -> if (o.referenceEvents) 1820L else o.eventMs.bannerRange().toLong()
    Mini.SILENT,Mini.VIBRATE,Mini.SOUND -> if (o.referenceEvents) 1720L else o.eventMs.bannerRange().toLong()
    Mini.UNLOCK -> 760
    Mini.UNLOCK_CHECK -> 1160
    else -> o.eventMs.bannerRange().toLong()
}
val Mini.durationMs: Long get() = dwell(Options())

fun acceptsTouch(passive: Boolean, hasItems: Boolean, pulse: Pulse?) = !passive && (hasItems || pulse != null)

/** Instagram uses the top edge for its camera and editor, including inside its main activity. */
fun Options.hideOverlayIn(pkg: String): Boolean =
    blocked(pkg) || (pkg == "com.instagram.android" && pkg !in allowed)

/** Monotonic, resumable countdown. A hold never resets the budget. */
class Dwell(private var budget: Long, now: Long) {
    private var start: Long? = now
    val paused get() = start == null
    fun remaining(now: Long) = (budget - (start?.let { (now-it).coerceAtLeast(0) } ?: 0)).coerceAtLeast(0)
    fun pause(now: Long) { budget = remaining(now); start = null }
    fun resume(now: Long) { if (paused) start = now }
}

fun statusTime(hour: Int, minute: Int, clock24: Boolean): String {
    val h = if (clock24) hour.toString().padStart(2,'0') else ((hour+11)%12+1).toString()
    return "$h:${minute.toString().padStart(2,'0')}"
}

val Mini.widthPoints: Float get() = when (this) {
    Mini.CHARGE, Mini.LOW -> 358f
    Mini.TORCH_ON,Mini.TORCH_OFF -> 178f
    Mini.NOTICE -> 172f
    Mini.SILENT, Mini.VIBRATE, Mini.SOUND -> 176f
    Mini.HEADSET, Mini.RECORD, Mini.SCREEN, Mini.HOTSPOT -> 184f
    Mini.UNLOCK -> 166f
    Mini.UNLOCK_CHECK -> 126f
    Mini.SAVED -> 355f
    else -> 184f
}

val Mini.lockSafe: Boolean get() = this in setOf(Mini.CHARGE,Mini.LOW,Mini.SILENT,
    Mini.VIBRATE,Mini.SOUND,Mini.HEADSET,Mini.TORCH_ON,Mini.TORCH_OFF,Mini.FOCUS_ON,Mini.FOCUS_OFF)

enum class CardStyle { FULL, TIMER, CALL, RECORDER, TORCH }

fun LiveItem.cardStyle() = when (face) {
    Face.TIMER,Face.STOPWATCH,Face.ALARM -> CardStyle.TIMER
    Face.INCOMING,Face.CALL -> CardStyle.CALL
    Face.SCREEN,Face.RECORD -> CardStyle.RECORDER
    Face.TORCH -> CardStyle.TORCH
    else -> CardStyle.FULL
}

/** Keep music on the camera and let a running timer detach. Do not expose metadata on the keyguard. */
fun ActivityQueue.pages(locked: Boolean, inApp: Set<String>): List<LiveItem> =
    ordered.filter { locked || it.key !in inApp || it.face==Face.INCOMING }.sortedBy {
        when {
            it.kind == Kind.CALL -> 0
            it.kind == Kind.MEDIA && it.track?.playing == true -> 1
            it.kind == Kind.TIMER -> 2
            it.face == Face.TORCH -> 3
            it.kind == Kind.MEDIA -> 4
            else -> 5
        }
    }

fun ActivityQueue.presented(locked: Boolean, inApp: Set<String> = emptySet()): List<LiveItem> {
    val ranked = pages(locked,inApp).take(3)
    if (!locked) return ranked
    return ranked.map { item ->
        item.copy(controls=emptySet(),track=item.track?.let { Track("",it.playing,null) },distance=null)
    }
}

/** A charger can wake the panel after the battery broadcast. Replay once, only while still plugged in. */
class WakeCharge {
    private var pending: Pulse? = null
    private var at = 0L
    fun remember(level: Int?, now: Long) {
        pending = level?.let { Pulse(Mini.CHARGE,"충전 중",it.coerceIn(0,100)) }
        at = now
    }
    fun take(now: Long): Pulse? {
        val result = pending?.takeIf { now-at in 0..15000 }
        pending = null
        return result
    }
}
