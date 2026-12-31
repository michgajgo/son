package com.sisland.app.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.state.IslandState
import com.sisland.app.state.Phase
import com.sisland.app.state.Reason

internal enum class Destination { ACCESS, NOTIFICATIONS, BATTERY, INFO }

@Composable
internal fun OnboardingScreen(s: IslandState, unrestricted: Boolean, launchSettings: (Destination) -> Unit,
                              biometric: SystemBiometricCheck, issues: List<Reason>, done: () -> Unit) {
    var help by rememberSaveable { mutableStateOf(false) }
    val p = s.permissions
    val count = listOf(p.accessibility,p.notifications).count { it }
    ScrollPage {
        Header(if (s.onboarded) "권한·진단" else "샘손 아일랜드 설정") {
            if (s.onboarded) TextButton(onClick=done) { Text("완료") }
        }
        Sheet(gap=14.dp) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Title("필수 권한 준비")
                    Detail(if (p.granted) "홈에서 아일랜드를 켤 수 있어요." else "두 가지 권한을 허용해 주세요.")
                }
                if (p.granted) Tag("2 / 2",Positive,MaterialTheme.colorScheme.tertiaryContainer)
                else Tag("$count / 2")
            }
            LinearProgressIndicator(progress={count/2f},modifier=Modifier.fillMaxWidth().height(8.dp).clip(Inner),
                color=Blue,trackColor=MaterialTheme.colorScheme.outlineVariant,drawStopIndicator={})
            if (!p.accessibility) {
                Button(onClick={ launchSettings(Destination.ACCESS) },modifier=Modifier.fillMaxWidth()) {
                    Text("접근성 켜기")
                }
                Detail("설치된 앱 목록이 열리면 ‘샘손 아일랜드’를 선택하고 사용을 켜 주세요.")
            } else if (!p.notifications) {
                Button(onClick={ launchSettings(Destination.NOTIFICATIONS) },modifier=Modifier.fillMaxWidth()) {
                    Text("알림 접근 허용하기")
                }
            }
        }
        Sheet(gap=2.dp,padding=18.dp) {
            OptionSwitch("접근성 서비스",p.accessibility,
                if (p.accessibility) "알약을 표시하고 입력값은 읽지 않아요." else "꺼져 있으면 화면에 알약을 띄울 수 없어요.") {
                launchSettings(Destination.ACCESS)
            }
            OptionSwitch("알림 접근",p.notifications,
                if (p.notifications) "활동을 감지해요. 외부로 보내지 않아요." else "꺼져 있으면 음악·통화 같은 활동을 표시할 수 없어요.") {
                launchSettings(Destination.NOTIFICATIONS)
            }
            OptionSwitch("배터리 제한 없음 · 선택",unrestricted,"백그라운드에서 계속 실행해요.") {
                launchSettings(Destination.BATTERY)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) Sheet(gap=6.dp,padding=16.dp) {
            Accordion("‘제한된 설정’으로 막혔나요?",help) { help=!help }
            if (help) {
                Detail("신뢰할 수 있는 곳에서 설치한 경우에만 허용하세요.")
                Text("1. 앱 정보 열기")
                Text("2. 우측 상단 메뉴(⋮)")
                Text("3. ‘제한된 설정 허용’")
                Action("앱 정보 열기",Modifier.fillMaxWidth()) { launchSettings(Destination.INFO) }
            }
        }
        if (!s.onboarded) Button(onClick=done,shape=RoundedCornerShape(16.dp),
            modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)) {
            Text(if (p.granted) "설정 마치기" else "꺼진 상태로 시작하기",fontWeight=FontWeight.Bold)
        }
        if (s.onboarded) {
            Sheet {
                Title("기기 생체 인증 테스트")
                Detail("실제 Android 인증 창을 열어요. 생체 정보와 인증 결과는 저장하거나 보내지 않아요.")
                Button(onClick=biometric::start,enabled=!biometric.running,modifier=Modifier.fillMaxWidth()) {
                    Text("시스템 인증 창 열기")
                }
                Detail(biometric.message,Modifier.semantics { liveRegion=LiveRegionMode.Polite })
            }
            BiometricMotionDemo()
        }
        Sheet {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Title("자가 진단")
                Tag(Build.MODEL,Muted,Fill)
            }
            val r=s.measurement?.hole
            Detail(if (r==null) "펀치홀 측정값이 없어요." else "펀치홀  ${r.width} × ${r.height}px")
            if (r!=null) Detail("왼쪽 ${r.left} · 위 ${r.top} · 오른쪽 ${r.right} · 아래 ${r.bottom}")
            Detail(if (s.restarted) "24시간 안에 서비스를 다시 연결했어요." else "최근 서비스 재연결 기록이 없어요.")
            Detail(if (bluetooth(LocalContext.current)) "주변 기기 접근 허용됨" else "주변 기기 접근 꺼짐")
            Detail(when {
                s.reason==Reason.PROTECTED -> "보호 화면에서만 알약을 숨겼어요. 서비스는 유지돼요."
                s.reason==Reason.FULLSCREEN -> "전체 화면에서만 알약을 숨겼어요. 서비스는 유지돼요."
                s.reason==Reason.KEYBOARD -> "키보드가 열려 있어 잠시 숨겼어요."
                s.phase==Phase.STARTING -> "접근성 서비스와 알림 서비스에 연결 중이에요."
                s.reason in setOf(Reason.DISCONNECTED,Reason.TIMEOUT) -> "서비스 연결이 끊겼어요. 다시 연결을 시도해요."
                s.reason in setOf(Reason.POSITION,Reason.WINDOW) -> "알약을 표시하는 중 오류가 있었어요. 다시 연결을 시도해요."
                s.phase==Phase.RUNNING -> "서비스 연결 중이에요. 활동이 없으면 알약이 숨겨질 수 있어요."
                s.userEnabled && !p.granted -> "필수 권한을 허용하면 다시 연결해요."
                s.userEnabled -> "서비스가 아직 연결되지 않았어요."
                else -> "아일랜드 스위치가 꺼져 있어요."
            })
            if (issues.isNotEmpty()) {
                Title("최근 감지한 문제")
                issues.forEach { reason ->
                    Detail(when (reason) {
                        Reason.DISCONNECTED -> "서비스 연결 끊김"
                        Reason.TIMEOUT -> "서비스 연결 시간 초과"
                        Reason.POSITION -> "알약 위치 적용 오류"
                        Reason.WINDOW -> "알약 표시 오류"
                        Reason.PERMISSION -> "필수 권한 해제"
                        else -> "서비스 오류"
                    })
                }
            } else Detail("최근 감지한 연결·표시 오류가 없어요.")
        }
    }
}

