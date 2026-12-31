package com.sisland.app.geometry

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        /** Keep the unmodified One UI clock, carrier and battery clear before the
         * outline reaches either edge. The same function is used mid-animation. */
        fun clearNative(screen: Screen, inset: Int, frame: Frame): Frame {
            if (inset<=0 || !screen.portrait) return frame
            val b=frame.bounds
            val room=min(b.left,screen.width-b.right)
            val t=((screen.points(100f)-room).toFloat()/screen.points(14f).coerceAtLeast(1)).coerceIn(0f,1f)
            if (t<=0f) return frame
            val floor=((inset+screen.points(2f))*t*t*(3f-2f*t)).roundToInt()
            val delta=min(floor-b.top,screen.height-b.bottom)
            if (delta<=0) return frame
            fun shift(r: Box)=r.copy(top=r.top+delta,bottom=r.bottom+delta)
            return Frame(frame.main.copy(box=shift(frame.main.box),manualY=true),
                frame.bubble?.let(::shift),frame.opposite?.let(::shift))
        }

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
