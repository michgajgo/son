package com.sisland.app.overlay

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box as Container
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import com.sisland.app.ui.LocalReduceMotion
import com.sisland.app.ui.rememberReducedMotion
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class Scene(
    val morph: Morph, val items: List<LiveItem>, val expanded: LiveItem?, val pulse: Pulse?,
    val sensitivity: Int, val secure: Boolean, val passive: Boolean, val spectrum: Boolean,
    val barHeight: Int, val statusInset: Int, val options: Options, val locked: Boolean, val previewing: Boolean,
    val pulseExpanded: Boolean, val pulseClosing: Boolean, val surfaceBounds: Box, val inApp: Set<String>,
    val torch: TorchState, val pages: List<String>, val noticeApps: List<String>, val shortcutEnabled: Boolean
) {
    val idleTorch = shortcutEnabled && items.isEmpty() && pulse==null && !options.transparent && !passive
    val touch = acceptsTouch(passive,items.isNotEmpty(),pulse) || idleTorch
    val card = expanded != null || pulseExpanded
    val torchBanner = pulse?.type == Mini.TORCH_ON || pulse?.type == Mini.TORCH_OFF
    val torchCompact = !card && items.singleOrNull()?.face==Face.TORCH
    val showPill = previewing || !options.transparent || items.isNotEmpty() || pulse!=null
    val needsWindow = showPill || barHeight>0
    val wide = card || morph.target.main.box.let {
        it.left < morph.layout.screen.points(65f) || it.right > morph.layout.screen.points(316f)
    }
}

internal fun buildScene(base: Pill, measurement: Measurement, state: IslandState,
                        inApp: Set<String> = emptySet(), noticeApps: List<String> = emptyList(),
                        cameraAllowed: Boolean = false): Scene {
    val preview = previewMusic
    val queue = when {
        state.preview == Preview.IDLE -> ActivityQueue()
        state.preview != null -> ActivityQueue(listOf(preview),
            expanded=preview.key.takeIf { state.preview == Preview.EXPANDED })
        else -> state.queue
    }
    val expanded = queue.pages(state.keyguard,inApp).firstOrNull { !state.keyguard && it.key == queue.expanded }
    val passive = state.keyguard || state.preview != null
    val pulse = state.pulse?.takeIf { state.preview == null && expanded == null && (!state.keyguard || it.type.lockSafe) &&
        queue.ordered.none { activity -> activity.staysInSourceApp() } }
    val items = if (pulse == null) queue.presented(state.keyguard,inApp) else emptyList()
    val enabled=Build.VERSION.SDK_INT >= 33 && state.userEnabled
    val strip = enabled && state.options.useStatusStrip(state.keyguard)
    val original = !strip || !state.options.nativeIconsHidden
    val noticeCard = pulse?.notice!=null && state.pulseExpanded
    val morph = Morph.make(base,measurement,items.size,expanded!=null || noticeCard,pulse!=null,
        state.options.copy(cleanStatus=strip),state.calibration,
        expanded?.cardStyle() ?: CardStyle.FULL,pulse?.type,torchOnly=items.singleOrNull()?.face==Face.TORCH).let {
        val body=if (state.preview==null && state.options.transparent && items.isEmpty() && pulse==null) it.lensOnly() else it
        if (original && strip && state.preview==null) {
            body.preservingStatus(measurement.statusInset.takeIf { px -> px>0 } ?: measurement.statusHeight)
        } else body
    }
    val bar = if (strip && !original) maxOf(measurement.statusHeight,measurement.statusInset) else 0
    return Scene(morph,items,expanded,pulse,state.options.sensitivity,state.options.secureCapture,
        passive || (pulse!=null && state.pulseClosing),state.options.spectrum && !passive,bar,measurement.statusInset,state.options,
        state.keyguard,state.preview!=null,noticeCard,pulse!=null && state.pulseClosing,
        measurement.viewport(state.calibration).union(morph.target.bounds),inApp,
        state.torch,
        if (expanded!=null && !passive) queue.pages(false,inApp).map { it.key } else emptyList(),
        if (strip && !passive) noticeApps else emptyList(),
        state.options.torchShortcut && state.torch.available && cameraAllowed)
}

internal val previewMusic = LiveItem("preview", Kind.MEDIA, 0, face = Face.MUSIC,
    track = Track("Midnight Drive", true, null, 222000, 84000),
    controls = setOf(Control.PREVIOUS, Control.PAUSE, Control.NEXT, Control.SEEK))

private val inactive = Interactions({ _, _, _ -> false }, {}, {})

// Ignore clock ticks, media progress and torch intensity when deciding to start a new spring.
private val Scene.identity get() = Triple(items.map { it.key to it.face }, expanded?.key, pulse to pulseExpanded)

private data class Ghost(val scene: Scene, val alpha: Float)
private class SceneFade(old: Ghost?, val initial: Float) {
    var leaving by mutableStateOf(old)
    val playhead = Animatable(if (old==null && initial==1f) 1f else 0f)
    fun entering() = initial + (1f-initial)*IslandMotion.enterAlpha(playhead.value)
    fun exit(ghost: Ghost) = ghost.alpha*IslandMotion.exitAlpha(playhead.value)
}
private class DrawHistory(var scene: Scene, var fade: SceneFade? = null)

