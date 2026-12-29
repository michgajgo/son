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
import kotlin.math.*

fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }

@Composable
fun PillPreview(s: IslandState, guides: Boolean) {
    val m = s.measurement
    val hole = m?.hole
    val c = s.calibration
    val scale = s.options.preset.scale
    val pill = m?.let { PillBoundsCalculator.calculate(it,c.copy(width=(c.width*scale).toInt(),height=(c.height*scale).toInt())) }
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
        Box(Modifier.weight(1f)) { Heading("미세 보정") }
        TextButton(onClick = back) { Text("완료") }
    }
    PillPreview(s, true)
    val m = s.measurement
    val hole = m?.hole
    if (m == null || hole == null) {
        Detail("추정 위치에는 알약을 표시하지 않아요. 세로로 돌린 뒤 다시 측정해 주세요.")
        Button(onClick = retry) { Text("다시 측정") }
        return
    }
    Detail("감지 영역  ${hole.width} × ${hole.height}px\n중심 X  ${hole.centerX}px    상단 Y  ${hole.top}px\n화면  ${m.screen.width} × ${m.screen.height}  ·  ${m.screen.density}dpi")
    Detail(if (s.visible) "앞면의 검은 알약에 바로 반영돼요." else "지금은 확대 미리보기에서만 조정해요.")
    val c = s.calibration
    Column(Modifier.fillMaxWidth().background(Color.White, Panel).padding(18.dp)) {
        @Composable fun control(title: String, value: Int, range: IntRange, unit: String, update: (Int) -> Calibration) {
            val label = "$value$unit"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(label, color = Blue, fontWeight = FontWeight.Bold)
            }
            Slider(value.toFloat(), onValueChange = { controller.adjust(update(it.roundToInt())) },
                onValueChangeFinished = controller::save, valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.semantics { contentDescription = title; stateDescription = label })
        }
        control("가로 위치 X", c.x, -20..20, "px") { c.copy(x = it) }
        control("세로 위치 Y", c.y, -20..20, "px") { c.copy(y = it) }
        control("너비", c.width, 50..180, "%") { c.copy(width = it) }
        control("높이", c.height, 50..180, "%") { c.copy(height = it) }
        control("모서리 둥글기", c.round, 0..100, "%") { c.copy(round = it) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { controller.adjust(Calibration()); controller.save() }) { Text("기본값 복원") }
        OutlinedButton(onClick = retry) { Text("다시 측정") }
    }
    Detail("보정값은 화면 해상도와 밀도별로 이 기기에 저장돼요. 파란 선은 감지된 카메라 영역의 중심이에요.")
}
