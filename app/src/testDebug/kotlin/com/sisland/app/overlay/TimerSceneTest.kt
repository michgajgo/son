package com.sisland.app.overlay

import android.app.Application
import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], application=Application::class)
class TimerSceneTest {
    @Test fun timerSurvivesClockInForegroundAndTemporaryBannersBeforeRoundIdle() {
        val lens=Box(510,38,570,98)
        val m=Measurement(Screen(1080,2340,480,0,0),lens,105)
        val base=PillBoundsCalculator.calculate(m,Calibration())!!
        val item=LiveItem("timer",Kind.TIMER,1,face=Face.TIMER,clock=ClockReading(61000L,true))
        val state=IslandState(phase=Phase.RUNNING,measurement=m,userEnabled=true,queue=ActivityQueue().put(item))
        val foreground=setOf(item.key)
        val withNotice=buildScene(base,m,state.copy(pulse=Pulse(Mini.NOTICE,"")),foreground)
        assertTrue(withNotice.showPill)
        assertNull(withNotice.pulse)
        assertEquals(item,withNotice.items.single())
        val expanded=buildScene(base,m,state.copy(queue=state.queue.expand(item.key)),foreground)
        assertEquals(item,expanded.expanded)
        val afterBack=buildScene(base,m,state)
        assertEquals(30L,afterBack.items.single().clock!!.seconds(31000L))
        val stopped=buildScene(base,m,state.copy(queue=ActivityQueue()))
        assertFalse(stopped.needsWindow)
        assertEquals(Frame(Pill(lens,30f)),stopped.morph.target)
    }
}
