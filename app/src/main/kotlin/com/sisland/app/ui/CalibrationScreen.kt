package com.sisland.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.geometry.*
import com.sisland.app.runtime.IslandController
import com.sisland.app.overlay.addIslandContour
import com.sisland.app.overlay.paintIsland
import androidx.compose.ui.graphics.asComposePath
import com.sisland.app.state.IslandState
import com.sisland.app.state.Preview
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.*

fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }

private fun IslandState.previewPill(mode: Preview): Pill? {
    val m=measurement ?: return null
    val idle=PillBoundsCalculator.calculate(m,calibration,options.preset.scale) ?: return null
    return if (mode==Preview.IDLE) idle else Morph.make(idle,m,1,mode==Preview.EXPANDED,false,options,calibration).target.main
}

@Composable
fun PillPreview(s: IslandState, guides: Boolean, mode: Preview = Preview.IDLE) {
    val m = s.measurement
    val hole = m?.hole
    val pill = s.previewPill(mode)
    val caption = when {
        m != null && !m.screen.portrait -> "세로 화면에서 측정해 주세요"
        pill == null -> "카메라 영역을 찾지 못했어요"
        else -> "${pill.box.width} × ${pill.box.height}px  ·  화면 위에서 ${pill.box.top}px"
    }
    val outline=remember { android.graphics.Path() }
    Box(Modifier.fillMaxWidth().height(if (guides) 164.dp else 194.dp).clip(Panel)
        .background(Brush.verticalGradient(listOf(Color(0xFFBCD9FF), Color(0xFFECF5FF))))) {
        Canvas(Modifier.fillMaxSize().padding(bottom = 24.dp)) {
            val unit = size.width / 32f
            val line = Color.White.copy(alpha = .48f)
            for (i in 0..32) {
                val x = unit * i
                drawLine(line, Offset(x, 0f), Offset(x, size.height), .6.dp.toPx())
                drawLine(Muted.copy(alpha = .6f), Offset(x, 0f), Offset(x, if (i % 4 == 0) 10.dp.toPx() else 4.dp.toPx()))
            }
            if (hole != null && pill != null) {
                val b = pill.box
                val dx = b.centerX - hole.centerX
                val dy = b.centerY - hole.centerY
                val scale = min(size.width * .82f / (b.width + abs(dx)*2),
                    size.height * .7f / (b.height + abs(dy)*2))
                val shift = Offset(dx * scale, dy * scale)
                val extent = Size(b.width * scale, b.height * scale)
                val start = center + shift - Offset(extent.width/2, extent.height/2)
                outline.rewind()
                outline.addIslandContour(start.x,start.y,start.x+extent.width,start.y+extent.height,pill.radius*scale)
                paintIsland(outline,start.y,extent.height)
                val lens = min(hole.width, hole.height) * scale / 2f
                drawCircle(Color(0xFF111C30), lens, center)
                drawCircle(Color(0xFF050910), lens * .72f, center)
                drawCircle(Color(0xFF406395), lens * .16f, center - Offset(lens*.25f,lens*.3f))
                if (guides) {
                    val guide = Color(0xFF448CFF)
                    drawLine(guide, Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx())
                    drawLine(guide, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                    drawPath(outline.asComposePath(),guide,style=Stroke(1.dp.toPx()))
                }
            }
        }
        Text(caption, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp), color = Ink,
            fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun CalibrationScreen(s: IslandState, controller: IslandController, retry: () -> Unit, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Heading("크기와 위치") }
        TextButton(onClick = back) { Text("완료") }
    }
    var mode by rememberSaveable { mutableStateOf(Preview.IDLE) }
    LifecycleResumeEffect(controller) {
        controller.previewMode(mode)
        onPauseOrDispose { controller.previewMode(null) }
    }
    val real = s.accessibilityReady && s.permissions.accessibility
    if (!real) PillPreview(s, true,mode)
    PreviewModeSelector(mode) {
        mode=it
        controller.previewMode(it)
    }
    val m = s.measurement
    val hole = m?.hole
    if (m == null || hole == null) {
        Detail("추정 위치에는 알약을 표시하지 않아요. 세로로 돌린 뒤 다시 측정해 주세요.")
        Button(onClick = retry) { Text("다시 측정") }
        return
    }
    Detail(if (real) "탭하거나 길게 누른 채 옆으로 밀어 모양을 바꿔 보세요. 손을 떼면 실제 알약에 적용돼요."
        else "접근성 서비스를 켜면 실제 위치에서 세 가지 모양을 볼 수 있어요.")
    Button(onClick = {
        controller.adjust(Calibration())
        controller.options(s.options.copy(preset=com.sisland.app.state.Preset.NORMAL))
    },modifier=Modifier.fillMaxWidth()) { Text("이 화면에 맞는 추천 비율로 복원") }
    val c = s.calibration
    Column(Modifier.fillMaxWidth().background(Color.White, Panel).padding(18.dp)) {
        @Composable fun control(title: String, value: Int, range: IntRange, unit: String, update: (Int) -> Calibration) {
            val label = "$value$unit"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(label, color = Blue, fontWeight = FontWeight.Bold)
            }
            fun step(delta: Int) {
                controller.adjust(update((value+delta).coerceIn(range)))
                controller.save()
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ step(-1) },Modifier.semanticsLabel("$title 1 줄이기"),enabled=value>range.first) { Text("−",fontSize=24.sp) }
                Slider(value.toFloat(), onValueChange = { controller.adjust(update(it.roundToInt())) },
                    onValueChangeFinished = controller::save, valueRange = range.first.toFloat()..range.last.toFloat(),
                    modifier = Modifier.weight(1f).semantics { contentDescription = title; stateDescription = label })
                IconButton({ step(1) },Modifier.semanticsLabel("$title 1 늘리기"),enabled=value<range.last) { Text("+",fontSize=24.sp) }
            }
        }
        val shape = s.previewPill(mode) ?: return@Column
        val y = shape.box.top
        val lensDelta = (shape.box.centerY-hole.centerY).roundToInt()
        Detail("실제 표시 ${shape.box.width} × ${shape.box.height}px · 모서리 ${shape.radius.roundToInt()}px · 카메라 중심 대비 Y ${lensDelta}px")
        val bottom = (m.screen.height-shape.box.height).coerceAtLeast(0)
        val fineLimit = m.screen.px(100).coerceAtMost(bottom)
        var whole by rememberSaveable(mode,m.screen.profile) { mutableStateOf(y>fineLimit) }
        var fineStart by rememberSaveable(mode,m.screen.profile) { mutableIntStateOf(0) }
        var draft by rememberSaveable(mode,m.screen.profile) { mutableStateOf<String?>(null) }
        fun moving(top: Int) = when (mode) {
            Preview.IDLE -> c.copy(idleTopPx=top,y=0)
            Preview.ACTIVE -> c.copy(activeTopPx=top,activeY=0)
            Preview.EXPANDED -> c.copy(expandedTopPx=top,top=0)
        }
        val name = when (mode) { Preview.IDLE -> "기본"; Preview.ACTIVE -> "활동"; Preview.EXPANDED -> "확장" }
        val start=fineStart.coerceIn(0,bottom-fineLimit)
        val fine=start..start+fineLimit
        val fullRange=whole || y !in fine
        if (bottom>0) control("$name 세로 위치 Y",y,if (fullRange) 0..bottom else fine,"px",::moving)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick={
                if (fullRange) fineStart=(y-fineLimit/2).coerceIn(0,bottom-fineLimit)
                whole=!fullRange
            }) { Text(if (fullRange) "정밀 조정" else "전체 화면 범위") }
            TextButton(onClick={ draft=if (draft==null) y.toString() else null }) { Text(if (draft==null) "숫자 입력" else "취소") }
            TextButton(onClick={
                controller.adjust(moving(-1)); controller.save(); whole=false; fineStart=0; draft=null
            }) { Text("자동 정렬") }
        }
        draft?.let { text ->
            val value=text.toIntOrNull()?.takeIf { it in 0..bottom }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text,{ input -> if (input.length<=5 && input.all { it in '0'..'9' }) draft=input },
                    Modifier.weight(1f),label={ Text("화면 위에서 0~${bottom}px") },singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),isError=text.isNotEmpty() && value==null)
                Button(onClick={
                    if (value!=null) {
                        controller.adjust(moving(value)); controller.save(); draft=null; whole=false
                        fineStart=(value-fineLimit/2).coerceIn(0,bottom-fineLimit)
                    }
                },enabled=value!=null) { Text("적용") }
            }
        }
        Detail(if (shape.manualY) "직접 지정 · 화면 위에서 ${y}px 아래에 있어요. 카메라와 떨어져도 이 위치를 유지해요."
            else "카메라에 자동 정렬 중이에요. 세로 위치를 바꾸면 지정한 높이에 고정돼요.")
        HorizontalDivider(Modifier.padding(vertical=14.dp))
        if (mode == Preview.EXPANDED) {
            if (!shape.manualY) control("카드 상단 여백",c.top,0..24,"dp") { c.copy(top=it) }
            control("좌우 여백",c.margin,0..40,"dp") { c.copy(margin=it) }
            control("카드 높이",c.cardHeight,120..280,"dp") { c.copy(cardHeight=it) }
            control("모서리 반경",c.corner,20..52,"dp") { c.copy(corner=it) }
        } else {
            if (!shape.manualY) {
                control("자동 정렬 최소 여백",c.floatingTopGap,0..20,"dp") { c.copy(floatingTopGap=it) }
                if (mode==Preview.ACTIVE) control("세로 위치 보정",c.activeY,-80..80,"px") { c.copy(activeY=it) }
                else control("세로 위치 보정",c.y,-80..80,"px") { c.copy(y=it) }
            }
            if (mode == Preview.ACTIVE) {
                control("활동 너비",c.activeWidth,40..260,"%") { c.copy(activeWidth=it) }
                control("활동 높이",c.activeHeight,40..260,"%") { c.copy(activeHeight=it) }
            } else {
                control("기본 너비", c.width, 40..260, "%") { c.copy(width = it) }
                control("기본 높이", c.height, 40..260, "%") { c.copy(height = it) }
            }
            control("가로 위치 X", c.x, -80..80, "px") { c.copy(x = it) }
            control("모서리 둥글기", c.round, 0..100, "%") { c.copy(round = it) }
            Detail("0%는 직각, 100%는 반원형이에요. 카메라 영역이 모서리 밖으로 나가지 않도록 좁은 크기에서는 반경을 제한해요.")
            if (mode == Preview.ACTIVE) control("활동 좌우 여백", c.wings, 40..200, "%") { c.copy(wings = it) }
        }
    }
    TextButton(onClick=retry) { Text("카메라 위치 다시 측정") }
    Detail("기본·활동·확장 위치는 화면 해상도별로 따로 저장해요. 추천 비율로 복원하면 모두 자동 정렬로 돌아가요.")
}
