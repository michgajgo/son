package com.sisland.app.overlay

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.LiveLayout
import com.sisland.app.live.Cover
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.*

private val amber = Color(0xFFFFC054)
private val mint = Color(0xFF64E4A5)
private val lilac = Color(0xFFC1AEFF)
private typealias Action = (String,Control) -> Boolean

@Composable
internal fun IslandContent(items: List<LiveItem>, layout: LiveLayout, left: () -> Int, perform: Action) {
    val transition = remember { Animatable(0f) }
    val contentKey = items.map { it.key to it.face }
    LaunchedEffect(contentKey, items.last().track?.title) {
        transition.snapTo(0f)
        transition.animateTo(1f,spring(dampingRatio = .84f, stiffness = 440f))
    }
    val full = layout.target.box
    val smallSide = min(layout.gapStart - full.left, full.right - layout.gapEnd)
    val together = smallSide < 72f * layout.screen.density / 160f
    val style = Modifier.fillMaxSize().graphicsLayer { alpha = transition.value.coerceIn(0f,1f) }
    // Read the moving origin only in layout. The timer, metadata and actions don't recompose per frame.
    Layout(modifier = style, content = {
        if (together) {
            Strip(items,perform)
        } else if (items.size == 1) {
            val item = items.first()
            Side { Stagger(15) { Identity(item) } }
            Side { Stagger(55) { Status(item,perform) } }
        } else {
            Strip(items.take(1),perform)
            Strip(items.drop(1),perform)
        }
    }) { children, bounds ->
        val w = bounds.maxWidth
        val h = bounds.maxHeight
        val origin = left()
        val a = (layout.gapStart-origin).coerceIn(0,w)
        val b = (layout.gapEnd-origin).coerceIn(a,w)
        val useRight = together && w-b > a
        val first = children.first().measure(Constraints.fixed(if (useRight) w-b else a,h))
        val second = children.getOrNull(1)?.measure(Constraints.fixed(w-b,h))
        layout(w,h) { first.place(if (useRight) b else 0,0); second?.place(b,0) }
    }
}

