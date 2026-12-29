package com.sisland.app.geometry

import kotlin.math.*

data class Screen(val width: Int, val height: Int, val density: Int, val rotation: Int, val display: Int) {
    val profile get() = "${display}_${min(width, height)}_${max(width, height)}_$density"
    val portrait get() = height > width
}

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = left + width / 2f
    val centerY get() = top + height / 2f
}

data class Calibration(val x: Int = 0, val y: Int = 0, val width: Int = 100,
                       val height: Int = 100, val round: Int = 100) {
    fun safe() = Calibration(x.coerceIn(-20,20), y.coerceIn(-20,20), width.coerceIn(50,180),
        height.coerceIn(50,180), round.coerceIn(0,100))
}
data class Pill(val box: Box, val radius: Float)
data class Measurement(val screen: Screen, val hole: Box?)

object CutoutGeometry {
    fun detect(screen: Screen, rects: List<Box>, safeTop: Int): Box? {
        if (!screen.portrait || screen.width <= 0) return null
        return rects.distinct().singleOrNull {
            it.left >= 0 && it.right <= screen.width && it.top >= 0 && it.bottom <= screen.height &&
                it.width > 0 && it.height > 0 && it.width <= screen.width / 2 &&
                it.bottom <= screen.height / 4 && (it.top == 0 || it.top < safeTop)
        }
    }
}

object PillBoundsCalculator {
    fun calculate(m: Measurement, calibration: Calibration): Pill? {
        val h = m.hole ?: return null
        val s = m.screen
        if (!s.portrait || h.width !in 1..s.width || h.height !in 1..s.height) return null
        val c = calibration.safe()
        val diameter = max(h.width, h.height)
        val w = (diameter * 3.15f * c.width / 100).roundToInt().coerceIn(h.width, s.width)
        val height = (diameter * 1.16f * c.height / 100).roundToInt().coerceIn(1, s.height)
        // The platform may pad the actual lens bounds. Allow shrinking around the center.
        fun origin(center: Float, shift: Int, length: Int, limit: Int): Int {
            val target = (center + shift - length / 2f).roundToInt()
            return target.coerceIn(max(0, ceil(center - length).toInt()), min(limit - length, floor(center).toInt()))
        }
        val x = origin(h.centerX, c.x, w, s.width)
        val y = origin(h.centerY, c.y, height, s.height)
        val radius = min(w, height) * c.round / 200f
        return Pill(Box(x, y, x + w, y + height), radius)
    }
}
