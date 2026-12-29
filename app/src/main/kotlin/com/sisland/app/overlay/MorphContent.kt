package com.sisland.app.overlay

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.Frame
import com.sisland.app.state.*
import kotlinx.coroutines.delay
import kotlin.math.*

internal fun DrawScope.drawIsland(frame: Frame, active: Boolean) {
    val origin = frame.bounds
    val m = frame.main.box
    val start = Offset((m.left-origin.left).toFloat(),(m.top-origin.top).toFloat())
    val extent = Size(m.width.toFloat(),m.height.toFloat())
    val radius = CornerRadius(frame.main.radius)
    val edge = Color.White.copy(alpha = .19f)
    val stroke = Stroke(.85.dp.toPx())
    drawRoundRect(Color.Black,start,extent,radius)
    if (active) drawRoundRect(edge,start,extent,radius,style=stroke)
    val bubble = frame.bubble ?: return
    val c = Offset(bubble.centerX-origin.left,bubble.centerY-origin.top)
    val r = min(bubble.width,bubble.height)*.5f
    val dir = if (bubble.centerX > m.centerX) 1f else -1f
    val end = if (dir > 0) start.x+extent.width else start.x
    val gap = (c.x-end)*dir-r
    val stretch = (1f-gap/5.7.dp.toPx()).coerceIn(0f,1f)
    if (stretch > 0 && r > 0 && abs(c.y-(start.y+extent.height/2)) < r) {
        val x = end - dir*min(r*.7f,frame.main.radius*.75f)
        val z = c.x-dir*r*.34f
        val y = c.y
        val k = r*.72f*stretch
        val near = (x*2+z)/3
        val far = (x+z*2)/3
        val bridge = Path().apply {
            moveTo(x,y-k)
            cubicTo(near,y-k*.08f,far,y-k*.08f,z,y-k)
            lineTo(z,y+k)
            cubicTo(far,y+k*.08f,near,y+k*.08f,x,y+k)
            close()
        }
        drawPath(bridge,Color.Black)
    }
    drawCircle(Color.Black,r,c)
    if (gap>0) drawCircle(edge,r,c,style=stroke)
}

@Composable
internal fun Stagger(wait: Long,content: @Composable RowScope.() -> Unit) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(wait); phase.animateTo(1f,spring(.78f,440f)) }
    Row(Modifier.graphicsLayer {
        alpha = phase.value.coerceIn(0f,1f)
        scaleX = .86f+phase.value*.14f; scaleY = scaleX
        if (Build.VERSION.SDK_INT>=31) {
            val blur = (1-alpha)*3.dp.toPx()
            renderEffect = if (blur>.35f) BlurEffect(blur,blur) else null
        }
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp),content=content)
}

