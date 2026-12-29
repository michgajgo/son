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
import kotlin.math.abs
import kotlin.math.roundToInt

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
    val barHeight: Int, val options: Options, val locked: Boolean, val previewing: Boolean,
    val pulseExpanded: Boolean, val pulseClosing: Boolean, val surfaceBounds: Box, val inApp: Set<String>,
    val shortcutEnabled: Boolean
) {
    val idleTorch = shortcutEnabled && items.isEmpty() && pulse==null && !options.transparent && !passive
    val touch = acceptsTouch(passive,items.isNotEmpty(),pulse) || idleTorch
    val card = expanded != null || pulseExpanded
    val torchBanner = pulse?.type == Mini.TORCH_ON || pulse?.type == Mini.TORCH_OFF
    val torchCompact = !card && items.singleOrNull()?.face==Face.TORCH
    val showPill = previewing || !options.transparent || items.isNotEmpty() || pulse!=null
    val wide = card || morph.target.main.box.let {
        it.left < morph.layout.screen.points(65f) || it.right > morph.layout.screen.points(316f)
    }
}
enum class PulseAction { DOWN, UP, OPEN, EXPAND, DISMISS }
class Interactions(val perform: (String,Control,Long) -> Boolean, val expand: (String?) -> Unit,
                   val hide: (String) -> Unit, val event: (Pulse,PulseAction) -> Unit = { _,_ -> })

class OverlayHost(private val service: IslandAccessibilityService) {
    private var windowChange by mutableIntStateOf(0)
    fun backgroundChanged() { if (scene?.options?.sampleBrightness == true) windowChange++ }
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

