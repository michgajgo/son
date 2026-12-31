package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test

class OneUiTest {
    private val m = Measurement(Screen(1440,3120,560,0,0),Box(675,12,765,102))
    private val base = PillBoundsCalculator.calculate(m,Calibration())!!
    private fun morph(c: Calibration, count: Int = 3, card: Boolean = false) =
        Morph.make(base,m,count,card,false,Options(),c)

    @Test fun nowBriefIsNotAcceptedEvenViaSystemUiButRealSystemActivitiesRemain() {
        val system=ActivityPolicy.SYSTEM_UI
        val brief=ActivityPolicy.NOW_BRIEF
        val clock="com.sec.android.app.clockpackage"
        assertTrue(ActivityPolicy.excludesNotification(brief,brief,null,null))
        assertTrue(ActivityPolicy.excludesNotification(system,brief,"clock",null))
        assertTrue(ActivityPolicy.excludesNotification(system,system,"Now_Brief",null))
        assertTrue(ActivityPolicy.excludesNotification(system,system,"timer",brief))
        assertFalse(ActivityPolicy.excludesNotification(system,system,"timer",clock))
        assertFalse(ActivityPolicy.excludesNotification(clock,clock,"Now_Brief",null))
        assertTrue(ActivityPolicy.allows(system,Face.TIMER))
        assertTrue(ActivityPolicy.allows(system,Face.CALL))
        assertFalse(ActivityPolicy.allows(system,Face.MUSIC))
    }

    @Test fun keyboardIsOptInAndProtectionStillWins() {
        val options = Options()
        assertFalse(options.secureCapture)
        assertNull(options.visibility("chat",false,false,true))
        assertEquals(Reason.KEYBOARD,options.copy(hideKeyboard=true).visibility("chat",false,false,true))
        assertEquals(Reason.PROTECTED,options.visibility("bank",false,false,true))
        assertEquals(Reason.FULLSCREEN,options.visibility("game",true,false,false))
    }

    @Test fun oldAndNewProfilesClampAndRoundTrip() {
        assertEquals(Calibration(5,-5,88,120,70,floatingTopGap=6,activeWidth=88,activeHeight=120,activeY=-5),Calibration.decode("5,-5,88,120,70"))
        assertNull(Calibration.decode("0,,2,3,4"))
        val c = Calibration(-100,500,-1,987,110,900,45,399,-7,-1).safe()
        assertEquals(Calibration(-80,80,40,260,100,200,40,280,0,20),c)
        assertEquals(c,Calibration.decode(c.encode()))
        assertEquals(120,c.copy(cardHeight=1).safe().cardHeight)
        assertEquals(52,c.copy(corner=400).safe().corner)
        assertEquals(24,c.copy(top=90).safe().top)
    }

    @Test fun invalidRotationsAndOffscreenHolesNeverReachWindow() {
        for (screen in listOf(m.screen.copy(width=0),m.screen.copy(height=-1),m.screen.copy(density=0),
                m.screen.copy(width=3120,height=1440),m.screen.copy(width=680))) {
            assertNull(PillBoundsCalculator.calculate(m.copy(screen=screen),Calibration()))
        }
        assertNull(PillBoundsCalculator.calculate(m.copy(hole=Box(-5,0,20,10)),Calibration()))
    }

    @Test fun activeCalibrationAffectsBothAxesAndWings() {
        val a = morph(Calibration(),1).target.main.box
        val b = morph(Calibration(x=80,activeY=80,activeWidth=120,activeHeight=150,wings=130),1).target.main.box
        assertTrue(b.width>a.width && b.height>a.height)
        assertEquals(a.centerX+80,b.centerX,1f)
        assertTrue(b.centerY>a.centerY)
        assertEquals(0f,morph(Calibration(round=0),1).target.main.radius,0f)
    }

    @Test fun edgesAndInterruptedSpringsStayOnScreen() {
        var frame = Frame(base)
        for (x in listOf(-80,0,80)) for (w in listOf(40,100,260)) for (h in listOf(40,260))
            for (card in listOf(true,false)) for (count in 0..3) {
                val shape = morph(Calibration(x,x,w,h),count,card)
                for (v in listOf(.41f,.79f,1.06f,1f)) {
                    frame = shape.at(frame,v)
                    assertTrue(frame.bounds.inside(m.screen))
                    assertTrue(frame.main.radius in 0f..minOf(frame.main.box.width,frame.main.box.height)/2f)
                }
            }
    }

