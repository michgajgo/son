package com.sisland.app.state

fun dockLane(fraction: Float, count: Int): Int {
    require(count>0)
    return ((if(fraction.isFinite()) fraction else 0f)*count).toInt().coerceIn(0,count-1)
}

fun nudgeDirection(dx: Float, dy: Float, threshold: Float): Pair<Int,Int>? {
    if (!dx.isFinite() || !dy.isFinite()) return null
    val x=kotlin.math.abs(dx)
    val y=kotlin.math.abs(dy)
    if (maxOf(x,y)<threshold || maxOf(x,y)==0f) return null
    return if(x>=y) (if(dx>0) 1 else -1) to 0 else 0 to (if(dy>0) 1 else -1)
}
