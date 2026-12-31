package com.sisland.app.live

import android.app.Application
import android.app.Notification
import android.os.SystemClock
import android.widget.RemoteViews
import com.sisland.app.R
import com.sisland.app.activity.LiveClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], application=Application::class)
class SamsungClockTest {
    @Test fun ongoingTimerWithNoStandardViewsReadsTheOneUiChip() {
        val context=RuntimeEnvironment.getApplication()
        val now=SystemClock.elapsedRealtime()
        val remote=RemoteViews(context.packageName,R.layout.clock_test_chip).apply {
            setChronometer(R.id.chip_clock,now+414000L,null,true)
            setChronometerCountDown(R.id.chip_clock,true)
        }
        val notice=Notification.Builder(context,"notification_channel_timer")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setOngoing(true)
            .setContentTitle("타이머").setWhen(System.currentTimeMillis()-3000).build()
        val allowed=setOf(context.packageName)
        assertNull(LiveHub.samsungClockView(context,notice,now,true,allowed).clock)
        notice.extras.putParcelable("android.ongoingActivityNoti.chronometerRemoteView",remote)
        val timer=LiveHub.samsungClockView(context,notice,now,true,allowed).clock!!
        assertEquals("06:54",LiveClock.format(timer.seconds(now)))
        assertEquals("06:53",LiveClock.format(timer.seconds(now+1000)))
        assertNull(LiveHub.samsungClockView(context,notice,now,true,emptySet()).clock)
    }
}
