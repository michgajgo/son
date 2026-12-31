package com.sisland.app.overlay

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.LiveLayout
import com.sisland.app.live.Cover
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.*

internal val LocalIslandRadius = compositionLocalOf { 18.5.dp }
internal val secondaryInk = Color.White.copy(alpha = .62f)

@Composable
internal fun concentric(padding: Dp) = RoundedCornerShape(maxOf(8.dp, LocalIslandRadius.current - padding))

internal val islandSurface = Color.Black
internal val statusPlate = Color.White.copy(alpha = .14f)
internal val statusText = Color.White
internal val statusDarkText = Color(0xFF172938)
internal val amber = Color(0xFFFF9F0A)
internal val mint = Color(0xFF30D158)
internal val lilac = Color(0xFF0A84FF)
internal val coral = Color(0xFFFF453A)

@Composable
internal fun Wings(layout: LiveLayout, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Layout(modifier=Modifier.fillMaxSize(),content={
        // Measure the whole icon/number pair before scaling narrow wings to fit.
        @Composable fun wing(content: @Composable () -> Unit) {
            Layout(content={ Box(contentAlignment=Alignment.Center) { content() } }) { nodes, constraints ->
                val child=nodes.single().measure(Constraints(maxWidth=layout.screen.width,maxHeight=constraints.maxHeight))
                val scale=minOf(1f,constraints.maxWidth.toFloat()/child.width.coerceAtLeast(1))
                layout(constraints.maxWidth,constraints.maxHeight) {
                    child.placeWithLayer((constraints.maxWidth-child.width)/2,(constraints.maxHeight-child.height)/2) {
                        scaleX=scale
                        scaleY=scale
                    }
                }
            }
        }
        wing(left)
        wing(right)
    }) { children, bounds ->
        val w = bounds.maxWidth
        val h = bounds.maxHeight
        val origin = layout.target.box.left
        val a = (layout.gapStart-origin).coerceIn(0,w)
        val b = (layout.gapEnd-origin).coerceIn(a,w)
        val first = children[0].measure(Constraints.fixed(a,h))
        val second = children[1].measure(Constraints.fixed(w-b,h))
        layout(w,h) { first.place(0,0); second.place(b,0) }
    }
}

@Composable
internal fun IslandContent(items: List<LiveItem>, layout: LiveLayout, spectrum: Boolean) {
    val item = items.first()
    val now = clockTime(item.clock)
    val starting = item.face == Face.SCREEN && item.clock?.countdown == true && item.compactValue(now) != null
    Wings(layout, {
        Stagger(15) {
            if (items.size > 1) Badge(item,spectrum)
            else when (item.kind) {
                Kind.MEDIA -> CoverArt(item)
                Kind.CALL -> {
                    val room = (layout.gapStart - layout.target.box.left) * 393f / layout.screen.width
                    Phone(if (room < 50) 10 else 12)
                    item.compactValue(now)?.let { Number(it,mint, if (room < 50) 8 else 10) }
                }
                Kind.TIMER -> Ring(item,now)
                else -> when (item.face) {
                    Face.TORCH -> TorchIcon(true,28.dp)
                    Face.RECORD -> RecordingTrace(Modifier.size(32.dp,16.dp))
                    Face.SCREEN -> if (starting) Canvas(Modifier.size(17.dp)) {
                        drawCircle(Color.White, size.minDimension*.42f,style=Stroke(2.2.dp.toPx()))
                    } else BreathingDot(coral)
                    else -> Signal(item)
                }
            }
        }
    }, {
        Stagger(55) {
            if (items.size > 1) {
                for (other in items.drop(1)) key(other.key) { Badge(other,spectrum) }
            } else when {
                item.kind == Kind.CALL -> RecordingTrace(Modifier.size(28.dp,12.dp),mint)
                item.face == Face.TORCH -> Unit
                item.kind == Kind.MEDIA -> MusicWave(item, spectrum)
                item.kind == Kind.TIMER && item.face != Face.ALARM -> TimerNumber(item,now,14)
                item.compactValue(now) != null -> Number(item.compactValue(now)!!,if (starting) Color.White else tint(item),14)
                item.kind == Kind.PROGRESS -> BreathingDot(tint(item))
            }
        }
    })
}

