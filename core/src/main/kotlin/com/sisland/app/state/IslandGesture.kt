package com.sisland.app.state

import kotlin.math.abs
import kotlin.math.max

enum class IslandGesture { TAP, LEFT, RIGHT, UP, DOWN, CANCEL }

/** Evaluate the up sample too. Android can deliver a whole flick in a single move/up pair. */
fun resolveGesture(dx: Float, dy: Float, millis: Long, density: Float, slop: Float,
                   sensitivity: Int, crossedSlop: Boolean): IslandGesture {
    if (!dx.isFinite() || !dy.isFinite() || !density.isFinite() || density<=0f) return IslandGesture.CANCEL
    val x=abs(dx)
    val y=abs(dy)
    if (x*x+y*y <= slop*slop) return if (crossedSlop) IslandGesture.CANCEL else IslandGesture.TAP
    val distance=32f*density*100f/sensitivity.coerceIn(60,160)
    val fast=millis in 1..160 && max(x,y) >= max(14f*density, millis*.18f*density)
    return when {
        x>y*1.12f && (x>=distance || fast) -> if (dx<0f) IslandGesture.LEFT else IslandGesture.RIGHT
        y>x*1.12f && (y>=distance*.55f || fast) -> if (dy<0f) IslandGesture.UP else IslandGesture.DOWN
        else -> IslandGesture.CANCEL
    }
}

/** A horizontal swipe on a card pages through eligible live activities, including the queue. */
fun adjacentPage(keys: List<String>, current: String, direction: Float): String? {
    val i=keys.indexOf(current)
    if (i<0 || keys.size<2 || direction==0f) return null
    return keys[Math.floorMod(i + if (direction < 0f) 1 else -1,keys.size)]
}
