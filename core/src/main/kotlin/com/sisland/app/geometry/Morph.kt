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

data class Morph(val layout: LiveLayout, val target: Frame, val header: Int, val nativeInset: Int = 0,
                 val endLens: Box = layout.lens, val lensTarget: Boolean = false) {
    fun preservingStatus(inset: Int): Morph {
        val safe=StatusLanes.clearNative(layout.screen,inset,target)
        return copy(layout=layout.copy(target=safe.main),target=safe,nativeInset=inset)
    }

    fun lensOnly(): Morph {
        val lens=endLens
        val pill=Pill(lens,min(lens.width,lens.height)/2f)
        return copy(layout=layout.copy(target=pill),target=Frame(pill),lensTarget=true)
    }

    fun at(from: Frame, value: Float, vertical: Float = value): Frame {
        if (value == 1f && vertical == 1f) return target
        if (value == 0f && vertical == 0f) return from
        val body = when {
            lensTarget -> layout.intoLens(from.main,value,vertical)
            from.main.box==endLens && endLens!=layout.lens ->
                layout.copy(target=from.main).intoLens(target.main,1f-value,1f-vertical)
            else -> layout.between(from.main,value,vertical)
        }
        val f = value.coerceIn(0f,1f)
        fun dock(main: Box, bubble: Box): Box {
            val inset = min(main.width,main.height)/2
            val x = if (bubble.centerX > main.centerX) main.right - inset else main.left + inset
            val y = main.centerY.roundToInt()
            return Box(x,y,x,y)
        }
        fun blend(old: Box?, next: Box?): Box? {
            if (old == null && next == null) return null
            val phase = when {
                old == null -> IslandMotion.detach(f)
                next == null -> 1f-IslandMotion.detach(1f-f)
                else -> f
            }
            fun mix(x: Int,y: Int) = (x + (y-x)*phase).roundToInt()
            val a = old ?: dock(body.box,requireNotNull(next))
            val b = next ?: dock(body.box,a)
            return Box(mix(a.left,b.left),mix(a.top,b.top),mix(a.right,b.right),mix(a.bottom,b.bottom))
                .takeIf { it.inside(layout.screen) }
        }
        return StatusLanes.clearNative(layout.screen,nativeInset,
            Frame(body,blend(from.bubble,target.bubble),blend(from.opposite,target.opposite)))
    }

    companion object {
        fun make(base: Pill, m: Measurement, count: Int, expanded: Boolean, mini: Boolean, opts: Options,
                 calibration: Calibration = Calibration(), style: CardStyle = CardStyle.FULL,
                 event: Mini? = null, torchOnly: Boolean = false): Morph {
            val s = m.screen
            val c = calibration.safe()
            val h = requireNotNull(m.hole)
            val raw = LiveLayout.make(base,m,if (mini) 1 else count.coerceAtMost(1),!mini,c,opts.preset.scale,
                split=count>1 && !mini,eventWidth=event?.widthPoints,torchOnly=torchOnly,widthScale=opts.preset.widthScale)
            val end=m.retractLens(c)
            fun morph(layout: LiveLayout,frame: Frame,header: Int) = Morph(layout,frame,header,endLens=end)
            // By default grow down from the activity. Explicit card Y overrides the shared anchor.
            val top = if (c.top == 0) raw.target.box.top else s.px(c.top).coerceIn(0,h.top)
            val manual = when {
                c.expandedTopPx >= 0 -> c.expandedTopPx
                c.top == 0 && raw.target.manualY -> top
                else -> -1
            }
            val corner = s.px(c.corner).toFloat()
            fun header(body: Pill) = maxOf(s.px(10),s.px(32)-body.box.top,h.bottom-body.box.top+s.px(4))
                .coerceAtMost(body.box.height)
            if (event == Mini.UNLOCK_CHECK) {
                val size = s.points(126f).coerceIn(1,min(s.width,s.height))
                val tile = PillBoundsCalculator.fit(s,h,raw.minTop,size,size,h.centerX,s.points(4f),s.points(35f).toFloat(),c.activeTopPx)
                return morph(raw.copy(target=tile),Frame(tile),header(tile))
            }
            if (expanded && style==CardStyle.TORCH) {
                val width=s.points(196f)
                val height=s.points(228f)
                val body=PillBoundsCalculator.fit(s,h,0,width,height,h.centerX,top,
                    corner,manual)
                return morph(raw.copy(target=body,minTop=0),Frame(body),header(body))
            }
            if ((expanded && style!=CardStyle.FULL) || event==Mini.SAVED) {
                val left = s.points(10f).coerceIn(0,(s.width-1)/2)
                val y = if (expanded) top else raw.target.box.top
                val height = s.points(84f).coerceIn(1,s.height)
                val body = PillBoundsCalculator.fit(s,h,0,s.width-2*left,height,s.width/2f,y,if (expanded) corner else height/2f,
                    if (expanded) manual else c.activeTopPx)
                return morph(raw.copy(target=body),Frame(body),header(body))
            }
            if (expanded) {
                val left = s.px(c.margin).coerceIn(0,(s.width-1)/2)
                val height = s.px(c.cardHeight).coerceIn(1,s.height)
                val body = PillBoundsCalculator.fit(s,h,0,s.width-2*left,height,s.width/2f+c.x,top,corner,manual)
                return morph(raw.copy(target=body,minTop=0),Frame(body),header(body))
            }
            val header = header(raw.target)
            if (mini || count < 2) return morph(raw,Frame(raw.target),header)
            val b = raw.target.box
            val gap = max(1,s.points(7f))
            val d = b.height
            val right = Box(b.right+gap,b.top,b.right+gap+d,b.bottom)
            val left = Box(b.left-gap-d,b.top,b.left-gap,b.bottom)
            val second = if (opts.side == Side.LEFT) left else right
            val third = if (count < 3) null else if (second == left) right else left
            val cluster = Frame(raw.target,second,third)
            val fits = !opts.cleanStatus || (cluster.bounds.left >= s.points(58f) &&
                cluster.bounds.right <= s.width-s.points(76f))
            if (s.width >= s.px(240) && fits && (count >= 3 || opts.side != Side.NONE) &&
                second.inside(s) && third?.inside(s) != false)
                return morph(raw,cluster,header)
            val merged = LiveLayout.make(base,m,count,true,c,opts.preset.scale,widthScale=opts.preset.widthScale)
            return morph(merged,Frame(merged.target),header)
        }
    }
}