@Composable
private fun Side(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxSize().clipToBounds().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Label(text: String, color: Color = Color.White, size: Int = 13, modifier: Modifier = Modifier) {
    BasicText(text,modifier,style = TextStyle(color = color,fontWeight = FontWeight.SemiBold,
        fontSize = size.sp,fontFeatureSettings = "tnum"),maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Strip(items: List<LiveItem>,perform: Action) {
    Side {
        for (item in items) key(item.key) {
            when (item.kind) {
                Kind.CALL -> Status(item,perform)
                Kind.PROGRESS -> Readout(item,12)
                Kind.MEDIA -> {
                    if (items.size == 1) {
                        CoverArt(item)
                        Label(item.track?.title ?: "음악",size = 11,modifier = Modifier.weight(1f))
                    }
                    Playback(item,perform)
                }
                else -> {
                    if (items.size == 1) ClockMark()
                    Readout(item,if (items.size == 1) 15 else 12)
                }
            }
        }
    }
}

internal fun name(item: LiveItem) = when(item.face) {
    Face.INCOMING -> "수신 전화"
    Face.CALL -> "통화 중"
    Face.ALARM -> "알람"
    Face.TIMER -> "타이머"
    Face.STOPWATCH -> "스톱워치"
    Face.PROGRESS, Face.RECORD, Face.SCREEN, Face.HOTSPOT -> item.label.ifBlank { "진행 중" }
    else -> "음악"
}

@Composable
private fun RowScope.Identity(item: LiveItem) {
    when (item.kind) {
        Kind.MEDIA -> {
            CoverArt(item, false)
            Label(item.track?.title ?: "음악",size = 12,modifier = Modifier.weight(1f,fill = false))
        }
        Kind.CALL -> Label(name(item),mint)
        Kind.PROGRESS -> Label(name(item),lilac,12)
        else -> { ClockMark(); Label(name(item),amber,12) }
    }
}

@Composable
private fun RowScope.Status(item: LiveItem,perform: Action) {
    when (item.kind) {
        Kind.MEDIA -> {
            if (item.controls.isNotEmpty()) Wave(item.track?.playing == true)
            Playback(item,perform)
        }
        Kind.CALL -> {
            if (item.face == Face.CALL || item.controls.none { it == Control.ANSWER || it == Control.DECLINE }) Readout(item,13)
            for (command in listOf(Control.DECLINE,Control.ANSWER,Control.END)) {
                if (command in item.controls) ActionButton(item.key,command,perform)
            }
        }
        else -> Readout(item,16)
    }
}

@Composable
internal fun Readout(item: LiveItem, size: Int) {
    if (item.kind == Kind.PROGRESS) {
        Label(item.percent?.let { "$it%" } ?: if (item.face == Face.PROGRESS) "진행 중" else name(item),lilac,12)
        return
    }
    val reading = item.clock
    val color = if (item.kind == Kind.CALL) mint else amber
    if (reading == null) { Label(name(item),color,12); return }
    key(reading) {
        val ms by produceState(SystemClock.elapsedRealtime(),reading) {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                value = now
                val wait = reading.nextDelay(now)
                if (wait == 0L) break
                delay(wait)
            }
        }
        val seconds by remember(reading) { derivedStateOf { reading.seconds(ms) } }
        val text = LiveClock.format(seconds)
        Label(if (reading.paused) "Ⅱ $text" else text,color,if (text.length>5) min(size,12) else size)
    }
}

@Composable
internal fun CoverArt(item: LiveItem, waveFallback: Boolean = true) {
    val cover = (item.track?.art as? Cover)?.image
    if (cover == null || cover.isRecycled) {
        if (waveFallback) Wave(item.track?.playing == true)
        return
    }
    Image(remember(cover) { cover.asImageBitmap() },null,
        modifier = Modifier.size(25.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
}

@Composable
private fun ClockMark() {
    Canvas(Modifier.size(15.dp)) {
        drawCircle(amber, size.minDimension*.43f,style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        drawLine(amber,center,center-Offset(0f,size.height*.27f),1.4.dp.toPx(),StrokeCap.Round)
        drawLine(amber,center,center+Offset(size.width*.2f,size.height*.1f),1.4.dp.toPx(),StrokeCap.Round)
    }
}

// A playback indicator, not microphone capture. Animatable is read in the draw phase only.
@Composable
private fun Wave(playing: Boolean) {
    val amplitude = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (!playing) amplitude.animateTo(0f,spring(stiffness=340f))
        else while (isActive) {
            amplitude.animateTo(1f,spring(.76f,245f))
            amplitude.animateTo(.05f,spring(.81f,365f))
            delay(32)
        }
    }
    Canvas(Modifier.size(24.dp,20.dp).graphicsLayer()) {
        for (i in 0..4) {
            val x = size.width*(i+.5f)/5
            val height = if (playing) .16f + .82f * abs(sin(amplitude.value*3.2f+i*1.8f)) else .14f
            val r = size.height * height * .45f
            drawLine(lilac, Offset(x,center.y-r),Offset(x,center.y+r),2.4.dp.toPx(),StrokeCap.Round)
        }
    }
}

@Composable
private fun Playback(item: LiveItem,perform: Action) {
    val command = item.controls.firstOrNull { it == Control.PLAY || it == Control.PAUSE }
    if (command == null) Wave(item.track?.playing == true) else ActionButton(item.key,command,perform)
}

@Composable
private fun ActionButton(id: String,command: Control,perform: Action) {
    val view = LocalView.current
    val label = when(command) {
        Control.PAUSE -> "일시정지"
        Control.PLAY -> "재생"
        Control.ANSWER -> "전화 받기"
        Control.DECLINE -> "수신 거절"
        Control.END -> "통화 종료"
        else -> return
    }
    val bg = when (command) {
        Control.ANSWER -> Color(0xFF1CA861)
        Control.DECLINE, Control.END -> Color(0xFFDF3B48)
        else -> Color(0xFF292833)
    }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Canvas(Modifier.size(38.dp).semantics { contentDescription = label }
        .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
            if (perform(id,command)) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }.padding(4.dp).clip(CircleShape).background(bg)) {
        val d = size.minDimension
        when (command) {
            Control.PLAY -> drawPath(Path().apply {
                moveTo(.39f*d,.29f*d); lineTo(.73f*d,.50f*d); lineTo(.39f*d,.71f*d); close()
            },Color.White)
            Control.PAUSE -> for (i in 0..1) drawRoundRect(Color.White,
                Offset((.34f+.21f*i)*d,.31f*d),Size(.11f*d,.38f*d),CornerRadius(d*.025f))
            else -> {
                val answer = command == Control.ANSWER
                val a = if (answer) Offset(.30f*d,.32f*d) else Offset(.28f*d,.56f*d)
                val b = if (answer) Offset(.68f*d,.70f*d) else Offset(.72f*d,.56f*d)
                drawPath(Path().apply {
                    moveTo(a.x,a.y);quadraticTo(if (answer) d*.29f else d*.5f,if (answer) d*.65f else d*.31f,b.x,b.y)
                }, Color.White,style = androidx.compose.ui.graphics.drawscope.Stroke(d*.09f,cap = StrokeCap.Round))
                drawCircle(Color.White,.086f*d,a); drawCircle(Color.White,.086f*d,b)
            }
        }
    }
}
