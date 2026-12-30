package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test

class GalaxyMotionTest {
    @Test fun slimIslandLayoutsStayOnTheSameCameraBaseline() {
        val m=Measurement(Screen(945,2048,420,0,0),Box(447,36,497,86),98)
        val idle=PillBoundsCalculator.calculate(m,Calibration())!!
        val notice=Morph.make(idle,m,0,false,true,Options(),event=Mini.NOTICE)
        val active=LiveLayout.make(idle,m,1,true)
        assertEquals(Box(357,24,588,106),idle.box)
        assertEquals(Box(265,24,679,106),notice.target.main.box)
        assertEquals(36.08f,notice.target.main.radius,.001f)
        assertEquals(24,active.target.box.top)
        assertEquals(106,active.target.box.bottom)
        assertEquals(344.5f,(notice.layout.gapStart+notice.target.main.box.left)/2f,1f)
    }

    @Test fun shortFlicksChooseAnAxisAndAbortedDragsNeverOpenApps() {
        fun resolve(x: Int,y: Int,ms: Long=68,crossed: Boolean=true) =
            resolveGesture(x*3f,y*3f,ms,3f,24f,100,crossed)
        assertEquals(IslandGesture.LEFT,resolve(-16,3))
        assertEquals(IslandGesture.RIGHT,resolve(18,-6))
        assertEquals(IslandGesture.UP,resolve(-3,-22,300))
        assertEquals(IslandGesture.DOWN,resolve(9,30,250))
        assertEquals(IslandGesture.CANCEL,resolve(17,2,390))
        assertEquals(IslandGesture.CANCEL,resolve(-55,-53))
        assertEquals(IslandGesture.CANCEL,resolve(2,3))
        assertEquals(IslandGesture.TAP,resolve(2,3,crossed=false))
        assertEquals(IslandGesture.CANCEL,resolveGesture(Float.NaN,1f,20,2f,16f,100,false))
    }

    @Test fun cardSwipePagesThroughTheFourthActivityAndSkipsTheForeground() {
        val queue=ActivityQueue((0..4).map { LiveItem("n$it",Kind.PROGRESS,it.toLong()) })
        val foreground=setOf("n1")
        val pages=queue.pages(false,foreground).map { it.key }
        assertEquals(listOf("n0","n2","n3"),queue.presented(false,foreground).map { it.key })
        assertEquals("n4",adjacentPage(pages,"n3",-1f))
        assertEquals("n0",adjacentPage(pages,"n4",-1f))
        assertEquals("n4",adjacentPage(pages,"n0",1f))
        assertNull(adjacentPage(pages,"gone",-1f))
        assertNull(adjacentPage(listOf("n2"),"n2",1f))
        assertEquals(listOf("n0","n3","n4"),queue.hide("n2").presented(false,foreground).map { it.key })
        assertTrue(queue.hidden.isEmpty())
    }

    @Test fun repeatedUpdatesDoNotReplayAndClockShowsTheTwoNewestApps() {
        val shelf=NoticeShelf()
        val options=Options(cleanStatus=true,banners=false)
        fun post(key: String,pkg: String,time: Long=100L,onlyOnce: Boolean=false,channel: String="incoming") =
            shelf.post(key,NoticeSource(pkg,channel),time,onlyOnce,options)
        assertEquals(NoticeChange(true,true),post("one","alpha"))
        assertEquals(NoticeChange(false,false),post("one","alpha"))
        assertEquals(NoticeChange(true,false),post("one","alpha",channel="direct"))
        assertEquals("direct",shelf.recent(options,4).single().channelId)
        post("two","beta"); post("three","gamma"); post("four","beta")
        assertEquals(listOf("beta","gamma"),shelf.icons(options,false))
        assertTrue(shelf.remove("four"))
        assertEquals(listOf("gamma","beta"),shelf.icons(options,false))
        assertEquals(NoticeChange(false,false),post("two","beta",200,onlyOnce=true))
        assertEquals(listOf("gamma","beta"),shelf.icons(options,false))
        assertEquals(NoticeChange(true,true),post("two","beta",200))
        assertEquals(listOf("beta","gamma"),shelf.icons(options,false))
        assertEquals(listOf("gamma","alpha"),shelf.icons(options.copy(blocked=setOf("beta")),false))
        assertTrue(shelf.icons(options,true).isEmpty())
        assertTrue(shelf.icons(Options(),false).isEmpty())
        assertEquals(3,shelf.recent(Options(),4).size)
        shelf.clear()
        assertTrue(shelf.icons(options,false).isEmpty())
    }

