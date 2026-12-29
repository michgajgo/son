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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import com.sisland.app.state.CardStyle
import com.sisland.app.state.cardStyle
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.Box as Bounds
import com.sisland.app.geometry.Frame
import kotlinx.coroutines.delay
import kotlin.math.*

// A smooth cubic approximation of a superellipse. Use the same path for hit testing.
internal fun android.graphics.Path.outline(frame: Frame, window: Bounds) {
    rewind()
    val b = frame.main.box
    val l = (b.left-window.left).toFloat()
    val t = (b.top-window.top).toFloat()
    val r = l+b.width
    val d = t+b.height
    val a = frame.main.radius
    // Circular caps on a compact pill, softer continuous corners as it opens.
    val squareness = (1f - 2f*a / min(b.width,b.height).coerceAtLeast(1)).coerceIn(0f,1f)
    val k = a*(.55228475f + .18f*(squareness*2).coerceAtMost(1f))
    moveTo(l+a,t)
    lineTo(r-a,t)
    cubicTo(r-a+k,t,r,t+a-k,r,t+a)
    lineTo(r,d-a)
    cubicTo(r,d-a+k,r-a+k,d,r-a,d)
    lineTo(l+a,d)
    cubicTo(l+a-k,d,l,d-a+k,l,d-a)
    lineTo(l,t+a)
    cubicTo(l,t+a-k,l+a-k,t,l+a,t)
    close()
    fun circle(box: Bounds?) {
        if (box != null) addCircle(box.centerX-window.left,box.centerY-window.top,
            min(box.width,box.height)/2f,android.graphics.Path.Direction.CW)
    }
    circle(frame.bubble)
    circle(frame.opposite)
}

internal fun DrawScope.drawIsland(frame: Frame,window: Bounds,cache: android.graphics.Path) {
    cache.outline(frame,window)
    val shape = cache.asComposePath()
    drawPath(shape,Color.Black)
    drawPath(shape,Color.White.copy(alpha=.075f),style=Stroke(1f))
    fun bridge(bubble: Bounds?) {
        if (bubble == null) return
        val m = frame.main.box
        val dir = if (bubble.centerX > m.centerX) 1f else -1f
        val edge = (if (dir>0) m.right else m.left) - window.left
        val radius = min(bubble.height,bubble.width)/2f
        val cx = bubble.centerX-window.left
        val cy = bubble.centerY-window.top
        val gap = (cx-edge)*dir-radius
        val stretch = (1f-gap/5.8.dp.toPx()).coerceIn(0f,1f)
        if (stretch == 0f || abs(bubble.centerY-m.centerY)>radius) return
        val x = edge-dir*min(radius*.78f,frame.main.radius)
        val end = cx-dir*radius*.35f
        val h = radius*.76f*stretch
        val near = (x*2+end)/3
        val far = (x+end*2)/3
        drawPath(Path().apply {
            moveTo(x,cy-h)
            cubicTo(near,cy-h*.08f,far,cy-h*.08f,end,cy-h)
            lineTo(end,cy+h)
            cubicTo(far,cy+h*.08f,near,cy+h*.08f,x,cy+h)
            close()
        },Color.Black)
    }
    bridge(frame.bubble)
    bridge(frame.opposite)
}

@Composable
internal fun Stagger(wait: Long,content: @Composable RowScope.() -> Unit) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(wait+24); phase.animateTo(1f,spring(.82f,235f)) }
    Row(Modifier.graphicsLayer {
        alpha = phase.value.coerceIn(0f,1f)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val blur = (1f-alpha)*3.2.dp.toPx()
            renderEffect = if (blur > .6f) BlurEffect(blur,blur) else null
        }
        scaleX = .85f+phase.value*.15f
        scaleY = scaleX
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp),content=content)
}