    @Suppress("DEPRECATION")
    fun launchOptions(key: String, pending: Boolean): ActivityOptions {
        val frame=drawn
        val root=view
        val window=viewport
        val rect=when (scene?.items?.indexOfFirst { it.key==key }) {
            1 -> frame?.bubble
            2 -> frame?.opposite
            else -> null
        } ?: frame?.main?.box
        val options=if (root!=null && window!=null && rect!=null)
            ActivityOptions.makeScaleUpAnimation(root,rect.left-window.left,rect.top-window.top,rect.width,rect.height)
        else ActivityOptions.makeBasic()
        if (pending && Build.VERSION.SDK_INT>=34) options.setPendingIntentBackgroundActivityStartMode(
            if (Build.VERSION.SDK_INT>=36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
            else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        return options
    }

    fun show(base: Pill, measurement: Measurement, state: IslandState, insetsChanged: () -> Unit,
             misplaced: () -> Unit, actions: Interactions, inApp: Set<String>) {
        if (!DeviceGate.supported()) return remove()
        val queue = when {
            state.preview == Preview.IDLE -> ActivityQueue()
            state.preview != null -> ActivityQueue(listOf(preview),
                expanded=preview.key.takeIf { state.preview == Preview.EXPANDED })
            else -> state.queue
        }
        val expanded = queue.ordered.firstOrNull { !state.keyguard && it.key == queue.expanded && it.key !in inApp }
        val passive = state.keyguard || state.preview != null
        val pulse = state.pulse?.takeIf { state.preview == null && expanded == null && (!state.keyguard || it.type.lockSafe) }
        val items = if (pulse == null) queue.presented(state.keyguard,inApp) else emptyList()
        val strip = Build.VERSION.SDK_INT >= 33 && state.userEnabled && state.options.useStatusStrip(state.keyguard)
        val noticeCard = pulse?.notice!=null && state.pulseExpanded
        val morph = Morph.make(base,measurement,items.size,expanded!=null || noticeCard,pulse!=null,
            state.options.copy(cleanStatus=strip),state.calibration,
            expanded?.cardStyle() ?: CardStyle.FULL,pulse?.type,torchOnly=items.singleOrNull()?.face==Face.TORCH)
        val bar = if (strip) maxOf(measurement.statusHeight,measurement.statusInset) else 0
        val next = Scene(morph,items,expanded,pulse,state.options.sensitivity,state.options.secureCapture,
            passive || (pulse!=null && state.pulseClosing),state.options.spectrum && !passive,bar,state.options,
            state.keyguard,state.preview!=null,noticeCard,pulse!=null && state.pulseClosing,measurement.viewport(state.calibration),inApp,
            state.options.torchShortcut && state.torch.available && service.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)
        if (scene == next && attached) return
        val before = scene
        if (before != null && (before.morph.layout.screen != measurement.screen ||
                view?.let { !it.isAttachedToWindow && it.parent == null } == true)) remove()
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
            title = "S Island"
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
            var previousBanner by remember { mutableStateOf(current.torchBanner) }
            LaunchedEffect(layout,current.previewing,current.locked,current.surfaceBounds) {
                val from = drawn ?: return@LaunchedEffect
                resizing = from != layout.target
                verification?.let { root.removeCallbacks(it) }
                try {
                    val motion = when {
                        leaving != null || from.main.box.height > layout.target.main.box.height ||
                            (from.main.box.width > layout.target.main.box.width && layout.target.bubble == null) -> IslandMotion.CLOSE
                        current.wide -> IslandMotion.OPEN
                        else -> IslandMotion.COMPACT
                    }
                    if (leaving == null && current.expanded == null) expandedScene = null
                    val mode = current.expanded?.key to current.items.size
                    val changingMode = previousMode != mode
                    previousMode = mode
                    val torchTransition = current.options.referenceEvents && !current.card &&
                        (current.torchBanner || (previousBanner && current.torchCompact))
                    previousBanner=current.torchBanner
                    if (resizing && (!current.previewing || changingMode)) {
                        // Keep the surface at display (0,0) across detach, expand and collapse.
                        // The output and input paths share the same interpolated geometry.
                        val sweep = current.surfaceBounds.union(window)
                        update(root,sweep,from)
                        progress = 0f
                        val spec = if (torchTransition) tween<Float>(
                            if (current.torchCompact) 600 else 560,easing=CubicBezierEasing(.2f,.6f,.28f,1f))
                            else spring<Float>(motion.damping,motion.stiffness,visibilityThreshold=.002f)
                        val curve = TargetBasedAnimation(spec,Float.VectorConverter,0f,1f)
                        val lag = if (motion == IslandMotion.CLOSE) 0L else IslandMotion.VERTICAL_LAG_MS*1_000_000L
                        val end = curve.durationNanos+lag
                        Animatable(0f).animateTo(1f,tween((end/1_000_000L).toInt().coerceAtLeast(1),easing=LinearEasing)) {
                            if (view === root && scene?.morph == layout) {
                                val time = (end*value).toLong()
                                val x = curve.getValueFromNanos(time)
                                val y = curve.getValueFromNanos((time-lag).coerceAtLeast(0L))
                                progress = y
                                if (leaving != null && IslandMotion.exitAlpha(y) == 0f) expandedScene = null
                                val frame = layout.at(from,x,y)
                                if (drawn != frame) update(root,sweep,frame)
                            }
                        }
                    }
                    if (view === root && scene?.morph == layout) {
                        progress = 1f
                        if (current.expanded == null) expandedScene = null
                        update(root,current.surfaceBounds,layout.target)
                        verify(root,layout.target,misplaced)
                    }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (_: RuntimeException) { if (view === root) misplaced() }
                finally { if (view === root) resizing = false }
            }
            var pressure by remember { mutableFloatStateOf(1f) }
            var pull by remember { mutableFloatStateOf(0f) }
            Container(Modifier.fillMaxSize()) {
                if (current.barHeight > 0) {
                    StatusBarOverlay(service,current.barHeight,current.options,current.locked,
                        current.wide && current.morph.target.bounds.top < current.barHeight,windowChange) { drawn ?: first }
                }
                Container(Modifier.fillMaxSize().drawWithContent {
                    if (!current.showPill) return@drawWithContent
                    val frame = drawn ?: first
                    val b = frame.main.box
                    val grid = layout.layout
                    val pressedY=(b.centerY-b.height*pressure/2f).roundToInt().coerceAtLeast(0)
                    val deformed = if (pressure==1f && pull==0f) frame else frame.copy(main=PillBoundsCalculator.fit(
                        grid.screen,grid.lens,grid.minTop,(b.width*pressure+abs(pull)*.9f).roundToInt(),
                        (b.height*pressure).roundToInt(),b.centerX+pull*.45f,pressedY,
                        frame.main.radius*pressure,if (frame.main.manualY) pressedY else -1))
                    drawIsland(deformed,window,outline)
                    clipPath(outline.asComposePath()) { this@drawWithContent.drawContent() }
                }) {
                    MorphContent(leaving?.copy(passive=true) ?: current,window,{ drawn ?: first },
                        if (leaving == null) actions else inactive,{ scale,drag -> pressure=scale; pull=drag }) {
                        val frame = drawn ?: first
                        val ratio = frame.main.box.height.toFloat()/layout.target.main.box.height
                        when {
                            leaving != null -> IslandMotion.exitAlpha(progress)
                            current.card -> IslandMotion.enterAlpha(progress)
                            ratio > 1.1f -> ((1.9f-ratio)/.8f).coerceIn(0f,1f)
                            else -> 1f
                        }
                    }
                }
                AppHandoff(current,window)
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
