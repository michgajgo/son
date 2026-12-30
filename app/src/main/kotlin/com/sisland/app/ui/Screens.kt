package com.sisland.app.ui

import android.os.Build
import androidx.core.net.toUri
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.DeviceGate
import com.sisland.app.device.Verdict
import com.sisland.app.runtime.IslandController
import com.sisland.app.state.*

@Composable
fun UnsupportedScreen(refresh: () -> Unit) {
    Spacer(Modifier.height(32.dp))
    Heading("갤럭시 S24 이상 전용")
    Detail(when (DeviceGate.verdict) {
        Verdict.NOT_SAMSUNG -> "삼성 갤럭시 S24 이상에서만 사용할 수 있어요."
        Verdict.INVALID_MODEL -> "갤럭시 S 시리즈 모델 코드를 확인할 수 없어요."
        else -> "이 모델은 아직 지원 목록에 없어요."
    })
    Text("${Build.MANUFACTURER}  ·  ${Build.MODEL}", fontWeight = FontWeight.SemiBold)
    DeviceGate.debugOverride()?.let { skipCheck ->
        OutlinedButton(onClick = { skipCheck(); refresh() }) { Text("디버그 전용 기기 검사 건너뛰기") }
    }
}

internal enum class Page(val label: String, val icon: Glyph) {
    HOME("홈",Glyph.HOME), OPTIONS("표시",Glyph.SETTINGS), SIZE("크기",Glyph.TARGET),
    PERMISSIONS("권한",Glyph.CHECK), APPS("앱별 숨김",Glyph.LOCK)
}

internal enum class Section(val title: String) { STATUS("상태바"), NOTICE("알림"), SHAPE("모양"), SECURITY("보안") }

@Composable
internal fun BottomTabs(page: Page, go: (Page) -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
        horizontalAlignment=Alignment.CenterHorizontally) {
        HorizontalDivider()
        Row(Modifier.widthIn(max=460.dp).fillMaxWidth().padding(horizontal=10.dp,vertical=6.dp).selectableGroup(),
            horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for (item in Page.entries.filterNot { it==Page.APPS }) {
                val active = item==page || (item==Page.OPTIONS && page==Page.APPS)
                val color = if (active) Blue else Muted
                Column(Modifier.weight(1f).clip(Inner)
                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(active,role=Role.Tab) { go(item) }.heightIn(min=52.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    IconLine(item.icon,color)
                    Text(item.label,color=color,fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=12.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}

@Composable
internal fun Header(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        Heading(title)
        trailing()
    }
}

private fun summary(s: IslandState) = when {
    !s.permissions.granted -> "필수 권한을 허용해 주세요."
    s.phase == Phase.STARTING -> "서비스를 연결하고 있어요."
    else -> when (s.reason) {
        Reason.DISCONNECTED,Reason.TIMEOUT -> "서비스에 다시 연결하고 있어요."
        Reason.POSITION,Reason.NO_CUTOUT -> "세로 화면에서 카메라 위치를 다시 맞춰 주세요."
        Reason.WINDOW -> "접근성 서비스를 확인해 주세요."
        Reason.LOCKED -> "잠금을 풀면 다시 표시해요."
        Reason.LANDSCAPE -> "가로 화면에서는 잠시 숨겨요."
        Reason.PROTECTED -> "보호할 앱에서는 숨겨요."
        Reason.KEYBOARD -> "키보드가 열려 있어 잠시 숨겨요."
        Reason.FULLSCREEN -> "전체 화면에서는 잠시 숨겨요."
        Reason.MEASURING -> "카메라 위치를 측정하고 있어요."
        else -> when {
            !s.userEnabled -> "켜면 카메라 옆에 활동이 표시돼요."
            s.queue.visible.isNotEmpty() -> "활동 ${s.queue.visible.size}개를 표시하고 있어요."
            s.options.transparent -> "활동이 시작되면 알약이 나타나요."
            s.options.torchShortcut -> "알약을 길게 눌러 손전등을 켜요."
            else -> "음악·통화·시계를 카메라 옆에 띄워요."
        }
    }
}

@Composable
internal fun HomeScreen(s: IslandState, controller: IslandController, setup: () -> Unit,
                        calibrate: () -> Unit, options: (Section) -> Unit) {
    val ready = s.permissions.granted
    val state = when {
        !ready -> "권한 필요"
        s.phase == Phase.STARTING -> "연결 중"
        s.visible -> "표시 중"
        s.active && s.reason != null -> "일시 숨김"
        s.active -> "활동 대기"
        s.userEnabled -> "연결 대기"
        else -> "꺼짐"
    }
    val color = when {
        !ready -> MaterialTheme.colorScheme.error
        s.active && s.reason == null -> Positive
        else -> Muted
    }
    Header("S 아일랜드") { Tag(state,color,color.copy(alpha=.11f)) }
    PreviewCard(s)
    Sheet {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).background(color,androidx.compose.foundation.shape.CircleShape))
                    Heading(when (state) {
                        "표시 중" -> "켜져 있어요"
                        "꺼짐" -> "꺼져 있어요"
                        else -> state
                    })
                }
                Detail(summary(s))
            }
            if (!ready && !s.userEnabled) Action("권한 설정",onClick=setup)
            else Box(Modifier.heightIn(min=48.dp).semanticsLabel("S 아일랜드 켜기 또는 끄기")
                .toggleable(s.userEnabled,role=Role.Switch) {
                    if (!it) controller.stop() else if (!ready) setup() else controller.start()
                },contentAlignment=Alignment.Center) { ToggleTrack(s.userEnabled) }
        }
        if ((!ready && s.userEnabled) || s.reason in listOf(Reason.WINDOW,Reason.DISCONNECTED,Reason.TIMEOUT))
            Action("권한 확인",onClick=setup)
        if (s.reason in listOf(Reason.POSITION,Reason.NO_CUTOUT))
            Action("다시 측정") { if (s.active) controller.remeasure() else controller.start() }
    }
    val o = s.options
    val position = if (s.calibration.idleTopPx >= 0) "직접 지정" else "자동"
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            QuickTile(Glyph.TARGET,"크기·위치","${o.preset.title} · $position",click=calibrate)
            TorchTile(s,controller,setup)
        }
        Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            QuickTile(Glyph.GRID,"빠른 설정","표시 옵션 · 알림창 타일") { options(Section.STATUS) }
            QuickTile(Glyph.CHECK,"권한·진단","서비스와 배터리",badge={
                if (ready) Tag("2 / 2 완료",Positive,MaterialTheme.colorScheme.tertiaryContainer)
                else Tag("설정 필요",MaterialTheme.colorScheme.error,MaterialTheme.colorScheme.errorContainer)
            },click=setup)
        }
    }
    Sheet(gap=2.dp,padding=10.dp) {
        Shortcut(Glyph.CLOCK,"상태바 · 잠금화면",if (o.cleanStatus) "S 아일랜드 상태바" else "기본 상태바 사용") { options(Section.STATUS) }
        val notice = if (!o.banners) "배너 꺼짐" else if (o.hideText) "내용 숨김" else "공개 알림 표시"
        Shortcut(Glyph.BELL,"알림 · 미니 이벤트","$notice · ${o.noticeMs / 1000f}초") { options(Section.NOTICE) }
        Shortcut(Glyph.LOCK,"개인정보 · 앱별 숨김","금융·인증 앱 자동 숨김") { options(Section.SECURITY) }
    }
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) { Detail("${Build.MODEL} · Android ${Build.VERSION.RELEASE}") }
}

