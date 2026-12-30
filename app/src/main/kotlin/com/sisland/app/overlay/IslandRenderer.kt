package com.sisland.app.overlay

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box as Container
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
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
    val outline = remember { android.graphics.Path() }
    var drawn by remember { mutableStateOf(target) }
    var previous by remember { mutableStateOf(scene) }
    val frameCallback by rememberUpdatedState(onFrame)
    val busyCallback by rememberUpdatedState(onBusy)
    val errorCallback by rememberUpdatedState(onError)
    val identity = scene.identity
    val changed = remember(morph, identity, scene.locked, scene.previewing) {
        previous.identity != identity && previous.locked == scene.locked && previous.previewing == scene.previewing
    }
    var outgoing by remember(identity, morph, scene.locked, scene.previewing) {
        mutableStateOf(previous.takeIf {
            changed && !it.locked && !scene.locked && !it.pulseClosing && it.options == scene.options &&
                it.identity != identity && (it.card || it.items.isNotEmpty())
        }?.copy(passive = true, spectrum = false))
    }
    SideEffect { previous = scene }
    val progress = remember(morph, identity, scene.locked, scene.previewing) {
        Animatable(if (drawn == target && !changed) 1f else 0f)
    }
    LaunchedEffect(progress) {
        val from = drawn
        val motion = when {
            outgoing?.card == true && !scene.card -> IslandMotion.CLOSE
            scene.card -> IslandMotion.OPEN
            from.main.box.height > target.main.box.height ||
                (from.main.box.width > target.main.box.width && target.bubble == null) -> IslandMotion.CLOSE
            scene.wide -> IslandMotion.OPEN
            else -> IslandMotion.COMPACT
        }
        try {
            // During calibration direct manipulation follows the finger without spring lag.
            val direct = scene.previewing && !changed
            if (!direct && (from != target || changed)) {
                busyCallback(true)
                frameCallback(from, false)
                progress.animateTo(1f, spring(motion.damping, motion.stiffness, visibilityThreshold = .002f)) {
                    if (IslandMotion.exitAlpha(value) == 0f) outgoing = null
                    val frame = morph.at(from, value)
                    if (frame != drawn) {
                        drawn = frame
                        frameCallback(frame, false)
                    }
                }
            }
            outgoing = null
            progress.snapTo(1f)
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
    val visibility by animateFloatAsState(if (scene.showPill) 1f else 0f,
        spring(IslandMotion.CLOSE.damping, IslandMotion.CLOSE.stiffness), label = "알약 표시")
    Container(Modifier.fillMaxSize().graphicsLayer { alpha = visibility.coerceIn(0f, 1f) }.drawWithContent {
        if (visibility <= 0f) return@drawWithContent
        val frame = drawn
        val b = frame.main.box
        val grid = morph.layout
        val deformed = if (pressure == 1f && pull == 0f) frame else frame.copy(main = PillBoundsCalculator.fit(
            grid.screen, grid.lens, minOf(grid.minTop,b.top), (b.width*pressure + abs(pull)*.9f).roundToInt(),
            (b.height*pressure).roundToInt(), b.centerX + pull*.45f, b.top, frame.main.radius*pressure,
            if (frame.main.manualY) b.top else -1))
        drawIsland(deformed, window, outline)
        val path = outline.asComposePath()
        clipPath(path) { this@drawWithContent.drawContent() }
        if (scene.card) drawPath(path, Color.White.copy(alpha = .08f * progress.value.coerceIn(0f,1f)),
            style = Stroke(.5.dp.toPx()))
    }) {
        outgoing?.let { old ->
            Container(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                CompositionLocalProvider(LocalLeaving provides true) {
                    MorphContent(old, window, { drawn }, inactive, { _, _ -> }) {
                        IslandMotion.exitAlpha(progress.value)
                    }
                }
            }
        }
        MorphContent(scene, window, { drawn }, actions, { scale, drag -> pressure = scale; pull = drag }) {
            if (changed) IslandMotion.enterAlpha(progress.value) else 1f
        }
    }
}
