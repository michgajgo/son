package com.sisland.app.geometry

/** Spring parameters for the visible part of the transition, not banner dwell time. */
enum class IslandMotion(val damping: Float, val stiffness: Float) {
    OPEN(.80f, 440f),
    CLOSE(.90f, 535f),
    COMPACT(.84f, 510f);

    companion object {
        private fun smooth(t: Float) = t.coerceIn(0f,1f).let { it*it*(3f-2f*it) }
        fun exitAlpha(progress: Float) = 1f-smooth(progress/.67f)
        fun enterAlpha(progress: Float) = smooth((progress-.20f)/.67f)

        // In a split the main pill narrows first, then the circle peels away.
        fun detach(progress: Float): Float {
            val t = ((progress-.32f)/.68f).coerceIn(0f,1f)
            return t*t*(3f-2f*t) + .75f*t*t*(1f-t)
        }
    }
}