@Composable
private fun Shortcut(icon: Glyph, title: String, hint: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Inner).clickable(role=Role.Button,onClick=click)
        .heightIn(min=56.dp).padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        IconLine(icon)
        Column(Modifier.weight(1f)) {
            Text(title,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
            Detail(hint)
        }
        IconLine(Glyph.NEXT,Muted,16.dp)
    }
}

@Composable
private fun RowScope.QuickTile(icon: Glyph, title: String, hint: String, active: Boolean = false,
                               badge: @Composable () -> Unit = { IconLine(Glyph.NEXT,Muted,16.dp) },click: () -> Unit) {
    val color = if (active) Color.White else Ink
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp))
        .background(if (active) Blue else MaterialTheme.colorScheme.surface).clickable(role=Role.Button,onClick=click)
        .padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=25.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) { IconLine(icon,color); badge() }
        Column {
            Text(title,color=color,fontSize=15.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
            Text(hint,color=if (active) Color.White.copy(.86f) else Muted,fontSize=12.sp,lineHeight=17.sp)
        }
    }
}

@Composable
private fun RowScope.TorchTile(s: IslandState, controller: IslandController, setup: () -> Unit) {
    val context = LocalContext.current
    fun permitted() = context.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(permitted()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted=it
        denied=!it
        if (it) controller.refreshTorchAccess()
    }
    LifecycleResumeEffect(controller) {
        granted=permitted()
        if (granted) controller.refreshTorchAccess()
        onPauseOrDispose { }
    }
    val on=s.torch.on
    val hint=when {
        !s.permissions.granted -> "필수 권한 설정"
        s.phase!=Phase.RUNNING -> "아일랜드를 먼저 켜세요"
        !granted -> "카메라 권한 허용"
        !s.torch.available -> "지금은 사용할 수 없어요"
        on -> "탭해서 끄기"
        else -> "탭해서 켜기"
    }
    QuickTile(Glyph.SUN,"손전등",hint,active=on,badge={
        if (on) Tag("켜짐",Blue,Color.White) else Tag("꺼짐",Muted,Fill)
    }) {
        when {
            !s.permissions.granted -> setup()
            s.phase!=Phase.RUNNING -> android.widget.Toast.makeText(context,hint,android.widget.Toast.LENGTH_SHORT).show()
            !granted && denied -> context.openFirst(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri()))
            !granted -> request.launch(Manifest.permission.CAMERA)
            s.torch.available -> controller.setTorch(!on)
        }
    }
}
