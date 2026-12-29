package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test

class FinalIslandTest {
    private val screen = Screen(1080,2340,420,0,0)
    private val m = Measurement(screen,Box(510,6,570,66))
    private val base = PillBoundsCalculator.calculate(m,Calibration())!!
    private fun target(side: Side,count: Int=2, expanded: Boolean=false) =
        Morph.make(base,m,count,expanded,false,Options(side=side))

    @Test fun detachedEachDirectionLeavesGap() {
        val r=target(Side.RIGHT).target
        val l=target(Side.LEFT).target
        assertTrue(r.bubble!!.left>r.main.box.right)
        assertTrue(l.bubble!!.right<l.main.box.left)
        for (b in listOf(r,l)) {
            assertEquals(b.bubble!!.height,b.bubble!!.width)
            assertTrue(b.bounds.left>=0 && b.bounds.right<=screen.width)
        }
        assertNull(target(Side.NONE).target.bubble)
        assertNull(target(Side.LEFT,1).target.bubble)
    }
    @Test fun detachMergeAndExpansionRemainBounded() {
        val idle=target(Side.RIGHT,0)
        val dual=target(Side.RIGHT)
        val card=target(Side.RIGHT,3,true)
        assertNull(card.target.bubble)
        assertTrue(card.target.bounds.height>dual.target.bounds.height)
        for ((start,end) in listOf(idle to dual,dual to card,card to dual,dual to idle)) {
            for (i in 0..105) {
                val b=end.at(start.target,i/100f).bounds
                assertTrue(b.left>=0 && b.right<=screen.width && b.top>=0 && b.bottom<=screen.height)
                assertTrue(b.width>0 && b.height>0)
            }
            assertEquals(end.target,end.at(start.target,1f))
        }
    }
    @Test fun smallScreenFallsBackInsteadOfClipping() {
        val narrow=m.copy(screen=screen.copy(width=720),hole=Box(330,6,390,66))
        val layout=Morph.make(PillBoundsCalculator.calculate(narrow,Calibration())!!,narrow,3,false,false,Options())
        assertNull(layout.target.bubble)
        assertTrue(layout.target.bounds.right<=720)
    }
    @Test fun defaultPrivacyDoesNotReadTitle() {
        assertTrue(Options().hideText)
        assertEquals("앱 · 새 알림",Privacy.banner("example",true,true,"앱"){error("unexpected read")})
        assertEquals("새 알림",Privacy.banner("test.bank",false,true,"앱"){error("unexpected read")})
        assertEquals("앱 · 새 알림",Privacy.banner("example",false,false,"앱"){error("unexpected read")})
    }
    @Test fun publicTitleNeverExposesNumericCode() {
        assertEquals("앱 · 새 알림",Privacy.banner("example",false,true,"앱"){"인증 123456"})
        assertEquals("앱 · 일정 변경",Privacy.banner("example",false,true,"앱"){"일정 변경"})
    }
    @Test fun appOverridesAndExplicitBlockPrecedence() {
        val pkg="com.example.password"
        assertTrue(Options().blocked(pkg))
        val allowed=Options(allowed=setOf(pkg))
        assertFalse(allowed.blocked(pkg)); assertTrue(allowed.copy(blocked=setOf(pkg)).blocked(pkg))
    }
    @Test fun progressAvoidsInvalidAndOverflow() {
        assertNull(Privacy.progress(0,0)); assertNull(Privacy.progress(-1,80))
        assertEquals(100,Privacy.progress(Int.MAX_VALUE,Int.MAX_VALUE))
        assertEquals(60,Privacy.progress(3,5)); assertEquals(100,Privacy.progress(200,100))
    }
    @Test fun expandedCarouselAndOverflow() {
        val queue=(1..5).fold(ActivityQueue()){q,n -> q.put(LiveItem("$n",Kind.PROGRESS,n.toLong())) }
        val last=queue.expand("1").swipe(-1)
        assertEquals("5",last.expanded); assertEquals("5",last.visible.first().key)
        assertEquals("1",last.swipe(1).expanded)
        assertEquals(Mode.Triple,last.remove("5").mode)
        assertEquals("2",queue.copy(ordered=queue.ordered.take(2)).swipe(1).visible.first().key)
    }
    @Test fun playheadClampedAndPaused() {
        assertEquals(7000L,Track("",true,null,10000,4000,1000,1.5f).positionAt(3000))
        assertEquals(5000L,Track("",true,null,5000,4000,1000).positionAt(50000))
        assertEquals(4000L,Track("",false,null,10000,4000,1000).positionAt(6000))
    }
    @Test fun controlsAreExplicit() {
        assertEquals(Control.MUTE,CallActions.identify("음소거 해제"))
        assertEquals(Control.SPEAKER,CallActions.identify("speaker"))
        assertFalse(CallActions.allowed(true,Control.MUTE))
        assertEquals(Control.RESUME,CallActions.clock("재개"))
        assertEquals(Control.CANCEL,CallActions.clock("취소"))
        assertEquals(Control.PAUSE,CallActions.clock("일시 정지"))
        assertNull(CallActions.clock("일시 정지 방법"))
    }
    @Test fun transparentIdleStillPresentsPulseAndClearsOnOff() {
        val s=IslandState(phase=Phase.RUNNING,measurement=m,options=Options(transparent=true))
        assertFalse(s.visible)
        val active=s.copy(pulse=Pulse(Mini.CHARGE,"충전",52))
        assertTrue(active.visible)
        val off=IslandReducer.apply(active,IslandEvent.Stop())
        assertNull(off.pulse);assertFalse(off.visible)
    }
}
