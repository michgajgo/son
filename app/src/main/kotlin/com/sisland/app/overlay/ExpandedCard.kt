package com.sisland.app.overlay

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.state.CardStyle
import com.sisland.app.state.Notice
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import com.sisland.app.state.cardStyle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val labels = mapOf(Control.PLAY to "재생",Control.PAUSE to "일시정지",Control.PREVIOUS to "이전",
    Control.NEXT to "다음",Control.ANSWER to "받기",Control.DECLINE to "거절",Control.END to "종료",
    Control.SPEAKER to "스피커",Control.MUTE to "음소거",Control.CANCEL to "취소",Control.RESUME to "재개",Control.OPEN to "앱 열기")

private fun title(item: LiveItem) = item.track?.title ?: when (item.face) {
    Face.INCOMING -> "수신 전화"
    Face.CALL -> "통화"
    Face.TIMER -> "타이머"
    Face.STOPWATCH -> "스톱워치"
    Face.ALARM -> "알람"
    Face.RECORD -> "음성 녹음"
    Face.SCREEN -> "화면 녹화"
    Face.HOTSPOT -> "핫스팟"
    else -> if (item.navigation) "길안내" else "진행률"
}

@Composable
internal fun NoticeIcon(notice: Notice, diameter: Dp) {
    val pm = LocalContext.current.packageManager
    val image = remember(notice.pkg) { runCatching {
        pm.getApplicationIcon(notice.pkg).toBitmap(108,108).asImageBitmap()
    }.getOrNull() }
    if (image != null) Image(image,notice.app,Modifier.size(diameter))
    else Box(Modifier.size(diameter).background(lilac,CircleShape),contentAlignment=Alignment.Center) {
        Text(notice.app.take(1),color=Color.Black,fontWeight=FontWeight.Bold,fontSize=13.sp)
    }
}