@Composable
internal fun Badge(item: LiveItem,spectrum: Boolean) {
    val now = clockTime(item.clock)
    val number = item.compactValue(now)
    when (item.kind) {
        Kind.MEDIA -> Box(contentAlignment=Alignment.BottomCenter) {
            CoverArt(item)
            Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(.68f))) {
                MusicWave(item, spectrum, small = true)
            }
        }
        Kind.TIMER -> if (item.face == Face.ALARM) Ring(item,now,21) else {
            Column(horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(1.dp)) {
                Ring(item,now,14)
                TimerNumber(item,now,9)
            }
        }
        Kind.CALL -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Phone(13)
            if (number!=null) Number(number,mint,9)
        }
        else -> if (number == null) Signal(item) else Box(contentAlignment=Alignment.Center) {
            if (item.percent!=null) Ring(item,now,32)
            Number(number,lilac,9)
        }
    }
}

@Composable
internal fun TimerNumber(item: LiveItem, now: Long, sp: Int) {
    val value=item.compactValue(now)
    val text=value ?: if (sp<12) "시계" else if (sp>20) "시계에서 확인" else "시계 열기"
    // The outline can be moving while the timer ticks. Keep the readout steady within it.
    BasicText(text,modifier=if (value==null) Modifier.semantics { contentDescription="시간을 확인할 수 없어요" } else Modifier,
        style=TextStyle(color=amber,fontWeight=FontWeight.SemiBold,
            fontSize=(when { value==null -> minOf(sp,12).toFloat(); text.length>7 -> sp*.69f
                text.length>5 -> sp*.8f; else -> sp.toFloat() }).sp,fontFeatureSettings="tnum"),
        maxLines=1,softWrap=false)
}

private fun tint(item: LiveItem) = when(item.face) {
    Face.INCOMING, Face.CALL -> mint
    Face.TIMER, Face.STOPWATCH, Face.ALARM -> amber
    Face.SCREEN, Face.RECORD -> coral
    Face.HOTSPOT -> Color(0xFF0A84FF)
    else -> lilac
}

@Composable
internal fun Number(value: String,color: Color,sp: Int) {
    AnimatedContent(targetState=value,transitionSpec={
        (slideInVertically(spring(.71f,410f)) { it } + fadeIn(spring(.71f,410f))) togetherWith
            (slideOutVertically(spring(.71f,410f)) { -it } + fadeOut(spring(.71f,410f))) using null
    },modifier=Modifier.clipToBounds(),label="숫자") { number ->
        BasicText(number,style=TextStyle(color=color,fontWeight=FontWeight.SemiBold,
            fontSize=(if (number.length>5) sp*.83f else sp.toFloat()).sp,fontFeatureSettings="tnum"),
            maxLines=1,softWrap=false)
    }
}

@Composable
internal fun clockTime(reading: ClockReading?): Long {
    val now by produceState(SystemClock.elapsedRealtime(),reading) {
        if (reading == null) return@produceState
        while (isActive) {
            value = SystemClock.elapsedRealtime()
            val wait = reading.nextDelay(value)
            if (wait == 0L) break
            delay(wait)
        }
    }
    return now
}

@Composable
internal fun Readout(item: LiveItem, size: Int) {
    val now = clockTime(item.clock)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        when (item.kind) {
            Kind.TIMER -> Ring(item,now,26)
            Kind.CALL -> Phone()
            else -> Signal(item)
        }
        item.compactValue(now)?.let { Number(it,tint(item),size) }
    }
}

@Composable
internal fun CoverArt(item: LiveItem, diameter: Int = 25) {
    val cover = (item.track?.art as? Cover)?.image
    val modifier = Modifier.size(diameter.dp).clip(concentric(if (diameter <= 25) 10.dp else 19.dp))
    if (item.key == previewMusic.key) {
        Canvas(modifier.background(Brush.linearGradient(listOf(Color(0xFFF59C8A),Color(0xFF895CEF),Color(0xFF122453))))) {
            drawCircle(Color(0xFFFFF4CB), size.minDimension*.18f, Offset(size.width*.64f, size.height*.35f))
            drawPath(Path().apply {
                moveTo(0f,size.height*.8f)
                lineTo(size.width*.35f,size.height*.45f)
                lineTo(size.width*.63f,size.height*.7f)
                lineTo(size.width,size.height*.49f)
                lineTo(size.width,size.height)
                lineTo(0f,size.height)
                close()
            },Color(0xFF25245A))
        }
    } else if (cover == null || cover.isRecycled) {
        Canvas(modifier.background(Color(0xFF242329))) {
            drawCircle(Color(0xFF46424F),size.minDimension*.37f)
            drawCircle(lilac,size.minDimension*.13f)
            drawCircle(Color.Black,size.minDimension*.05f)
        }
    } else Image(remember(cover) { cover.asImageBitmap() },null,modifier,contentScale=ContentScale.Crop)
}

