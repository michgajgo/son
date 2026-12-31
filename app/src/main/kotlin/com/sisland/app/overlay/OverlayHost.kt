package com.sisland.app.overlay

import android.app.ActivityOptions
import android.graphics.PixelFormat
import android.graphics.Region
import android.os.Build
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Params
import androidx.compose.runtime.*
import com.sisland.app.state.*
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.lifecycle.*
import androidx.savedstate.*
import com.sisland.app.DeviceGate
import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.service.IslandAccessibilityService

private class WindowOwner : LifecycleOwner, SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    init {
        controller.performAttach(); controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }
    fun destroy() { lifecycle.currentState = Lifecycle.State.DESTROYED }
}

enum class PulseAction { DOWN, UP, OPEN, EXPAND, DISMISS }
class Interactions(val perform: (String,Control,Long) -> Boolean, val expand: (String?) -> Unit,
                   val hide: (String) -> Unit, val event: (Pulse,PulseAction) -> Unit = { _,_ -> })

class OverlayHost(private val service: IslandAccessibilityService) {
    private val manager by lazy { requireNotNull(service.getSystemService(WindowManager::class.java)) }
    private var view: ComposeView? = null
    private var owner: WindowOwner? = null
    private var params: Params? = null
    private var scene by mutableStateOf<Scene?>(null)
    private var drawn by mutableStateOf<Frame?>(null)
    private var viewport by mutableStateOf<Box?>(null)
    private var verification: Runnable? = null
    private var finishIdle: (() -> Unit)? = null
    private var resizing = false
    val attached get() = view?.isAttachedToWindow == true

