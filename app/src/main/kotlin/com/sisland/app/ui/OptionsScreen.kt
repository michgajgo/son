package com.sisland.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.runtime.IslandController
import com.sisland.app.settings.Maintenance
import com.sisland.app.state.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun bluetooth(ctx: Context) = Build.VERSION.SDK_INT<31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED

private fun Context.openFirst(vararg intents: Intent?) {
    for (intent in intents.filterNotNull()) if (runCatching { startActivity(intent) }.isSuccess) return
    android.widget.Toast.makeText(this,"이 기기에서 설정을 열 수 없어요.",android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun DurationSlider(name: String, ms: Int, save: (Int)->Unit) {
    var value by remember(ms) { mutableFloatStateOf(ms.bannerRange()/1000f) }
    Text("$name  ${value}초",color=Blue,fontWeight=FontWeight.SemiBold)
    Slider(value,{ value=(it*2).roundToInt()/2f },Modifier.semanticsLabel(name),valueRange=2f..8f,steps=11,
        onValueChangeFinished={ save((value*1000).roundToInt()) })
}

@Composable
private fun Top(title: String,back: () -> Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Heading(title) }
        TextButton(onClick=back) { Text("완료") }
    }
}
@Composable
private fun Group(title: String, content: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White,Panel).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,fontWeight=FontWeight.Bold,fontSize=18.sp)
        content()
    }
}
@Composable
private fun OptionSwitch(label: String, checked: Boolean, change: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),lineHeight=23.sp)
        Switch(checked,change,Modifier.semanticsLabel(label))
    }
}
@Composable
private fun Choices(labels: List<String>,selected: Int, set: (Int)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i,label -> FilterChip(i==selected,{set(i)},{Text(label)}) }
    }
}
@Composable
fun OptionsScreen(s: IslandState,controller: IslandController,apps: ()->Unit,back: ()->Unit) {
    val o=s.options
    val context=LocalContext.current
    var nearby by remember { mutableStateOf(bluetooth(context)) }
    val permit=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { nearby=it }
    val audioAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        controller.options(controller.state.value.options.copy(spectrum=granted))
    }
    var confirm by remember { mutableStateOf<Maintenance?>(null) }
    val recentSources by controller.recentNotificationSources.collectAsState()
    Top("표시와 개인정보",back)
    Group("상태바와 잠금화면") {
        OptionSwitch("S 아일랜드 상태바",o.cleanStatus) { controller.options(o.copy(cleanStatus=it)) }
        if (o.cleanStatus || (o.showLocked && o.cleanLockStatus)) {
            OptionSwitch("기존 아이콘 가림",o.coverStatus) { controller.options(o.copy(coverStatus=it)) }
            Detail("시계 옆에 최근 알림 앱을 두 개까지 표시해요. 가림을 켜면 양쪽에 각각 짧은 배경을 그려 삼성 아이콘을 덮어요. 양옆을 터치하거나 알림창을 내릴 수 있어요.")
            if (!o.coverStatus) Detail("투명 배경에서 원래 아이콘을 숨기려면 Good Lock의 QuickStar에서 시계와 표시 아이콘을 조절하세요.")
            OutlinedButton(onClick={
                context.openFirst(
                    context.packageManager.getLaunchIntentForPackage("com.samsung.android.goodlock"),
                    Intent(Intent.ACTION_VIEW,Uri.parse("samsungapps://ProductDetail/com.samsung.android.goodlock")))
            }) { Text("Good Lock 열기") }
            OptionSwitch("24시간제",o.clock24) { controller.options(o.copy(clock24=it)) }
            OptionSwitch("통신사 이름 표시",o.carrier) { controller.options(o.copy(carrier=it)) }
            OptionSwitch("Wi-Fi·모바일 데이터 표시",o.networkLabel) { controller.options(o.copy(networkLabel=it)) }
            if (!o.coverStatus) {
                Text("시간과 아이콘 색상",fontWeight=FontWeight.SemiBold)
                Choices(listOf("시스템 테마","흰색","검정"),o.ink.ordinal) {
                    controller.options(o.copy(ink=StatusInk.entries[it]))
                }
            }
        }
        OptionSwitch("잠금화면에 표시",o.showLocked) { controller.options(o.copy(showLocked=it)) }
        Detail("잠금 중에는 활동과 충전 상태만 보여요. 제목·앨범아트·버튼은 숨겨요.")
        if (o.showLocked) {
            OptionSwitch("잠금화면에도 S 아일랜드 상태바 표시",o.cleanLockStatus) {
                controller.options(o.copy(cleanLockStatus=it))
            }
            Text("잠금 해제 효과",fontWeight=FontWeight.SemiBold)
            Choices(listOf("자물쇠","얼굴 윤곽과 체크"),if (o.unlockCheck) 1 else 0) {
                controller.options(o.copy(unlockCheck=it==1))
            }
            Detail("휴대폰 잠금이 풀릴 때만 표시해요. 다른 앱의 인증 결과는 읽지 않아요.")
        }
    }
    Group("알림과 미니 이벤트") {
        OptionSwitch("일반 알림 배너",o.banners) {controller.options(o.copy(banners=it))}
        DurationSlider("알림 표시 시간",o.noticeMs) { controller.options(o.copy(noticeMs=it)) }
        DurationSlider("충전·소리 등 미니 이벤트",o.eventMs) { controller.options(o.copy(eventMs=it,referenceEvents=false)) }
        OptionSwitch("손전등·소리 모드는 약 2초 표시",o.referenceEvents) { controller.options(o.copy(referenceEvents=it)) }
        Detail("알림을 누르면 앱이 열리고, 길게 누르면 카드가 펼쳐져요. 누르거나 펼쳐 둔 동안에는 사라지지 않아요. 위나 양옆으로 밀어 닫으세요.")
        OptionSwitch("알림 내용 숨기기",o.hideText) {controller.options(o.copy(hideText=it))}
        Detail("끄면 공개 알림의 제목과 펼친 카드의 본문을 볼 수 있어요. 비공개 내용과 인증번호는 숨겨요.")
        HorizontalDivider()
        Text("아일랜드에만 알림 표시",fontWeight=FontWeight.SemiBold)
        Detail("아래에서 최근 앱을 고른 뒤 One UI의 ‘팝업으로 표시’만 끄세요. 알림 자체를 켜 두어야 아일랜드와 알림창에서 계속 볼 수 있어요.")
        for (source in recentSources) key(source.pkg,source.channelId) {
            val appName=remember(source.pkg) {
                runCatching { context.packageManager.run {
                    getApplicationLabel(getApplicationInfo(source.pkg,0)).toString()
                } }.getOrDefault(source.pkg)
            }
            OutlinedButton(onClick={
                val appSettings=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,source.pkg)
                val channel=source.channelId?.let { id -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,source.pkg).putExtra(Settings.EXTRA_CHANNEL_ID,id) }
                context.openFirst(channel,appSettings)
            }) { Text("$appName 팝업 설정") }
        }
        val notifications=Intent("android.settings.NOTIFICATION_SETTINGS").setPackage("com.android.settings")
        OutlinedButton(onClick={ context.openFirst(
            Intent("com.samsung.settings.NOTIFICATION_POPUP_STYLE").setPackage("com.android.settings"),
            Intent().setClassName("com.android.settings","com.android.settings.Settings\$NotificationPopUpStyleActivity"),
            notifications,Intent(android.provider.Settings.ACTION_SETTINGS)) }) { Text("알림 팝업 스타일 설정") }
        OutlinedButton(onClick={ context.openFirst(Intent("android.settings.ALL_APPS_NOTIFICATION_SETTINGS").setPackage("com.android.settings"),
            notifications,Intent(android.provider.Settings.ACTION_SETTINGS)) }) { Text("전체 앱 알림 설정") }
    }
    Group("알약 크기") {
        Choices(Preset.entries.map { it.title },o.preset.ordinal) { controller.options(o.copy(preset=Preset.entries[it])) }
        Text("두 번째 활동의 버블 위치",fontWeight=FontWeight.SemiBold)
        Choices(listOf("왼쪽","오른쪽","합치기"),o.side.ordinal) { controller.options(o.copy(side=Side.entries[it])) }
        Detail("분리할 공간이 좁으면 한 알약에 함께 표시해요.")
    }
    Group("제스처") {
        var sensitivity by remember(o.sensitivity) { mutableFloatStateOf(o.sensitivity.toFloat()) }
        Text("스와이프 감도  ${sensitivity.roundToInt()}%",color=Blue)
        Slider(sensitivity,{sensitivity=it},Modifier.semanticsLabel("스와이프 감도"),valueRange=60f..160f,steps=9,
            onValueChangeFinished={controller.options(o.copy(sensitivity=sensitivity.roundToInt()))})
        Detail("알약을 누르면 앱이 열리고, 길게 누르거나 아래로 밀면 펼쳐져요. 접힌 알약을 옆으로 밀면 표시만 숨겨요. 활동이 여러 개면 펼친 카드를 옆으로 넘길 수 있어요. 위로 밀거나 버튼 없는 곳을 누르면 접혀요.")
    }
    Group("개인정보와 화면 보호") {
        OptionSwitch("키보드를 열면 숨기기",o.hideKeyboard) {controller.options(o.copy(hideKeyboard=it))}
        OptionSwitch("스크린샷과 화면 녹화에서 숨기기",o.secureCapture) {controller.options(o.copy(secureCapture=it))}
        OptionSwitch("재생 소리에 맞춘 실시간 파형",o.spectrum) { enabled ->
            if (enabled) audioAccess.launch(Manifest.permission.RECORD_AUDIO)
            else controller.options(o.copy(spectrum=false))
        }
        Detail("Android는 출력 소리의 주파수 분석에도 마이크 권한을 요구해요. 녹음하거나 저장하지 않아요. 허용하지 않으면 재생 상태에 맞춰 움직여요.")
        OptionSwitch("전체 화면·게임에서 숨기기",o.fullscreen) {controller.options(o.copy(fullscreen=it))}
        OutlinedButton(onClick=apps) { Text("앱별 숨김 설정") }
        OptionSwitch("활동이 없을 때 알약 숨기기",o.transparent) {controller.options(o.copy(transparent=it,torchShortcut=if (it) false else o.torchShortcut))}
        OptionSwitch("번인 방지 미세 이동",o.drift) {controller.options(o.copy(drift=it))}
        if (!nearby) {
            OutlinedButton(onClick={permit.launch(Manifest.permission.BLUETOOTH_CONNECT)}) { Text("주변 기기 허용 · 선택") }
            Detail("지원하는 이어폰의 배터리 신호를 받으려면 허용 후 아일랜드를 껐다 켜세요.")
        } else Detail("주변 기기 허용됨 · 배터리 신호를 보내는 이어폰만 잔량을 표시해요.")
    }
    Group("백그라운드 실행") {
        Detail("앱 정보에서 배터리 → 제한 없음을 선택하세요. One UI 버전에 따라 메뉴 위치가 달라요.")
        OutlinedButton(onClick={
            val uri = android.net.Uri.parse("package:${context.packageName}")
            val battery = Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL",uri)
                .putExtra(Intent.EXTRA_PACKAGE_NAME,context.packageName)
            runCatching { context.startActivity(battery) }.recoverCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))
            }
        }) { Text("삼성 배터리 제한 없음 설정") }
    }
    Group("설정 백업") {
        Detail(if(s.hasBackup) "이 기기에 저장된 백업 1개가 있어요. 초기화해도 백업은 남아요." else "화면별 보정값과 표시 옵션을 이 기기에 한 벌 보관해요.")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick={confirm=Maintenance.BACKUP}) {Text("백업")}
            TextButton(onClick={confirm=Maintenance.RESTORE},enabled=s.hasBackup) {Text("복원")}
            TextButton(onClick={confirm=Maintenance.RESET}) {Text("초기화")}
        }
    }
    confirm?.let { op ->
        val label=when(op){ Maintenance.BACKUP->"백업"; Maintenance.RESTORE->"복원"; Maintenance.RESET->"초기화" }
        AlertDialog(onDismissRequest={confirm=null},title={Text("설정 $label")},
            text={Text(if(op==Maintenance.BACKUP) "현재 설정으로 기기의 백업 한 개를 교체해요." else "모든 화면의 보정값과 표시 옵션을 ${label}해요.")},
            confirmButton={TextButton(onClick={controller.maintain(op); confirm=null}) {Text(label)}},
            dismissButton={TextButton(onClick={confirm=null}) {Text("취소")}})
    }
}

