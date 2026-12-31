package com.sisland.app.overlay

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.activity.Control
import com.sisland.app.activity.TorchState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun TorchCard(lamp: TorchState, header: Int, actions: Interactions) {
    val view=LocalView.current
    val maximum=lamp.maximum.coerceAtLeast(1)
    val adjustable=lamp.available && lamp.on && maximum>1 && !LocalLeaving.current
    val liveLamp by rememberUpdatedState(lamp)
    val changes=remember(maximum,adjustable) { Channel<Int>(Channel.CONFLATED) }
    var drag by remember(changes) { mutableStateOf<Float?>(null) }
    var requested by remember(changes) { mutableStateOf<Int?>(null) }
    val dragging=drag!=null
    val settled by animateFloatAsState((requested ?: lamp.strength).toFloat()/maximum,
        spring(.90f,540f),label="손전등 광량")
    val shown=drag?.roundToInt() ?: requested ?: lamp.strength
    val submit by rememberUpdatedState<(Int)->Boolean> { level ->
        actions.perform(TorchState.KEY,Control.SEEK,level.toLong()).also { success ->
            if (success) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    LaunchedEffect(changes) {
        for (first in changes) {
            // Coalesce a burst of motion events into one real camera command per frame.
            withFrameNanos { }
            val level=changes.tryReceive().getOrNull() ?: first
            if (!submit(level) && requested==level) requested=null
        }
    }
    LaunchedEffect(requested,lamp.strength,dragging) {
        if (requested!=null && !dragging) {
            if (requested!=lamp.strength) delay(450)
            requested=null
        }
    }
    fun request(level: Int): Boolean {
        requested=level
        return changes.trySend(level).isSuccess
    }
    val input=if (!adjustable) Modifier else Modifier
        .semantics {
            contentDescription="손전등 밝기"
            progressBarRangeInfo=ProgressBarRangeInfo(shown.toFloat(),1f..maximum.toFloat(),maximum-2)
            setProgress { value ->
                if (!value.isFinite()) false else request(lamp.level(value.roundToInt()))
            }
        }
        .pointerInput(changes) {
            awaitEachGesture {
                val down=awaitFirstDown()
                if (size.height<=0) return@awaitEachGesture
                var last=requested ?: liveLamp.strength
                fun update(y: Float) {
                    val exact=liveLamp.sliderLevel(y/size.height)
                    drag=exact
                    val level=exact.roundToInt()
                    if (level!=last) {
                        last=level
                        request(level)
                    }
                }
                down.consume()
                update(down.position.y)
                try {
                    while (true) {
                        val event=awaitPointerEvent()
                        val change=event.changes.firstOrNull { it.id==down.id } ?: break
                        if (change.isConsumed || event.changes.size!=1) break
                        change.consume()
                        update(change.position.y)
                        if (!change.pressed) break
                    }
                } finally {
                    drag=null
                }
            }
        }
    Column(Modifier.fillMaxSize().padding(start=19.dp,end=19.dp,
        top=with(LocalDensity.current) { header.toDp() },bottom=10.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Text("손전등",color=statusText,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
            ActionIcon(null,30.dp) { actions.expand(null) }
        }
        Canvas(Modifier.fillMaxWidth().weight(1f).then(input)) {
            if (size.width<1f || size.height<1f) return@Canvas
            val light=((drag ?: requested?.toFloat())?.div(maximum) ?: settled).coerceIn(0f,1f)
            val lampX=center.x
            val lampY=size.height*.78f
            val rayLength=size.height*(.25f+.43f*light)
            val halfWidth=size.width*(.15f+.19f*light)
            val lens=minOf(size.width*.076f,size.height*.083f)
            val beam=Path().apply {
                moveTo(lampX-lens,lampY)
                quadraticTo(lampX-halfWidth*.48f,lampY-rayLength*.42f,lampX-halfWidth,lampY-rayLength)
                quadraticTo(lampX,lampY-rayLength*.88f,lampX+halfWidth,lampY-rayLength)
                quadraticTo(lampX+halfWidth*.48f,lampY-rayLength*.42f,lampX+lens,lampY)
                close()
            }
            drawCircle(Brush.radialGradient(listOf(Color(0xFFE3E2FF).copy(.14f*light),Color.Transparent),
                Offset(lampX,lampY),rayLength),rayLength,Offset(lampX,lampY))
            drawPath(beam,Brush.verticalGradient(
                0f to Color.Transparent,
                .66f to Color(0xFFCAC9FF).copy(alpha=.18f+.24f*light),
                1f to Color(0xFFF5F4FF).copy(alpha=.42f+.48f*light),
                startY=lampY-rayLength,endY=lampY))
            val arc = Path().apply {
                moveTo(lampX-halfWidth,lampY-rayLength)
                quadraticTo(lampX,lampY-rayLength*1.2f,lampX+halfWidth,lampY-rayLength)
            }
            drawPath(arc,Color.White.copy(.35f+.4f*light),style=Stroke(1.dp.toPx()))
            val lensCorners=CornerRadius(lens*.26f)
            drawRoundRect(statusText,Offset(lampX-lens,lampY),Size(lens*2f,lens*.41f),lensCorners)
            val handle=Path().apply {
                moveTo(lampX-lens*.92f,lampY+lens*.62f)
                lineTo(lampX+lens*.92f,lampY+lens*.62f)
                lineTo(lampX+lens*.55f,lampY+lens*1.25f)
                lineTo(lampX+lens*.55f,lampY+lens*2.35f)
                quadraticTo(lampX,lampY+lens*2.58f,lampX-lens*.55f,lampY+lens*2.35f)
                lineTo(lampX-lens*.55f,lampY+lens*1.25f)
                close()
            }
            drawPath(handle,statusText.copy(.92f))
            drawCircle(amber,lens*.22f,Offset(lampX,lampY+lens*1.68f))

            if (maximum>1) {
                val markerCount=maximum.coerceAtMost(12)
                for (i in 0 until markerCount) {
                    val fraction=(i+1).toFloat()/markerCount
                    val y=size.height*(.85f-.68f*i/(markerCount-1))
                    val color=if (fraction<=light+.025f) amber else statusText.copy(.23f)
                    drawRoundRect(color,Offset(size.width*.89f,y),Size(7.dp.toPx(),2.dp.toPx()),CornerRadius(1.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            if (maximum>1) Text("밝기 $shown / $maximum",color=amber,fontSize=12.sp)
            else Text("켜짐",color=amber,fontSize=12.sp)
            TextButtonCompact("끄기") {
                if (actions.perform(TorchState.KEY,Control.CANCEL,0)) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
        }
    }
}

@Composable
private fun TextButtonCompact(text: String, action: ()->Unit) {
    androidx.compose.material3.TextButton(onClick=action,modifier=Modifier.heightIn(max=38.dp)) {
        Text(text,color=statusText,fontSize=13.sp)
    }
}
