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
    val cardHeight: Int = 160, val top: Int = 0, val corner: Int = 42
) {
    fun safe() = Calibration(x.coerceIn(-80,80), y.coerceIn(-80,80), width.coerceIn(40,260),
        height.coerceIn(40,260), round.coerceIn(0,100), wings.coerceIn(40,200),
        margin.coerceIn(0,40), cardHeight.coerceIn(120,280), top.coerceIn(0,24), corner.coerceIn(20,52))

    fun encode() = listOf(x,y,width,height,round,wings,margin,cardHeight,top,corner).joinToString(",")

    companion object {
        fun decode(raw: String): Calibration? {
            val p = raw.split(',').map { it.toIntOrNull() ?: return null }
            return when (p.size) {
                5 -> Calibration(p[0],p[1],p[2],p[3],p[4])
                10 -> Calibration(p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9])
                else -> null
            }?.safe()
        }
    }
}
data class Pill(val box: Box, val radius: Float)
data class Measurement(val screen: Screen, val hole: Box?, val statusInset: Int = 0) {
    val statusHeight: Int get() {
        val band = max(statusInset, (hole?.centerY ?: 0f).roundToInt()+screen.points(21f))
        return band.coerceIn(0,min(screen.height.coerceAtLeast(0),screen.points(64f).coerceAtLeast(0)))
    }

    // A fixed display origin prevents a WindowManager relocation racing a Compose draw.
    fun viewport(): Box = Box(0,0,screen.width.coerceAtLeast(0),
        maxOf(screen.px(326),screen.points(200f),statusHeight,
            (hole?.centerY ?: 0f).roundToInt()+80+screen.points(112f))
            .coerceIn(0,screen.height.coerceAtLeast(0)))
}

object CutoutGeometry {
    fun detect(screen: Screen, rects: List<Box>, safeTop: Int): Box? {
        if (!screen.portrait) return null
        return rects.distinct().singleOrNull {
            it.inside(screen) && it.width <= screen.width / 2 && it.bottom <= screen.height / 4 &&
                (it.top == 0 || it.top < safeTop.coerceIn(0,screen.height))
        }
    }
}

object PillBoundsCalculator {
    fun calculate(m: Measurement, calibration: Calibration, scale: Float = 1f): Pill? {
        val h = m.hole ?: return null
        val s = m.screen
        if (!s.portrait || !h.inside(s)) return null
        val c = calibration.safe()
        val w = (max(s.points(126f),h.width) * scale * c.width/100f).roundToInt().coerceIn(1,s.width)
        val height = (s.points(36.67f) * scale * c.height/100f).roundToInt().coerceIn(1,s.height)
        val x = (h.centerX + c.x - w/2f).roundToInt().coerceIn(0,s.width-w)
        val y = (h.centerY + c.y - height/2f).roundToInt().coerceIn(0,s.height-height)
        return Pill(Box(x,y,x+w,y+height),min(w,height) * (c.round / 200f))
    }
}
