package com.sisland.app.geometry

import com.sisland.app.state.*
import kotlin.math.*

data class Frame(val main: Pill, val bubble: Box? = null) {
    val bounds: Box get() {
        val a = main.box
        val b = bubble ?: return a
        return Box(min(a.left,b.left), min(a.top,b.top), max(a.right,b.right), max(a.bottom,b.bottom))
    }
}

data class Morph(val layout: LiveLayout, val target: Frame, val header: Int) {
    fun at(from: Frame, value: Float): Frame {
        if (value == 1f) return target
        val body = layout.between(from.main,value)
        if (from.bubble == null && target.bubble == null) return Frame(body)
        fun dock(main: Box, bubble: Box): Box {
            val x = if (bubble.centerX > main.centerX) main.right - main.height/2 else main.left + main.height/2
            val y = main.centerY.roundToInt()
            return Box(x,y,x,y)
        }
        val a = from.bubble ?: dock(from.main.box,requireNotNull(target.bubble))
        val b = target.bubble ?: dock(target.main.box,a)
        val f = value.coerceIn(0f,1f)
        fun mix(x: Int,y: Int) = (x + (y-x)*f).roundToInt()
        val rect = Box(mix(a.left,b.left),mix(a.top,b.top),mix(a.right,b.right),mix(a.bottom,b.bottom))
        return Frame(body,rect.takeIf { it.width>0 && it.height>0 })
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, expanded: Boolean, mini: Boolean, opts: Options): Morph {
            val s = m.screen
            fun px(dp: Int) = (s.density/160f * dp).roundToInt()
            val raw = LiveLayout.make(base,m,if (mini) 1 else count,count>0)
            val box = raw.target.box
            val top = box.top
            val header = max(px(38),requireNotNull(m.hole).bottom-top+px(5))
            if (expanded) {
                val w = min(s.width-px(16),px(420)).coerceAtLeast(1)
                val height = min(s.height-top,header+px(164))
                val left = (s.width-w)/2
                val body = Pill(Box(left,top,left+w,top+height),px(29).toFloat())
                return Morph(raw.copy(target=body),Frame(body),header)
            }
            if (!mini && count==0) return Morph(raw, Frame(base),header)
            val diameter = max(requireNotNull(m.hole).height, (box.height*opts.preset.scale).roundToInt()).coerceAtMost(s.height)
            val y = (box.centerY-diameter*.5f).roundToInt().coerceIn(0,s.height-diameter)
            val gap = px(6)
            val split = !mini && count>1 && opts.side!=Side.NONE
            val space = diameter+gap
            val desired = if (split) (raw.gapEnd-raw.gapStart)+px(if (count==2) 186 else 225) else box.width
            val width = min(s.width, (desired*opts.preset.scale).roundToInt())
            val x = (base.box.centerX-width*.5f).roundToInt().coerceIn(0,s.width-width)
            val leftSide = opts.side == Side.LEFT
            val bx = if (leftSide) x-space else x+width+gap
            val bubble = if (split && bx >= 0 && bx+diameter <= s.width &&
                raw.gapStart-x >= px(52) && x+width-raw.gapEnd >= px(52)) Box(bx,y,bx+diameter,y+diameter) else null
            val b = if (split && bubble==null) box else Box(x,y,x+width,y+diameter)
            val body = Pill(b,min(b.height/2f,raw.target.radius*b.height/box.height))
            return Morph(raw.copy(target=body),Frame(body,bubble),header)
        }
    }
}