    @Test fun systemAndPrivateIconsNeverLeakThroughTheClockOrSettingsShortcuts() {
        val shelf=NoticeShelf()
        val o=Options(cleanStatus=true,allowed=setOf("authenticator"),blocked=setOf("app.hidden"))
        for (pkg in listOf("authenticator","app.hidden","com.android.systemui","com.samsung.android.smartsuggestions")) {
            assertEquals(NoticeChange(false,false),shelf.post(pkg,NoticeSource(pkg,"test"),1,false,o))
        }
        assertTrue(shelf.icons(o,false).isEmpty())
        assertTrue(shelf.recent(o,4).isEmpty())
    }

    @Test fun statusCoverPreservesTheMiddleAndCanBeDisabledForARealTransparentBackground() {
        val s=Screen(1080,2340,420,0,0)
        val lanes=StatusLanes.calculate(s,112,130)!!
        assertTrue(lanes.time.inside(s) && lanes.system.inside(s))
        assertTrue(lanes.time.right<s.width/2 && lanes.system.left>s.width/2)
        assertTrue(lanes.time.top in 0..20 && lanes.time.bottom<=112)
        assertTrue(lanes.system.right<s.width && lanes.system.bottom<=112)
        assertNull(StatusLanes.calculate(s,0,130))
        assertNull(StatusLanes.calculate(s.copy(width=2340,height=1080),112,130))
        val options=Options(cleanStatus=true)
        assertFalse(Options().useStatusCover(false))
        assertTrue(options.useStatusCover(false))
        assertFalse(options.useStatusCover(true))
        assertFalse(options.copy(coverStatus=false).useStatusCover(false))
        assertTrue(options.copy(cleanLockStatus=true).useStatusCover(true))
    }

    @Test fun unlockProgressStartsWithTheFaceThenFormsOneRingBeforeDrawingCheck() {
        assertTrue(Options().unlockCheck)
        assertEquals(1f,EventMotion.face(220f),0f)
        assertEquals(0f,EventMotion.ring(220f),0f)
        assertEquals(0f,EventMotion.face(450f),0f)
        assertEquals(1f,EventMotion.orbit(450f),0f)
        assertEquals(0f,EventMotion.tick(680f),0f)
        assertEquals(1f,EventMotion.ring(720f),0f)
        assertEquals(0f,EventMotion.orbit(745f),0f)
        assertEquals(1f,EventMotion.tick(940f),0f)
        assertTrue(Mini.UNLOCK_CHECK.durationMs>=1100L)
        assertFalse(Mini.UNLOCK_CHECK.lockSafe)
    }

    @Test fun flashAndSoundLabelsChangeAfterTheIconStartsMoving() {
        assertEquals(0f,EventMotion.torch(200f,true),0f)
        val beforeReverse=EventMotion.torch(421f,true)
        assertEquals(beforeReverse,EventMotion.torch(0f,false,beforeReverse),0f)
        assertTrue(EventMotion.torch(350f,false,beforeReverse)<beforeReverse)
        assertTrue(EventMotion.torch(450f,true)>EventMotion.label(450f,true))
        assertEquals(1f,EventMotion.torch(800f,true),0f)
        assertEquals(1f,EventMotion.torch(100f,false),0f)
        assertEquals(0f,EventMotion.torch(400f,false),0f)
        assertTrue(EventMotion.label(400f,false)<1f)
        assertEquals(0f,EventMotion.slash(200f),0f)
        assertEquals(1f,EventMotion.slash(600f),0f)
        assertEquals(5100L,Mini.SILENT.dwell(Options(referenceEvents=false,eventMs=5100)))
        assertEquals(5100L,Mini.TORCH_OFF.dwell(Options(referenceEvents=false,eventMs=5100)))
    }
}
