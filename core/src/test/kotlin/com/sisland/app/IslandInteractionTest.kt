package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test

class IslandInteractionTest {
    private val screen=Screen(1440,3120,500,0,0)
    // Includes the part above the lens: the old safe interval allowed only y=0.
    private val m=Measurement(screen,Box(673,0,767,116),142)

    @Test fun instagramHidesTheOverlayWithoutBlockingItsNotifications() {
        val instagram = "com.instagram.android"
        val options = Options()
        assertTrue(options.hideOverlayIn(instagram))
        assertFalse(options.blocked(instagram))
        assertFalse(options.hideOverlayIn("com.sec.android.app.launcher"))
        assertFalse(options.copy(allowed = setOf(instagram)).hideOverlayIn(instagram))
        assertTrue(options.copy(blocked = setOf(instagram), allowed = setOf(instagram)).hideOverlayIn(instagram))
    }

    @Test fun absolutePositionSurvivesZeroTopInsetAndRestoringTheProfile() {
        val old=Calibration.decode("1,-16,90,120,100,100,10,160,0,42,6,92,93,18")!!
        assertFalse(PillBoundsCalculator.calculate(m,old)!!.manualY)
        val c=old.copy(idleTopPx=1,activeTopPx=254,expandedTopPx=2190)
        val restored=Calibration.decode(c.encode())!!
        assertEquals(c,restored)
        val base=PillBoundsCalculator.calculate(m,restored)!!
        assertEquals(1,base.box.top)
        for (n in 1..3) {
            val active=Morph.make(base,m,n,false,false,Options(),restored)
            assertEquals(254,active.target.main.box.top)
            assertEquals(254,active.target.bubble?.top ?: 254)
            for (style in CardStyle.entries) {
                val large=Morph.make(base,m,n,true,false,Options(),restored,style)
                assertEquals(2190,large.target.main.box.top)
                for (t in listOf(0f,.25f,.5f,.84f,1.06f,1f)) {
                    val frame=large.at(active.target,t)
                    assertEquals(m.viewport(c),m.viewport(c).union(frame.bounds))
                    assertTrue(frame.main.manualY)
                }
            }
        }
        val auto=restored.copy(idleTopPx=-1)
        assertEquals(PillBoundsCalculator.calculate(m,old),PillBoundsCalculator.calculate(m,auto))
        assertNotEquals(screen.profile,screen.copy(density=420).profile)
    }

    @Test fun allPixelPositionsAreReachableAndChangingHeightCannotClipTheBottom() {
        for (top in 0..screen.height) {
            val c=Calibration(idleTopPx=top,activeTopPx=top,expandedTopPx=top,cardHeight=280)
            val idle=PillBoundsCalculator.calculate(m,c)!!
            val live=Morph.make(idle,m,1,false,false,Options(),c).target.main
            val expanded=Morph.make(idle,m,1,true,false,Options(),c).target.main
            for (shape in listOf(idle,live,expanded)) {
                assertEquals(minOf(top,screen.height-shape.box.height),shape.box.top)
                assertTrue(shape.box.inside(screen))
                assertTrue(shape.box.bottom<=m.viewport(c).bottom)
            }
        }
    }

    @Test fun activityHandoffOnlyRetriesWhileStillOnTheOriginalScreen() {
        val tap=OpenFromIsland("player","home",35L)
        var watches=0
        assertTrue(tap.dispatch({ true }, { error("no second launch") }) { watches++ })
        assertEquals(1,watches)
        assertTrue(tap.stillWaiting("home",35L))
        assertFalse(tap.stillWaiting("player",36L))
        assertFalse(tap.stillWaiting("home",37L))
        assertFalse(tap.stillWaiting("messages",35L))
        val same=OpenFromIsland("player","player",36L)
        assertTrue(same.dispatch({ true },{ error("duplicate") }) { error("already active") })
        assertFalse(same.stillWaiting("player",36L))
    }

    @Test fun cancelledOrMissingNotificationActionUsesTheLauncherOnce() {
        var launches=0
        for (available in listOf(false,true)) {
            val tap=OpenFromIsland("clock","home",1)
            assertEquals(available,tap.dispatch({ false },{ launches++; available }) { error("duplicate") })
        }
        assertEquals(2,launches)
    }

    @Test fun enteringTheSourceAppPromotesABubbleWithoutEndingItsLiveSession() {
        val player=LiveItem("music",Kind.MEDIA,1,track=Track("song",true,null))
        val timer=LiveItem("time",Kind.TIMER,2)
        val incoming=LiveItem("ring",Kind.CALL,3,face=Face.INCOMING)
        val q=ActivityQueue().put(timer).put(player)
        assertEquals(listOf(timer),q.presented(false,setOf("music")))
        assertEquals(listOf(player,timer),q.presented(false))
        assertEquals(incoming,q.put(incoming).presented(false,setOf("ring")).first())
        assertEquals("",q.presented(true,setOf("music")).first().track!!.title)
    }

    @Test fun statusIconsStayWithTransparentIdleButNotOnHiddenScreens() {
        val state=IslandState(phase=Phase.RUNNING,measurement=m,userEnabled=true,
            options=Options(transparent=true,cleanStatus=true))
        assertTrue(state.visible)
        assertFalse(state.copy(reason=Reason.PROTECTED).visible)
        assertFalse(state.copy(reason=Reason.FULLSCREEN).visible)
        assertFalse(state.copy(keyguard=true).visible)
        assertTrue(state.copy(keyguard=true,options=state.options.copy(cleanLockStatus=true)).visible)
        assertFalse(state.copy(options=state.options.copy(cleanStatus=false)).visible)
    }

    @Test fun torchContractsToAPersistentIconThenResetsOnStop() {
        val c=Calibration(activeTopPx=49)
        val idle=PillBoundsCalculator.calculate(m,c)!!
        val banner=Morph.make(idle,m,0,false,true,Options(),c,event=Mini.TORCH_ON)
        val compact=Morph.make(idle,m,1,false,false,Options(),c,torchOnly=true)
        assertEquals(49,banner.target.main.box.top)
        assertEquals(49,compact.target.main.box.top)
        assertTrue(banner.target.bounds.width>compact.target.bounds.width)
        assertTrue(compact.target.bounds.width>idle.box.width)
        assertEquals(1930L,Mini.TORCH_ON.durationMs+110)
        assertEquals(5000L,Mini.TORCH_OFF.dwell(Options(eventMs=5000,referenceEvents=false)))
        val torch=TorchState(true,true,3,5)
        assertEquals(1,torch.level(0)); assertEquals(5,torch.level(100))
        val item=LiveItem(TorchState.KEY,Kind.PROGRESS,0,face=Face.TORCH,torch=torch)
        val state=IslandState(phase=Phase.RUNNING,torch=torch,queue=ActivityQueue().put(item).expand(item.key))
        val stopped=IslandReducer.apply(state,IslandEvent.Stop())
        assertEquals(TorchState(),stopped.torch)
        assertTrue(stopped.queue.ordered.isEmpty())
    }
}
