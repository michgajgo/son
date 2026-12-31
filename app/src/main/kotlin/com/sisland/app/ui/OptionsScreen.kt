package com.sisland.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.runtime.IslandController
import com.sisland.app.geometry.MotionFlow
import com.sisland.app.geometry.MotionSettings
import com.sisland.app.settings.Maintenance
import com.sisland.app.state.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun bluetooth(ctx: Context) = Build.VERSION.SDK_INT<31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED

internal fun Context.openFirst(vararg intents: Intent?) {
    for (intent in intents.filterNotNull()) if (runCatching { startActivity(intent) }.isSuccess) return
    android.widget.Toast.makeText(this,"이 기기에서 설정을 열 수 없어요.",android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun DurationSlider(name: String, ms: Int, save: (Int)->Unit) {
    var value by remember(ms) { mutableFloatStateOf(ms.bannerRange()/1000f) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
        Tag("${value}초")
    }
    IslandSlider(name,value,2f..8f,steps=11,move={ value=(it*2).roundToInt()/2f },
        finish={ save((value*1000).roundToInt()) })
}

@Composable
internal fun OptionsScreen(s: IslandState, controller: IslandController, section: Section,
                           choose: (Section)->Unit, apps: ()->Unit, tile: ()->Unit) {
    val o=s.options
    val context=LocalContext.current
    var nearby by remember { mutableStateOf(bluetooth(context)) }
    val permit=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { nearby=it }
    val audioAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        controller.options(controller.state.value.options.copy(spectrum=granted))
    }
    var confirm by remember { mutableStateOf<Maintenance?>(null) }
    LifecycleResumeEffect(context) {
        nearby=bluetooth(context)
        onPauseOrDispose { }
    }
    Header("표시·보안")
    Choices(Section.entries.map { it.title },section.ordinal,segments=true) { choose(Section.entries[it]) }
    key(section) {
        ScrollPage {
            when (section) {
                Section.STATUS -> StatusOptions(o,controller,tile)
                Section.NOTICE -> NoticeOptions(o,controller)
                Section.SHAPE -> ShapeOptions(s,controller)
                Section.SECURITY -> SecurityOptions(s,controller,apps,nearby,
                    { if (Build.VERSION.SDK_INT >= 31) permit.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                    { audioAccess.launch(Manifest.permission.RECORD_AUDIO) },{ confirm=it })
            }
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
private fun StatusOptions(o: Options, controller: IslandController, tile: ()->Unit) {
    val context=LocalContext.current
    Sheet(gap=6.dp) {
        val percent="${o.dockTransparency}%"
        Row(verticalAlignment=Alignment.CenterVertically) {
            Title("하단 독 투명도",Modifier.weight(1f))
            Tag(percent)
        }
        IslandSlider("하단 독 투명도",o.dockTransparency.toFloat(),0f..100f,
            Modifier.semantics { stateDescription=percent },
            move={ controller.adjustDockTransparency(it.roundToInt()) },finish=controller::save)
        Detail("0%는 불투명해요. 화면 읽기·고대비 모드에서는 읽기 쉬운 배경을 써요.")
    }
    Sheet(gap=6.dp) {
        Title("대기 화면")
        OptionSwitch("활동이 없을 때 알약 숨기기",o.transparent,
            "대기 중에는 펀치홀만 남겨요. 켜 둔 상태바 표시는 유지해요.") {
            controller.options(o.copy(transparent=it,torchShortcut=if (it) false else o.torchShortcut))
        }
    }
    Sheet(gap=6.dp) {
        Title("상태바와 잠금화면")
        OptionSwitch("샘손 상태바",o.cleanStatus,"기본 시계와 배터리 아래로 카드를 펼치고, 카드 안에 시간과 연결 상태를 표시해요.") { controller.options(o.copy(cleanStatus=it)) }
        if (o.cleanStatus || (o.showLocked && o.cleanLockStatus)) {
            OptionSwitch("기본 아이콘을 이미 숨겼어요",o.nativeIconsHidden,
                "QuickStar로 삼성 시계와 배터리를 숨긴 경우에만 켜세요. 카드 대신 카메라 양옆에 표시해요.") {
                controller.options(o.copy(nativeIconsHidden=it))
            }
        }
        if (o.cleanStatus || (o.showLocked && o.cleanLockStatus)) {
            OptionSwitch("24시간제",o.clock24) { controller.options(o.copy(clock24=it)) }
            OptionSwitch("통신사 이름 표시",o.carrier) { controller.options(o.copy(carrier=it)) }
            OptionSwitch("Wi-Fi·모바일 데이터 표시",o.networkLabel) { controller.options(o.copy(networkLabel=it)) }
            if (o.nativeIconsHidden) {
                Text("화면 위 시간과 아이콘 색상",fontWeight=FontWeight.SemiBold)
                Choices(listOf("시스템 테마","흰색","검정"),o.ink.ordinal) {
                    controller.options(o.copy(ink=StatusInk.entries[it]))
                }
            }
        }
        OptionSwitch("잠금화면에 표시",o.showLocked,"잠금 중에는 제목·표지·버튼을 숨겨요.") { controller.options(o.copy(showLocked=it)) }
        if (o.showLocked) {
            OptionSwitch("잠금화면 상태바",o.cleanLockStatus) {
                controller.options(o.copy(cleanLockStatus=it))
            }
            Text("잠금 해제 효과",fontWeight=FontWeight.SemiBold)
            Choices(listOf("자물쇠","얼굴 윤곽과 체크"),if (o.unlockCheck) 1 else 0) {
                controller.options(o.copy(unlockCheck=it==1))
            }
            Detail("휴대폰 잠금이 풀릴 때만 표시해요.")
        }
    }
    Sheet(gap=6.dp) {
        Title("삼성 음악 제목 표시 끄기")
        Detail("One UI 9의 최신 QuickStar에서 표시 아이콘 설정 → Ongoing Chip을 끄세요. 상단 음악 제목과 다른 진행 중 표시가 사라져요. 음악 재생과 일반 상태 아이콘은 그대로예요.")
        Action("QuickStar 또는 Good Lock 열기") {
            context.openFirst(
                context.packageManager.getLaunchIntentForPackage("com.samsung.android.qstuner"),
                context.packageManager.getLaunchIntentForPackage("com.samsung.android.goodlock"),
                Intent(Intent.ACTION_VIEW,"samsungapps://ProductDetail/com.samsung.android.goodlock".toUri()))
        }
        Detail("메뉴가 없으면 QuickStar를 업데이트해 보세요. 지원하지 않는 버전에서는 삼성 Now Bar의 앱별 실시간 알림 설정을 확인하세요. 앱에서 삼성 설정을 대신 바꿀 수는 없어요.")
        Action("삼성 Now Bar 설정 찾아가기") {
            context.openFirst(
                Intent("com.samsung.settings.NOW_BAR").setPackage("com.android.settings"),
                Intent("com.samsung.settings.LOCKSCREEN_AND_AOD_SETTINGS").setPackage("com.android.settings"),
                Intent().setClassName("com.android.settings","com.android.settings.Settings\$LockScreenSettingsActivity"),
                Intent(Settings.ACTION_SETTINGS))
        }
    }
    Sheet {
        Title("빠른 설정")
        Action("빠른 설정에 샘손 아일랜드 추가",onClick=tile)
    }
}

@Composable
private fun NoticeOptions(o: Options, controller: IslandController) {
    val context=LocalContext.current
    val recentSources by controller.recentNotificationSources.collectAsState()
    Sheet(gap=8.dp) {
        Title("알림과 미니 이벤트")
        OptionSwitch("일반 알림 배너",o.banners,"누르면 열리고 길게 누르면 펼쳐져요.") { controller.options(o.copy(banners=it)) }
        OptionSwitch("알림 내용 숨기기",o.hideText,"인증번호와 비공개 내용은 항상 숨겨요.") { controller.options(o.copy(hideText=it)) }
        OptionSwitch("손전등·소리 약 2초 표시",o.referenceEvents) { controller.options(o.copy(referenceEvents=it)) }
        DurationSlider("알림 표시 시간",o.noticeMs) { controller.options(o.copy(noticeMs=it)) }
        DurationSlider("충전·소리 이벤트 시간",o.eventMs) { controller.options(o.copy(eventMs=it,referenceEvents=false)) }
    }
    Sheet {
        Title("아일랜드에만 알림 표시")
        Detail("알림은 켜 두고 ‘팝업으로 표시’만 꺼 주세요.")
        for (source in recentSources) key(source.pkg,source.channelId) {
            val appName=remember(source.pkg) {
                runCatching { context.packageManager.run {
                    getApplicationLabel(getApplicationInfo(source.pkg,0)).toString()
                } }.getOrDefault(source.pkg)
            }
            Action("$appName 팝업 설정") {
                val appSettings=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,source.pkg)
                val channel=source.channelId?.let { id -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,source.pkg).putExtra(Settings.EXTRA_CHANNEL_ID,id) }
                context.openFirst(channel,appSettings)
            }
        }
        val notifications=Intent("android.settings.NOTIFICATION_SETTINGS").setPackage("com.android.settings")
        Action("One UI 팝업 설정") { context.openFirst(
            Intent("com.samsung.settings.NOTIFICATION_POPUP_STYLE").setPackage("com.android.settings"),
            Intent().setClassName("com.android.settings","com.android.settings.Settings\$NotificationPopUpStyleActivity"),
            notifications,Intent(android.provider.Settings.ACTION_SETTINGS)) }
        Action("전체 앱 알림 설정") { context.openFirst(Intent("android.settings.ALL_APPS_NOTIFICATION_SETTINGS").setPackage("com.android.settings"),
            notifications,Intent(android.provider.Settings.ACTION_SETTINGS)) }
    }
}

@Composable
private fun ShapeOptions(s: IslandState, controller: IslandController) {
    val o=s.options
    val context = LocalContext.current
    val requestTorch = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            controller.refreshTorchAccess()
            controller.options(controller.state.value.options.copy(torchShortcut=true,transparent=false))
        } else android.widget.Toast.makeText(context,"앱 정보에서 카메라 권한을 허용해 주세요.",android.widget.Toast.LENGTH_SHORT).show()
    }
    Sheet(gap=6.dp) {
        Title("아일랜드 애니메이션")
        Detail("값이 클수록 천천히 움직여요. 시스템에서 애니메이션을 끈 경우 바로 전환돼요.")
        MotionPreview(s)
        MotionSpeed("펼치기 시간",o.motion.openMs) { value ->
            controller.options(controller.state.value.options.let { it.copy(motion=it.motion.copy(openMs=value)) })
        }
        MotionSpeed("닫기·수축 시간",o.motion.closeMs) { value ->
            controller.options(controller.state.value.options.let { it.copy(motion=it.motion.copy(closeMs=value)) })
        }
        Text("애니메이션 흐름",fontWeight=FontWeight.SemiBold)
        Choices(MotionFlow.entries.map { it.label },o.motion.flow.ordinal,segments=true) {
            controller.options(o.copy(motion=o.motion.copy(flow=MotionFlow.entries[it])))
        }
    }
    Sheet {
        Title("알약 모양과 제스처")
        Text("기본 크기",fontWeight=FontWeight.SemiBold)
        Choices(Preset.entries.map { it.title },o.preset.ordinal) { controller.options(o.copy(preset=Preset.entries[it])) }
        Text("두 번째 활동 버블",fontWeight=FontWeight.SemiBold)
        Choices(listOf("왼쪽","오른쪽","합치기"),o.side.ordinal) { controller.options(o.copy(side=Side.entries[it])) }
        Detail("공간이 좁으면 한 알약에 합쳐요.")
        var sensitivity by remember(o.sensitivity) { mutableFloatStateOf(o.sensitivity.toFloat()) }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("스와이프 감도",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
            Tag("${sensitivity.roundToInt()}%")
        }
        IslandSlider("스와이프 감도",sensitivity,60f..160f,steps=9,move={sensitivity=it},
            finish={controller.options(o.copy(sensitivity=sensitivity.roundToInt()))})
        Detail("옆으로 밀면 알약은 숨기고 펼친 카드는 넘겨요.")
        OptionSwitch("빈 알약 길게 눌러 손전등",o.torchShortcut,"켜면 대기 중에도 알약을 표시해요. 카메라 권한이 필요해요.") {
            if (it && context.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
                requestTorch.launch(Manifest.permission.CAMERA)
            else controller.options(o.copy(torchShortcut=it,transparent=if (it) false else o.transparent))
        }
    }
}

@Composable
private fun MotionSpeed(label: String, ms: Int, save: (Int)->Unit) {
    var value by remember(ms) { mutableFloatStateOf(ms.toFloat()) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
        Tag("${value.roundToInt()} ms")
    }
    IslandSlider(label,value,MotionSettings.MIN.toFloat()..MotionSettings.MAX.toFloat(),steps=17,
        modifier=Modifier.semantics { stateDescription="${value.roundToInt()} 밀리초" },
        move={ value=it },finish={ save(value.roundToInt()) })
}

@Composable
private fun SecurityOptions(s: IslandState, controller: IslandController, apps: ()->Unit,
                            nearby: Boolean, requestNearby: ()->Unit, requestAudio: ()->Unit,
                            confirm: (Maintenance)->Unit) {
    val o = s.options
    val context = LocalContext.current
    Sheet(gap=6.dp) {
        Title("개인정보와 화면 보호")
        OptionSwitch("키보드를 열면 숨기기",o.hideKeyboard) {controller.options(o.copy(hideKeyboard=it))}
        OptionSwitch("스크린샷과 화면 녹화에서 숨기기",o.secureCapture) {controller.options(o.copy(secureCapture=it))}
        OptionSwitch("재생 소리에 맞춘 실시간 파형",o.spectrum) { enabled ->
            if (enabled) requestAudio()
            else controller.options(o.copy(spectrum=false))
        }
        Detail("마이크 권한이 필요해요. 녹음하거나 저장하지 않아요.")
        OptionSwitch("전체 화면·게임에서 숨기기",o.fullscreen) {controller.options(o.copy(fullscreen=it))}
        Action("앱별 숨김 설정",onClick=apps)
        OptionSwitch("번인 방지 미세 이동",o.drift) {controller.options(o.copy(drift=it))}
        if (!nearby) {
            Action("주변 기기 허용 · 선택",onClick=requestNearby)
            Detail("허용 후 아일랜드를 다시 켜면 이어폰 잔량을 표시해요.")
        } else Detail("지원하는 이어폰의 배터리 잔량을 표시해요.")
    }
    Sheet {
        Title("백그라운드 실행")
        Detail("배터리를 ‘제한 없음’으로 설정하면 덜 끊겨요.")
        Action("삼성 배터리 설정") {
            val uri = "package:${context.packageName}".toUri()
            val battery = Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL",uri)
                .putExtra(Intent.EXTRA_PACKAGE_NAME,context.packageName)
            runCatching { context.startActivity(battery) }.recoverCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))
            }
        }
    }
    Sheet {
        Title("설정 백업")
        Detail(if (s.hasBackup) "백업 1개가 있어요. 초기화해도 남아요." else "화면별 보정값과 표시 설정을 기기에 보관해요.")
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action("백업",Modifier.weight(1f)) { confirm(Maintenance.BACKUP) }
            Action("복원",Modifier.weight(1f),enabled=s.hasBackup) { confirm(Maintenance.RESTORE) }
            Action("초기화",Modifier.weight(1f),danger=true) { confirm(Maintenance.RESET) }
        }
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
                    .sortedWith(compareByDescending<Pair<String,String>> { o.blocked(it.first) }.thenBy { it.second })
            }.getOrDefault(emptyList())
        }
    }
    var search by remember { mutableStateOf("") }
    var limit by remember(search) { mutableIntStateOf(25) }
    Header("앱별 숨김") { TextButton(onClick=back) { Text("완료") } }
    Detail("금융·결제·인증 앱에서는 기본으로 숨겨요.")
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
