package com.sisland.app.geometry

import kotlin.math.max
import kotlin.math.min

/** Transparent status content uses fixed side margins and the measured camera's vertical center. */
data class StatusLanes(
    val baseline: Float,
    val leadingStart: Int,
    val leadingEnd: Int,
    val trailingStart: Int,
    val trailingEnd: Int
) {
    val leadingRoom get() = (leadingEnd-leadingStart).coerceAtLeast(0)
    val trailingRoom get() = (trailingEnd-trailingStart).coerceAtLeast(0)

    companion object {
        fun calculate(screen: Screen, statusInset: Int, canvasHeight: Int, lens: Box?,
                      island: Box?): StatusLanes? {
            if (!screen.portrait || canvasHeight<=0) return null
            val height=min(canvasHeight,screen.height)
            val pad=min(screen.points(8f).toFloat(),height/2f)
            val native=(statusInset.takeIf { it>0 } ?: height).coerceAtMost(height)
            val baseline=(lens?.centerY ?: native/2f).coerceIn(pad,height-pad)
            val occupied=island?.takeIf { it.top<baseline+pad && it.bottom>baseline-pad }
            val separation=screen.points(5f)
            val leftEnd=min(screen.points(146f),occupied?.let { it.left-separation } ?: screen.width)
            val rightStart=max(screen.width-screen.points(116f),occupied?.let { it.right+separation } ?: 0)
            return StatusLanes(baseline,screen.points(20f),leftEnd,rightStart,screen.width-screen.points(15f))
        }
    }
}
