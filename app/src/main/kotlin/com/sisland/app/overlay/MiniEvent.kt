package com.sisland.app.overlay

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.geometry.LiveLayout
import com.sisland.app.state.*
import kotlin.math.*

@Composable
internal fun MiniEvent(pulse: Pulse, layout: LiveLayout) {
    val progress = remember(pulse) { Animatable(0f) }
    LaunchedEffect(pulse) { progress.animateTo(1f,spring(.68f,380f)) }
    val color = when(pulse.type) {
        Mini.LOW,Mini.SILENT,Mini.SCREEN,Mini.RECORD -> coral
        Mini.CHARGE,Mini.HEADSET,Mini.COMPLETE -> mint
        else -> lilac
    }
    val level = pulse.level
    val type = pulse.type
    val bell = type == Mini.SILENT || type == Mini.VIBRATE || type == Mini.SOUND || type == Mini.NOTICE
    Wings(layout, {
        Stagger(15) {
            Canvas(Modifier.size(25.dp).graphicsLayer {
                val p = progress.value
                if (bell) rotationZ = sin(p*14f)*26f*(1-p)
                if (type == Mini.HEADSET) rotationZ = (p-1)*80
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
                        type == Mini.HEADSET -> {
                            drawArc(color,180f,180f,false,Offset(3f,3f),Size(18f,18f),style=line)
                            for (x in listOf(2f,16f)) drawRoundRect(color,Offset(x,11f),Size(6f,10f),CornerRadius(2f))
                        }
                        type == Mini.CHARGE || type == Mini.LOW -> {
                            drawRoundRect(color,Offset(1f,6f),Size(19f,12f),CornerRadius(3f),style=line)
                            drawLine(color,Offset(23f,10f),Offset(23f,14f),1.8f,StrokeCap.Round)
                            drawRoundRect(color,Offset(3f,8f),Size(15f*p*(level ?: 0)/100,8f),CornerRadius(1.5f))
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
    }, {
        Stagger(45) {
            when {
                level != null -> {
                    if (type==Mini.HEADSET) Canvas(Modifier.size(16.dp)) {
                        drawCircle(color.copy(.2f),style=Stroke(1.6.dp.toPx()))
                        drawArc(color,-90f,level*3.6f*progress.value.coerceIn(0f,1f),false,
                            style=Stroke(1.6.dp.toPx(),cap=StrokeCap.Round))
                    }
                    var rolled by remember(pulse) { mutableIntStateOf(0) }
                    LaunchedEffect(pulse) { rolled=level }
                    Number("$rolled%",color,14)
                }
                type==Mini.NOTICE && pulse.caption.isNotBlank() ->
                    BasicText(pulse.caption,maxLines=1,overflow=TextOverflow.Ellipsis,
                        style=TextStyle(color=Color.White,fontSize=12.sp))
                else -> BreathingDot(color)
            }
        }
    })
}