    @Suppress("DEPRECATION")
    fun launchOptions(pending: Boolean): ActivityOptions {
        // Let Android transition the activity. The renderer independently morphs the pill.
        val options = ActivityOptions.makeBasic()
        if (pending && Build.VERSION.SDK_INT>=34) options.setPendingIntentBackgroundActivityStartMode(
            if (Build.VERSION.SDK_INT>=36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
            else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        return options
    }

    fun show(base: Pill, measurement: Measurement, state: IslandState, insetsChanged: () -> Unit,
             misplaced: () -> Unit, actions: Interactions, inApp: Set<String>, noticeApps: List<String>,
             idleSettled: (() -> Unit)? = null) {
        if (!DeviceGate.supported()) return remove()
        val next = buildScene(base, measurement, state, inApp = inApp, noticeApps = noticeApps,
            cameraAllowed = service.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED)
        val before = scene
        if (before != null && (before.morph.layout.screen != measurement.screen ||
                view?.let { !it.isAttachedToWindow && it.parent == null } == true)) remove()
        if (idleSettled!=null && !next.showPill && drawn==next.morph.target && !resizing) {
            idleSettled()
            return
        }
        finishIdle = idleSettled
        if (scene == next && attached) return
        scene = next
        val old = view
        if (old != null) {
            if (old.isAttachedToWindow && (before?.touch != next.touch || before?.secure != next.secure ||
                    before?.card != next.card || before?.expanded?.key != next.expanded?.key)) {
                update(old,viewport ?: next.morph.target.bounds,drawn ?: next.morph.target)
                if (next.touch && before?.touch!=true) old.postOnAnimation {
                    if (view===old && scene?.touch==true && !resizing) {
                        runCatching { update(old,viewport ?: next.surfaceBounds,drawn ?: next.morph.target) }
                            .onFailure { misplaced() }
                    }
                }
            }
            return
        }
        val life = WindowOwner()
        owner = life
        val root = ComposeView(service)
        view = root
        root.setViewTreeLifecycleOwner(life)
        root.setViewTreeSavedStateRegistryOwner(life)
        val first = next.morph.target
        drawn = first
        val initial = if (Build.VERSION.SDK_INT >= 33) next.surfaceBounds else first.bounds
        viewport = initial
        val lp = Params(initial.width,initial.height,Params.TYPE_ACCESSIBILITY_OVERLAY,
            flags(next) or Params.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initial.left
            y = initial.top
            layoutInDisplayCutoutMode = Params.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            windowAnimations = 0
            title = service.getString(com.sisland.app.R.string.app_name)
        }
        params = lp
        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && scene?.card == true && scene?.touch == true) {
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.expand(null)
            }
            false
        }
        root.setContent {
            val current = scene ?: return@setContent
            val window = viewport ?: return@setContent
            if (Build.VERSION.SDK_INT >= 33 && current.barHeight > 0) {
                StatusBarOverlay(service,current.morph.layout.screen,current.barHeight,current.statusInset,
                    current.morph.layout.lens,current.options,current.noticeApps,
                    maskLeft=current.options.maskNowBar(current.locked),
                    leftOnly=!current.options.useStatusStrip(current.locked) || !current.options.nativeIconsHidden) {
                    drawn ?: first
                }
            }
            IslandRenderer(current, window, actions, onError = { misplaced() }, onBusy = { busy ->
                if (view === root) {
                    resizing = busy
                    if (busy) verification?.let { root.removeCallbacks(it) }
                }
            }) { frame, settled ->
                if (view === root && scene?.morph == current.morph) {
                    update(root, if (settled) current.surfaceBounds else current.surfaceBounds.union(window), frame)
                    if (settled) {
                        val done = finishIdle?.takeIf { scene?.showPill==false }
                        if (done!=null) { finishIdle=null; done() } else verify(root,frame,misplaced)
                    }
                }
            }
        }
        var lastCutout: List<android.graphics.Rect>? = null
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val now = insets.displayCutout?.boundingRects.orEmpty()
            if (!resizing && lastCutout != now) { lastCutout = now; insetsChanged() }
            insets
        }
        if (!root.isAttachedToWindow && root.parent == null) {
            try { manager.addView(root,lp) }
            catch (_: WindowManager.BadTokenException) { remove(); misplaced() }
            catch (_: IllegalArgumentException) { remove(); misplaced() }
        }
    }

    private fun flags(s: Scene) = Params.FLAG_NOT_FOCUSABLE or Params.FLAG_NOT_TOUCH_MODAL or
        Params.FLAG_LAYOUT_IN_SCREEN or Params.FLAG_LAYOUT_NO_LIMITS or
        (if (s.secure) Params.FLAG_SECURE else 0) or
        (if (s.touch) 0 else Params.FLAG_NOT_TOUCHABLE) or
        (if (s.touch && s.card) Params.FLAG_WATCH_OUTSIDE_TOUCH else 0)

    private val path = android.graphics.Path()
    private val clip = Region()
    private val region = Region()

    private fun update(root: ComposeView, b: Box, frame: Frame) {
        if (root !== view || !root.isAttachedToWindow) return
        val lp = params ?: return
        val active = scene ?: return
        // S24 and newer ship on API 34+. Earlier debug devices use the tight bounding window.
        val area = if (Build.VERSION.SDK_INT >= 33) b else frame.bounds
        var nextFlags = flags(active)
        if (Build.VERSION.SDK_INT >= 33 && active.touch) {
            val surface = root.rootSurfaceControl
            if (surface == null) nextFlags = nextFlags or Params.FLAG_NOT_TOUCHABLE
            else {
                clip.set(0,0,area.width,area.height)
                path.outline(frame,area)
                region.setPath(path,clip)
                surface.setTouchableRegion(region)
            }
        }
        if (viewport != area || nextFlags != lp.flags) {
            lp.x = area.left
            lp.y = area.top
            lp.width = area.width
            lp.height = area.height
            lp.flags = nextFlags
            try { manager.updateViewLayout(root,lp) }
            catch (e: WindowManager.BadTokenException) { throw IllegalStateException("Window token expired",e) }
            catch (e: IllegalArgumentException) { throw IllegalStateException("Window detached",e) }
            viewport = area
        }
        drawn = frame
    }

    private fun verify(root: ComposeView, target: Frame, misplaced: () -> Unit) {
        verification?.let { root.removeCallbacks(it) }
        val box = viewport ?: return
        val check = object : Runnable {
            var attempts = 0
            override fun run() {
                if (view !== root || scene?.morph?.target != target || verification !== this) return
                val point = IntArray(2)
                root.getLocationOnScreen(point)
                if (root.isAttachedToWindow && point[0] == box.left && point[1] == box.top &&
                    root.width == box.width && root.height == box.height) {
                    // Initial composition can precede creation of the input surface.
                    if (scene?.touch != true || params?.flags?.and(Params.FLAG_NOT_TOUCHABLE) == 0) return
                    try { update(root,box,target) }
                    catch (_: RuntimeException) { misplaced(); return }
                    if (params?.flags?.and(Params.FLAG_NOT_TOUCHABLE) == 0) return
                }
                if (++attempts < 4) root.postOnAnimation(this) else misplaced()
            }
        }
        verification = check
        root.postOnAnimation(check)
    }
    fun remove() {
        val old = view
        val previous = owner
        view = null
        owner = null
        params = null
        finishIdle = null
        scene = null
        drawn = null
        viewport = null
        resizing = false
        if (old != null) {
            verification?.let { old.removeCallbacks(it) }
            verification = null
            old.setOnTouchListener(null)
            ViewCompat.setOnApplyWindowInsetsListener(old,null)
            // parent is already assigned in the interval between addView and first traversal.
            if (old.isAttachedToWindow || old.parent != null) {
                try { manager.removeViewImmediate(old) }
                catch (_: IllegalArgumentException) { /* already detached */ }
                catch (_: WindowManager.BadTokenException) { /* token expired */ }
            }
            runCatching { old.disposeComposition() }
        }
        runCatching { previous?.destroy() }
    }
}