@Composable
internal fun NoticeCard(notice: Notice, header: Int, open: () -> Unit, close: () -> Unit) {
    val inset = with(LocalDensity.current) { header.toDp() }
    Row(Modifier.fillMaxSize().padding(top=inset,start=20.dp,end=12.dp,bottom=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        NoticeIcon(notice,40.dp)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(notice.app,color=Color.LightGray,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(notice.title.ifBlank { "새 알림" },color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            if (notice.body.isNotBlank()) Text(notice.body,color=Color.White,fontSize=14.sp,lineHeight=19.sp,
                maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        ActionIcon(Control.OPEN,36.dp,fill=statusPlate,click=open)
        ActionIcon(null,36.dp,fill=statusPlate,click=close)
    }
}

@Composable
internal fun ExpandedCard(item: LiveItem,header: Int,actions: Interactions) {
    val view = LocalView.current
    val track = item.track
    val controls = listOf(Control.PREVIOUS,Control.PLAY,Control.PAUSE,Control.NEXT,Control.ANSWER,
        Control.RESUME,Control.SPEAKER,Control.MUTE,Control.DECLINE,Control.END,Control.CANCEL).filter { it in item.controls }
    fun perform(command: Control, value: Long = 0) {
        if (actions.perform(item.key,command,value)) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = lilac)) {
        if (item.torch!=null) {
            val lamp=requireNotNull(item.torch)
            val inset=with(LocalDensity.current) { header.toDp() }
            Column(Modifier.fillMaxSize().padding(start=23.dp,end=23.dp,top=inset,bottom=12.dp),
                verticalArrangement=Arrangement.SpaceEvenly) {
                Stagger(20) {
                    TorchIcon(true,38.dp, lamp.strength.toFloat()/lamp.maximum.coerceAtLeast(1))
                    Text("손전등",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    Canvas(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF272729))
                        .semantics { contentDescription="손전등 끄기" }
                        .clickable(role=Role.Button) { perform(Control.CANCEL) }.padding(9.dp)) {
                        val line=2.2.dp.toPx()
                        drawArc(Color.White,-52f,284f,false,Offset(line,line),Size(size.width-2*line,size.height-2*line),
                            style=Stroke(line,cap=StrokeCap.Round))
                        drawLine(Color.White,Offset(center.x,0f),Offset(center.x,center.y),line,StrokeCap.Round)
                    }
                    ActionIcon(null,36.dp) { actions.expand(null) }
                }
                if (lamp.maximum>1) Stagger(50) {
                    var level by remember(lamp.strength) { mutableFloatStateOf(lamp.strength.toFloat()) }
                    Text("밝기 ${level.roundToInt()}",color=Color.White,fontSize=14.sp)
                    Slider(level,{ level=it },Modifier.weight(1f).semantics { contentDescription="손전등 밝기" },
                        valueRange=1f..lamp.maximum.toFloat(),steps=(lamp.maximum-2).coerceIn(0,30),
                        onValueChangeFinished={ perform(Control.SEEK,level.roundToInt().toLong()) })
                }
            }
            return@MaterialTheme
        }
        if (item.cardStyle()!=CardStyle.FULL) {
            ShortCard(item,actions) { perform(it) }
            return@MaterialTheme
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=18.dp)
            .padding(top=with(LocalDensity.current){header.toDp()},bottom=7.dp)) {
            val small = maxHeight < 105.dp
            val diameter = if (small) 32.dp else 36.dp
            Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.SpaceEvenly,horizontalAlignment=Alignment.CenterHorizontally) {
                Stagger(20) {
                    AnimatedContent(item,Modifier.weight(1f),contentKey={ it.track?.title ?: it.key },
                        transitionSpec={
                            (fadeIn(tween(240,60))+slideInVertically(tween(300)) { it/3 }) togetherWith
                                (fadeOut(tween(155))+slideOutVertically(tween(175)) { -it/3 })
                        },label="곡 변경") { shown ->
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            if (shown.track!=null) CoverArt(shown,if (small) 32 else 40)
                            Text(title(shown),Modifier.weight(1f),fontWeight=FontWeight.Bold,color=Color.White,
                                maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=if (small) 14.sp else 17.sp)
                        }
                    }
                    if (small && track==null) Readout(item,14)
                    if (Control.OPEN in item.controls) ActionIcon(Control.OPEN,diameter) { perform(Control.OPEN) }
                    ActionIcon(null,diameter) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.expand(null)
                    }
                }
                if (!small) Stagger(55) {
                    when {
                        track!=null && track.duration>0 -> {
                            val pos by produceState(track.positionAt(SystemClock.elapsedRealtime()),track) {
                                while(track.playing && value < track.duration) {
                                    delay(500)
                                    value=track.positionAt(SystemClock.elapsedRealtime())
                                }
                            }
                            var drag by remember(item.key) { mutableStateOf<Float?>(null) }
                            val position = drag ?: pos.toFloat()
                            Column(Modifier.weight(1f)) {
                                Box(Modifier.fillMaxWidth().height(17.dp),contentAlignment=Alignment.Center) {
                                    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                                        val corner = CornerRadius(size.height/2)
                                        val x = size.width*(position/track.duration).coerceIn(0f,1f)
                                        drawRoundRect(Color(0xFF303035),cornerRadius=corner)
                                        drawRoundRect(lilac,size=Size(x,size.height),cornerRadius=corner)
                                        drawCircle(lilac,5.dp.toPx(),Offset(x,center.y))
                                    }
                                    Slider(value=position,onValueChange={drag=it},
                                        modifier=Modifier.fillMaxWidth().height(17.dp).graphicsLayer { alpha=0f }
                                            .semantics { contentDescription="재생 위치" },
                                        enabled=Control.SEEK in item.controls,valueRange=0f..track.duration.toFloat(),
                                        onValueChangeFinished={ drag?.let { perform(Control.SEEK,it.toLong()) }; drag=null })
                                }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                    Text(LiveClock.format(position.toLong()/1000),color=Color.LightGray,fontSize=10.sp,lineHeight=11.sp)
                                    Text(LiveClock.format(track.duration/1000),color=Color.LightGray,fontSize=10.sp,lineHeight=11.sp)
                                }
                            }
                        }
                        track==null -> Readout(item,22)
                    }
                }
                if (controls.isNotEmpty()) Stagger(90) {
                    controls.forEach { control ->
                        Box(Modifier.width(62.dp),contentAlignment=Alignment.Center) {
                            ActionIcon(control,if (control==Control.PLAY || control==Control.PAUSE) diameter else diameter*.86f) { perform(control) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortCard(item: LiveItem, actions: Interactions, perform: (Control) -> Unit) {
    val now = clockTime(item.clock)
    val readout = item.compactValue(now)
    val close = { actions.expand(null) }
    Row(Modifier.fillMaxSize().padding(horizontal=17.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        when (item.cardStyle()) {
            CardStyle.TIMER -> {
                Stagger(30) {
                    val toggle = item.controls.firstOrNull { it==Control.PAUSE || it==Control.RESUME }
                    if (toggle!=null) ActionIcon(toggle,41.dp,Color(0xFFFF9500)) { perform(toggle) }
                    if (Control.CANCEL in item.controls) ActionIcon(Control.CANCEL,41.dp,Color(0xFF48484A)) { perform(Control.CANCEL) }
                    else ActionIcon(null,41.dp,click=close)
                }
                Stagger(64) {
                    Text(title(item),color=amber,fontSize=12.sp)
                    if (readout!=null) Number(readout,amber,25)
                }
            }
            CardStyle.CALL -> {
                Stagger(25) {
                    if (item.face==Face.INCOMING) {
                        val link = if (Control.OPEN in item.controls) Modifier.clickable(role=Role.Button,
                            onClickLabel="앱 열기") { perform(Control.OPEN) } else Modifier
                        Canvas(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF888990)).then(link)) {
                            drawCircle(Color.White,size.width*.16f,Offset(center.x,size.height*.36f))
                            drawOval(Color.White,Offset(size.width*.17f,size.height*.58f),Size(size.width*.66f,size.height*.56f))
                        }
                    } else if (Control.OPEN in item.controls) ActionIcon(Control.OPEN,38.dp) { perform(Control.OPEN) }
                    Text(title(item),color=Color.White,fontSize=14.sp)
                    if (readout!=null) Number(readout,mint,13)
                }
                Stagger(60) {
                    val commands = listOf(Control.DECLINE,Control.ANSWER,Control.MUTE,Control.SPEAKER,Control.END)
                        .filter { it in item.controls }
                    if (commands.isEmpty()) ActionIcon(null,40.dp,click=close)
                    for (command in commands) ActionIcon(command,if (commands.size>2) 34.dp else 42.dp) { perform(command) }
                }
            }
            CardStyle.RECORDER -> {
                Stagger(25) { RecordingTrace(Modifier.size(104.dp,24.dp)) }
                Stagger(55) {
                    if (readout!=null) Number(readout,coral,17)
                    if (Control.CANCEL in item.controls) ActionIcon(Control.CANCEL,40.dp) { perform(Control.CANCEL) }
                    else if (Control.OPEN in item.controls) ActionIcon(Control.OPEN,40.dp) { perform(Control.OPEN) }
                    else ActionIcon(null,40.dp,click=close)
                }
            }
            CardStyle.FULL -> Unit
        }
    }
}

@Composable
private fun ActionIcon(command: Control?, diameter: Dp, fill: Color? = null, click: () -> Unit) {
    val bg = fill ?: when(command) {
        Control.ANSWER -> Color(0xFF159E62)
        Control.END,Control.DECLINE -> Color(0xFFE74250)
        Control.CANCEL -> Color.Black
        else -> statusPlate
    }
    val desc = labels[command] ?: "닫기"
    Canvas(Modifier.size(diameter).clip(CircleShape).background(bg)
        .semantics { contentDescription = desc }.clickable(role=Role.Button,onClick=click).padding(diameter*.235f)) {
        scale(size.minDimension/24f,pivot=Offset.Zero) {
            val ink = Color.White
            val stroke = Stroke(2.2f,cap=StrokeCap.Round,join=StrokeJoin.Round)
            fun line(x: Float,y: Float,x2: Float,y2: Float) =
                drawLine(ink,Offset(x,y),Offset(x2,y2),2.2f,StrokeCap.Round)
            if (command==Control.CANCEL && fill==null) {
                drawCircle(ink,20f,Offset(12f,12f),style=Stroke(2.5f))
            }
            // A timer cancels with a cross. A recorder stops with a square.
            when(if (command==Control.CANCEL && fill!=null) null else command) {
                Control.PLAY,Control.RESUME -> drawPath(Path().apply {
                    moveTo(6f,3f); lineTo(21f,12f); lineTo(6f,21f); close()
                },ink)
                Control.PAUSE -> for (x in listOf(5f,14f)) drawRoundRect(ink,Offset(x,3f),Size(5f,18f),CornerRadius(1f))
                Control.PREVIOUS,Control.NEXT -> scale(if (command==Control.PREVIOUS) -1f else 1f,1f,Offset(12f,12f)) {
                    drawPath(Path().apply { moveTo(4f,4f); lineTo(16f,12f); lineTo(4f,20f); close() },ink)
                    line(19f,5f,19f,19f)
                }
                Control.ANSWER,Control.END,Control.DECLINE -> rotate(if(command==Control.ANSWER) 0f else 135f,Offset(12f,12f)) {
                    drawPath(Path().apply {
                        moveTo(3f,3f); lineTo(8f,2.5f); lineTo(10f,8f); lineTo(7f,10.5f)
                        quadraticTo(9f,15f,13.5f,17f); lineTo(16f,14f); lineTo(21.5f,16f)
                        lineTo(21f,21f); cubicTo(14f,24f,0f,10f,3f,3f); close()
                    },ink)
                }
                Control.MUTE -> {
                    drawRoundRect(ink,Offset(9f,2f),Size(6f,12f),CornerRadius(3f))
                    drawArc(ink,0f,180f,false,Offset(5f,4f),Size(14f,14f),style=stroke)
                    line(12f,18f,12f,22f)
                }
                Control.SPEAKER -> {
                    drawPath(Path().apply {
                        moveTo(2f,9f); lineTo(6f,9f); lineTo(12f,4f); lineTo(12f,20f)
                        lineTo(6f,15f); lineTo(2f,15f); close()
                    },ink)
                    for (r in listOf(5f,9f)) drawArc(ink,-50f,100f,false,Offset(12f-r,12f-r),Size(2*r,2*r),style=stroke)
                }
                Control.OPEN -> {
                    line(5f,19f,19f,5f); line(6f,5f,19f,5f); line(19f,5f,19f,18f)
                }
                Control.CANCEL -> drawRoundRect(coral,Offset(5f,5f),Size(14f,14f),CornerRadius(2f))
                null -> { line(5f,5f,19f,19f); line(5f,19f,19f,5f) }
                Control.SEEK -> Unit
            }
        }
    }
}
