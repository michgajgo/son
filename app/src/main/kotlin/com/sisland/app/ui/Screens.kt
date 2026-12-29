package com.sisland.app.ui

import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sisland.app.overlay.TorchIcon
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

val Blue = Color(0xFF165BD5)
val Paper = Color(0xFFF4F6FA)
val Ink = Color(0xFF10192A)
val Muted = Color(0xFF4C5D76)
val Panel = RoundedCornerShape(24.dp)

@Composable
fun Heading(title: String) = Text(title, fontSize = 30.sp, lineHeight = 39.sp,
    fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)

@Composable
fun Detail(text: String) = Text(text, color = Muted, fontSize = 15.sp, lineHeight = 24.sp)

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

enum class Destination { ACCESS, NOTIFICATIONS, BATTERY, INFO }

@Composable
fun OnboardingScreen(s: IslandState, unrestricted: Boolean, launchSettings: (Destination) -> Unit, done: () -> Unit) {
    var help by rememberSaveable { mutableStateOf(false) }
    val p = s.permissions
    Heading(if (s.onboarded) "권한 확인" else "S 아일랜드 설정")
    Detail("두 가지 권한을 허용한 뒤 메인 화면에서 켜세요. 카메라 양쪽에 활동을 표시하고 주변 배경은 그대로 보여요.")
    LinearProgressIndicator(progress = { listOf(p.accessibility,p.notifications).count { it } / 2f },
        modifier = Modifier.fillMaxWidth())
    Column(Modifier.fillMaxWidth().background(Color.White, Panel).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PermissionStep("1. 접근성 서비스", "설치된 앱에서 S 아일랜드를 켜세요. 밝기 반전을 직접 켤 때만 화면을 캡처해 상단 색상과 밝기를 읽고 이미지를 즉시 버려요. 글자나 입력값은 조회하지 않아요.",
            p.accessibility, "접근성 설정") { launchSettings(Destination.ACCESS) }
        HorizontalDivider()
        PermissionStep("2. 알림 접근", "음악과 통화, 시계, 진행률을 표시하고 일반 알림은 기본적으로 내용 없이 알려요. 알림·음악 정보를 저장하거나 외부로 보내지 않아요.",
            p.notifications, "알림 접근 설정") { launchSettings(Destination.NOTIFICATIONS) }
        HorizontalDivider()
        PermissionStep("3. 배터리 설정 · 선택", "표시가 자주 끊기면 배터리 최적화 목록에서 제외하거나 앱 정보의 배터리 사용을 제한 없음으로 바꿔 주세요.",
            unrestricted, "배터리 설정") { launchSettings(Destination.BATTERY) }
    }
    if (!p.granted && Build.VERSION.SDK_INT >= 33) {
        TextButton(onClick = { help = !help }) { Text(if (help) "안내 접기" else "‘제한된 설정’으로 차단됐나요?") }
        if (help) {
            Detail("직접 설치한 앱은 Android 15·16 등에서 설정이 제한될 수 있어요. 출처를 신뢰할 때만 앱 정보 → 오른쪽 위 더보기 → 제한된 설정 허용을 선택하고 돌아오세요. 기기 정책에 따라 이 항목이 없을 수 있어요.")
            OutlinedButton(onClick = { launchSettings(Destination.INFO) }) { Text("앱 정보 열기") }
        }
    }
    Button(onClick = done, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
        Text(if (p.granted) "설정 마치기" else "꺼진 상태로 돌아가기")
    }
}

@Composable
private fun PermissionStep(title: String, description: String, allowed: Boolean, label: String, launch: () -> Unit) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Detail(description)
    OutlinedButton(onClick = launch) { Text(if (allowed) "$label · 허용됨" else label) }
}

private fun description(s: IslandState) = when {
    !s.permissions.granted -> "필수 권한이 없어 표시할 수 없어요. 권한을 확인해 주세요."
    s.phase == Phase.STARTING -> "접근성과 알림 서비스를 연결하고 있어요."
    else -> when (s.reason) {
        Reason.DISCONNECTED, Reason.TIMEOUT -> "서비스에 다시 연결하고 있어요."
        Reason.POSITION -> "카메라 위치를 맞출 수 없어요. 세로 화면에서 다시 측정해 주세요."
        Reason.WINDOW -> "알약을 표시할 수 없어요. 접근성 서비스를 확인해 주세요."
        Reason.LOCKED -> "화면 잠금을 풀면 다시 표시해요."
        Reason.LANDSCAPE -> "가로 화면에서는 잠시 숨겨요."
        Reason.PROTECTED -> "보호할 앱에서 아일랜드를 숨겼어요."
        Reason.KEYBOARD -> "키보드가 열려 있어 잠시 숨겼어요."
        Reason.FULLSCREEN -> "전체 화면이나 게임에서 잠시 숨겼어요."
        Reason.MEASURING -> "카메라 위치를 측정하고 있어요."
        Reason.NO_CUTOUT -> "카메라 영역이 확인되지 않아 숨겼어요. 세로 화면에서 다시 측정해 주세요."
        else -> when {
            s.visible && s.queue.visible.isNotEmpty() -> "활동 ${s.queue.visible.size}개를 표시하고 있어요. 길게 눌러 펼치고 좌우로 밀어 표시만 숨기세요."
            s.active && s.options.transparent -> "활동을 기다리는 동안에는 알약을 숨겨요."
            s.visible && s.options.torchShortcut -> "빈 알약을 길게 누르면 손전등을 켤 수 있어요."
            s.visible -> "실시간 활동을 기다리고 있어요. 빈 알약은 터치를 가로채지 않아요."
            else -> "켜면 전면 카메라 주위에 음악과 전화, 시계 활동이 나타나요."
        }
    }
}

