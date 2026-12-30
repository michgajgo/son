package com.sisland.app.geometry

import kotlin.math.roundToInt

/** Short covers for the two status rows. The remaining screen keeps its own background. */
data class StatusLanes(val time: Box, val system: Box) {
    companion object {
        fun calculate(screen: Screen, statusInset: Int, canvasHeight: Int): StatusLanes? {
            val band = statusInset.coerceAtMost(canvasHeight)
            if (!screen.portrait || band < 3 || band > screen.height) return null
            val edge = screen.points(3f).coerceAtLeast(1)
            val top = (band * .085f).roundToInt()
            val bottom = (band * .94f).roundToInt().coerceIn(top + 1, band)
            val time = Box(edge, top, screen.points(154f), bottom)
            val system = Box(screen.width - screen.points(109f), top, screen.width - edge, bottom)
            return StatusLanes(time, system).takeIf {
                time.inside(screen) && system.inside(screen) && time.right < system.left
            }
        }
    }
}
