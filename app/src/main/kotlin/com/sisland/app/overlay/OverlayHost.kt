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
import androidx.compose.ui.draw.drawBehind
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

internal data class Scene(val morph: Morph, val items: List<LiveItem>, val expanded: LiveItem?, val pulse: Pulse?, val sensitivity: Int) {
    val touch = items.isNotEmpty() || pulse != null
}
class Interactions(val perform: (String,Control,Long) -> Boolean, val expand: (String?) -> Unit, val swipe: (Int) -> Unit)

class OverlayHost(private val service: IslandAccessibilityService) {
    private val manager by lazy { requireNotNull(service.getSystemService(WindowManager::class.java)) }
    private var view: ComposeView? = null
    private var owner: WindowOwner? = null
    private var params: Params? = null
    private var scene by mutableStateOf<Scene?>(null)
    private var drawn by mutableStateOf<Frame?>(null)
    private var verification: Runnable? = null
    private var resizing = false
    val attached get() = view != null

    fun show(base: Pill, measurement: Measurement, state: IslandState, insetsChanged: () -> Unit,
             misplaced: () -> Unit, actions: Interactions) {
        check(DeviceGate.supported())
        val queue = state.queue
        val expanded = queue.ordered.firstOrNull { it.key == queue.expanded }
        val pulse = state.pulse?.takeIf { expanded == null && queue.ordered.firstOrNull()?.kind != Kind.CALL }
        val items = if (pulse == null) queue.visible else emptyList()
        val next = Scene(Morph.make(base,measurement,items.size,expanded!=null,pulse!=null,state.options),items,expanded,pulse,state.options.sensitivity)
        if (scene == next && attached) return
        val before = scene
        if (before != null && before.morph.layout.screen != measurement.screen) remove()
        scene = next
        val old = view
        if (old != null) {
            // Make the window passive immediately when controls disappear, even during collapse.
            if (before?.touch != next.touch || before?.expanded?.key != next.expanded?.key) applyFrame(old,drawn ?: Frame(base),next.touch)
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
        val lp = Params(first.bounds.width,first.bounds.height,Params.TYPE_ACCESSIBILITY_OVERLAY,
            flags(next.touch),PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = first.bounds.left; y = first.bounds.top
            layoutInDisplayCutoutMode = Params.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            windowAnimations = 0
            title = "S Island"
        }
        params = lp
        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && scene?.expanded != null) {
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.expand(null)
            }
            false
        }
        root.setContent {
            val current = scene ?: return@setContent
            val layout = current.morph
            LaunchedEffect(layout) {
                val from = drawn ?: return@LaunchedEffect
                resizing = from != layout.target
                try {
                    if (resizing) {
                        verification?.let { root.removeCallbacks(it) }
                        val progress = Animatable(0f,visibilityThreshold = .001f)
                        progress.animateTo(1f, spring(dampingRatio = .83f, stiffness = 520f)) {
                            if (view === root && scene?.morph == layout)
                                applyFrame(root,layout.at(from,value),scene?.touch == true)
                        }
                    }
                    if (view === root && scene?.morph == layout) {
                        applyFrame(root,layout.target,scene?.touch == true)
                        verify(root,layout.target,misplaced)
                    }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (_: RuntimeException) { if (view === root) misplaced() }
                finally { resizing = false }
            }
            Container(Modifier.fillMaxSize().drawBehind {
                drawIsland(drawn ?: first, current.touch)
            }) {
                MorphContent(current,{ drawn ?: first },actions)
            }
        }
        var lastCutout: List<android.graphics.Rect>? = null
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val now = insets.displayCutout?.boundingRects.orEmpty()
            if (!resizing && lastCutout != now) { lastCutout = now; insetsChanged() }
            insets
        }
        manager.addView(root,lp)
    }
    private fun flags(touch: Boolean) = Params.FLAG_NOT_FOCUSABLE or Params.FLAG_NOT_TOUCH_MODAL or
        Params.FLAG_LAYOUT_IN_SCREEN or Params.FLAG_SECURE or (if (touch) 0 else Params.FLAG_NOT_TOUCHABLE) or
        (if (scene?.expanded != null) Params.FLAG_WATCH_OUTSIDE_TOUCH else 0)

    private fun applyFrame(root: ComposeView, pill: Frame, touch: Boolean) {
        val lp = params ?: return
        val b = pill.bounds
        val nextFlags = flags(touch)
        if (drawn?.bounds != b || nextFlags != lp.flags) {
            lp.x = b.left; lp.y = b.top; lp.width = b.width; lp.height = b.height; lp.flags = nextFlags
            manager.updateViewLayout(root,lp)
        }
        if (Build.VERSION.SDK_INT >= 33 && touch) {
            val m = pill.main.box
            val region = Region(m.left-b.left,m.top-b.top,m.right-b.left,m.bottom-b.top)
            pill.bubble?.let { region.union(android.graphics.Rect(it.left-b.left,it.top-b.top,it.right-b.left,it.bottom-b.top)) }
            root.rootSurfaceControl?.setTouchableRegion(region)
        }
        drawn = pill
    }
    private fun verify(root: ComposeView, target: Frame, misplaced: () -> Unit) {
        verification?.let { root.removeCallbacks(it) }
        val box = target.bounds
        val check = object : Runnable {
            var attempts = 0
            override fun run() {
                if (view !== root || scene?.morph?.target != target || verification !== this) return
                val point = IntArray(2)
                root.getLocationOnScreen(point)
                if (root.isAttachedToWindow && point[0] == box.left && point[1] == box.top &&
                    root.width == box.width && root.height == box.height) return
                if (++attempts < 4) root.postOnAnimation(this) else misplaced()
            }
        }
        verification = check; root.postOnAnimation(check)
    }
    fun remove() {
        val old = view
        val previous = owner
        view = null; owner = null; params = null; scene = null; drawn = null; resizing = false
        if (old != null) {
            verification?.let { old.removeCallbacks(it) }; verification = null
            old.setOnTouchListener(null)
            ViewCompat.setOnApplyWindowInsetsListener(old,null)
            runCatching { manager.removeView(old) }.onFailure {
                if (old.isAttachedToWindow) runCatching { manager.removeViewImmediate(old) }
            }
            runCatching { old.disposeComposition() }
        }
        runCatching { previous?.destroy() }
    }
}
