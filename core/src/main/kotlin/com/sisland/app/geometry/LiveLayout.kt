package com.sisland.app.geometry

import kotlin.math.*

/** The gap is in display coordinates and never moves with manual calibration. */
data class LiveLayout(val target: Pill, val screen: Screen, val gapStart: Int, val gapEnd: Int,
                      val lens: Box, val minTop: Int) {
    /** Finish on the measured opening, not the configured pill baseline or the safe inset. */
    fun intoLens(from: Pill, fraction: Float, vertical: Float): Pill {
        val x = fraction.coerceIn(0f,1f)
        val y = vertical.coerceIn(0f,1f)
        if (x==0f && y==0f) return from
        if (x==1f && y==1f) return target
        fun mix(a: Int, b: Int, t: Float) = (a+(b-a)*t).roundToInt()
        val a = from.box
        val end=target.box
        val box = Box(mix(a.left,end.left,x),mix(a.top,end.top,y),
            mix(a.right,end.right,x),mix(a.bottom,end.bottom,y))
        val cap = min(box.width,box.height)/2f
        val round = (from.radius/(min(a.width,a.height)/2f)).coerceIn(0f,1f)
        val flat = (1f-x/.72f).coerceIn(0f,1f)
        return Pill(box,cap*(1f-(1f-round)*flat*flat),from.manualY)
    }

    fun between(from: Pill, fraction: Float, vertical: Float = fraction): Pill {
        if (fraction == 0f && vertical == 0f) return from
        if (fraction == 1f && vertical == 1f) return target
        fun mix(a: Int, b: Int) = (a + (b - a) * fraction).roundToInt()
        val a = from.box
        val b = target.box
        // Interpolate dimensions around the camera, including a symmetric spring overshoot.
        val w = mix(a.width,b.width).coerceIn(1,screen.width)
        // Never let a spring overshoot move a common top anchor, even when the
        // compact height is clamped to the lens or the card touches the bottom.
        val y = (a.top+(b.top-a.top)*vertical.coerceIn(0f,1f)).roundToInt().coerceIn(0,screen.height-1)
        val minHeight = if (from.manualY || target.manualY) 1 else maxOf(1,lens.bottom-y)
        val h = (a.height+(b.height-a.height)*vertical).roundToInt().coerceIn(minHeight,screen.height-y)
        val radius = (from.radius + (target.radius - from.radius) * fraction)
            .coerceIn(0f,min(w,h)/2f)
        val manual = if (from.manualY || target.manualY) y.coerceAtLeast(0) else -1
        // fit() protects the *corners* of a rectangular cutout. In the first and last
        // few frames the lens is round: applying that cap limit squares off the opening.
        if ((a == lens || b == lens || from.radius*2 > a.width-lens.width) &&
            w <= lens.width + ceil(radius).toInt() * 2 && y <= screen.height-lens.height) {
            val hw = w.coerceIn(lens.width, screen.width)
            val hh = h.coerceIn(lens.height, screen.height - y)
            val cx = a.centerX + (b.centerX - a.centerX) * fraction
            val left = (cx - hw / 2f).roundToInt().coerceIn(0, (screen.width - hw).coerceAtLeast(0))
                .coerceAtMost(lens.left).let { if (it + hw < lens.right) lens.right - hw else it }
                .coerceIn(0, (screen.width - hw).coerceAtLeast(0))
            val top = if (manual >= 0) y.coerceAtMost(screen.height - hh)
                else y.coerceIn(max(0, lens.bottom - hh), min(lens.top, screen.height - hh))
            val capRadius = min(hw, hh) / 2f
            val blend = (1f - ((hw - lens.width).toFloat() / max(1, ceil(radius).toInt() * 2))).coerceIn(0f, 1f)
            val smoothRadius = (radius + (capRadius - radius) * blend).coerceIn(0f, capRadius)
            return Pill(Box(left, top, left + hw, top + hh), smoothRadius, manual >= 0)
        }
        return PillBoundsCalculator.fit(screen,lens,min(minTop,a.top),w,h,a.centerX+(b.centerX-a.centerX)*fraction,y,radius,manual)
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, interactive: Boolean,
                 calibration: Calibration = Calibration(), scale: Float = 1f, split: Boolean = false, eventWidth: Float? = null,
                 torchOnly: Boolean = false, widthScale: Float = 1f): LiveLayout {
            val s = m.screen
            val h = requireNotNull(m.hole)
            val c = calibration.safe()
            val pad = s.points(3f)
            val start = (h.left-pad).coerceIn(0,s.width)
            val end = (h.right+pad).coerceIn(start,s.width)
            val gap = min(h.top,s.px(c.floatingTopGap))
            if (count == 0) return LiveLayout(base,s,start,end,h,gap)
            val reference = when {
                torchOnly -> 144f
                !interactive -> eventWidth ?: 164f
                split -> 128f
                count == 1 -> 176f
                else -> 216f
            }
            val desired = if (eventWidth != null) s.points(eventWidth).toFloat() else
                (end-start + (s.points(reference)-(end-start)).coerceAtLeast(0)*(c.wings/100f)) * scale * widthScale * c.activeWidth/100f
            val height = max(h.height,(s.px(PillBoundsCalculator.HEIGHT_DP) * scale * c.activeHeight/100f).roundToInt())
            val body = PillBoundsCalculator.fit(s,h,gap,desired.roundToInt(),height,h.centerX+c.x,
                PillBoundsCalculator.preferredTop(s,h,height,c.activeY),PillBoundsCalculator.compactRadius(height,c.round),c.activeTopPx)
            val w = body.box.width
            val x = body.box.left
            val wing = min(w/2, s.points(when {
                eventWidth != null && eventWidth >= 300 -> 116f
                eventWidth != null -> 66f
                split -> 36f
                else -> 54f
            }))
            val leftEdge = if (count == 1) min(start,x+wing) else start
            val rightEdge = if (count == 1) max(end,x+w-wing) else end
            return LiveLayout(body,s,leftEdge,rightEdge,h,gap)
        }
    }
}