    @Test fun expandedUsesDisplayEdgesAndTripleHasIndependentTargets() {
        val card = morph(Calibration(),card=true).target.main
        assertEquals(Box(35,12,1405,572),card.box)
        assertEquals(7,morph(Calibration(top=2),card=true).target.main.box.top)
        assertEquals(m.hole!!.top,morph(Calibration(top=24),card=true).target.main.box.top)
        assertEquals(147f,card.radius,0f)
        val t = morph(Calibration()).target
        assertTrue(t.opposite!!.right < t.main.box.left && t.bubble!!.left > t.main.box.right)
        assertEquals(0,t.indexAt(t.main.box.centerX,3))
        assertEquals(1,t.indexAt(t.bubble!!.centerX,3))
        assertEquals(2,t.indexAt(t.opposite!!.centerX,3))
    }

    @Test fun knownNoiseCannotBecomeActivitiesOrBanners() {
        for (name in listOf("smartsuggestions","app.cocktailbarservice","app.routines","bixby.agent",
                "smartmirroring","mcfds","oneconnect")) {
            val pkg="com.samsung.android.$name"
            assertFalse(ActivityPolicy.allows(pkg,null))
            for (face in Face.entries) assertFalse(ActivityPolicy.allows(pkg,face))
        }
        for (face in listOf(null,Face.PROGRESS,Face.MUSIC,Face.ALARM))
            assertFalse(ActivityPolicy.allows(ActivityPolicy.SYSTEM_UI,face))
        for (face in listOf(Face.TIMER, Face.STOPWATCH, Face.SCREEN, Face.RECORD, Face.HOTSPOT, Face.INCOMING, Face.CALL))
            assertTrue(ActivityPolicy.allows(ActivityPolicy.SYSTEM_UI,face))
    }

    @Test fun compactOnlyHasNumericData() {
        val item = LiveItem("music",Kind.MEDIA,0,track=Track("private",true,null))
        for (face in Face.entries) assertNull(item.copy(face=face).compactValue(0))
        assertEquals("65%",item.copy(face=Face.PROGRESS,percent=65).compactValue(0))
        assertEquals("300m",item.copy(face=Face.PROGRESS,distance="다음 300 m 우회전").compactValue(0))
        assertNull(item.copy(face=Face.PROGRESS,distance="진행 중").compactValue(0))
        assertEquals("03:42",item.copy(face=Face.TIMER,clock=ClockReading(222000,true)).compactValue(0))
    }

    @Test fun hideOnlyAffectsDisplayAndPromotesFourthUntilRealRemoval() {
        val q = (1..4).fold(ActivityQueue()) { a,i -> a.put(LiveItem("$i",Kind.PROGRESS,i.toLong())) }
        val next = q.expand("2").hide("2")
        assertNull(next.expanded)
        assertEquals(listOf("1","3","4"),next.visible.map { it.key })
        repeat(1000) { assertEquals(next,next.put(q.ordered[1].copy(percent=it%100)).hide("2")) }
        assertEquals(q,next.remove("2").put(q.ordered[1]))
        assertEquals(Mode.Idle,ActivityQueue().put(q.ordered.first()).hide("1").mode)
    }

    @Test fun persistedOnRecoversButExplicitOffRejectsLateCallbacks() {
        val boot = IslandState(loaded=true,userEnabled=true)
        val ready = IslandEvent.Access(Permissions(true,true),true,true)
        val restored = IslandReducer.apply(boot,ready)
        assertTrue(restored.shouldRestore)
        val start = IslandReducer.apply(restored,IslandEvent.Enable)
        assertFalse(start.shouldRestore)
        val running = IslandReducer.apply(start,IslandEvent.Ready(start.session))
        val lost = IslandReducer.apply(running,ready.copy(listener=false))
        assertTrue(lost.shouldRestore)
        assertEquals(Reason.DISCONNECTED,lost.reason)
        val off = IslandReducer.apply(lost,IslandEvent.UserSwitch(false))
        assertFalse(IslandReducer.apply(off,ready).shouldRestore)
        assertFalse(IslandReducer.apply(off,IslandEvent.Ready(start.session)).active)
        assertFalse(IslandReducer.apply(boot.copy(userEnabled=false),ready).shouldRestore)
    }
}