@Composable
fun AppRules(o: Options,set: (Options)->Unit,back: ()->Unit) {
    val pm=LocalContext.current.packageManager
    val apps by produceState<List<Pair<String,String>>?>(null) {
        value=withContext(Dispatchers.IO) {
            runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
                    .distinctBy { it.activityInfo.packageName }.map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                    .sortedWith(compareByDescending<Pair<String,String>> { Privacy.sensitive(it.first) }.thenBy { it.second })
            }.getOrDefault(emptyList())
        }
    }
    var search by remember { mutableStateOf("") }
    var limit by remember(search) { mutableIntStateOf(25) }
    Top("앱별 숨김",back)
    Detail("스위치를 켠 앱에서는 알약을 숨겨요. 금융·인증 앱은 이름과 패키지에 따라 기본 선택해요. 누락된 앱은 직접 추가해 주세요.")
    OutlinedTextField(search,{search=it},label={Text("앱 이름 검색")},singleLine=true,modifier=Modifier.fillMaxWidth())
    val rows=apps?.filter { it.second.contains(search,true) || it.first.contains(search,true) }
    if (rows==null) CircularProgressIndicator() else {
        if(rows.isEmpty()) Detail("일치하는 앱이 없어요.")
        rows.take(limit).forEach { (pkg,label) -> key(pkg) {
            OptionSwitch(label,o.blocked(pkg)) { block ->
                set(if(block) o.copy(blocked=o.blocked+pkg,allowed=o.allowed-pkg) else o.copy(blocked=o.blocked-pkg,allowed=o.allowed+pkg))
            }
        } }
        if(limit<rows.size) TextButton(onClick={limit+=25}) { Text("더 보기") }
    }
}

@Composable
fun Diagnostics(s: IslandState,unrestricted: Boolean,back: ()->Unit) {
    Top("자가 진단",back)
    Group("기기 모델") { Text(Build.MODEL) }
    Group("펀치홀 영역 · px") {
        val r=s.measurement?.hole
        Detail(if(r==null) "측정값 없음" else "왼쪽 ${r.left} · 위 ${r.top}\n오른쪽 ${r.right} · 아래 ${r.bottom}\n${r.width} × ${r.height}px")
    }
    Group("권한 상태") {
        listOf("접근성" to s.permissions.accessibility,"알림 접근" to s.permissions.notifications,
            "배터리 최적화 제외" to unrestricted,"주변 기기" to bluetooth(LocalContext.current)).forEach { (name,yes) ->
            Detail("$name  ·  ${if(yes) "허용" else "미허용"}")
        }
    }
    Group("서비스 재연결") {Detail(if(s.restarted) "24시간 이내 다시 연결됨" else "최근 재연결 기록 없음")}
}