@Composable
internal fun MorphContent(scene: Scene, window: Bounds, frame: () -> Frame, actions: Interactions, opacity: () -> Float) {
    val view = LocalView.current
    val current by rememberUpdatedState(scene)
    val origin by rememberUpdatedState(window)
    var pressed by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableFloatStateOf(0f) }
    val ids = scene.items.map { it.key }
    var dismiss by remember(ids,scene.expanded?.key) { mutableStateOf<Pair<String,Float>?>(null) }
    val exit = remember(ids,scene.expanded?.key) { Animatable(0f) }
    LaunchedEffect(dismiss) {
        val (key,_) = dismiss ?: return@LaunchedEffect
        exit.animateTo(1f,spring(.79f,240f,visibilityThreshold=.05f))
        actions.hide(key)
        dismiss = null
        exit.snapTo(0f)
    }
    val gesture = if (!scene.touch) Modifier else Modifier.pointerInput(scene.sensitivity,scene.expanded?.key,scene.items.map { it.key }) {
        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed=false)
                val active = current
                val index = frame().indexAt(origin.left+down.position.x,active.items.size)
                val item = active.expanded ?: active.items.getOrNull(index) ?: return@awaitEachGesture
                if (down.isConsumed || dismiss != null) return@awaitEachGesture
                pressed = item.key
                var moved = Offset.Zero
                var ignored = false
                var released = false
                val slop = viewConfiguration.touchSlop
                val threshold = 38.dp.toPx()*100f/active.sensitivity.coerceIn(60,160)
                val stationary = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis.coerceAtMost(350L)) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val e = event.changes.firstOrNull { it.id == down.id }
                        if (e == null || e.isConsumed || event.changes.size > 1) { ignored=true; break }
                        moved = e.position-down.position
                        released = !e.pressed
                        if (released || moved.getDistance()>slop) break
                    }
                    true
                } == null
                if (!ignored && stationary && active.expanded==null) {
                    pressed = null
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    actions.expand(item.key)
                    return@awaitEachGesture
                }
                // A slow drag must never be reclassified as a long press.
                val dragging = !released
                while (!ignored && !released) {
                    val event = awaitPointerEvent()
                    val e = event.changes.firstOrNull { it.id == down.id }
                    if (e == null || e.isConsumed || event.changes.size > 1) { ignored=true; break }
                    moved = e.position-down.position
                    released = !e.pressed
                    drag = moved.x / (2f+abs(moved.x)/threshold)
                }
                pressed = null
                drag = 0f
                when {
                    ignored -> Unit
                    moved.y < -threshold && abs(moved.y)>abs(moved.x) && active.expanded!=null -> {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.expand(null)
                    }
                    abs(moved.x)>threshold && abs(moved.x)>abs(moved.y) -> {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        dismiss = item.key to sign(moved.x)
                    }
                    !dragging && moved.getDistance()<=slop && active.expanded==null -> actions.perform(item.key,Control.OPEN,0)
                }
            }
        } finally { pressed=null; drag=0f }
    }
    val target = scene.morph.target
    Box(Modifier.fillMaxSize().clipToBounds().then(gesture)) {
        // Compact glyphs use the same point grid as their wings, including on zoomed displays.
        // Keep the user's screen density for gesture thresholds and the resizable full card.
        val full = scene.expanded?.cardStyle() == CardStyle.FULL
        val grid = scene.morph.layout.screen.width / 393f
        val iconScale = min(1f,target.main.box.height/(grid*36.67f))
        val density = if (full) LocalDensity.current else Density((grid*iconScale).coerceAtLeast(.5f))
        @Composable fun Slot(index: Int, bounds: Bounds, id: String?, content: @Composable () -> Unit) {
            val selected = id != null && id == pressed
            val bounce by animateFloatAsState(if (selected) .96f else 1f,spring(.7f,420f),label="누르기")
            val shift by animateFloatAsState(if (selected) drag else 0f,spring(.72f,410f),label="밀기")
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
                        alpha = if (b == null) 0f else opacity().coerceIn(0f,1f)*(1-progress)
                        if (scene.expanded != null && android.os.Build.VERSION.SDK_INT >= 31) {
                            val blur = (1f-alpha)*3.dp.toPx()
                            renderEffect = if (blur > .6f && alpha > 0f) BlurEffect(blur,blur) else null
                        } else renderEffect = null
                        if (b != null) {
                            transformOrigin = TransformOrigin.Center
                            translationX = b.centerX-window.left-bounds.width/2f+shift+direction*progress*22.dp.toPx()
                            translationY = b.centerY-window.top-bounds.height/2f
                            val ratio = min(b.width.toFloat()/bounds.width,b.height.toFloat()/bounds.height)
                            val factor = if (index == 0) ratio.coerceIn(.84f,1.02f) else ratio.coerceIn(0f,1.03f)
                            scaleX = factor*bounce
                            scaleY = factor*bounce
                        }
                    }
                }
            }
        }
        val body = if (target.bubble == null) scene.items else scene.items.take(1)
        val expanded = scene.expanded
        val primary = expanded?.key ?: if (body.size > 1) dismiss?.first ?: pressed ?: body.first().key
            else body.firstOrNull()?.key
        Slot(0,target.main.box,primary) {
            key(expanded?.key,scene.pulse,body.map { it.key to it.face }) {
                when {
                    expanded!=null -> ExpandedCard(expanded,scene.morph.header,actions)
                    scene.pulse!=null -> MiniEvent(scene.pulse,scene.morph.layout)
                    body.isNotEmpty() -> IslandContent(body,scene.morph.layout,scene.spectrum)
                    scene.locked -> Box(Modifier.fillMaxSize().padding(start=10.dp),contentAlignment=Alignment.CenterStart) {
                        LockMark(false)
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
