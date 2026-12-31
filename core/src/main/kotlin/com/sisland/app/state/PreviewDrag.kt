package com.sisland.app.state

import kotlin.math.roundToInt

/** Converts pointer coordinates to a continuous position between preview centers. */
object PreviewDrag {
    const val HOLD_MS=320L

    fun position(x: Float,width: Float,fallback: Preview): Float {
        if (!x.isFinite() || !width.isFinite() || width<=0f) return fallback.ordinal.toFloat()
        return (x/width*Preview.entries.size-.5f).coerceIn(0f,Preview.entries.lastIndex.toFloat())
    }

    fun mode(position: Float): Preview = Preview.entries[position.roundToInt().coerceIn(Preview.entries.indices)]
}
