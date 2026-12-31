package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CalibrationMotionTest {
    @Test fun aRestoredSpotifyPauseAndStartingBufferAreNotFreshPlayback() {
        val presence=MediaPresence()
        presence.update(MediaPlayback.PAUSED)
        assertFalse(presence.playing || presence.retainedPause)
        presence.update(MediaPlayback.LOADING)
        assertFalse(presence.playing || presence.retainedPause)

        presence.update(MediaPlayback.PLAYING)
        assertTrue(presence.playing)
        presence.update(MediaPlayback.LOADING)
        assertTrue(presence.playing)
        presence.update(MediaPlayback.PAUSED)
        assertFalse(presence.playing)
        assertTrue(presence.retainedPause)

        presence.update(MediaPlayback.INACTIVE)
        presence.update(MediaPlayback.PAUSED)
        assertFalse(presence.retainedPause)
    }

    @Test fun opticalPositionStaysNearTheMeasuredPunchHoleAndRespectsTheRadiusSlider() {
        val screen=Screen(1080,2340,420,0,0)
        val camera=Box(510,32,568,86)
        val measurement=Measurement(screen,camera,103)
        val base=PillBoundsCalculator.calculate(measurement,Calibration())!!
        assertEquals(camera.centerX,base.box.centerX,.5f)
        assertTrue(abs(camera.centerY-base.box.centerY)<=screen.points(5f)+.5f)
        assertEquals(base.box,base.box.union(camera))
        var previous=-1f
        for (percent in 0..100) {
            val pill=PillBoundsCalculator.calculate(measurement,Calibration(round=percent))!!
            assertEquals(base.box,pill.box)
            assertTrue(pill.radius>previous)
            previous=pill.radius
            if (percent==0) assertEquals(0f,pill.radius,0f)
            if (percent==100) assertEquals(pill.box.height/2f,pill.radius,0f)
        }
        val manual=PillBoundsCalculator.calculate(measurement,Calibration(idleTopPx=220))!!
        assertEquals(220,manual.box.top)
    }

    @Test fun theScreenshotMarginIsScaledButManualYAndShallowCutoutsWin() {
        val screen=Screen(1440,3120,600,0,0)
        val lens=Box(687,62,753,142)
        val m=Measurement(screen,lens)
        val idle=PillBoundsCalculator.calculate(m,Calibration())!!
        assertEquals(37,idle.box.top)
        assertEquals(idle.box,idle.box.union(lens))
        val active=LiveLayout.make(idle,m,1,true).target
        assertEquals(idle.box.top,active.box.top)
        val manual=Calibration(idleTopPx=12,activeTopPx=80,expandedTopPx=92)
        val tuned=PillBoundsCalculator.calculate(m,manual)!!
        assertEquals(12,tuned.box.top)
        assertEquals(80,Morph.make(tuned,m,1,false,false,Options(),manual).target.main.box.top)
        assertEquals(92,Morph.make(tuned,m,1,true,false,Options(),manual).target.main.box.top)
        val shallow=m.copy(hole=Box(687,0,753,70))
        assertEquals(0,PillBoundsCalculator.calculate(shallow,Calibration())!!.box.top)
    }

    @Test fun flashlightOpensTallAndReturnsToTheSameMeasuredCamera() {
        val m=Measurement(Screen(1080,2340,420,0,0),Box(513,35,567,86))
        val mBox=m.hole!!
        val c=Calibration()
        val idle=PillBoundsCalculator.calculate(m,c)!!
        val torch=LiveItem(TorchState.KEY,Kind.PROGRESS,10,face=Face.TORCH,torch=TorchState(true,true,2,5))
        assertEquals(CardStyle.TORCH,torch.cardStyle())
        val expanded=Morph.make(idle,m,1,true,false,Options(),c,torch.cardStyle())
        val collapsed=Morph.make(idle,m,1,false,false,Options(),c,torchOnly=true)
        val card=expanded.target.main.box
        assertTrue(card.height>card.width)
        assertEquals(mBox.centerX,card.centerX,.5f)
        assertEquals(mBox.centerX,collapsed.target.main.box.centerX,.5f)
        for (fraction in listOf(0f,.15f,.45f,.9f,1.014f,1f)) {
            for (frame in listOf(expanded.at(collapsed.target,fraction),collapsed.at(expanded.target,fraction))) {
                assertTrue(frame.bounds.inside(m.screen))
                assertEquals(frame.main.box,frame.main.box.union(mBox))
            }
        }
    }

    @Test fun dragPositionTracksBetweenTabsAndSnapsToTheNearestOnRelease() {
        fun pos(x: Float,width: Float=300f) = PreviewDrag.position(x,width,Preview.ACTIVE)
        assertEquals(0f,pos(-30f),0f)
        assertEquals(0f,pos(50f),0f)
        assertEquals(.25f,pos(75f),.001f)
        assertEquals(Preview.IDLE,PreviewDrag.mode(pos(99f)))
        assertEquals(Preview.ACTIVE,PreviewDrag.mode(pos(100f)))
        assertEquals(Preview.ACTIVE,PreviewDrag.mode(pos(199f)))
        assertEquals(Preview.EXPANDED,PreviewDrag.mode(pos(200f)))
        assertEquals(2f,pos(370f),0f)
        assertEquals(1f,pos(Float.NaN),0f)
        assertEquals(1f,pos(55f,0f),0f)
        for (width in listOf(280f,420f,1100f)) {
            assertTrue(abs(pos(width*.5f,width)-1f)<.01f)
        }
    }
}
