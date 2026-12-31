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

    @Test fun instagramFeedKeepsSessionAndUserAndFullscreenRulesStillHideIt() {
        val instagram = "com.instagram.android"
        val options = Options()
        val queue = ActivityQueue().put(LiveItem("media",Kind.MEDIA,1))
        val state = IslandState(phase=Phase.RUNNING,measurement=m,session=9,queue=queue,userEnabled=true)
        val feed = state.copy(reason=options.visibility(instagram,false,false,false))
        assertTrue(feed.visible)
        assertFalse(options.blocked(instagram))
        val fullscreen = feed.copy(reason=options.visibility(instagram,false,true,false))
        assertEquals(Reason.FULLSCREEN,fullscreen.reason)
        assertFalse(fullscreen.visible)
        assertTrue(fullscreen.active)
        assertEquals(feed.session,fullscreen.session)
        assertEquals(queue,fullscreen.queue)
        assertTrue(fullscreen.copy(reason=null).visible)
        assertEquals(Reason.PROTECTED,options.copy(blocked=setOf(instagram),allowed=setOf(instagram)).visibility(instagram,false,false,false))
        assertEquals(Reason.PROTECTED,options.visibility("com.samsung.android.samsungpass",false,false,false))
        assertEquals(Reason.PROTECTED,options.visibility("com.android.permissioncontroller",false,false,false))
        assertNull(options.visibility("com.android.settings",false,false,false))
        assertFalse(options.blocked("com.android.settings"))
    }

    @Test fun newIdleHidesOnlyUntilActivityAndAuthenticationHidesWithoutStopping() {
        val idle = IslandState(phase=Phase.RUNNING,measurement=m,session=9,userEnabled=true)
        assertFalse(idle.visible)
        assertTrue(idle.copy(options=Options(transparent=false)).visible)
        assertTrue(idle.copy(pulse=Pulse(Mini.CHARGE,"",54)).visible)
        val playing = idle.copy(queue=ActivityQueue().put(LiveItem("song",Kind.MEDIA,1)))
        assertTrue(playing.visible)
        val prompt = playing.copy(authenticating=true)
        assertFalse(prompt.visible)
        assertTrue(prompt.active)
        assertEquals(playing,prompt.copy(authenticating=false))
    }

    @Test fun dockClampsAndDirectionUsesOnlyTheDominantAxis() {
        assertEquals(listOf(0,0,1,2,3,3),listOf(-.3f,0f,.25f,.5f,.9f,1.3f).map { dockLane(it,4) })
        assertEquals(0,dockLane(Float.NaN,4))
        assertNull(nudgeDirection(5f,8f,12f))
        assertEquals(1 to 0,nudgeDirection(24f,15f,12f))
        assertEquals(-1 to 0,nudgeDirection(-50f,-12f,12f))
        assertEquals(0 to -1,nudgeDirection(12f,-25f,12f))
        assertEquals(0 to 1,nudgeDirection(-12f,48f,12f))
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
        var retries=0
        repeat(2) { tap.retryIfWaiting("home",35L) { retries++ } }
        assertEquals(1,retries)
        val same=OpenFromIsland("player","player",36L)
        assertTrue(same.dispatch({ true },{ error("duplicate") }) { error("already active") })
        assertFalse(same.stillWaiting("player",36L))
    }

    @Test fun focusOnlyReturnToHomeRestoresTheSourceOutsideAndInvalidatesPendingLaunch() {
        val windows=ForegroundWindows()
        windows.record(7,"home")
        windows.select(7,"home")
        val tap=OpenFromIsland("player",windows.foreground,windows.revision)
        tap.dispatch({ true },{ error("duplicate") }) { }
        windows.sync(null)
        windows.select(7,"home")
        assertTrue(tap.stillWaiting(windows.foreground,windows.revision))
        windows.record(11,"player")
        windows.sync(11)
        assertEquals("player",windows.foreground)
        windows.sync(7)
        assertEquals("home",windows.foreground)
        tap.retryIfWaiting(windows.foreground,windows.revision) { error("late launch") }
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

    @Test fun countdownStaysPresentInClockAppAndOnlyLeavesWhenTimerEndsOrIsRemoved() {
        val timer=LiveItem("time",Kind.TIMER,1,face=Face.TIMER,clock=ClockReading(61000L,true))
        val active=ActivityQueue().put(timer)
        val ownApp=setOf(timer.key)
        assertEquals(timer,active.presented(false,ownApp).single())
        assertEquals(60L,active.presented(false,ownApp).single().clock!!.seconds(1000L))
        assertEquals(14L,active.presented(false,ownApp).single().clock!!.seconds(47000L))
        val paused=timer.copy(clock=ClockReading(14000L,true,true))
        assertEquals(14L,active.put(paused).presented(false,ownApp).single().clock!!.seconds(99000L))
        assertEquals(timer,active.presented(false).single())
        assertTrue(active.remove(timer.key).presented(false,ownApp).isEmpty())
    }

    @Test fun nativeClockAndBatteryHaveClearanceThroughoutExpansionAndReversal() {
        val base=PillBoundsCalculator.calculate(m,Calibration())!!
        val compact=Morph.make(base,m,1,false,false,Options()).preservingStatus(m.statusInset)
        assertEquals(m.hole,compact.layout.lens)
        assertTrue(compact.target.bounds.top<m.statusInset)
        for (style in listOf(CardStyle.FULL,CardStyle.TIMER)) {
            val wide=Morph.make(base,m,1,true,false,Options(),style=style).preservingStatus(m.statusInset)
            assertTrue(wide.target.bounds.top>=m.statusInset)
            for (f in 0..100) {
                val t=f/100f
                for (frame in listOf(wide.at(compact.target,t),compact.at(wide.target,t))) {
                    val b=frame.bounds
                    if (b.left<screen.points(86f) || b.right>screen.width-screen.points(86f))
                        assertTrue("$f: $b",b.top>=m.statusInset)
                    assertTrue(b.inside(screen))
                }
            }
        }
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
        assertEquals(5f,torch.sliderLevel(-.2f),0f)
        assertEquals(4f,torch.sliderLevel(.25f),0f)
        assertEquals(1f,torch.sliderLevel(1.2f),0f)
        assertEquals(1f,TorchState().sliderLevel(.25f),0f)
        val item=LiveItem(TorchState.KEY,Kind.PROGRESS,0,face=Face.TORCH,torch=torch)
        val state=IslandState(phase=Phase.RUNNING,torch=torch,queue=ActivityQueue().put(item).expand(item.key))
        val stopped=IslandReducer.apply(state,IslandEvent.Stop())
        assertEquals(TorchState(),stopped.torch)
        assertTrue(stopped.queue.ordered.isEmpty())
    }
}