@Composable
private fun Ring(item: LiveItem,now: Long,diameter: Int = 20) {
    val seconds = item.clock?.seconds(now)
    val ended = item.face==Face.TIMER && seconds==0L
    val fraction = when {
        item.percent!=null -> (item.percent ?: 0)/100f
        seconds == null -> 1f
        item.face == Face.STOPWATCH -> (seconds%60)/60f
        else -> seconds.toFloat()/(item.durationSec ?: seconds).coerceAtLeast(1L)
    }.coerceIn(0f,1f)
    val arc by animateFloatAsState(fraction,spring(.72f,390f),label="남은 시간")
    val blink = remember { Animatable(1f) }
    LaunchedEffect(ended) {
        blink.snapTo(1f)
        if (ended) repeat(4) {
            blink.animateTo(.3f,spring(.71f,390f))
            blink.animateTo(1f,spring(.71f,390f))
        }
    }
    Canvas(Modifier.size(diameter.dp).graphicsLayer { alpha=blink.value }) {
        val color = tint(item)
        val line = Stroke(1.8.dp.toPx(),cap=StrokeCap.Round)
        val r = (size.minDimension-line.width).coerceAtLeast(0f)/2
        drawCircle(color.copy(.25f),r,style=line)
        drawArc(color,-90f,if (ended) 360f else arc*360f,false,center-Offset(r,r),Size(2*r,2*r),style=line)
        if (item.kind==Kind.TIMER) {
            val theta = arc*2f*PI.toFloat()
            drawLine(color,center,center+Offset(sin(theta),-cos(theta))*r*.56f,line.width,StrokeCap.Round)
            drawCircle(color,line.width*.65f)
        }
    }
}

@Composable
private fun Phone(diameter: Int = 19) {
    Canvas(Modifier.size(diameter.dp)) {
        val d = size.minDimension
        val p = Path().apply {
            moveTo(.1f*d,.1f*d)
            lineTo(.32f*d,.08f*d)
            lineTo(.42f*d,.33f*d)
            lineTo(.3f*d,.45f*d)
            quadraticTo(.39f*d,.61f*d,.55f*d,.7f*d)
            lineTo(.67f*d,.58f*d)
            lineTo(.92f*d,.68f*d)
            lineTo(.9f*d,.9f*d)
            cubicTo(.62f*d,1.04f*d,-.04f*d,.38f*d,.1f*d,.1f*d)
            close()
        }
        drawPath(p,mint)
    }
}

@Composable
internal fun BreathingDot(color: Color) {
    val phase = rememberInfiniteTransition(label="신호")
    val alpha by phase.animateFloat(.35f,1f,infiniteRepeatable(tween(950),RepeatMode.Reverse),label="호흡")
    Canvas(Modifier.size(14.dp)) {
        drawCircle(color.copy(alpha*.24f))
        drawCircle(color.copy(alpha),size.minDimension*.31f)
    }
}

@Composable
private fun Signal(item: LiveItem) {
    when {
        item.face == Face.TORCH -> TorchIcon(true,28.dp)
        item.face != Face.PROGRESS -> BreathingDot(tint(item))
        item.percent != null -> Ring(item,0)
        else -> Canvas(Modifier.size(17.dp)) {
            val d = size.minDimension
            if (item.navigation) drawPath(Path().apply {
                moveTo(d,0f); lineTo(d*.61f,d); lineTo(d*.46f,d*.54f); lineTo(0f,d*.4f); close()
            },lilac)
            else {
                drawRoundRect(lilac,cornerRadius=CornerRadius(d*.18f))
                drawLine(Color.Black,Offset(d*.43f,0f),Offset(d*.43f,d*.39f),d*.14f)
            }
        }
    }
}

/** Decorative recording/activity indicator. No call or microphone audio is sampled. */
@Composable
internal fun RecordingTrace(modifier: Modifier, color: Color = coral) {
    val transition = rememberInfiniteTransition(label="파형")
    val phase by transition.animateFloat(0f,2f*PI.toFloat(),
        infiniteRepeatable(tween(1600,easing=LinearEasing)),label="흐름")
    Canvas(modifier) {
        val step = 2.6.dp.toPx()
        val n = (size.width/step).toInt().coerceIn(2,128)
        for (i in 0 until n) {
            val x = (i+.5f)*size.width/n
            val h = size.height*(.05f+.34f*abs(sin(phase+i*.71f)*cos(phase*2-i*.33f)))
            drawLine(color,Offset(x,center.y-h),Offset(x,center.y+h),1.45.dp.toPx(),StrokeCap.Round)
        }
    }
}
