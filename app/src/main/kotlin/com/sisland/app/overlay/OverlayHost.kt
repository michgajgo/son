package com.sisland.app.overlay

import android.graphics.PixelFormat
import android.graphics.Region
import android.os.Build
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Params
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box as Container
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.clipPath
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

internal data class Scene(
    val morph: Morph, val items: List<LiveItem>, val expanded: LiveItem?, val pulse: Pulse?,
    val sensitivity: Int, val secure: Boolean, val passive: Boolean, val spectrum: Boolean,
    val barHeight: Int, val barCenter: Float, val locked: Boolean, val previewing: Boolean
) {
    val touch = !passive && items.isNotEmpty()
    val wide = expanded != null || morph.target.main.box.let {
        it.left < morph.layout.screen.points(65f) || it.right > morph.layout.screen.points(316f)
    }
}
class Interactions(val perform: (String,Control,Long) -> Boolean, val expand: (String?) -> Unit, val hide: (String) -> Unit)

class OverlayHost(private val service: IslandAccessibilityService) {
    private val manager by lazy { requireNotNull(service.getSystemService(WindowManager::class.java)) }
    private var view: ComposeView? = null
    private var owner: WindowOwner? = null
    private var params: Params? = null
    private var scene by mutableStateOf<Scene?>(null)
    private var drawn by mutableStateOf<Frame?>(null)
    private var viewport by mutableStateOf<Box?>(null)
    private var verification: Runnable? = null
    private var resizing = false
    private val outline = android.graphics.Path()
    private val preview = LiveItem("preview",Kind.MEDIA,0,face=Face.MUSIC,
        track=Track("음악 미리보기",true,null,222000,84000),
        controls=setOf(Control.PREVIOUS,Control.PAUSE,Control.NEXT,Control.OPEN))
    val attached get() = view?.isAttachedToWindow == true

