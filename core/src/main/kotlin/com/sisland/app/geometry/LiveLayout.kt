package com.sisland.app.geometry

import kotlin.math.*

/** The camera stays in a reserved gap, including during spring overshoot. */
data class LiveLayout(val target: Pill, val screen: Screen, val gapStart: Int, val gapEnd: Int) {
    fun between(from: Pill, fraction: Float): Pill {
        if (fraction == 1f) return target
        fun mix(a: Int, b: Int) = (a + (b - a) * fraction).roundToInt()
        val a = from.box
        val b = target.box
        val x = mix(a.left,b.left).coerceIn(0,screen.width-1)
        val y = mix(a.top,b.top).coerceIn(0,screen.height-1)
        val box = Box(x,y,mix(a.right,b.right).coerceIn(x+1,screen.width),
            mix(a.bottom,b.bottom).coerceIn(y+1,screen.height))
        val radius = (from.radius + (target.radius - from.radius) * fraction)
            .coerceIn(0f,min(box.width,box.height)/2f)
        return Pill(box,radius)
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, interactive: Boolean): LiveLayout {
            val h = requireNotNull(m.hole)
            val s = m.screen
            val dp = s.density / 160f
            val pad = (dp*4).roundToInt()
            val start = max(0,h.left-pad)
            val end = min(s.width,h.right+pad)
            if (count == 0) return LiveLayout(base,s,start,end)
            val b = base.box
            val side = when (count) { 1 -> 104; 2 -> 126; else -> 151 }
            val span = (side * dp).roundToInt()
            val w = max(b.width,end-start+span*2).coerceAtMost(s.width)
            val height = maxOf(b.height,h.height,((if (interactive) 42 else 36) * dp).roundToInt()).coerceAtMost(s.height)
            val x = (b.centerX-w/2f).roundToInt().coerceIn(0,s.width-w)
            val y = (b.centerY-height/2f).roundToInt().coerceIn(0,s.height-height)
            val r = (base.radius / (min(b.width,b.height)*.5f)) * min(w,height)*.5f
            return LiveLayout(Pill(Box(x,y,x+w,y+height),r),s,start,end)
        }
    }
}
