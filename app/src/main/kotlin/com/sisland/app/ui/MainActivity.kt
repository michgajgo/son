package com.sisland.app.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.net.toUri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sisland.app.*
import com.sisland.app.R
import com.sisland.app.overlay.DisplayMeasurement
import com.sisland.app.service.IslandNotificationListener
import com.sisland.app.service.IslandTileService
import com.sisland.app.state.Phase

class MainActivity : ComponentActivity() {
    private var unrestricted by mutableStateOf(false)
    private val biometric by lazy { SystemBiometricCheck(this) { island.hideForAuthentication(it) } }
    private val previewMeasurement by lazy { DisplayMeasurement(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val s by island.state.collectAsStateWithLifecycle()
            var page by rememberSaveable { mutableStateOf(Page.HOME) }
            var section by rememberSaveable { mutableStateOf(Section.STATUS) }
            val initial = !s.onboarded && s.phase != Phase.UNSUPPORTED
            val issues by island.recentIssues.collectAsStateWithLifecycle()
            fun navigate(target: Page) {
                if (page == target) return
                if (page==Page.PERMISSIONS) biometric.cancel()
                island.save()
                if (target == Page.SIZE) refreshPreview()
                page = target
            }
            fun back() = navigate(if (page == Page.APPS) Page.OPTIONS else Page.HOME)
            BackHandler(page != Page.HOME) { back() }
            IslandTheme {
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
                    val hasDock=!initial && s.loaded && s.phase!=Phase.UNSUPPORTED
                    val layer=rememberGraphicsLayer()
                    val backdrop=remember(layer) { DockBackdrop(layer) }
                    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                        Column(Modifier.widthIn(max=520.dp).fillMaxSize().then(if(hasDock && Build.VERSION.SDK_INT>=31) backdrop.modifier() else Modifier)
                            .padding(horizontal=16.dp)) {
                            if (s.saveFailed && s.phase != Phase.UNSUPPORTED) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("설정을 저장하지 못했어요.",Modifier.weight(1f),color=MaterialTheme.colorScheme.error)
                                    TextButton(onClick=island::save) { Text("다시 시도") }
                                }
                            }
                            CompositionLocalProvider(DockSpace provides if(hasDock) 78.dp else 0.dp) {
                              key(page,initial,s.phase == Phase.UNSUPPORTED) {
                                when {
                                    s.phase == Phase.UNSUPPORTED -> ScrollPage { UnsupportedScreen { refreshPreview() } }
                                    !s.loaded -> CircularProgressIndicator(Modifier.padding(20.dp))
                                    initial || page == Page.PERMISSIONS -> OnboardingScreen(s,unrestricted,::settings,
                                        biometric,issues) {
                                        biometric.cancel()
                                        island.finishSetup()
                                        navigate(Page.HOME)
                                    }
                                    page == Page.SIZE -> CalibrationScreen(s,island,::refreshPreview,::back)
                                    page == Page.OPTIONS -> OptionsScreen(s,island,section,{ section=it },
                                        { navigate(Page.APPS) },::requestTile)
                                    page == Page.APPS -> ScrollPage { AppRules(s.options,island::options,::back) }
                                    else -> ScrollPage {
                                        HomeScreen(s,island,{ navigate(Page.PERMISSIONS) },{ navigate(Page.SIZE) }) {
                                            section=it
                                            navigate(Page.OPTIONS)
                                        }
                                    }
                                }
                              }
                            }
                        }
                        if (hasDock) GlassDock(page,backdrop,::navigate,Modifier.align(Alignment.BottomCenter)
                            .padding(horizontal=16.dp,vertical=8.dp))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPreview()
    }
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        refreshPreview()
    }
    override fun onStop() {
        biometric.cancel()
        if (DeviceGate.supported() && island.state.value.loaded) island.save()
        super.onStop()
    }
    private fun refreshPreview() {
        if (!DeviceGate.supported()) return
        island.refresh()
        unrestricted = runCatching { getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true }.getOrDefault(false)
        if (island.state.value.active) island.remeasure()
        else island.preview(runCatching { previewMeasurement.read() }.getOrNull())
    }
    private fun settings(destination: Destination) {
        val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        val choices = when (destination) {
            Destination.ACCESS -> listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Destination.NOTIFICATIONS -> listOf(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, IslandNotificationListener::class.java).flattenToString()),
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            Destination.BATTERY -> listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            Destination.INFO -> emptyList()
        }
        for (intent in choices + info) if (runCatching { startActivity(intent) }.isSuccess) return
        toast("설정 앱에서 S 아일랜드를 찾아 주세요.")
    }
    private fun requestTile() {
        val help = "빠른 설정을 내려 편집에서 S 아일랜드를 추가해 주세요."
        if (Build.VERSION.SDK_INT < 33) { toast(help); return }
        runCatching {
            requireNotNull(getSystemService(StatusBarManager::class.java)).requestAddTileService(
                ComponentName(this, IslandTileService::class.java), getString(R.string.app_name),
                Icon.createWithResource(this, R.drawable.ic_tile), mainExecutor
            ) { result ->
                toast(when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "빠른 설정에 추가했어요."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "이미 빠른 설정에 있어요."
                    else -> help
                })
            }
        }.onFailure { toast(help) }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