@Composable
internal fun MorphContent(scene: Scene, frame: () -> Frame, actions: Interactions) {
    val view = LocalView.current
    val current by rememberUpdatedState(scene)
    val gesture = if (!scene.touch) Modifier else Modifier.pointerInput(scene.sensitivity,scene.expanded?.key,scene.items.map { it.key },scene.pulse) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed=false)
            val initial = down.position
            val active = current
            val target = frame()
            val x = target.bounds.left+initial.x
            val inBubble = target.bubble?.let { x >= it.left && x <= it.right } == true
            val chosen = when {
                active.expanded != null -> active.expanded
                inBubble -> active.items.lastOrNull()
                x >= active.morph.layout.gapEnd && active.items.size>=2 && (active.items.size>2 || target.bubble==null) -> active.items[1]
                else -> active.items.firstOrNull()
            }
            var moved = Offset.Zero
            var consumed = down.isConsumed
            val finished = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val e = awaitPointerEvent()
                    val change = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) consumed=true
                    moved = change.position-initial
                    if (!change.pressed) break
                    if (moved.getDistance()>viewConfiguration.touchSlop) {
                        while (true) {
                            val drag = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            moved = drag.position-initial
                            if (drag.isConsumed) consumed=true
                            if (!drag.pressed) break
                        }
                        break
                    }
                }
                true
            }
            val threshold = 38.dp.toPx()*100f/active.sensitivity
            when {
                consumed -> Unit
                finished == null && moved.getDistance()<=viewConfiguration.touchSlop && chosen!=null && active.expanded==null -> {
                    down.consume(); view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); actions.expand(chosen.key)
                }
                moved.y < -threshold && abs(moved.y)>abs(moved.x) -> {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); actions.expand(null)
                }
                abs(moved.x)>threshold && active.items.size>1 -> {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); actions.swipe(if (moved.x<0) 1 else -1)
                }
                finished!=null && moved.getDistance()<=viewConfiguration.touchSlop && active.expanded==null -> {
                    if (chosen==null) actions.expand(null) else actions.perform(chosen.key,Control.OPEN,0)
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().then(gesture)) {
        AnimatedContent(scene, modifier=Modifier.fillMaxSize(),
            contentKey = { listOf(it.items.map { item -> item.key to item.face },it.expanded?.key,it.pulse,it.morph.target.bubble!=null) },
            transitionSpec = { (fadeIn(spring(.88f,520f))+scaleIn(spring(.84f,550f),initialScale=.9f)) togetherWith
                (fadeOut(spring(.96f,900f))+scaleOut(spring(.95f,800f),targetScale=.91f)) using null },
            label="활동 전환") { active ->
            when {
                active.expanded!=null -> ExpandedCard(active.expanded,active.morph.header,actions)
                active.pulse!=null -> MiniEvent(active.pulse,active.morph.layout.gapEnd-active.morph.layout.gapStart)
                active.items.isNotEmpty() -> SplitContent(active,frame,actions)
                else -> Spacer(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun SplitContent(scene: Scene,frame: () -> Frame,actions: Interactions) {
    val split = scene.morph.target.bubble!=null
    val body = if (split) scene.items.dropLast(1) else scene.items
    Layout(content = {
        IslandContent(body,scene.morph.layout,{ frame().main.box.left }) { key,control -> actions.perform(key,control,0) }
        if (split) Box(Modifier.fillMaxSize().clipToBounds(),contentAlignment=Alignment.Center) {
            Stagger(75) {
                val item = scene.items.last()
                when(item.kind) {
                    Kind.MEDIA -> CoverArt(item)
                    Kind.PROGRESS -> BasicText(item.percent?.let { "$it%" } ?: "진행",style=TextStyle(color=Color.White,fontSize=10.sp))
                    else -> Readout(item,10)
                }
            }
        }
    },modifier=Modifier.fillMaxSize()) { children, constraints ->
        val f = frame()
        val m = f.main.box
        val b = f.bubble
        val origin = f.bounds
        val first = children[0].measure(Constraints.fixed(m.width,m.height))
        val second = children.getOrNull(1)?.measure(Constraints.fixed(b?.width ?: 0,b?.height ?: 0))
        layout(constraints.maxWidth,constraints.maxHeight) {
            first.place(m.left-origin.left,m.top-origin.top)
            if (b!=null) second?.place(b.left-origin.left,b.top-origin.top)
        }
    }
}

@Composable
private fun MiniEvent(pulse: Pulse,gap: Int) {
    val shake = remember { Animatable(0f) }
    val bell = pulse.type in listOf(Mini.VIBRATE,Mini.SOUND,Mini.SILENT)
    if (bell) LaunchedEffect(pulse) {
        shake.snapTo(-25f); shake.animateTo(0f,spring(.19f,650f))
    }
    val tint = when(pulse.type) {
        Mini.LOW,Mini.SILENT,Mini.SCREEN,Mini.RECORD -> Color(0xFFFF676F)
        Mini.CHARGE,Mini.HEADSET -> Color(0xFF54E795)
        else -> Color(0xFFBBC7FF)
    }
    Row(Modifier.fillMaxSize().padding(horizontal=11.dp),verticalAlignment=Alignment.CenterVertically) {
        BasicText(pulse.caption,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=TextStyle(color=Color.White,fontSize=12.sp,fontWeight=FontWeight.Bold))
        Spacer(Modifier.width(with(androidx.compose.ui.platform.LocalDensity.current) { gap.toDp() }))
        Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
            Stagger(40) {
                Canvas(Modifier.size(21.dp).graphicsLayer { rotationZ = shake.value }) {
                    if (bell) {
                        val d = size.width
                        val bellPath = Path().apply {
                            moveTo(.12f*d,.74f*d); cubicTo(.32f*d,.6f*d,.09f*d,.13f*d,.5f*d,.13f*d)
                            cubicTo(.91f*d,.13f*d,.68f*d,.6f*d,.88f*d,.74f*d); close()
                        }
                        drawPath(bellPath,tint); drawCircle(tint,.085f*d,Offset(.5f*d,.86f*d))
                    } else {
                        drawCircle(tint.copy(.24f),style=Stroke(2.dp.toPx()))
                        drawArc(tint,-90f,(pulse.level ?: 100)*3.6f,false,style=Stroke(2.dp.toPx(),cap=StrokeCap.Round))
                    }
                }
                pulse.level?.let { BasicText("$it%",style=TextStyle(color=tint,fontSize=12.sp)) }
            }
        }
    }
}