/** One frame drives both the drawing and the overlay window's touch region. */
@Composable
internal fun IslandRenderer(
    scene: Scene, window: Box, actions: Interactions = inactive,
    onError: (RuntimeException) -> Unit = { throw it },
    onBusy: (Boolean) -> Unit = {},
    onFrame: (Frame, Boolean) -> Unit = { _, _ -> }
) {
    val morph = scene.morph
    val target = morph.target
    val reduced = rememberReducedMotion()
    val outline = remember { android.graphics.Path() }
    var drawn by remember { mutableStateOf(if (scene.previewing || scene.locked || reduced) target else morph.lensOnly().target) }
    val history = remember { DrawHistory(scene) }
    val frameCallback by rememberUpdatedState(onFrame)
    val busyCallback by rememberUpdatedState(onBusy)
    val errorCallback by rememberUpdatedState(onError)
    val identity = scene.identity
    // Snapshot actually visible content. Reopening mid-close must not restore an opaque old card.
    val fade = remember(identity,scene.locked,scene.previewing,scene.options.hideText,scene.options.secureCapture,reduced) {
        val previous = history.scene
        val oldFade = history.fade
        if (oldFade==null && !reduced && !scene.locked && !scene.previewing && scene.showPill) {
            SceneFade(null,0f)
        } else if (oldFade==null || reduced || scene.locked || previous.locked || previous.previewing!=scene.previewing ||
            previous.options.hideText!=scene.options.hideText || previous.options.secureCapture!=scene.options.secureCapture) {
            SceneFade(null,1f)
        } else {
            val layer = oldFade.leaving
            val before = listOfNotNull(Ghost(previous,oldFade.entering()),layer?.let { Ghost(it.scene,oldFade.exit(it)) })
            val retained = before.firstOrNull { it.scene.identity==identity }?.alpha ?: 0f
            val leaving = before.filter { ghost ->
                val old=ghost.scene
                ghost.alpha>.02f && old.identity!=identity && !old.pulseClosing && (old.card || old.items.isNotEmpty())
            }.maxByOrNull { it.alpha }
            SceneFade(leaving,retained)
        }
    }
    val direct = remember(morph,scene.locked,scene.previewing,reduced) {
        reduced || scene.locked!=history.scene.locked || (scene.previewing && identity==history.scene.identity)
    }
    SideEffect { history.scene=scene; history.fade=fade }
    val motion = when {
        scene.card -> IslandMotion.OPEN
        fade.leaving?.scene?.card == true -> IslandMotion.CLOSE
        else -> IslandMotion.COMPACT
    }
    LaunchedEffect(fade) {
        val curve: AnimationSpec<Float> = if (!scene.showPill) tween(IslandMotion.RETRACT_CONTENT_MS,easing=LinearEasing)
            else spring(motion.damping,motion.stiffness,visibilityThreshold=.004f)
        if (fade.playhead.value!=1f) fade.playhead.animateTo(1f,curve) {
            if (IslandMotion.exitAlpha(value)==0f) fade.leaving=null
        }
        fade.leaving=null
    }
    LaunchedEffect(morph,scene.showPill,scene.locked,direct) {
        val from = drawn
        val toLens = !scene.showPill && target.main.box == morph.layout.lens
        val fromLens = from.main.box == morph.layout.lens
        val shapeMotion = when {
            scene.card -> IslandMotion.OPEN
            from.main.box.height > target.main.box.height ||
                (from.main.box.width > target.main.box.width && target.bubble == null) -> IslandMotion.CLOSE
            scene.wide -> IslandMotion.OPEN
            else -> IslandMotion.COMPACT
        }
        try {
            if (!direct && from != target) {
                busyCallback(true)
                frameCallback(from, false)
                val curve: AnimationSpec<Float> = if (toLens) tween(IslandMotion.RETRACT_MS,easing=CubicBezierEasing(.32f,0f,.22f,1f))
                    else spring(shapeMotion.damping,shapeMotion.stiffness,visibilityThreshold=.002f)
                Animatable(0f).animateTo(1f,curve) {
                    val vertical=IslandMotion.vertical(value,toLens,fromLens,shapeMotion==IslandMotion.OPEN)
                    val frame = morph.at(from, value,vertical)
                    if (frame != drawn) {
                        drawn = frame
                        frameCallback(frame, false)
                    }
                }
                if (toLens) withFrameNanos { } // Commit the lens-only frame before detaching the window.
            }
            drawn = target
            frameCallback(target, true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            errorCallback(e)
        } finally {
            busyCallback(false)
        }
    }
    var pressure by remember { mutableFloatStateOf(1f) }
    var pull by remember { mutableFloatStateOf(0f) }
    Container(Modifier.fillMaxSize().drawWithContent {
        val frame = drawn
        // The body stays opaque OLED black; hiding retracts into the lens without a translucent body.
        if (!scene.showPill && frame==target) return@drawWithContent
        val b = frame.main.box
        val grid = morph.layout
        val deformed = if (!scene.showPill || (pressure == 1f && pull == 0f)) frame else frame.copy(main = PillBoundsCalculator.fit(
            grid.screen, grid.lens, minOf(grid.minTop,b.top), (b.width*pressure + abs(pull)*.9f).roundToInt(),
            (b.height*pressure).roundToInt(), b.centerX + pull*.45f, b.top, frame.main.radius*pressure,
            if (frame.main.manualY) b.top else -1))
        drawIsland(deformed, window, outline)
        val path = outline.asComposePath()
        clipPath(path) { this@drawWithContent.drawContent() }
    }) {
        CompositionLocalProvider(LocalReduceMotion provides reduced) {
            fade.leaving?.let { old ->
                Container(Modifier.fillMaxSize().clearAndSetSemantics { hideFromAccessibility() }) {
                    CompositionLocalProvider(LocalLeaving provides true) {
                        MorphContent(old.scene.copy(passive=true,spectrum=false), window, { drawn }, inactive, { _, _ -> }) {
                            fade.exit(old)
                        }
                    }
                }
            }
            MorphContent(scene, window, { drawn }, actions, { scale, drag -> pressure = scale; pull = drag }, fade::entering)
        }
    }
}
