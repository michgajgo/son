package com.sisland.app.geometry

import kotlin.math.*

/** The gap is in display coordinates and never moves with manual calibration. */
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
        fun make(base: Pill, m: Measurement, count: Int, interactive: Boolean,
                 calibration: Calibration = Calibration(), scale: Float = 1f): LiveLayout {
            val s = m.screen
            val h = requireNotNull(m.hole)
            val c = calibration.safe()
            val pad = s.px(3)
            val start = (h.left-pad).coerceIn(0,s.width)
            val end = (h.right+pad).coerceIn(start,s.width)
            if (count == 0) return LiveLayout(base,s,start,end)
            val wing = if (!interactive) 74 else if (count == 1) 56 else 88
            val desired = (end-start + 2*s.px(wing)*(c.wings/100f)) * scale * c.width/100f
            val w = desired.roundToInt().coerceIn(1,s.width)
            val height = (s.px(36) * scale * c.height/100f).roundToInt().coerceIn(1,s.height)
            val x = (h.centerX+c.x-w/2f).roundToInt().coerceIn(0,s.width-w)
            val y = (h.centerY+c.y-height/2f).roundToInt().coerceIn(0,s.height-height)
            val r = min(w,height)*(c.round/200f)
            return LiveLayout(Pill(Box(x,y,x+w,y+height),r),s,start,end)
        }
    }
}