private enum class MotionSample { SUCCESS, FAILURE, FACE, FINGERPRINT }

@Composable
private fun BiometricMotionDemo() {
    var mode by remember { mutableStateOf<MotionSample?>(null) }
    var replay by remember { mutableIntStateOf(0) }
    val motion = remember { Animatable(0f) }
    val playhead = remember { Animatable(0f) }
    LaunchedEffect(replay) {
        val current = mode ?: return@LaunchedEffect
        when (current) {
            MotionSample.SUCCESS, MotionSample.FAILURE -> {
                motion.snapTo(0f)
                motion.animateTo(0f,keyframes {
                    durationMillis = 430
                    if (current == MotionSample.SUCCESS) 1f at 145 else {
                        1f at 70
                        -1f at 145
                        .5f at 215
                        -.3f at 280
                    }
                })
            }
            MotionSample.FACE, MotionSample.FINGERPRINT -> {
                playhead.snapTo(0f)
                playhead.animateTo(960f,androidx.compose.animation.core.tween(960,easing=androidx.compose.animation.core.LinearEasing))
            }
        }
    }
    Sheet {
        Title("잠금 해제·인증 모션 테스트")
        Detail("실제 인증 없이 화면 효과만 재생해요. 인증 정보와 결과는 저장하지 않아요.")
        val darkStage = mode == MotionSample.FACE || mode == MotionSample.FINGERPRINT
        val color = when (mode) {
            MotionSample.SUCCESS -> Positive
            MotionSample.FAILURE -> MaterialTheme.colorScheme.error
            else -> Blue
        }
        Box(Modifier.size(if (darkStage) 88.dp else 54.dp).graphicsLayer {
            scaleX=if (mode==MotionSample.SUCCESS) 1f+.16f*motion.value else 1f
            scaleY=scaleX
            translationX=if (mode==MotionSample.FAILURE) 5.dp.toPx()*motion.value else 0f
        }.background(if (darkStage) androidx.compose.ui.graphics.Color.Black else color.copy(alpha=.14f),
            RoundedCornerShape(if (darkStage) 26.dp else 14.dp)),contentAlignment=Alignment.Center) {
            when (mode) {
                MotionSample.FACE -> com.sisland.app.overlay.UnlockCheckCanvas(playhead.value,Modifier.size(56.dp))
                MotionSample.FINGERPRINT -> com.sisland.app.overlay.FingerprintUnlockCanvas(playhead.value,Modifier.size(56.dp))
                MotionSample.SUCCESS -> Text("✓",fontSize=28.sp,color=color,fontWeight=FontWeight.Bold)
                MotionSample.FAILURE -> Text("×",fontSize=28.sp,color=color,fontWeight=FontWeight.Bold)
                null -> Text("·",fontSize=28.sp,color=color,fontWeight=FontWeight.Bold)
            }
        }
        Detail(when (mode) {
            MotionSample.FACE -> "미리보기 · 얼굴 잠금 해제 모션"
            MotionSample.FINGERPRINT -> "미리보기 · 지문 잠금 해제 모션"
            MotionSample.SUCCESS -> "미리보기 · 인증 성공"
            MotionSample.FAILURE -> "미리보기 · 인증 실패"
            null -> "아래에서 테스트할 모션을 선택해 보세요."
        },Modifier.semantics { liveRegion=LiveRegionMode.Polite })
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action("얼굴 모션",Modifier.weight(1f)) { mode=MotionSample.FACE; replay++ }
            Action("지문 모션",Modifier.weight(1f)) { mode=MotionSample.FINGERPRINT; replay++ }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            TextButton(onClick={ mode=MotionSample.SUCCESS; replay++ }) { Text("성공 모션") }
            TextButton(onClick={ mode=MotionSample.FAILURE; replay++ }) { Text("실패 모션") }
        }
    }
}
