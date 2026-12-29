package com.sisland.app.overlay

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import kotlinx.coroutines.delay

private val accent = Color(0xFFC1BAFF)
private val labels = mapOf(Control.PLAY to "재생",Control.PAUSE to "일시정지",Control.PREVIOUS to "이전",
    Control.NEXT to "다음",Control.ANSWER to "받기",Control.DECLINE to "거절",Control.END to "종료",
    Control.SPEAKER to "스피커",Control.MUTE to "음소거",Control.CANCEL to "취소",Control.RESUME to "재개")

@Composable
internal fun ExpandedCard(item: LiveItem,header: Int,actions: Interactions) {
    val view = LocalView.current
    val track = item.track
    fun perform(command: Control, value: Long = 0) {
        if (actions.perform(item.key,command,value)) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = accent)) {
        Column(Modifier.fillMaxSize().padding(horizontal=18.dp).padding(top=with(LocalDensity.current){header.toDp()},bottom=13.dp),
            verticalArrangement=Arrangement.SpaceEvenly) {
            Stagger(15) {
                if (track!=null) CoverArt(item,false)
                Text(track?.title ?: name(item),Modifier.weight(1f),fontWeight=FontWeight.Bold,color=Color.White,
                    maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=17.sp)
                if (Control.OPEN in item.controls) TextButton(onClick={perform(Control.OPEN)}) { Text("앱 열기") }
                TextButton(onClick={ view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); actions.expand(null) }) { Text("닫기") }
            }
            Stagger(50) {
                when {
                    track!=null && track.duration>0 -> {
                        val pos by produceState(track.positionAt(SystemClock.elapsedRealtime()),track) {
                            while(track.playing && value < track.duration) {
                                delay(500); value=track.positionAt(SystemClock.elapsedRealtime())
                            }
                        }
                        var drag by remember(item.key) { mutableStateOf<Float?>(null) }
                        Text(LiveClock.format((drag?.toLong() ?: pos)/1000),color=Color.White,fontSize=12.sp)
                        Slider(value=drag ?: pos.toFloat(),onValueChange={drag=it},modifier=Modifier.weight(1f),
                            enabled=Control.SEEK in item.controls,valueRange=0f..track.duration.toFloat(),
                            onValueChangeFinished={ drag?.let { perform(Control.SEEK,it.toLong()) }; drag=null })
                        Text(LiveClock.format(track.duration/1000),color=Color.White,fontSize=12.sp)
                    }
                    track!=null -> Text(if(track.playing) "재생 중" else "일시정지",color=accent)
                    item.kind==Kind.PROGRESS -> {
                        val percent=item.percent
                        if (percent==null) Text("진행 중",color=accent)
                        else {
                            LinearProgressIndicator(progress={percent/100f},modifier=Modifier.weight(1f))
                            Text("$percent%",color=Color.White)
                        }
                    }
                    else -> Readout(item,22)
                }
            }
            Stagger(95) {
                val controls = listOf(Control.PREVIOUS, Control.PLAY,Control.PAUSE,Control.NEXT,Control.ANSWER,
                    Control.RESUME,Control.SPEAKER,Control.MUTE,Control.DECLINE,Control.END,Control.CANCEL).filter { it in item.controls }
                if (controls.isEmpty()) Text("위로 밀어 닫기",color=Color.LightGray,fontSize=13.sp)
                controls.forEach { control ->
                    val bg = when(control) {
                        Control.ANSWER -> Color(0xFF13794C)
                        Control.END,Control.DECLINE,Control.CANCEL -> Color(0xFFB73246)
                        else -> Color(0xFF2A2933)
                    }
                    Button(modifier=Modifier.weight(1f),onClick={ perform(control) },shape=RoundedCornerShape(24.dp),
                        contentPadding=PaddingValues(horizontal=3.dp),colors=ButtonDefaults.buttonColors(containerColor=bg)) {
                        Text(labels[control].orEmpty(),color=Color.White,maxLines=1,fontSize=13.sp)
                    }
                }
            }
        }
    }
}
