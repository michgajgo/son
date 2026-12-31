package com.sisland.app.geometry

import kotlin.math.*

data class Screen(val width: Int, val height: Int, val density: Int, val rotation: Int, val display: Int) {
    val profile get() = "${display}_${min(width, height)}_${max(width, height)}_$density"
    val portrait get() = width > 0 && height > width && density > 0
    // Reference canvas for the 393 x 852 compact presentation. Scale once per display.
    fun points(pt: Float) = (pt * width / 393f).roundToInt()
    fun px(dp: Int) = (density.coerceIn(1, 1600) / 160f * dp).roundToInt()
}

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = left + width / 2f
    val centerY get() = top + height / 2f
    fun inside(s: Screen) = left >= 0 && top >= 0 && right in 1..s.width &&
        bottom in 1..s.height && left < right && top < bottom
    fun union(b: Box) = Box(min(left,b.left),min(top,b.top),max(right,b.right),max(bottom,b.bottom))
}

data class Calibration(
    val x: Int = 0, val y: Int = 0, val width: Int = 100, val height: Int = 100,
    val round: Int = 100, val wings: Int = 100, val margin: Int = 10,
    val cardHeight: Int = 160, val top: Int = 0, val corner: Int = 42,
    val floatingTopGap: Int = 4, val activeWidth: Int = 100, val activeHeight: Int = 100,
    val activeY: Int = 0,
    // Absolute display pixels. -1 keeps the previous automatic, lens-safe placement.
    val idleTopPx: Int = -1, val activeTopPx: Int = -1, val expandedTopPx: Int = -1,
    val lensX: Int = 0, val lensY: Int = 0
) {
    fun safe() = Calibration(x.coerceIn(-80,80), y.coerceIn(-80,80), width.coerceIn(40,260),
        height.coerceIn(40,260), round.coerceIn(0,100), wings.coerceIn(40,200),
        margin.coerceIn(0,40), cardHeight.coerceIn(120,280), top.coerceIn(0,24), corner.coerceIn(20,52),
        floatingTopGap.coerceIn(0,20), activeWidth.coerceIn(40,260), activeHeight.coerceIn(40,260), activeY.coerceIn(-80,80),
        idleTopPx.coerceIn(-1,32767),activeTopPx.coerceIn(-1,32767),expandedTopPx.coerceIn(-1,32767),
        lensX.coerceIn(-LENS_ADJUST,LENS_ADJUST),lensY.coerceIn(-LENS_ADJUST,LENS_ADJUST))

    fun encode() = listOf(x,y,width,height,round,wings,margin,cardHeight,top,corner,
        floatingTopGap,activeWidth,activeHeight,activeY,idleTopPx,activeTopPx,expandedTopPx,lensX,lensY).joinToString(",")

    companion object {
        const val LENS_ADJUST = 24
        fun decode(raw: String): Calibration? {
            val p = raw.split(',').map { it.toIntOrNull() ?: return null }
            return when (p.size) {
                5,10,14,17,19 -> Calibration(p[0],p[1],p[2],p[3],p[4],p.getOrElse(5){100},p.getOrElse(6){10},
                    p.getOrElse(7){160},p.getOrElse(8){0},p.getOrElse(9){42},p.getOrElse(10){6},
                    p.getOrElse(11){p[2]},p.getOrElse(12){p[3]},p.getOrElse(13){p[1]},
                    p.getOrElse(14){-1},p.getOrElse(15){-1},p.getOrElse(16){-1},p.getOrElse(17){0},p.getOrElse(18){0})
                else -> null
            }?.safe()
        }
    }
}
data class Pill(val box: Box, val radius: Float, val manualY: Boolean = false)
data class Measurement(val screen: Screen, val hole: Box?, val statusInset: Int = 0) {
    fun retractLens(c: Calibration): Box {
        val lens=requireNotNull(hole)
        val limit=Calibration.LENS_ADJUST
        val dx=c.lensX.coerceIn(-limit,limit).coerceIn(-lens.left,screen.width-lens.right)
        val dy=c.lensY.coerceIn(-limit,limit).coerceIn(-lens.top,screen.height-lens.bottom)
        return Box(lens.left+dx,lens.top+dy,lens.right+dx,lens.bottom+dy)
    }
    val statusHeight: Int get() {
        val band = max(statusInset, (hole?.centerY ?: 0f).roundToInt()+screen.points(21f))
        return band.coerceIn(0,min(screen.height.coerceAtLeast(0),screen.points(64f).coerceAtLeast(0)))
    }

