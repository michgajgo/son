package com.sisland.app.geometry

data class MotionCurve(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

enum class MotionFlow(val label: String, val opening: MotionCurve, val closing: MotionCurve, val heightLag: Float) {
    SMOOTH("부드럽게",MotionCurve(.22f,.63f,.30f,1f),MotionCurve(.32f,0f,.22f,1f),.52f),
    EVEN("균일하게",MotionCurve(.36f,.10f,.64f,.90f),MotionCurve(.36f,.10f,.64f,.90f),.10f),
    SPRING("탄력 있게",MotionCurve(.24f,.68f,.34f,1.10f),MotionCurve(.26f,.36f,.24f,1f),.70f)
}

data class MotionSettings(val openMs: Int = 360, val closeMs: Int = 420, val flow: MotionFlow = MotionFlow.SMOOTH) {
    fun safe() = copy(openMs=openMs.coerceIn(MIN,MAX),closeMs=closeMs.coerceIn(MIN,MAX))
    companion object {
        const val MIN = 180
        const val MAX = 720
    }
}
