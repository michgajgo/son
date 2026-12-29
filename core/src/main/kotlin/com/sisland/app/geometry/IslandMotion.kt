package com.sisland.app.geometry

/** Spring parameters for the visible part of the transition, not banner dwell time. */
enum class IslandMotion(val damping: Float, val stiffness: Float) {
    OPEN(.65f, 380f),
    CLOSE(.80f, 460f),
    COMPACT(.66f, 410f);

    companion object {
        const val VERTICAL_LAG_MS = 25L
        fun exitAlpha(progress: Float) = (1f-progress/.52f).coerceIn(0f,1f)
        fun enterAlpha(progress: Float) = ((progress-.30f)/.66f).coerceIn(0f,1f)

        // In a split the main pill narrows first, then the circle peels away.
        fun detach(progress: Float): Float {
            val t = ((progress-.32f)/.68f).coerceIn(0f,1f)
            return t*t*(3f-2f*t) + .75f*t*t*(1f-t)
        }
    }
}
