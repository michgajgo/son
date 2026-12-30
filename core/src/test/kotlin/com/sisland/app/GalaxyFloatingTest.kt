package com.sisland.app

import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test

class GalaxyFloatingTest {
    private val s = Screen(1080,2340,420,0,0)
    private val m = Measurement(s,Box(512,23,568,79))

    @Test fun floatingGapIsLimitedByPhysicalTopAndSurvivesOvershoot() {
        for (top in listOf(0,1,6,19,27)) for (gap in listOf(0,6,20)) {
            val hole = Box(511,top,569,top+58)
            val measured = Measurement(s,hole)
            val c = Calibration(floatingTopGap=gap,y=-80,activeY=-80)
            val base = PillBoundsCalculator.calculate(measured,c)!!
            val expected = minOf(top,s.px(gap))
            assertEquals(expected,base.box.top)
            if (top>0 && gap>0) assertTrue(base.box.top>0)
            val card = Morph.make(base,measured,1,true,false,Options(),c)
            assertEquals(expected,card.target.main.box.top)
            val activity = Morph.make(base,measured,1,false,false,Options(),c)
            for (x in listOf(0f,.4f,.9f,1.07f,1f)) for (y in listOf(0f,.25f,.84f,1.06f,1f)) {
                val frame = activity.at(card.target,x,y)
                val b = frame.main.box
                assertEquals(b,b.union(hole))
                assertTrue(b.top >= 0)
                if (y==1f) assertTrue(b.top>=expected)
                assertTrue(b.left+frame.main.radius <= hole.left && b.right-frame.main.radius >= hole.right)
            }
        }
    }

    @Test fun independentProfilesDoNotLeakAcrossModes() {
        val deep = m.copy(hole=Box(512,60,568,116))
        fun idle(c: Calibration) = PillBoundsCalculator.calculate(deep,c)!!
        fun active(c: Calibration) = LiveLayout.make(idle(c),deep,1,true,c).target
        val c = Calibration()
        val tuned = c.copy(activeWidth=83,activeHeight=112,activeY=13)
        assertEquals(idle(c),idle(tuned))
        assertTrue(active(tuned).box.width < active(c).box.width)
        assertTrue(active(tuned).box.height > active(c).box.height)
        assertEquals(13f,active(tuned).box.centerY-active(c).box.centerY,1f)
        assertEquals(active(c),active(c.copy(width=45,height=220,y=80)))
        assertEquals(tuned,Calibration.decode(tuned.encode()))
        assertEquals(6,Calibration.decode("0,4,81,72,100,100,10,160,0,42")!!.floatingTopGap)
        assertEquals(20,c.copy(floatingTopGap=40).safe().floatingTopGap)
        assertEquals(0,c.copy(floatingTopGap=-1).safe().floatingTopGap)
    }

    @Test fun tinyProfilesMustStillEncloseTheLens() {
        val lens = m.hole!!
        for (x in listOf(-80,80)) for (y in listOf(-80,80)) {
            val c = Calibration(x=x,y=y,width=40,height=40,activeHeight=40,activeWidth=40,activeY=y)
            val base = PillBoundsCalculator.calculate(m,c,.84f)!!
            val live = LiveLayout.make(base,m,1,true,c,.84f)
            for (pill in listOf(base,live.target)) {
                assertTrue(pill.box.inside(s))
                assertEquals(pill.box,pill.box.union(lens))
                assertTrue(pill.box.top>0)
            }
        }
    }

    @Test fun eventsStayInteractiveWithoutLiveItemsExceptInPassiveMode() {
        val pulse = Pulse(Mini.NOTICE,"")
        assertTrue(acceptsTouch(false,false,pulse))
        assertTrue(acceptsTouch(false,true,null))
        assertFalse(acceptsTouch(false,false,null))
        assertFalse(acceptsTouch(true,false,pulse))
        assertFalse(acceptsTouch(true,true,pulse))
    }

    @Test fun durationClampsAndOnlyCountsTimeNotHeld() {
        assertEquals(4500L,Mini.NOTICE.durationMs)
        assertEquals(1720L,Mini.SILENT.durationMs)
        assertEquals(2000L,Mini.NOTICE.dwell(Options(noticeMs=1200)))
        assertEquals(8000L,Mini.LOW.dwell(Options(eventMs=9900)))
        val timer = Dwell(4500,500)
        timer.pause(1200); timer.pause(1900)
        assertEquals(3800L,timer.remaining(20000))
        timer.resume(21000); timer.resume(21500)
        assertEquals(1L,timer.remaining(24799))
        assertEquals(0L,timer.remaining(24800))
    }

    @Test fun statusClockAndDefaults() {
        assertEquals("5:35",statusTime(17,35,false))
        assertEquals("10:17",statusTime(10,17,true))
        assertEquals("12:05",statusTime(0,5,false))
        assertEquals("12:00",statusTime(12,0,false))
        assertEquals("00:05",statusTime(0,5,true))
        assertFalse(Options().carrier || Options().cleanStatus)
    }

    @Test fun privacyCoversTheWholeCard() {
        val hidden = "" to ""
        assertEquals(hidden,Privacy.publicNotice(false,false) { error("private") })
        assertEquals(hidden,Privacy.publicNotice(true,true) { error("hidden") })
        assertEquals(hidden,Privacy.publicNotice(false,true) { "문자" to "인증번호 123456" })
        assertEquals(hidden,Privacy.publicNotice(false,true) { "OTP" to "abcd" })
        val visible = "회의 변경" to "장소가 바뀌었어요"
        assertEquals(visible,Privacy.publicNotice(false,true) { visible })
    }
}
