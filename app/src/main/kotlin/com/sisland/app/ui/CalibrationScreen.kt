package com.sisland.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.geometry.*
import com.sisland.app.runtime.IslandController
import com.sisland.app.state.IslandState
import com.sisland.app.state.Preview
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.*

fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }

@Composable
fun PillPreview(s: IslandState, guides: Boolean) {
    val m = s.measurement
    val hole = m?.hole
    val c = s.calibration
    val scale = s.options.preset.scale
    val pill = m?.let { PillBoundsCalculator.calculate(it,c,scale) }
    val caption = when {
        m != null && !m.screen.portrait -> "세로 화면에서 측정해 주세요"
        pill == null -> "카메라 영역을 찾지 못했어요"
        else -> "기본 알약 미리보기  ·  ${pill.box.width} × ${pill.box.height}px"
    }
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
                drawRoundRect(Color.Black, start, extent, CornerRadius(pill.radius * scale))
                val lens = min(hole.width, hole.height) * scale / 2f
                drawCircle(Color(0xFF111C30), lens, center)
                drawCircle(Color(0xFF050910), lens * .72f, center)
                drawCircle(Color(0xFF406395), lens * .16f, center - Offset(lens*.25f,lens*.3f))
                if (guides) {
                    val guide = Color(0xFF448CFF)
                    drawLine(guide, Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx())
                    drawLine(guide, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                    drawRoundRect(guide, start, extent, CornerRadius(pill.radius * scale), style = Stroke(1.dp.toPx()))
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
    if (!real) PillPreview(s, true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Preview.entries.forEach { entry ->
            FilterChip(mode == entry, {
                mode = entry
                controller.previewMode(entry)
            }, { Text(when (entry) { Preview.IDLE -> "기본"; Preview.ACTIVE -> "활동"; Preview.EXPANDED -> "확장" }) })
        }
    }
    val m = s.measurement
    val hole = m?.hole
    if (m == null || hole == null) {
        Detail("추정 위치에는 알약을 표시하지 않아요. 세로로 돌린 뒤 다시 측정해 주세요.")
        Button(onClick = retry) { Text("다시 측정") }
        return
    }
    Detail(if (real) "위 버튼을 눌러 실제 위치에서 움직임을 확인하세요. 완료하면 원래 활동으로 돌아가요."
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
        if (mode == Preview.EXPANDED) {
            control("좌우 여백",c.margin,0..40,"dp") { c.copy(margin=it) }
            control("카드 높이",c.cardHeight,120..280,"dp") { c.copy(cardHeight=it) }
            control("상단 위치",c.top,0..24,"dp") { c.copy(top=it) }
            control("모서리 반경",c.corner,20..52,"dp") { c.copy(corner=it) }
        } else {
            control("최소 상단 여백",c.floatingTopGap,0..20,"dp") { c.copy(floatingTopGap=it) }
            if (mode == Preview.ACTIVE) {
                control("활동 너비",c.activeWidth,40..260,"%") { c.copy(activeWidth=it) }
                control("활동 높이",c.activeHeight,40..260,"%") { c.copy(activeHeight=it) }
                control("활동 세로 위치 Y",c.activeY,-80..80,"px") { c.copy(activeY=it) }
            } else {
                control("기본 너비", c.width, 40..260, "%") { c.copy(width = it) }
                control("기본 높이", c.height, 40..260, "%") { c.copy(height = it) }
                control("기본 세로 위치 Y", c.y, -80..80, "px") { c.copy(y = it) }
            }
            control("가로 위치 X", c.x, -80..80, "px") { c.copy(x = it) }
            control("모서리 둥글기", c.round, 0..100, "%") { c.copy(round = it) }
            if (mode == Preview.ACTIVE) control("활동 좌우 여백", c.wings, 40..200, "%") { c.copy(wings = it) }
        }
    }
    TextButton(onClick=retry) { Text("카메라 위치 다시 측정") }
    Detail("기본과 활동의 너비·높이·세로 위치를 따로 저장해요. 상단 여백은 공통이며 카메라가 밖으로 나오면 자동으로 줄어들어요.")
}
