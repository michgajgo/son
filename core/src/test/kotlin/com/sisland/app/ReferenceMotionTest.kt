package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ReferenceMotionTest {
    private val s = Screen(1179,2556,480,0,0)
    private val m = Measurement(s,Box(555,53,624,121),140)
    private val base = PillBoundsCalculator.calculate(m,Calibration())!!
    private fun shape(count: Int, style: CardStyle? = null, event: Mini? = null) =
        Morph.make(base,m,count,style!=null,event!=null,Options(),Calibration(),style ?: CardStyle.FULL,event)

    @Test fun openingHasASmallOvershootAndClosingSettlesMoreFirmly() {
        // Unit mass spring from rest, sampled at 30 fps with system animation scale 1.
        fun sample(frame: Int): Double {
            val z = IslandMotion.OPEN.damping.toDouble()
            val w = kotlin.math.sqrt(IslandMotion.OPEN.stiffness.toDouble())
            val a = kotlin.math.sqrt(1-z*z)
            val t = frame/30.0
            return 1-kotlin.math.exp(-w*z*t)*(kotlin.math.cos(w*a*t)+z/a*kotlin.math.sin(w*a*t))
        }
        assertTrue(sample(3) in 0.69..0.73)
        assertTrue(sample(6) in 0.99..1.02)
        assertTrue(sample(9) in 1.00..1.03)
        assertTrue((0..30).maxOf { sample(it) } in 1.01..1.02)
        assertTrue(IslandMotion.CLOSE.damping>IslandMotion.OPEN.damping)
        assertTrue(IslandMotion.CLOSE.stiffness>IslandMotion.OPEN.stiffness)
    }

    @Test fun contentAndDetachmentFollowTheOutline() {
        assertEquals(1f,IslandMotion.exitAlpha(0f),0f)
        assertEquals(0f,IslandMotion.exitAlpha(.70f),0f)
        assertEquals(0f,IslandMotion.enterAlpha(.20f),0f)
        assertTrue(IslandMotion.exitAlpha(.43f)>0f && IslandMotion.enterAlpha(.43f)>0f)
        assertEquals(1f,IslandMotion.enterAlpha(1f),0f)
        val single = shape(1).target
        val split = shape(2)
        assertNull(split.at(single,.3f).bubble)
        val emerging = split.at(single,.7f).bubble!!
        assertTrue(emerging.width in 1 until split.target.bubble!!.width)
        assertEquals(split.target,split.at(single,1f))
        assertEquals(emerging,shape(1).at(split.at(single,.7f),0f).bubble)
    }

    @Test fun collapseToTheLensCanBeReversedFromTheInFlightGeometry() {
        val opened=shape(1,CardStyle.FULL)
        val closing=opened.lensOnly()
        assertEquals(m.hole,closing.target.main.box)
        val inFlight=closing.at(opened.target,.48f)
        assertEquals(inFlight,opened.at(inFlight,0f))
        assertEquals(inFlight.main.box,inFlight.main.box.union(m.hole!!))
        assertEquals(opened.target,opened.at(inFlight,1f))
        val active=shape(1)
        val shrink=active.lensOnly()
        for (f in listOf(.75f,.85f,.92f,.97f,.99f,1f)) {
            val step=shrink.at(active.target,f)
            val b=step.main.box
            assertEquals(b,b.union(m.hole!!))
            assertTrue("expected rounded shrink at $f, got radius ${step.main.radius} for $b",
                step.main.radius >= minOf(b.width,b.height)/2f - 2f)
        }
    }

    @Test fun cameraEmergesRoundAndClosesWithoutFlashingSquareCorners() {
        assertEquals(Box(690,48,750,108),CutoutGeometry.camera(Box(690,0,750,108)))
        val active=shape(1)
        val idle=active.lensOnly()
        for (closing in listOf(false,true)) {
            val from=if (closing) active else idle
            val to=if (closing) idle else active
            for (step in 0..100) {
                val f=step/100f
                val v=IslandMotion.vertical(f,closing,!closing,false)
                val pill=to.at(from.target,f,v).main
                assertEquals(pill.box,pill.box.union(m.hole!!))
                assertTrue("$closing step $step $pill",pill.radius >= minOf(pill.box.width,pill.box.height)*.5f - 4f)
            }
        }
    }

    @Test fun s26SizedDisplayContractsToTheMeasuredOpeningEvenWithSquareManualCalibration() {
        val screen=Screen(1080,2340,480,0,0)
        val safe=Box(510,0,570,101)
        val measured=Box(510,38,570,98) // Reference-sized fixture; the app reads the device at runtime.
        assertEquals(measured,CutoutGeometry.camera(safe,measured))
        assertEquals(Box(510,41,570,101),CutoutGeometry.camera(safe,safe))
        val measurement=Measurement(screen,measured,105)
        val manual=Calibration(x=53,activeTopPx=140,round=0)
        val base=PillBoundsCalculator.calculate(measurement,manual)!!
        val active=Morph.make(base,measurement,2,false,false,Options(),manual)
        val close=active.lensOnly()
        var width=active.target.main.box.width
        for (index in 0..100) {
            val f=index/100f
            val frame=close.at(active.target,f,IslandMotion.vertical(f,true,false,false))
            assertTrue(frame.main.box.width<=width)
            width=frame.main.box.width
            if (f>=.72f) assertEquals(minOf(frame.main.box.width,frame.main.box.height)/2f,frame.main.radius,0f)
            assertEquals(frame,active.at(frame,0f))
        }
        assertEquals(Frame(Pill(measured,30f)),close.at(active.target,1f))
    }

    @Test fun proSizeStylesChangeTheWidthAndTheRetractionOffsetOnlyMovesTheEndpoint() {
        val c=Calibration(lensX=12,lensY=-8)
        fun style(p: Preset, calibration: Calibration): Morph {
            val base=PillBoundsCalculator.calculate(m,calibration,p.scale,p.widthScale)!!
            return Morph.make(base,m,1,false,false,Options(preset=p),calibration)
        }
        val pro17=style(Preset.PRO17,c)
        val pro18=style(Preset.PRO18,c)
        assertTrue(pro17.target.main.box.width>pro18.target.main.box.width)
        assertEquals(pro17.target.main.box.height,pro18.target.main.box.height)
        assertEquals(style(Preset.PRO17,Calibration()).target,pro17.target)
        assertEquals(m.hole,pro17.layout.lens)
        val endpoint=pro17.lensOnly()
        assertEquals(Box(567,45,636,113),endpoint.target.main.box)
        assertEquals(endpoint.target,pro17.at(endpoint.target,0f))
        assertEquals(pro17.target,pro17.at(endpoint.target,1f))
        assertEquals(c,Calibration.decode(c.encode()))
        assertEquals(0,Calibration.decode("0,0,100,100,100")!!.lensX)
        assertTrue(IslandMotion.vertical(.5f,true,false,false,MotionFlow.SPRING.heightLag) <
            IslandMotion.vertical(.5f,true,false,false,MotionFlow.EVEN.heightLag))
    }

    @Test fun capsuleUsesDensityAndWingsReserveRoomForTheLens() {
        assertEquals(378,base.box.width)
        assertEquals(108,base.box.height)
        assertEquals(54f,base.radius,.001f)
        val single = shape(1).layout
        assertEquals(108,single.target.box.height)
        assertEquals(528,single.target.box.width)
        assertEquals(162,single.gapStart-single.target.box.left)
        assertEquals(162,single.target.box.right-single.gapEnd)
        for (dpi in listOf(320,420,560,640)) {
            val other = m.copy(screen=s.copy(density=dpi))
            val capsule = PillBoundsCalculator.calculate(other,Calibration())!!
            assertEquals(other.screen.px(126), capsule.box.width)
            assertEquals(other.screen.px(36), capsule.box.height)
            assertEquals(capsule.box.height/2f, capsule.radius, 0f)
        }
    }

    @Test fun onlyShortCardsUseCapsuleHeightAndWideChargeIsTransient() {
        for (style in listOf(CardStyle.CALL,CardStyle.TIMER,CardStyle.RECORDER)) {
            val short = shape(1,style).target.main
            assertEquals(252,short.box.height)
            assertEquals(126f,short.radius,0f)
        }
        assertEquals(Box(30,30,1149,510),shape(1,CardStyle.FULL).target.bounds)
        assertEquals(1074,shape(0,event=Mini.CHARGE).target.bounds.width)
        assertEquals(3000L,Mini.CHARGE.durationMs)
        assertTrue(Mini.UNLOCK.durationMs < Mini.SILENT.durationMs)
    }

    @Test fun detachedActivitiesLeaveSpaceForStatusAndHitTargets() {
        val triple = shape(3).target
        assertNotNull(triple.bubble)
        assertNotNull(triple.opposite)
        assertTrue(triple.bounds.left >= s.points(58f))
        assertTrue(triple.bounds.right <= s.points(317f))
        assertEquals(108,triple.bubble!!.width)
        assertEquals(108,triple.opposite!!.height)
        assertTrue(m.statusHeight >= base.box.bottom)
    }

    @Test fun expansionKeepsTheCalibratedTopThroughOvershootAndInterruption() {
        for (y in listOf(-1, 0, 28, 450)) for (height in listOf(40,100,260)) {
            val c = Calibration(activeTopPx = y, activeHeight = height)
            fun state(open: Boolean, style: CardStyle) = Morph.make(base,m,1,open,false,Options(),c,style)
            for (style in CardStyle.entries) {
                val closed = state(false, style)
                val open = state(true, style)
                val anchor = closed.target.main.box.top
                for (fraction in listOf(0f,.2f,.65f,1.03f,1f)) {
                    val frame = open.at(closed.target, fraction)
                    assertEquals(anchor, frame.main.box.top)
                    assertEquals(anchor, closed.at(frame, fraction).main.box.top)
                }
            }
        }
    }

    @Test fun interruptionsKeepCameraAtCenterAndFrameInFixedWindow() {
        var from = Frame(base)
        val random = Random(948)
        val states = listOf(shape(0),shape(1),shape(2),shape(3),shape(1,CardStyle.FULL),
            shape(1,CardStyle.CALL),shape(0,event=Mini.CHARGE))
        val viewport = m.viewport()
        assertEquals(0,viewport.left)
        assertEquals(0,viewport.top)
        repeat(500) {
            val next = states.random(random)
            for (fraction in listOf(0f,.1f,.4f,.65f,.85f,1.04f,1f)) {
                val frame = next.at(from,fraction)
                assertEquals(s.width/2f,frame.main.box.centerX,1f)
                assertEquals(viewport,viewport.union(frame.bounds))
            }
            from = next.at(from,random.nextFloat())
        }
    }

    @Test fun musicKeepsCenterWhenTimerDetachesAndFourthIsPromoted() {
        val music = LiveItem("m",Kind.MEDIA,5,face=Face.MUSIC,track=Track("track",true,null))
        val timer = LiveItem("t",Kind.TIMER,2,face=Face.TIMER)
        val q = ActivityQueue().put(timer).put(music)
        assertEquals(listOf(music,timer),q.presented(false))
        val full = q.put(LiveItem("1",Kind.PROGRESS,6)).put(LiveItem("2",Kind.PROGRESS,7))
        assertEquals(listOf("m","t","1"),full.presented(false).map { it.key })
        assertEquals("m",full.expand("m").expanded)
        assertEquals(listOf("t","1","2"),full.hide("m").presented(false).map { it.key })
        assertEquals("call",full.put(LiveItem("call",Kind.CALL,8)).presented(false).first().key)
    }

    @Test fun keyguardBlocksMetadataActionsAndPrivateEvents() {
        val song = LiveItem("m",Kind.MEDIA,5,face=Face.MUSIC,track=Track("private",true,object:Artwork{}),
            controls=setOf(Control.OPEN,Control.PAUSE))
        val queue = ActivityQueue().put(song).put(LiveItem("map",Kind.PROGRESS,4,distance="300m"))
        val locked = queue.presented(true)
        assertEquals("",locked.first().track!!.title)
        assertNull(locked.first().track!!.art)
        assertTrue(locked.first().controls.isEmpty())
        assertNull(locked.last().distance)
        assertEquals("private",queue.presented(false).first().track!!.title)
        assertTrue(Mini.CHARGE.lockSafe)
        assertFalse(Mini.NOTICE.lockSafe)
        val state = IslandState(phase=Phase.RUNNING,measurement=m,keyguard=true,queue=queue)
        assertTrue(state.visible)
        assertFalse(state.options.useStatusStrip(true))
        assertFalse(state.copy(options=Options(showLocked=false)).visible)
        assertFalse(state.copy(reason=Reason.LOCKED).visible)
    }

    @Test fun statusBackgroundIsTransparentByDefaultAndIndependentOnKeyguard() {
        val defaults = Options()
        assertFalse(defaults.useStatusStrip(false))
        assertFalse(defaults.useStatusStrip(true))
        val home = defaults.copy(cleanStatus=true)
        assertTrue(home.useStatusStrip(false))
        assertFalse(home.useStatusStrip(true))
        val lock = defaults.copy(cleanLockStatus=true)
        assertFalse(lock.useStatusStrip(false))
        assertTrue(lock.useStatusStrip(true))
        assertFalse(lock.copy(showLocked=false).useStatusStrip(true))
    }

    @Test fun chargingWhenPanelWakesIsConsumedOnceAndCancelledOnUnplug() {
        val charge = WakeCharge()
        charge.remember(32,11)
        assertEquals(32,charge.take(2500)?.level)
        assertNull(charge.take(2501))
        charge.remember(52,3000)
        charge.remember(null,3010)
        assertNull(charge.take(3100))
        charge.remember(54,3200)
        assertNull(charge.take(18201))
    }

    @Test fun recorderCountdownRequiresAnExplicitStartAndStopsAtZero() {
        assertEquals(3,LiveClock.recordingCountdown("3초 후 화면 녹화 시작"))
        assertEquals(2,LiveClock.recordingCountdown("Screen recording starts in 2 seconds"))
        assertNull(LiveClock.recordingCountdown("화면 녹화 00:03"))
        assertNull(LiveClock.recordingCountdown("13초 후 시작"))
        val recorder = LiveItem("r",Kind.PROGRESS,0,face=Face.SCREEN,clock=ClockReading(3000,true))
        assertEquals("3",recorder.compactValue(0))
        assertEquals("1",recorder.compactValue(2500))
        assertNull(recorder.compactValue(3000))
        assertEquals("00:03",recorder.copy(clock=ClockReading(0,false)).compactValue(3000))
        val tile = shape(0,event=Mini.UNLOCK_CHECK).target.main.box
        assertEquals(tile.width,tile.height)
        assertFalse(Mini.UNLOCK_CHECK.lockSafe)
    }

    @Test fun ongoingServicesAndTransportNeverSpawnPhantomProgress() {
        fun accepts(pkg: String, status: Int = -1, transport: Boolean = false) =
            ActivityPolicy.progressCandidate(pkg,true,false,false,status<0,status,100,transport)
        assertFalse(accepts("com.samsung.android.smartsuggestions",25))
        assertFalse(accepts("com.android.systemui",10))
        assertFalse(accepts("background.service"))
        assertFalse(accepts("player",30,true))
        assertFalse(accepts("background.service",0))
        assertTrue(accepts("com.android.providers.downloads"))
        assertTrue(accepts("com.nhn.android.nmap"))
        assertTrue(accepts("transfer",30))
    }
}
