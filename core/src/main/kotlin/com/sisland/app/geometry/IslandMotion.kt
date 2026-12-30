package com.sisland.app.geometry

/** Spring parameters for the visible part of the transition, not banner dwell time. */
enum class IslandMotion(val damping: Float, val stiffness: Float) {
    OPEN(.75f, 360f),
    CLOSE(.86f, 460f),
    COMPACT(.77f, 390f);

    companion object {
        fun exitAlpha(progress: Float) = (1f-progress/.48f).coerceIn(0f,1f)
        fun enterAlpha(progress: Float) = ((progress-.60f)/(1f-.60f)).coerceIn(0f,1f)

        // In a split the main pill narrows first, then the circle peels away.
        fun detach(progress: Float): Float {
            val t = ((progress-.32f)/.68f).coerceIn(0f,1f)
            return t*t*(3f-2f*t) + .75f*t*t*(1f-t)
        }
    }
}
