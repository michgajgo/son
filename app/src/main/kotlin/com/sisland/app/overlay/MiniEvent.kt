package com.sisland.app.overlay

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.geometry.LiveLayout
import com.sisland.app.state.*
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun LockMark(open: Boolean) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(open) {
        if (open) delay(120)
        phase.animateTo(if (open) 1f else 0f,spring(.8f,210f))
    }
    Canvas(Modifier.size(18.dp)) {
        scale(size.minDimension/24f,pivot=Offset.Zero) {
            drawRoundRect(Color.White,Offset(4f,10f),Size(16f,12f),CornerRadius(3f))
            val p = phase.value
            val latch = Path().apply {
                moveTo(7f,11f)
                lineTo(7f,7f)
                cubicTo(7f,1f,17f-17f*p,1f,17f-17f*p,7f)
                lineTo(17f-17f*p,11f-3*p)
            }
            drawPath(latch,Color.White,style=Stroke(2.7f,cap=StrokeCap.Round))
        }
    }
}

@Composable
private fun Caption(text: String, color: Color) {
    BasicText(text,maxLines=1,overflow=TextOverflow.Ellipsis,
        style=TextStyle(color=color,fontWeight=FontWeight.Medium,fontSize=13.sp))
}

/** Swap the captions in place so a longer translation never pushes an icon off its wing. */
@Composable
private fun FlipLabel(before: String, after: String, start: Color, end: Color, phase: () -> Float) {
    Box(contentAlignment=Alignment.Center) {
        listOf(false,true).forEach { incoming ->
            Box(Modifier.graphicsLayer {
                val t=phase()
                alpha=if (incoming) t else 1f-t
                translationY=(if (incoming) 1f-t else -t)*size.height*.48f
                scaleX=.85f+.15f*alpha
                scaleY=scaleX
            }) { Caption(if (incoming) after else before,if (incoming) end else start) }
        }
    }
}