    fun show(base: Pill, measurement: Measurement, state: IslandState, insetsChanged: () -> Unit,
             misplaced: () -> Unit, actions: Interactions) {
        if (!DeviceGate.supported()) return remove()
        val queue = when {
            state.preview == Preview.IDLE -> ActivityQueue()
            state.preview != null -> ActivityQueue(listOf(preview),
                expanded=preview.key.takeIf { state.preview == Preview.EXPANDED })
            else -> state.queue
        }
        val expanded = queue.ordered.firstOrNull { !state.keyguard && it.key == queue.expanded }
        val passive = state.keyguard || state.preview != null
        val pulse = state.pulse?.takeIf { state.preview == null && expanded == null && (!state.keyguard || it.type.lockSafe) }
        val items = if (pulse == null) queue.presented(state.keyguard) else emptyList()
        val strip = Build.VERSION.SDK_INT >= 33 && state.userEnabled && state.options.useStatusStrip(state.keyguard)
        val morph = Morph.make(base,measurement,items.size,expanded!=null,pulse!=null,
            state.options.copy(cleanStatus=strip),state.calibration,
            expanded?.cardStyle() ?: CardStyle.FULL,pulse?.type)
        val bar = if (strip) measurement.statusHeight else 0
        val next = Scene(morph,items,expanded,pulse,state.options.sensitivity,state.options.secureCapture,
            passive,state.options.spectrum && !passive,bar,measurement.hole?.centerY ?: bar/2f,
            state.keyguard,state.preview!=null)
        if (scene == next && attached) return
        val before = scene
        if (before != null && (before.morph.layout.screen != measurement.screen ||
                view?.let { !it.isAttachedToWindow && it.parent == null } == true)) remove()
        scene = next
        val old = view
        if (old != null) {
            if (old.isAttachedToWindow && (before?.touch != next.touch || before?.secure != next.secure ||
                    before?.expanded?.key != next.expanded?.key))
                update(old,viewport ?: next.morph.target.bounds,drawn ?: next.morph.target)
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
        val initial = if (Build.VERSION.SDK_INT >= 33) measurement.viewport() else first.bounds
        viewport = initial
        val lp = Params(initial.width,initial.height,Params.TYPE_ACCESSIBILITY_OVERLAY,
            flags(next) or Params.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initial.left
            y = initial.top
            layoutInDisplayCutoutMode = Params.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            windowAnimations = 0
            title = "S Island"
        }
        params = lp
        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && scene?.expanded != null && scene?.touch == true) {
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.expand(null)
            }
            false
        }
        root.setContent {
            val current = scene ?: return@setContent
            val layout = current.morph
            val window = viewport ?: return@setContent
            var expandedScene by remember { mutableStateOf(current.takeIf { it.expanded != null }) }
            val leaving = expandedScene?.takeIf { current.expanded == null && !current.locked && it.previewing == current.previewing }
            SideEffect { if (current.expanded != null) expandedScene = current }
            // Set the first content frame before LaunchedEffect runs, including a quick reversal.
            var progress by remember(layout,current.previewing,current.locked) {
                mutableFloatStateOf(if (drawn == layout.target || (current.previewing && leaving == null &&
                    expandedScene?.expanded?.key == current.expanded?.key)) 1f else 0f)
            }
            val inactive = remember { Interactions({ _,_,_ -> false }, {}, {}) }
            var previousMode by remember { mutableStateOf(current.expanded?.key to current.items.size) }
            LaunchedEffect(layout,current.previewing,current.locked) {
                val from = drawn ?: return@LaunchedEffect
                resizing = from != layout.target
                verification?.let { root.removeCallbacks(it) }
                try {
                    val motion = when {
                        leaving != null -> IslandMotion.CLOSE
                        current.wide -> IslandMotion.OPEN
                        else -> IslandMotion.COMPACT
                    }
                    if (leaving == null && current.expanded == null) expandedScene = null
                    val mode = current.expanded?.key to current.items.size
                    val changingMode = previousMode != mode
                    previousMode = mode
                    if (resizing && (!current.previewing || changingMode)) {
                        // Keep the surface at display (0,0) across detach, expand and collapse.
                        // The output and input paths share the same interpolated geometry.
                        val sweep = measurement.viewport()
                        update(root,sweep,from)
                        progress = 0f
                        val spring = spring<Float>(motion.damping,motion.stiffness)
                        Animatable(0f,visibilityThreshold=.002f).animateTo(1f,spring) {
                            if (view === root && scene?.morph == layout) {
                                progress = value
                                if (leaving != null && IslandMotion.exitAlpha(value) == 0f) expandedScene = null
                                val frame = layout.at(from,value)
                                if (drawn != frame) update(root,sweep,frame)
                            }
                        }
                    }
                    if (view === root && scene?.morph == layout) {
                        progress = 1f
                        if (current.expanded == null) expandedScene = null
                        update(root,measurement.viewport(),layout.target)
                        verify(root,layout.target,misplaced)
                    }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (_: RuntimeException) { if (view === root) misplaced() }
                finally { if (view === root) resizing = false }
            }
            Container(Modifier.fillMaxSize()) {
                if (current.barHeight > 0) {
                    StatusStrip(current.barHeight,current.barCenter,current.wide,current.locked)
                }
                Container(Modifier.fillMaxSize().drawWithContent {
                    drawIsland(drawn ?: first,window,outline)
                    clipPath(outline.asComposePath()) { this@drawWithContent.drawContent() }
                }) {
                    MorphContent(leaving?.copy(passive=true) ?: current,window,{ drawn ?: first },
                        if (leaving == null) actions else inactive) {
                        val frame = drawn ?: first
                        val ratio = frame.main.box.height.toFloat()/layout.target.main.box.height
                        when {
                            leaving != null -> IslandMotion.exitAlpha(progress)
                            current.expanded != null -> IslandMotion.enterAlpha(progress)
                            ratio > 1.1f -> ((1.9f-ratio)/.8f).coerceIn(0f,1f)
                            else -> 1f
                        }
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
        (if (s.touch && s.expanded != null) Params.FLAG_WATCH_OUTSIDE_TOUCH else 0)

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