@Composable
fun HomeScreen(s: IslandState, controller: IslandController, setup: () -> Unit, calibrate: () -> Unit, tile: () -> Unit, options: () -> Unit, diagnostic: () -> Unit) {
    Heading("S 아일랜드")
    PillPreview(s, false)
    Column(Modifier.fillMaxWidth().background(Color.White, Panel).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                s.phase == Phase.STARTING -> "연결 중"
                s.visible -> "표시 중"
                s.active -> "일시 숨김"
                s.userEnabled -> "연결 대기"
                else -> "꺼짐"
            }, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 23.sp)
            Switch(checked = s.userEnabled, onCheckedChange = { enabled ->
                if (!enabled) controller.stop() else if (!s.permissions.granted) setup() else controller.start()
            }, modifier = Modifier.semanticsLabel("아일랜드 켜기 또는 끄기"))
        }
        Detail(description(s))
        if (!s.permissions.granted || s.reason in listOf(Reason.WINDOW,Reason.DISCONNECTED,Reason.TIMEOUT)) {
            Button(onClick = setup) { Text("권한 복구") }
        }
        if (s.reason == Reason.POSITION || s.reason == Reason.NO_CUTOUT) {
            Button(onClick = { if (s.active) controller.remeasure() else controller.start() }) { Text("다시 측정") }
        }
    }
    Column(Modifier.fillMaxWidth().background(Color.White, Panel)) {
        MenuRow("크기와 위치", "추천 비율 복원과 모션 미리보기", calibrate)
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        MenuRow("표시와 개인정보", "상태바, 잠금화면, 제스처와 앱별 숨김",options)
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        MenuRow("빠른 설정에 추가", "알림창에서 바로 켜고 끄기", tile)
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        MenuRow("권한과 배터리", if (s.permissions.granted) "필수 권한 2개 허용됨" else "설정 필요", setup)
        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        MenuRow("자가 진단", "카메라 영역과 권한 상태 확인",diagnostic)
    }
    if (s.phase==Phase.RUNNING) TorchPanel(s,controller)
    Detail("${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE}")
}

@Composable
private fun TorchPanel(s: IslandState, controller: IslandController) {
    val context=LocalContext.current
    fun hasCamera()=context.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(hasCamera()) }
    var denied by remember { mutableStateOf(false) }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed=granted
        denied=!granted
        if (granted) controller.refreshTorchAccess()
    }
    LifecycleResumeEffect(context) {
        allowed=hasCamera()
        if (allowed) controller.refreshTorchAccess()
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxWidth().background(Color.White,Panel).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).background(Color.Black,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center) {
                TorchIcon(s.torch.on,28.dp)
            }
            Text("손전등",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp)
            if (allowed) Switch(s.torch.on,{ controller.setTorch(it) },enabled=s.torch.available,
                modifier=Modifier.semanticsLabel("손전등 켜기 또는 끄기"))
        }
        if (!allowed) {
            Detail("손전등을 직접 켜고 끄려면 카메라 권한이 필요해요. 사진을 촬영하지 않아요.")
            OutlinedButton(onClick={
                if (!denied) request.launch(Manifest.permission.CAMERA)
                else context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")))
            }) { Text(if (denied) "앱 권한 설정 열기" else "손전등 제어 허용") }
        } else {
            Detail(if (!s.torch.available) "카메라를 사용하는 중에는 손전등이 잠시 비활성화될 수 있어요."
                else "켜진 손전등 아이콘을 탭하면 끄고, 길게 누르면 제어 카드를 열어요.")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("빈 알약 길게 눌러 켜기",Modifier.weight(1f))
                Switch(s.options.torchShortcut,{ controller.options(s.options.copy(torchShortcut=it,transparent=if (it) false else s.options.transparent)) },
                    modifier=Modifier.semanticsLabel("빈 알약 손전등 단축 동작"))
            }
        }
    }
}

@Composable
private fun MenuRow(title: String, detail: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Detail(detail)
        }
        Text("›", fontSize = 26.sp, color = Muted)
    }
}
