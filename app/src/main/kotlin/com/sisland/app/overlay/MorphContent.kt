package com.sisland.app.overlay

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import com.sisland.app.state.CardStyle
import com.sisland.app.state.Mini
import com.sisland.app.state.IslandGesture
import com.sisland.app.state.resolveGesture
import com.sisland.app.state.adjacentPage
import com.sisland.app.state.cardStyle
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.Box as Bounds
import com.sisland.app.geometry.Frame
import com.sisland.app.geometry.PillBoundsCalculator
import kotlinx.coroutines.delay
import kotlin.math.*

// A smooth cubic approximation of a superellipse. Use the same path for hit testing.
internal fun android.graphics.Path.outline(frame: Frame, window: Bounds) {
    rewind()
    val b = frame.main.box
    addIslandContour((b.left-window.left).toFloat(),(b.top-window.top).toFloat(),
        (b.right-window.left).toFloat(),(b.bottom-window.top).toFloat(),frame.main.radius)
    fun circle(box: Bounds?) {
        if (box != null) addCircle(box.centerX-window.left,box.centerY-window.top,
            min(box.width,box.height)/2f,android.graphics.Path.Direction.CW)
    }
    circle(frame.bubble)
    circle(frame.opposite)
}

internal fun DrawScope.drawIsland(frame: Frame,window: Bounds,cache: android.graphics.Path) {
    cache.outline(frame,window)
    paintIsland(cache)
    fun bridge(bubble: Bounds?) {
        if (bubble == null) return
        val m = frame.main.box
        val dir = if (bubble.centerX > m.centerX) 1f else -1f
        val edge = (if (dir>0) m.right else m.left) - window.left
        val radius = min(bubble.height,bubble.width)/2f
        val cx = bubble.centerX-window.left
        val cy = bubble.centerY-window.top
        val gap = (cx-edge)*dir-radius
        val snap = m.height*.15f
        if (gap >= snap || abs(bubble.centerY-m.centerY)>radius || (cx-edge)*dir < 0) return
        val stretch = sqrt((1f-gap/snap).coerceIn(.06f,1f))
        val x = edge-dir*min(radius*.78f,frame.main.radius)
        val end = cx-dir*radius*.35f
        val h = radius*.86f*stretch
        val near = (x*2+end)/3
        val far = (x+end*2)/3
        drawPath(Path().apply {
            moveTo(x,cy-h)
            cubicTo(near,cy-h*.08f,far,cy-h*.08f,end,cy-h)
            lineTo(end,cy+h)
            cubicTo(far,cy+h*.08f,near,cy+h*.08f,x,cy+h)
            close()
        },islandSurface)
    }
    bridge(frame.bubble)
    bridge(frame.opposite)
}

internal val LocalLeaving = compositionLocalOf { false }

@Composable
internal fun Stagger(wait: Long,content: @Composable RowScope.() -> Unit) {
    val leaving = LocalLeaving.current
    val phase = remember { Animatable(if (leaving) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!leaving) {
            delay(wait)
            phase.animateTo(1f,spring(.77f,390f))
        }
    }
    Row(Modifier.graphicsLayer {
        alpha = phase.value.coerceIn(0f,1f)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val blur = (1f-alpha)*3.2.dp.toPx()
            renderEffect = if (blur > .6f) BlurEffect(blur,blur) else null
        }
        scaleX = .88f+phase.value*.12f
        scaleY = scaleX
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp),content=content)
}

