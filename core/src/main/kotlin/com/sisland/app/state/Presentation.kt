package com.sisland.app.state

import com.sisland.app.activity.*

/** Timing and geometry in the reference's 393-point portrait coordinate system. */
val Mini.durationMs: Long get() = when (this) {
    Mini.CHARGE -> 2950
    Mini.HEADSET -> 3200
    Mini.UNLOCK -> 760
    Mini.UNLOCK_CHECK -> 1350
    Mini.SILENT, Mini.VIBRATE, Mini.SOUND, Mini.LOW -> 1750
    Mini.TORCH_ON, Mini.TORCH_OFF, Mini.FOCUS_ON, Mini.FOCUS_OFF -> 1850
    else -> 2000
}

val Mini.widthPoints: Float get() = when (this) {
    Mini.CHARGE, Mini.LOW -> 358f
    Mini.SILENT, Mini.VIBRATE, Mini.SOUND -> 232f
    Mini.HEADSET, Mini.RECORD, Mini.SCREEN, Mini.HOTSPOT -> 184f
    Mini.UNLOCK -> 166f
    Mini.UNLOCK_CHECK -> 126f
    Mini.SAVED -> 355f
    else -> 208f
}

val Mini.lockSafe: Boolean get() = this in setOf(Mini.CHARGE,Mini.LOW,Mini.SILENT,
    Mini.VIBRATE,Mini.SOUND,Mini.HEADSET,Mini.TORCH_ON,Mini.TORCH_OFF,Mini.FOCUS_ON,Mini.FOCUS_OFF)

enum class CardStyle { FULL, TIMER, CALL, RECORDER }

fun LiveItem.cardStyle() = when (face) {
    Face.TIMER,Face.STOPWATCH,Face.ALARM -> CardStyle.TIMER
    Face.INCOMING,Face.CALL -> CardStyle.CALL
    Face.SCREEN,Face.RECORD -> CardStyle.RECORDER
    else -> CardStyle.FULL
}

/** Keep music on the camera and let a running timer detach. Do not expose metadata on the keyguard. */
fun ActivityQueue.presented(locked: Boolean): List<LiveItem> {
    val ranked = ordered.sortedBy {
        when {
            it.kind == Kind.CALL -> 0
            it.kind == Kind.MEDIA && it.track?.playing == true -> 1
            it.kind == Kind.TIMER -> 2
            it.kind == Kind.MEDIA -> 3
            else -> 4
        }
    }.take(3)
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
