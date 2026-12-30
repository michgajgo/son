package com.sisland.app.ui

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sisland.app.state.IslandState

internal enum class Destination { ACCESS, NOTIFICATIONS, BATTERY, INFO }

@Composable
internal fun OnboardingScreen(s: IslandState, unrestricted: Boolean, launchSettings: (Destination) -> Unit, done: () -> Unit) {
    var help by rememberSaveable { mutableStateOf(false) }
    val p = s.permissions
    val count = listOf(p.accessibility,p.notifications).count { it }
    ScrollPage {
        Header(if (s.onboarded) "권한·진단" else "S 아일랜드 설정") {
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
        }
        Sheet(gap=2.dp,padding=18.dp) {
            OptionSwitch("접근성 서비스",p.accessibility,"알약을 표시하고 입력값은 읽지 않아요.") {
                launchSettings(Destination.ACCESS)
            }
            OptionSwitch("알림 접근",p.notifications,"활동을 감지해요. 외부로 보내지 않아요.") {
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
        }
    }
}
