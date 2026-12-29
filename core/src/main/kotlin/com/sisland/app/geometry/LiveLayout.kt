package com.sisland.app.geometry

import kotlin.math.*

/** The gap is in display coordinates and never moves with manual calibration. */
data class LiveLayout(val target: Pill, val screen: Screen, val gapStart: Int, val gapEnd: Int) {
    fun between(from: Pill, fraction: Float): Pill {
        if (fraction == 1f) return target
        fun mix(a: Int, b: Int) = (a + (b - a) * fraction).roundToInt()
        val a = from.box
        val b = target.box
        // Interpolate dimensions around the camera, including a symmetric spring overshoot.
        val w = mix(a.width,b.width).coerceIn(1,screen.width)
        val h = mix(a.height,b.height).coerceIn(1,screen.height)
        val x = (a.centerX+(b.centerX-a.centerX)*fraction-w/2f).roundToInt().coerceIn(0,screen.width-w)
        val y = mix(a.top,b.top).coerceIn(0,screen.height-h)
        val box = Box(x,y,x+w,y+h)
        val radius = (from.radius + (target.radius - from.radius) * fraction)
            .coerceIn(0f,min(w,h)/2f)
        return Pill(box,radius)
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, interactive: Boolean,
                 calibration: Calibration = Calibration(), scale: Float = 1f, split: Boolean = false, eventWidth: Float? = null): LiveLayout {
            val s = m.screen
            val h = requireNotNull(m.hole)
            val c = calibration.safe()
            val pad = s.points(3f)
            val start = (h.left-pad).coerceIn(0,s.width)
            val end = (h.right+pad).coerceIn(start,s.width)
            if (count == 0) return LiveLayout(base,s,start,end)
            val reference = when {
                !interactive -> eventWidth ?: 172f
                split -> 150f
                count == 1 -> 220f
                else -> 230f
            }
            val desired = if (eventWidth != null) s.points(eventWidth).toFloat() else
                (end-start + (s.points(reference)-(end-start)).coerceAtLeast(0)*(c.wings/100f)) * scale * c.width/100f
            val w = desired.roundToInt().coerceIn(1,s.width)
            val height = (s.points(36.67f) * scale * c.height/100f).roundToInt().coerceIn(1,s.height)
            val x = (h.centerX+c.x-w/2f).roundToInt().coerceIn(0,s.width-w)
            val y = (h.centerY+c.y-height/2f).roundToInt().coerceIn(0,s.height-height)
            val r = min(w,height)*(c.round/200f)
            val wing = min(w/2, s.points(when {
                eventWidth != null && eventWidth >= 300 -> 116f
                eventWidth != null -> 66f
                split -> 42f
                else -> 52.33f
            }))
            val leftEdge = if (count == 1) min(start,x+wing) else start
            val rightEdge = if (count == 1) max(end,x+w-wing) else end
            return LiveLayout(Pill(Box(x,y,x+w,y+height),r),s,leftEdge,rightEdge)
        }
    }
}
