package com.sisland.app.state

/** Milliseconds from the event. Drawing reads the same playhead even when frames are skipped. */
object EventMotion {
    fun phase(ms: Float, start: Int, end: Int): Float {
        val t=((ms-start)/(end-start)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
    fun face(ms: Float) = phase(ms,110,210)*(1f-phase(ms,285,425))
    fun orbit(ms: Float) = phase(ms,245,365)*(1f-phase(ms,585,740))
    fun ring(ms: Float) = phase(ms,505,695)
    fun tick(ms: Float) = phase(ms,690,935)
    fun fingerprint(ms: Float) = phase(ms,60,360)*(1f-phase(ms,470,630))
    fun fingerprintRing(ms: Float) = phase(ms,490,690)
    fun fingerprintTick(ms: Float) = phase(ms,670,910)
    fun slash(ms: Float) = phase(ms,285,540)
    fun torch(ms: Float, on: Boolean, initial: Float=if (on) 0f else 1f): Float {
        val start=initial.coerceIn(0f,1f)
        val progress=if (on) phase(ms,0,335) else phase(ms,0,200)
        return start+((if (on) 1f else 0f)-start)*progress
    }
    fun label(ms: Float,on: Boolean) = if (on) phase(ms,82,365) else phase(ms,55,255)
}