@Composable
internal fun MorphContent(scene: Scene, window: Bounds, frame: () -> Frame, actions: Interactions,
                          squish: (Float,Float) -> Unit, opacity: () -> Float) {
    val view = LocalView.current
    val current by rememberUpdatedState(scene)
    val latest by rememberUpdatedState(actions)
    val origin by rememberUpdatedState(window)
    var pressed by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableFloatStateOf(0f) }
    val pressingMain = pressed!=null && (scene.expanded!=null || scene.morph.target.bubble==null ||
        scene.items.firstOrNull()?.key==pressed)
    val pressScale by animateFloatAsState(if (pressingMain) .96f else 1f,spring(.71f,420f),label="알약 압력")
    val stretch by animateFloatAsState(if (pressingMain) drag else 0f,spring(.75f,430f),label="알약 당김")
    SideEffect { squish(pressScale,stretch) }
    val keepLight=scene.pulse?.type==Mini.TORCH_ON
    val fade by animateFloatAsState(if (scene.pulseClosing && !keepLight) 0f else 1f,spring(.86f,460f),label="알림 닫기")
    val drop = remember(scene.pulse) { Animatable(if (scene.pulse!=null && !scene.pulseExpanded && !scene.torchBanner) 0f else 1f) }
    LaunchedEffect(drop) { drop.animateTo(1f,spring(.75f,360f)) }
    val ids = scene.items.map { it.key }
    var dismiss by remember(ids,scene.expanded?.key,scene.pulse,scene.touch) { mutableStateOf<Pair<String,Float>?>(null) }
    val exit = remember(ids,scene.expanded?.key,scene.pulse,scene.touch) { Animatable(0f) }
    var releaseOffset by remember { mutableFloatStateOf(0f) }
    var bannerDirection by remember(scene.pulse) { mutableFloatStateOf(0f) }
    val bannerShift by animateFloatAsState(if (scene.pulseClosing) bannerDirection else 0f,
        spring(.86f,460f),label="알림 밀기")
    val slide = remember { Animatable(0f) }
    var nextSlide by remember { mutableStateOf<Pair<String,Float>?>(null) }
    LaunchedEffect(scene.expanded?.key) {
        val entry=nextSlide
        nextSlide=null
        slide.snapTo(if (entry!=null && scene.expanded?.key==entry.first) -entry.second else 0f)
        slide.animateTo(0f,spring(.75f,360f))
    }
    LaunchedEffect(dismiss,exit) {
        val (key,direction) = dismiss ?: return@LaunchedEffect
        exit.animateTo(1f,spring(.86f,460f,visibilityThreshold=.04f))
        val active = current
        if (!active.touch || active.pulse!=null) return@LaunchedEffect
        val next=if (active.expanded?.key==key) adjacentPage(active.pages,key,direction) else null
        if (next!=null) {
            nextSlide=next to direction
            latest.expand(next)
        } else if (active.expanded?.key==key || active.items.any { it.key==key }) {
            latest.hide(key)
        }
        // Keep the outgoing layer invisible until the queue has published its replacement.
        withFrameNanos { }
        dismiss = null
        exit.snapTo(0f)
    }
    val gesture = if (!scene.touch) Modifier else Modifier.pointerInput(scene.sensitivity,scene.expanded?.key,ids,scene.pulse,scene.pulseExpanded) {
        val pulse = scene.pulse
        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed=false)
                val active = current
                val index = frame().indexAt(origin.left+down.position.x,active.items.size)
                val item = active.expanded ?: active.items.getOrNull(index)
                if (item==null && pulse==null && !active.idleTorch) return@awaitEachGesture
                if (down.isConsumed || dismiss != null) return@awaitEachGesture
                val id = item?.key ?: "pulse"
                if (pulse!=null) latest.event(pulse,PulseAction.DOWN)
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                pressed = id
                try {
                    var moved = Offset.Zero
                    var ignored = false
                    var released = false
                    var crossed = false
                    var elapsed = 0L
                    val slop = max(viewConfiguration.touchSlop,8.dp.toPx())
                    val threshold = 32.dp.toPx()*100f/active.sensitivity.coerceIn(60,160)
                    fun track(event: PointerEvent) {
                        val e=event.changes.singleOrNull()
                        if (e==null || e.id!=down.id || e.isConsumed) { ignored=true; return }
                        moved = e.position-down.position
                        elapsed = e.uptimeMillis-down.uptimeMillis
                        released = !e.pressed
                        if (moved.getDistance()>slop) crossed = true
                        if (crossed) {
                            drag = moved.x/(1.6f+abs(moved.x)/threshold)
                            e.consume()
                        }
                    }
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis.coerceAtMost(350L)) {
                        while (!released && !crossed && !ignored) track(awaitPointerEvent())
                        true
                    } == null
                    fun expandItem() {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        when {
                            active.idleTorch -> latest.perform(TorchState.KEY,Control.OPEN,0)
                            pulse!=null -> latest.event(pulse,PulseAction.EXPAND)
                            else -> latest.expand(id)
                        }
                    }
                    val expandable = !active.card && (pulse==null || pulse.notice!=null || pulse.type==Mini.TORCH_ON)
                    if (held && expandable && !ignored && !crossed) {
                        expandItem()
                        return@awaitEachGesture
                    }
                    while (!ignored && !released) track(awaitPointerEvent())
                    if (ignored || active.idleTorch || !current.touch) return@awaitEachGesture
                    when (val swipe=resolveGesture(moved.x,moved.y,elapsed,density,slop,active.sensitivity,crossed || held)) {
                        IslandGesture.LEFT, IslandGesture.RIGHT -> {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            val direction=if (swipe==IslandGesture.LEFT) -1f else 1f
                            releaseOffset=drag
                            if (pulse!=null) {
                                bannerDirection=direction
                                latest.event(pulse,PulseAction.DISMISS)
                            } else dismiss = id to direction
                        }
                        IslandGesture.UP -> when {
                            pulse!=null -> latest.event(pulse,PulseAction.DISMISS)
                            active.card -> latest.expand(null)
                            else -> Unit
                        }
                        IslandGesture.DOWN -> if (expandable) expandItem()
                        IslandGesture.TAP -> when {
                            pulse!=null && active.pulseExpanded -> latest.event(pulse,PulseAction.DISMISS)
                            pulse!=null -> latest.event(pulse,PulseAction.OPEN)
                            active.card -> latest.expand(null)
                            else -> latest.perform(id,Control.OPEN,0)
                        }
                        IslandGesture.CANCEL -> Unit
                    }
                } finally {
                    pressed=null
                    drag=0f
                    if (pulse!=null) latest.event(pulse,PulseAction.UP)
                }
            }
        } finally { pressed=null; drag=0f }
    }
    val target = scene.morph.target
    Box(Modifier.fillMaxSize().clipToBounds().then(gesture)) {
        // Compact glyphs use the same point grid as their wings, including on zoomed displays.
        // Keep the user's screen density for gesture thresholds and the resizable full card.
        val full = scene.pulseExpanded || scene.expanded?.cardStyle() == CardStyle.FULL
        val grid = scene.morph.layout.screen.width / 393f
        val iconScale = min(1f,target.main.box.height/(grid*PillBoundsCalculator.HEIGHT_DP))
        val system = LocalDensity.current
        val density = if (full) {
            // At the smallest height/width presets keep room for the complete transport row.
            val units = minOf(system.density, target.main.box.width/260f,
                (target.main.box.height-scene.morph.header)/92f).coerceAtLeast(.5f)
            Density(units, system.fontScale.coerceAtMost(if (target.main.box.height/units < 145f) 1f else 1.2f))
        } else Density((grid*iconScale).coerceAtLeast(.5f))
        @Composable fun Slot(index: Int, bounds: Bounds, id: String?, content: @Composable () -> Unit) {
            val selected = id != null && id == pressed
            val bounce by animateFloatAsState(if (selected) .96f else 1f,spring(.7f,420f),label="누르기")
            val released by animateFloatAsState(if (selected) drag else 0f,spring(.8f,310f),label="밀기")
            // Measure contents once at their destination. Layer properties follow the same spring as the outline.
            Layout(content = {
                CompositionLocalProvider(LocalDensity provides density) {
                    Box(Modifier.fillMaxSize().clipToBounds(),contentAlignment=Alignment.Center) { content() }
                }
            }) { children, constraints ->
                val child = children.single().measure(Constraints.fixed(bounds.width,bounds.height))
                layout(constraints.maxWidth,constraints.maxHeight) {
                    child.placeWithLayer(0,0) {
                        val f = frame()
                        val b = when (index) { 1 -> f.bubble; 2 -> f.opposite; else -> f.main.box }
                        val direction = dismiss?.takeIf { it.first == id }?.second ?: 0f
                        val progress = if (direction == 0f) 0f else exit.value.coerceIn(0f,1f)
                        val arrival = drop.value
                        alpha = if (b == null) 0f else opacity().coerceIn(0f,1f)*(1-progress)*fade*arrival.coerceIn(0f,1f)
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            val blur = (1f-alpha)*3.dp.toPx()
                            renderEffect = if (blur > .6f && alpha > 0f) BlurEffect(blur,blur) else null
                        } else renderEffect = null
                        if (b != null) {
                            transformOrigin = TransformOrigin.Center
                            val page = scene.expanded!=null && index==0
                            val travel = if (page) bounds.width*.38f else min(bounds.width*.63f,44.dp.toPx())
                            val shift = when {
                                direction!=0f -> releaseOffset
                                scene.pulseClosing && bannerDirection!=0f -> releaseOffset+bannerShift*travel
                                selected -> drag
                                else -> released
                            }
                            translationX = b.centerX-window.left-bounds.width/2f+shift*(1-progress)+
                                (direction*progress+if (page) slide.value else 0f)*travel
                            translationY = b.centerY-window.top-bounds.height/2f+(arrival-1f)*bounds.height*.44f
                            val ratio = min(b.width.toFloat()/bounds.width,b.height.toFloat()/bounds.height)
                            val factor = ratio.coerceIn(0f,1.03f)
                            val pop = if (scene.pulse == null) 1f else 1f+.06f*sin(PI.toFloat()*arrival)
                            scaleX = factor*bounce*(.88f+.12f*alpha)*pop
                            scaleY = scaleX
                            if (index==0 && (scene.torchBanner || scene.torchCompact)) {
                                // Anchor the illuminated lens to the moving left cap throughout contraction.
                                translationX += (bounds.width*scaleX-b.width)*.5f
                            }
                        }
                    }
                }
            }
        }
        val body = if (target.bubble == null) scene.items else scene.items.take(1)
        val expanded = scene.expanded
        val notice = scene.pulse?.notice
        val primary = if (scene.pulse!=null) "pulse" else expanded?.key ?: if (body.size > 1) dismiss?.first ?: pressed ?: body.first().key
            else body.firstOrNull()?.key
        val radius = with(density) { target.main.radius.toDp() }
        CompositionLocalProvider(LocalIslandRadius provides radius) {
            Slot(0,target.main.box,primary) {
                if (scene.torchBanner || scene.torchCompact) {
                    TorchContent(scene.torchCompact || (keepLight && scene.torch.on),scene.torch,
                        scene.pulse?.caption,scene.pulseClosing)
                    return@Slot
                }
                key(expanded?.key,scene.pulse,body.map { it.key to it.face }) {
                    when {
                        expanded!=null -> ExpandedCard(expanded,scene.morph.header,actions,scene.spectrum)
                        scene.pulseExpanded && scene.pulse!=null && notice!=null -> NoticeCard(notice,scene.morph.header,
                            open={ latest.event(scene.pulse,PulseAction.OPEN) },
                            close={ latest.event(scene.pulse,PulseAction.DISMISS) })
                        scene.pulse!=null -> MiniEvent(scene.pulse,scene.morph.layout)
                        body.isNotEmpty() -> IslandContent(body,scene.morph.layout,scene.spectrum)
                        scene.locked -> Box(Modifier.fillMaxSize().padding(start=10.dp),contentAlignment=Alignment.CenterStart) {
                            LockMark(false)
                        }
                    }
                }
            }
        }
        @Composable fun Bubble(index: Int, box: Bounds?) {
            val item = scene.items.getOrNull(index) ?: return
            if (box == null) return
            Slot(index,box,item.key) {
                key(item.key,item.face) { Stagger(105L+35L*(index-1)) { Badge(item,scene.spectrum) } }
            }
        }
        Bubble(1,target.bubble)
        Bubble(2,target.opposite)
    }
}