@Composable
internal fun TorchContent(on: Boolean, caption: String?, closing: Boolean) {
    val time=remember(on) { Animatable(if (caption==null) 800f else 0f) }
    LaunchedEffect(time) { if (time.value<800f) time.animateTo(800f,tween(800,easing=LinearEasing)) }
    val fade by animateFloatAsState(if (closing) 0f else 1f,tween(105),label="손전등 글자")
    Row(Modifier.fillMaxSize().padding(start=6.dp,end=18.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        TorchIcon(on,34.dp) { EventMotion.torch(time.value,on) }
        if (caption!=null) Box(Modifier.graphicsLayer { alpha=fade }) {
            FlipLabel(if (on) "끔" else "켬",caption,if (on) Color.LightGray else Color.White,
                if (on) Color.White else Color.LightGray) { EventMotion.label(time.value,on) }
        }
    }
}

@Composable
internal fun TorchIcon(on: Boolean, diameter: Dp, level: () -> Float = { if (on) 1f else 0f }) {
    Canvas(Modifier.size(diameter)) {
        scale(size.minDimension/34f,pivot=Offset.Zero) {
            val p=level().coerceIn(0f,1f)
            val ink=lerp(Color(0xFF83838B),Color(0xFFFCFCFF),p)
            if (p>0f) {
                val lamp=Offset(17f,8.7f)
                val radius=9f+7f*p
                scale(1.15f,.73f,lamp) {
                    drawCircle(Brush.radialGradient(listOf(Color.White,Color(0xE5E9E5FF),
                        Color(0x617C64DF),Color.Transparent),lamp,radius),radius,lamp,p)
                }
                drawRoundRect(Color.White.copy(alpha=p),Offset(11.4f,7.5f),Size(11.2f,1.8f),CornerRadius(1f))
            }
            drawRoundRect(ink,Offset(11.6f,9.9f),Size(10.8f,3.6f),CornerRadius(.9f))
            drawPath(Path().apply {
                moveTo(11.7f,14.4f); lineTo(22.3f,14.4f); lineTo(20f,18.3f)
                lineTo(20f,27.4f); cubicTo(20f,30f,14f,30f,14f,27.4f); lineTo(14f,18.3f); close()
            },ink)
            drawRoundRect(Color(0xFF47474F),Offset(15.65f,18.9f),Size(2.7f,4.3f),CornerRadius(1.4f))
            drawCircle(ink,1f,Offset(17f,22f-1.6f*p))
        }
    }
}

@Composable
private fun SoundEvent(pulse: Pulse, layout: LiveLayout) {
    val time=remember(pulse) { Animatable(0f) }
    LaunchedEffect(time) { time.animateTo(920f,tween(920,easing=LinearEasing)) }
    val before=pulse.previous ?: Mini.SOUND
    val type=pulse.type
    fun color(mode: Mini) = if (mode==Mini.SILENT) Color(0xFFFF453A) else Color.White
    val start=color(before)
    val end=color(type)
    Wings(layout, {
        Canvas(Modifier.size(22.dp).graphicsLayer {
            val t=((time.value-180f)/650f).coerceIn(0f,1f)
            transformOrigin=TransformOrigin(.5f,.2f)
            if (type==Mini.VIBRATE) translationX=size.width*.13f*sin(t*33f)*(1f-t)
            else rotationZ=sin(t*14f)*(1-t)*30f
        }) {
            val p=EventMotion.slash(time.value)
            val ink=lerp(start,end,p)
            val slash=when {
                type==Mini.SILENT -> p
                before==Mini.SILENT -> 1f-p
                else -> 0f
            }
            scale(size.minDimension/24f,pivot=Offset.Zero) {
                drawPath(Path().apply {
                    moveTo(3f,17f); cubicTo(7f,13f,2f,3f,12f,3f)
                    cubicTo(22f,3f,17f,13f,21f,17f); quadraticTo(22f,19f,19f,19f)
                    lineTo(5f,19f); quadraticTo(2f,19f,3f,17f); close()
                },ink)
                drawCircle(ink,1.8f,Offset(12f,3.7f))
                drawArc(ink,0f,180f,true,Offset(9.7f,18.1f),Size(4.6f,4.6f))
                if (slash>0f) {
                    val tip=Offset(2.3f+19.4f*slash,2.3f+19.4f*slash)
                    drawLine(Color.Black,Offset(2.3f,2.3f),tip,4.8f,StrokeCap.Round)
                    drawLine(ink,Offset(2.3f,2.3f),tip,2.1f,StrokeCap.Round)
                }
            }
        }
    }, {
        FlipLabel(when(before) { Mini.SILENT -> "무음"; Mini.VIBRATE -> "진동"; else -> "소리" },
            pulse.caption,start,end) { EventMotion.phase(time.value,375,660) }
    })
}

@Composable
internal fun MiniEvent(pulse: Pulse, layout: LiveLayout) {
    val type = pulse.type
    if (type == Mini.UNLOCK_CHECK) return UnlockCheck()
    if (type == Mini.SILENT || type == Mini.VIBRATE || type == Mini.SOUND) return SoundEvent(pulse,layout)
    val progress = remember(pulse) { Animatable(0f) }
    LaunchedEffect(pulse) { delay(95); progress.animateTo(1f,spring(.82f,195f)) }
    val notice = pulse.notice
    val color = when(type) {
        Mini.LOW,Mini.SILENT,Mini.SCREEN,Mini.RECORD,Mini.SAVED -> coral
        Mini.CHARGE,Mini.HEADSET,Mini.COMPLETE -> mint
        Mini.FOCUS_ON -> lilac
        Mini.TORCH_OFF,Mini.FOCUS_OFF -> Color.LightGray
        else -> Color.White
    }
    val level = pulse.level
    if (type == Mini.SAVED) {
        Row(Modifier.fillMaxSize().padding(horizontal=24.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Stagger(35) {
                Column {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        BreathingDot(coral)
                        pulse.elapsedSec?.let { Caption(com.sisland.app.activity.LiveClock.format(it),coral) }
                    }
                    Caption(pulse.caption,Color.White)
                }
            }
            Stagger(60) {
                Canvas(Modifier.size(28.dp,43.dp)) {
                    drawRoundRect(Color(0xFF34343A),cornerRadius=CornerRadius(6.dp.toPx()))
                    drawCircle(coral,7.dp.toPx())
                    drawCircle(Color.White,10.dp.toPx(),style=Stroke(1.6.dp.toPx()))
                }
            }
        }
        return
    }
    val power = type == Mini.LOW || type == Mini.CHARGE
    val bell = type == Mini.NOTICE
    Wings(layout, {
        Stagger(45) {
            when {
                power -> Caption(if (type==Mini.LOW) "배터리 부족" else "충전 중",Color.White)
                type == Mini.UNLOCK -> LockMark(true)
                notice!=null -> NoticeIcon(notice,24.dp)
                else -> Canvas(Modifier.size(22.dp).graphicsLayer {
                    val p = progress.value
                    if (bell) rotationZ = sin(p*14f)*28f*(1-p)
                    if (type == Mini.HEADSET) rotationY = (p-1)*170
                    if (type == Mini.NOTICE) translationY = (p-1)*size.height
                }) {
                    val p = progress.value.coerceIn(0f,1f)
                    val line = Stroke(2f,cap=StrokeCap.Round,join=StrokeJoin.Round)
                    scale(size.minDimension/24f,pivot=Offset.Zero) {
                        when {
                            bell -> {
                                drawPath(Path().apply {
                                    moveTo(3f,18f); cubicTo(7f,14f,2f,3f,12f,3f)
                                    cubicTo(22f,3f,17f,14f,21f,18f); close()
                                },color)
                                drawCircle(color,2f,Offset(12f,20f))
                            }
                            type == Mini.FOCUS_ON || type == Mini.FOCUS_OFF -> {
                                rotate((p-1f)*40f,Offset(12f,12f)) {
                                    drawCircle(color,9f,Offset(12f,12f))
                                    drawCircle(Color.Black,9f,Offset(16f,7f))
                                }
                            }
                            type == Mini.HEADSET -> {
                                for (x in listOf(6f,18f)) {
                                    drawRoundRect(Color.White,Offset(x-2f,8f),Size(4f,13f),CornerRadius(2f))
                                    drawCircle(Color.White,4.6f,Offset(x,7f))
                                    drawCircle(Color.DarkGray,1.4f,Offset(x,7f))
                                }
                            }
                            type == Mini.COMPLETE -> {
                                val check = Path().apply { moveTo(3f,12f); lineTo(9f,18f); lineTo(21f,6f) }
                                val measure = PathMeasure().apply { setPath(check,false) }
                                val segment = Path()
                                measure.getSegment(0f,measure.length*p,segment)
                                drawPath(segment,mint,style=Stroke(3f,cap=StrokeCap.Round,join=StrokeJoin.Round))
                            }
                            else -> {
                                drawCircle(color,5f,Offset(12f,12f))
                                drawCircle(color,9f,Offset(12f,12f),style=line)
                            }
                        }
                    }
                }
            }
        }
    }, {
        Stagger(70) {
            when {
                power && level != null -> {
                    var rolled by remember(pulse) { mutableIntStateOf(0) }
                    LaunchedEffect(pulse) { delay(95); rolled=level }
                    Number("$rolled%",color,14)
                    Canvas(Modifier.size(25.dp,13.dp)) {
                        val d = size.width*.91f
                        val border = 1.dp.toPx()
                        drawRoundRect(color.copy(.65f),size=Size(d,size.height),cornerRadius=CornerRadius(3.dp.toPx()),style=Stroke(border))
                        drawRoundRect(color,Offset(d+border,center.y-2.dp.toPx()),Size(border,4.dp.toPx()),CornerRadius(border))
                        drawRoundRect(color,Offset(border*1.5f,border*1.5f),
                            Size((d-border*3).coerceAtLeast(0f)*progress.value.coerceIn(0f,1f)*level/100f,
                                (size.height-border*3).coerceAtLeast(0f)),CornerRadius(2.dp.toPx()))
                    }
                }
                type == Mini.UNLOCK || type == Mini.HEADSET -> Canvas(Modifier.size(17.dp)) {
                    val p = progress.value.coerceIn(0f,1f)
                    val stroke = Stroke(2.3.dp.toPx(),cap=StrokeCap.Round)
                    drawCircle(color.copy(.22f),style=stroke)
                    if (type == Mini.UNLOCK) drawArc(Color(0xFF9CD5FF),-90f,360f*p,false,style=stroke)
                    else if (level!=null) drawArc(mint,-90f,level*3.6f*p,false,style=stroke)
                    else drawCircle(mint,2.dp.toPx())
                }
                type == Mini.COMPLETE -> BreathingDot(mint)
                type == Mini.NOTICE && pulse.caption.isBlank() -> Caption("새 알림",Color.White)
                pulse.caption.isNotBlank() -> Caption(pulse.caption,color)
                else -> BreathingDot(color)
            }
        }
    })
}

/** Only after a real keyguard dismissal. This visual never initiates or infers biometric authentication. */
@Composable
private fun UnlockCheck() {
    val time=remember { Animatable(0f) }
    LaunchedEffect(Unit) { time.animateTo(960f,tween(960,easing=LinearEasing)) }
    val check=remember { PathMeasure().apply {
        setPath(Path().apply { moveTo(17f,32f); lineTo(27f,42f); lineTo(47f,21f) },false)
    } }
    val visible=remember { Path() }
    Box(Modifier.fillMaxSize().padding(top=26.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(62.dp)) {
            val ms=time.value
            val face=EventMotion.face(ms)
            val orbit=EventMotion.orbit(ms)
            val ring=EventMotion.ring(ms)
            val tick=EventMotion.tick(ms)
            val green=Color(0xFF6AF29D)
            val c=Offset(32f,32f)
            val line=Stroke(3.2f,cap=StrokeCap.Round,join=StrokeJoin.Round)
            scale(size.minDimension/64f,pivot=Offset.Zero) {
                if (face>0f) {
                    val ink=Color(0xFFC0C9D2).copy(alpha=.82f*face)
                    for (i in 0..3) rotate(90f*i,c) {
                        drawPath(Path().apply {
                            moveTo(8f,21f); lineTo(8f,15f); quadraticTo(8f,8f,15f,8f); lineTo(21f,8f)
                        },ink,style=line)
                    }
                    for (x in listOf(21f,43f)) drawLine(ink,Offset(x,23f),Offset(x,28f),3f,StrokeCap.Round)
                    drawPath(Path().apply { moveTo(32f,24f); lineTo(32f,33f); quadraticTo(32f,36f,29f,36f) },ink,style=line)
                    drawArc(ink,35f,110f,false,Offset(21f,29f),Size(22f,17f),style=line)
                }
                if (orbit>0f) {
                    val turn=(ms-245f)/455f
                    repeat(6) { i ->
                        val angle=turn*218f+i*31f
                        val thin=(.21f+.59f*abs(cos(turn*5.5f+i*.64f)))
                        val axial=thin+(1-thin)*ring
                        rotate(angle,c) {
                            val r=28.4f
                            val tl=Offset(32f-r,32f-axial*r)
                            val extent=Size(2*r,2*r*axial)
                            drawOval(green.copy(.12f*orbit),tl,extent,style=Stroke(4.6f))
                            drawOval(lerp(Color(0xFF1FD881),Color(0xFFABFFCF),i/5f).copy(orbit*.85f),
                                tl,extent,style=Stroke(1.35f))
                        }
                    }
                }
                if (ring>0f) drawCircle(green.copy(ring),28.4f,c,style=line)
                if (tick>0f) {
                    visible.reset()
                    check.getSegment(0f,check.length*tick,visible)
                    drawPath(visible,green,style=Stroke(4f,cap=StrokeCap.Round,join=StrokeJoin.Round))
                }
            }
        }
    }
}
