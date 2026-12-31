package com.sisland.app.overlay

import android.app.KeyguardManager
import android.content.*
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.*
import androidx.core.content.ContextCompat
import com.sisland.app.geometry.*
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.state.OverlaySession

class DisplayMeasurement(context: Context) {
    private val display = requireNotNull(
        context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    )
    private val window = context.createDisplayContext(display)
        .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
    private val wm = requireNotNull(window.getSystemService(WindowManager::class.java))
    fun dozing() = display.state in setOf(Display.STATE_OFF,Display.STATE_DOZE,Display.STATE_DOZE_SUSPEND)
    fun barsHidden() = !wm.currentWindowMetrics.windowInsets.isVisible(WindowInsets.Type.statusBars())

    // Never infer panel coordinates from the activity's multi-window bounds or the tiny overlay.
    fun read(): Measurement {
        check(display.isValid)
        val metrics = wm.currentWindowMetrics
        val panel = wm.maximumWindowMetrics
        val full = if (metrics.bounds == panel.bounds) metrics else panel
        val screen = Screen(full.bounds.width().coerceAtLeast(0), full.bounds.height().coerceAtLeast(0),
            window.resources.configuration.densityDpi.coerceAtLeast(0), display.rotation, display.displayId)
        val cutout = full.windowInsets.displayCutout ?: display.cutout
        val boxes = cutout?.boundingRects.orEmpty().map { Box(it.left, it.top, it.right, it.bottom) }
        val reported = CutoutGeometry.detect(screen, boxes, cutout?.safeInsetTop ?: 0)
        // Samsung may report a taller safe band than the physical opening. Use the
        // tighter path whenever Android supplies it inside the measured cutout.
        val lens = if (android.os.Build.VERSION.SDK_INT >= 31 && reported != null) {
            cutout?.cutoutPath?.let { path ->
                val bounds = android.graphics.RectF()
                path.computeBounds(bounds,true)
                val r = android.graphics.Rect()
                bounds.roundOut(r)
                Box(r.left,r.top,r.right,r.bottom).takeIf { it.inside(screen) && it.union(reported)==reported }
            }
        } else null
        return Measurement(screen, (lens ?: reported)?.let(CutoutGeometry::camera),
            full.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top)
    }
}

class CutoutTracker(
    private val source: IslandAccessibilityService,
    private val session: OverlaySession,
    private val measure: (CutoutTracker) -> Unit,
    private val checkAccess: () -> Unit
) : DisplayManager.DisplayListener {
    private val measurements = DisplayMeasurement(source)
    private var asleep = false
    private val frames = Choreographer.getInstance()
    private var scheduled = false
    private val frame = Choreographer.FrameCallback {
        scheduled = false
        if (!session.closed) measure(this)
    }
    fun schedule() {
        if (scheduled || session.closed) return
        scheduled = true
        frames.postFrameCallback(frame)
    }
    fun read() = measurements.read()
    fun barsHidden() = measurements.barsHidden()
    fun asleep() = asleep || measurements.dozing() || source.getSystemService(PowerManager::class.java)?.isInteractive != true
    fun locked() = asleep() ||
        source.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false

    fun watch() {
        session.onClose { frames.removeFrameCallback(frame) }
        val displays = requireNotNull(source.getSystemService(DisplayManager::class.java))
        displays.registerDisplayListener(this, Handler(Looper.getMainLooper()))
        session.onClose { displays.unregisterDisplayListener(this) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (session.closed) return
                checkAccess()
                if (session.closed) return
                // Choreographer can stop on screen-off. Remove synchronously before sleeping.
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    asleep = true
                    source.host.remove()
                    measure(this@CutoutTracker)
                } else {
                    if (intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_USER_PRESENT) {
                        asleep = false
                        measure(this@CutoutTracker)
                    }
                    schedule()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }
        ContextCompat.registerReceiver(source, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        session.onClose { source.unregisterReceiver(receiver) }
    }
    override fun onDisplayChanged(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY) schedule() }
    override fun onDisplayAdded(displayId: Int) = schedule()
    override fun onDisplayRemoved(displayId: Int) = schedule()
}
