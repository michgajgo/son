package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import org.junit.Assert.*
import org.junit.Test

class LiveActivityTest {
    @Test fun timerChronometerUsesMonotonicDeadlineAndStopsTicking() {
        val c = LiveClock.reading(true,false,1000000,2000,1222000,null,1000000)!!
        assertEquals("03:42",LiveClock.format(c.seconds(2000)))
        assertEquals(222L,c.seconds(2999)); assertEquals(1L,c.nextDelay(2999))
        assertEquals(221L,c.seconds(3000)); assertEquals(0L,c.seconds(224000))
        assertEquals(0L,c.nextDelay(224001))
    }
    @Test fun stopwatchAndCallTimeDoNotResetOnFreshDelivery() {
        val c = LiveClock.reading(false,false,500000,9000,420000,null,500000)!!
        assertEquals("01:20",LiveClock.format(c.seconds(9000)))
        assertEquals("1:01:20", LiveClock.format(c.seconds(3609000)))
        assertEquals(700L,c.nextDelay(9300))
        assertNull(LiveClock.reading(false,false,500000,9000,550000,null,500000))
    }
    @Test fun clockTextSupportsKoreanAndEnglishDurations() {
        assertEquals(222,LiveClock.parseSeconds("남은 시간 03:42"))
        assertEquals(3723,LiveClock.parseSeconds("1시간 2분 3초"))
        assertEquals(3723,LiveClock.parseSeconds("01:02:03.22"))
        assertEquals(21,LiveClock.parseSeconds("21초"))
        assertEquals(120,LiveClock.parseSeconds("남은 시간 2분"))
        assertEquals(3720,LiveClock.parseSeconds("1시간 2분"))
        assertEquals(63,LiveClock.parseSeconds("남은 시간 \u200e01：03"))
        assertEquals(63,LiveClock.parseSeconds("남은 시간 ０１ ： ０３"))
        assertEquals(125,LiveClock.parseSeconds("2 min 5 sec remaining"))
        assertNull(LiveClock.parseSeconds("12:83")); assertNull(LiveClock.parseSeconds("타이머"))
    }
    @Test fun oneUiUsesDisplayTimeAndCustomClocksBeforeUnmarkedTimestamps() {
        val wall=1_000_000L
        val tick=15_000L
        fun read(explicit: Boolean=false, paused: Boolean=false, seconds: Int?=null,
                 previous: ClockReading?=null, stamp: Long=wall+300_000, custom: ClockReading?=null) =
            LiveClock.fromNotification(true,paused,wall,tick,wall,stamp,explicit,seconds,previous) { custom }

        val samsungView=ClockReading(tick+222_000,true)
        assertEquals(300L,read(explicit=true,seconds=222,custom=samsungView)!!.seconds(tick))
        assertEquals(222L,read(seconds=222)!!.seconds(tick))
        assertEquals(samsungView,read(custom=samsungView))
        assertEquals(221L,read(custom=samsungView)!!.seconds(tick+1100))
        val paused=read(paused=true,previous=samsungView)!!
        assertEquals(222L,paused.seconds(tick+999_999))
        assertEquals(221L,read(previous=paused,stamp=0)!!.seconds(tick+1000))
        assertNull(read(stamp=wall))
        val long=LiveItem("clock",Kind.TIMER,0,face=Face.TIMER,clock=ClockReading(tick+3_783_000,true))
        assertEquals("1:03:03",long.compactValue(tick))
        assertEquals("00:00",long.compactValue(tick+9_000_000))
        assertNull(long.copy(clock=null).compactValue(tick))
    }
    @Test fun oneUiChipDeadlineTicksEvenWithoutNotificationCountdownFlags() {
        val now=1_800_000L
        val wall=1_800_000_000_000L
        val expected=ClockReading(now+414_000L,true)
        for (base in listOf(expected.anchorMs,wall+414_000L)) {
            val chip=LiveClock.fromView(base,now,wall,countsDown=false,timer=true)
            assertEquals(expected,chip)
            val reading=LiveClock.fromNotification(true,false,wall,now,wall,wall-3000,false,null,null) { chip }!!
            assertEquals("06:54",LiveClock.format(reading.seconds(now)))
            assertEquals("06:53",LiveClock.format(reading.seconds(now+1000)))
            val frozen=LiveClock.preserve(reading,true,true,now+2000)!!
            assertEquals(412L,frozen.seconds(now+88000))
            assertEquals(411L,LiveClock.preserve(frozen,true,false,now+90000)!!.seconds(now+91000))
        }
        assertNull(LiveClock.fromView(0,now,wall,true,true))
        assertNull(LiveClock.fromView(now+800000000,now,wall,false,true))
        assertNull(LiveClock.fromView(now+1000,now,wall,false,false))
        assertEquals(ClockReading(now-5000,false),LiveClock.fromView(now-5000,now,wall,false,false))
    }