    // A fixed display origin prevents a WindowManager relocation racing a Compose draw.
    fun viewport(c: Calibration = Calibration()): Box = Box(0,0,screen.width.coerceAtLeast(0),
        maxOf(screen.px(342),screen.points(200f),statusHeight,
            maxOf(c.idleTopPx,c.activeTopPx,c.expandedTopPx).coerceAtLeast(0) + max(screen.px(310),screen.points(132f)),
            (hole?.centerY ?: 0f).roundToInt()+80+screen.points(112f))
            .coerceIn(0,screen.height.coerceAtLeast(0)))
}

object CutoutGeometry {
    // A top-attached safe inset is not the diameter of a round front camera.
    // Only trim the empty strip above it when no tighter path is available.
    fun camera(box: Box, path: Box? = null): Box {
        val tight = path?.takeIf { it.width>0 && it.height>0 && it.union(box)==box &&
            it.height.toFloat()/it.width in .8f..1.2f }
        return tight ?: if (box.top==0 && box.height>box.width && box.width>0)
            box.copy(top=box.bottom-box.width) else box
    }

    fun detect(screen: Screen, rects: List<Box>, safeTop: Int): Box? {
        if (!screen.portrait) return null
        return rects.distinct().singleOrNull {
            it.inside(screen) && it.width <= screen.width / 2 && it.bottom <= screen.height / 4 &&
                (it.top == 0 || it.top < safeTop.coerceIn(0,screen.height))
        }
    }
}

object PillBoundsCalculator {
    // The flat part of each cap must cover even the corners of the measured lens rectangle.
    fun fit(s: Screen, lens: Box, gap: Int, width: Int, height: Int, cx: Float, top: Int, radius: Float,
            manualTop: Int = -1): Pill {
        val minTop = if (manualTop>=0) 0 else gap.coerceIn(0,lens.top)
        val h = height.coerceIn(lens.height,s.height-minTop)
        val w = width.coerceIn(lens.width,s.width)
        val capLimit = minOf((w-lens.width)/2,lens.left,s.width-lens.right)
        val r = radius.coerceIn(0f,min(h/2f,capLimit.toFloat()))
        val pad = ceil(r).toInt()
        val left = (cx-w/2f).roundToInt().coerceIn(max(0,lens.right+pad-w),min(s.width-w,lens.left-pad))
        val y = if (manualTop>=0) manualTop.coerceAtMost(s.height-h)
            else top.coerceIn(max(minTop,lens.bottom-h),min(lens.top,s.height-h))
        return Pill(Box(left,y,left+w,y+h),r,manualTop>=0)
    }

    // Size the resting capsule in dp. The lens and the display constrain extreme zoom levels.
    const val IDLE_WIDTH_DP = 126
    const val HEIGHT_DP = 36
    fun compactRadius(height: Int, percent: Int): Float = height * .5f * percent.coerceIn(0,100) / 100f

    // The reference activity begins about 10pt from the top (37px on a 1440px display).
    // Bias automatic placement only a little; fit() still keeps the entire cutout inside.
    fun preferredTop(s: Screen, lens: Box, height: Int, offset: Int): Int {
        val centered = (lens.centerY-height/2f).roundToInt()
        if (offset != 0) return centered + offset
        val latitude = s.points(5f)
        return s.points(10f).coerceIn(centered-latitude,centered+latitude)
    }

    fun calculate(m: Measurement, calibration: Calibration, scale: Float = 1f, widthScale: Float=1f): Pill? {
        val h = m.hole ?: return null
        val s = m.screen
        if (!s.portrait || !h.inside(s)) return null
        val c = calibration.safe()
        val cx = h.centerX+c.x
        val available = 2f*min(cx,s.width-cx)
        val w = (s.px(IDLE_WIDTH_DP) * scale * widthScale * c.width/100f).roundToInt()
            .coerceAtMost(max(h.width,available.roundToInt()))
        val height = max(h.height,(s.px(HEIGHT_DP) * scale * c.height/100f).roundToInt())
        return fit(s,h,s.px(c.floatingTopGap),w,height,cx,
            preferredTop(s,h,height,c.y),compactRadius(height,c.round),c.idleTopPx)
    }
}