/** Animate the activity glyph across the app change reported by Android. */
@Composable
internal fun AppHandoff(scene: Scene, window: Bounds) {
    var previous by remember { mutableStateOf(scene) }
    var sprite by remember { mutableStateOf<LiveItem?>(null) }
    var anchor by remember { mutableStateOf(Offset.Zero) }
    val distance=remember { Animatable(0f) }
    val allowed=!scene.locked && !scene.previewing && scene.pulse==null
    val old=previous
    LaunchedEffect(scene.inApp,allowed) {
        if (!allowed || old.locked || old.previewing || old.pulse!=null) {
            sprite=null
            return@LaunchedEffect
        }
        val departing=old.items.firstOrNull { it.key in scene.inApp }
        val arriving=scene.items.firstOrNull { it.key in old.inApp }
        val item=departing ?: arriving ?: run {
            // A cancellation from a different foreground activity must not leave a ghost.
            sprite=null
            return@LaunchedEffect
        }
        val enteringApp=departing!=null
        val source=if (enteringApp) old else scene
        val frame=source.morph.target
        val bubble=when(source.items.indexOf(item)) { 1 -> frame.bubble; 2 -> frame.opposite; else -> null }
        val pill=frame.main.box
        val wing=source.morph.layout.gapStart.coerceIn(pill.left,pill.right)
        anchor=Offset(bubble?.centerX ?: (pill.left+wing)/2f,bubble?.centerY ?: pill.centerY)
        // An immediate trip back retargets the same animation without snapping to an endpoint.
        if (sprite?.key!=item.key) distance.snapTo(if (enteringApp) 0f else 1f)
        sprite=item
        distance.animateTo(if (enteringApp) 1f else 0f,spring(.77f,390f))
        sprite=null
    }
    SideEffect { previous=scene }
    val item=sprite?.takeIf { allowed } ?: return
    val unit=scene.morph.layout.screen.width/393f
    CompositionLocalProvider(LocalDensity provides Density(unit.coerceAtLeast(.5f))) {
        Box(Modifier.size(25.dp).graphicsLayer {
            val p=distance.value.coerceIn(0f,1f)
            translationX=anchor.x-window.left-size.width/2f+p*(window.width/2f-anchor.x)
            translationY=anchor.y-window.top-size.height/2f+p*66f*unit
            scaleX=1f+.72f*p
            scaleY=scaleX
            alpha=(1f-p)*(1f-p)
            val blur=p*unit*1.75f
            renderEffect=if (android.os.Build.VERSION.SDK_INT>=31 && blur>.5f) BlurEffect(blur,blur) else null
        }.clip(RoundedCornerShape(6.dp)).background(islandSurface),contentAlignment=Alignment.Center) {
            if (item.kind==Kind.MEDIA) CoverArt(item) else Badge(item,false)
        }
    }
}