    @Test fun pausedTimerIsStationaryAndTextFallbackAccountsForDeliveryAge() {
        val paused = LiveClock.reading(true,true,10000,2000,null,30,5000)!!
        assertEquals(30L,paused.seconds(900000)); assertEquals(0L,paused.nextDelay(2000))
        val playing = LiveClock.reading(true,false,10000,2000,null,30,5000)!!
        assertEquals(25L,playing.seconds(2000))
        val liveViewText = LiveClock.reading(true,false,10000,2000,null,30,10000)!!
        assertEquals(30L,liveViewText.seconds(2000))
    }
    @Test fun timerWithoutRepeatedTextKeepsItsTimeAcrossPauseAndResume() {
        val running = ClockReading(30000L, countdown = true)
        val paused = LiveClock.preserve(running, countdown = true, paused = true, now = 9250L)!!
        assertEquals(20750L, paused.anchorMs)
        assertEquals(21L, paused.seconds(60000L))
        val resumed = LiveClock.preserve(paused, countdown = true, paused = false, now = 60000L)!!
        assertEquals(80750L, resumed.anchorMs)
        assertEquals(20L, resumed.seconds(60750L))
        assertNull(LiveClock.preserve(null, countdown = true, paused = false, now = 60000L))
    }
    @Test fun samsungCountdownDoesNotAddASecondOrReloadTheOriginalDurationOnPause() {
        val wall=1_800_000_000_000L
        val now=2000L
        val running=LiveClock.nativeTimer(false,wall,now,wall,wall+60000,true,60,null,null)!!
        assertEquals(60L,running.seconds(now))
        assertEquals(59L,running.seconds(now+500))
        assertEquals(2L,running.nextDelay(now))
        val paused=LiveClock.nativeTimer(true,wall+12500,now+12500,wall+12500,0,false,60,running,null)!!
        assertEquals(47L,paused.seconds(now+50000))
        val repeated=LiveClock.nativeTimer(true,wall+50000,now+50000,wall+50000,0,false,60,paused,null)
        assertEquals(paused,repeated)
        val resumed=LiveClock.nativeTimer(false,wall+51000,now+51000,wall+51000,0,false,60,paused,null)!!
        assertEquals(47L,resumed.seconds(now+51000))
        assertEquals(46L,resumed.seconds(now+52000))
    }
    @Test fun onlyExplicitCallCommandsAreAllowed() {
        assertEquals(Control.ANSWER,CallActions.identify("전화 받기"))
        assertEquals(Control.DECLINE,CallActions.identify("DECLINE"))
        assertNull(CallActions.identify("메시지로 거절"))
        assertFalse(CallActions.allowed(true,Control.END)); assertFalse(CallActions.allowed(false,Control.ANSWER))
        assertTrue(CallActions.allowed(false,Control.END))
    }
    @Test fun richPairAndTripleKeepLiveTimer() {
        val time = ClockReading(222000,true)
        val media = LiveItem("music",Kind.MEDIA,0,face = Face.MUSIC,track = Track("example",true,null))
        val dual = ActivityQueue().put(media).put(LiveItem("timer",Kind.TIMER,1,clock = time))
        assertEquals(Mode.DualRich,dual.mode)
        assertEquals("03:42",LiveClock.format(dual.visible.first().clock!!.seconds(0)))
        assertEquals(media,dual.visible[1]); assertFalse(dual.toString().contains("example"))
        val triple = dual.put(LiveItem("call",Kind.CALL,2,face = Face.INCOMING))
        assertEquals(listOf("call","timer","music"),triple.visible.map { it.key })
        assertEquals(dual,triple.remove("call"))
    }
    @Test fun springOvershootRemainsBoundedAndKeepsCameraGap() {
        for (left in listOf(0,510,1020)) {
            val m = Measurement(Screen(1080,2340,420,0,0),Box(left,0,left+60,60))
            val idle = PillBoundsCalculator.calculate(m,Calibration())!!
            val l = LiveLayout.make(idle,m,3,true)
            assertTrue(l.gapStart <= left && l.gapEnd >= left+60)
            for (fraction in listOf(.0f,.3f,.8f,1f,1.05f)) {
                val b = l.between(idle,fraction).box
                assertTrue(b.left >= 0 && b.right <= 1080 && b.top >= 0 && b.height in 1..200)
                assertTrue(b.left <= left && b.right >= left+60)
            }
            assertEquals(idle,LiveLayout.make(idle,m,0,false).target)
        }
    }
}
