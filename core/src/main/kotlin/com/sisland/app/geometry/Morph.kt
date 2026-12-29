package com.sisland.app.geometry

import com.sisland.app.state.*
import kotlin.math.*

/** bubble represents activity 2, opposite represents activity 3. */
data class Frame(val main: Pill, val bubble: Box? = null, val opposite: Box? = null) {
    val bounds: Box = (bubble?.let { main.box.union(it) } ?: main.box).let { b -> opposite?.let(b::union) ?: b }

    fun indexAt(x: Float, count: Int): Int {
        if (opposite != null && x >= opposite.left && x < opposite.right) return 2
        if (bubble != null && x >= bubble.left && x < bubble.right) return 1
        if (bubble != null || count < 2) return 0
        val b = main.box
        if (x < b.centerX) return 0
        return if (count == 3 && x >= b.centerX + b.width*.25f) 2 else 1
    }
}

data class Morph(val layout: LiveLayout, val target: Frame, val header: Int) {
    fun at(from: Frame, value: Float): Frame {
        if (value == 1f) return target
        val body = layout.between(from.main,value)
        val f = value.coerceIn(0f,1f)
        fun mix(x: Int,y: Int) = (x + (y-x)*f).roundToInt()
        fun dock(main: Box, bubble: Box): Box {
            val inset = min(main.width,main.height)/2
            val x = if (bubble.centerX > main.centerX) main.right - inset else main.left + inset
            val y = main.centerY.roundToInt()
            return Box(x,y,x,y)
        }
        fun blend(old: Box?, next: Box?): Box? {
            if (old == null && next == null) return null
            val a = old ?: dock(from.main.box,requireNotNull(next))
            val b = next ?: dock(target.main.box,a)
            return Box(mix(a.left,b.left),mix(a.top,b.top),mix(a.right,b.right),mix(a.bottom,b.bottom))
                .takeIf { it.inside(layout.screen) }
        }
        return Frame(body,blend(from.bubble,target.bubble),blend(from.opposite,target.opposite))
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, expanded: Boolean, mini: Boolean, opts: Options,
                 calibration: Calibration = Calibration()): Morph {
            val s = m.screen
            val c = calibration.safe()
            val h = requireNotNull(m.hole)
            val raw = LiveLayout.make(base,m,if (mini) 1 else count.coerceAtMost(1),!mini,c,opts.preset.scale)
            val top = s.px(c.top).coerceIn(0,s.height-1)
            val header = max(s.px(32)-top,h.bottom-top+s.px(4)).coerceAtLeast(0)
            if (expanded) {
                val left = s.px(c.margin).coerceIn(0,(s.width-1)/2)
                val height = s.px(c.cardHeight).coerceIn(1,s.height-top)
                val b = Box(left,top,s.width-left,top+height)
                val body = Pill(b,min(s.px(c.corner).toFloat(),min(b.height,b.width)/2f))
                return Morph(raw.copy(target=body),Frame(body),header.coerceAtMost(height))
            }
            if (mini || count < 2) return Morph(raw,Frame(raw.target),header)
            val b = raw.target.box
            val gap = max(1,s.px(6))
            val d = b.height
            val right = Box(b.right+gap,b.top,b.right+gap+d,b.bottom)
            val left = Box(b.left-gap-d,b.top,b.left-gap,b.bottom)
            val second = if (opts.side == Side.LEFT) left else right
            val third = if (count < 3) null else if (second == left) right else left
            if ((count >= 3 || opts.side != Side.NONE) && second.inside(s) && third?.inside(s) != false)
                return Morph(raw,Frame(raw.target,second,third),header)
            val merged = LiveLayout.make(base,m,count,true,c,opts.preset.scale)
            return Morph(merged,Frame(merged.target),header)
        }
    }
}
