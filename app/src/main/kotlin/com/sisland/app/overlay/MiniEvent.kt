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

@Composable
internal fun TorchContent(on: Boolean, caption: String?, closing: Boolean) {
    val reveal=remember(caption) { Animatable(0f) }
    LaunchedEffect(caption,closing) {
        if (caption==null) return@LaunchedEffect
        if (closing) reveal.animateTo(0f,tween(100)) else {
            delay(if (on) 180L else 230L)
            reveal.animateTo(1f,tween(240))
        }
    }
    Row(Modifier.fillMaxSize().padding(start=7.dp,end=14.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        TorchIcon(on,30.dp,animateLight=true)
        if (caption!=null) Box(Modifier.graphicsLayer {
            alpha=reveal.value
            translationY=(1f-alpha)*size.height*.35f
        }) { Caption(caption,if (on) Color.White else Color.LightGray) }
    }
}

@Composable
internal fun TorchIcon(on: Boolean, diameter: Dp, animateLight: Boolean=false) {
    val lightLevel = remember { Animatable(if (on && !animateLight) 1f else 0f) }
    LaunchedEffect(on) {
        if (animateLight) delay(if (on) 150L else 230L)
        lightLevel.animateTo(if (on) 1f else 0f,tween(if (on) 310 else 130))
    }
    Canvas(Modifier.size(diameter)) {
        scale(size.minDimension/32f,pivot=Offset.Zero) {
            val p=lightLevel.value.coerceIn(0f,1f)
            val ink=lerp(Color(0xFF909096),Color.White,p)
            if (p>0f) {
                val light=Offset(16f,9f)
                drawCircle(Brush.radialGradient(listOf(Color.White,Color(0xB2D9CFFF),Color(0x00AE8CFF)),light,14f),
                    radius=14f,center=light,alpha=p)
                drawRoundRect(Color.White.copy(alpha=.88f*p),Offset(10f,5.8f),Size(12f,2.3f),CornerRadius(1.2f))
            }
            drawRoundRect(ink,Offset(10.5f,8.6f),Size(11f,4f),CornerRadius(1.2f))
            drawPath(Path().apply {
                moveTo(10.5f,13.6f); lineTo(21.5f,13.6f); lineTo(19.2f,17.4f)
                lineTo(19.2f,27f); quadraticTo(16f,29f,12.8f,27f); lineTo(12.8f,17.4f); close()
            },ink)
            drawCircle(Color(0xFF50505C),1.4f,Offset(16f,19.2f))
        }
    }
}

@Composable
internal fun MiniEvent(pulse: Pulse, layout: LiveLayout) {
    val progress = remember(pulse) { Animatable(0f) }
    LaunchedEffect(pulse) { progress.animateTo(1f,spring(.66f,365f)) }
    val type = pulse.type
    val notice = pulse.notice
    val color = when(type) {
        Mini.LOW,Mini.SILENT,Mini.SCREEN,Mini.RECORD,Mini.SAVED -> coral
        Mini.CHARGE,Mini.HEADSET,Mini.COMPLETE -> mint
        Mini.FOCUS_ON -> lilac
        Mini.TORCH_OFF,Mini.FOCUS_OFF -> Color.LightGray
        else -> Color.White
    }
    val level = pulse.level
    if (type == Mini.UNLOCK_CHECK) {
        UnlockCheck()
        return
    }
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
    val bell = type == Mini.SILENT || type == Mini.VIBRATE || type == Mini.SOUND || type == Mini.NOTICE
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
                                if (type==Mini.SILENT || type==Mini.VIBRATE) {
                                    val end = Offset(3f+18*p,3f+18*p)
                                    drawLine(Color.Black,Offset(3f,3f),end,4.5f,StrokeCap.Round)
                                    drawLine(color,Offset(3f,3f),end,2f,StrokeCap.Round)
                                }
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


/** Only shown for an observed device keyguard dismissal. No biometric state is inferred. */
@Composable
private fun UnlockCheck() {
    val ring = remember { Animatable(0f) }
    val mark = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(110)
        ring.animateTo(1f,tween(330))
        mark.animateTo(1f,tween(210))
    }
    Box(Modifier.fillMaxSize().padding(top=26.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(58.dp)) {
            val p = ring.value
            val color = lerp(Color(0xFF95DAFE),Color(0xFF7BE5A3),p)
            val line = Stroke(3.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
            drawCircle(color.copy(.15f),style=line)
            drawArc(color,-90f,p*360f,false,style=line)
            val d = size.minDimension
            val check = Path().apply {
                moveTo(d*.28f,d*.51f)
                lineTo(d*.46f,d*.67f)
                lineTo(d*.74f,d*.34f)
            }
            val measure = PathMeasure().apply { setPath(check,false) }
            val drawn = Path()
            measure.getSegment(0f,measure.length*mark.value,drawn)
            drawPath(drawn,color,style=line)
        }
    }
}
