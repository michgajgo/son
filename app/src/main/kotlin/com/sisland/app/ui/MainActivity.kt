package com.sisland.app.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sisland.app.*
import com.sisland.app.R
import com.sisland.app.overlay.DisplayMeasurement
import com.sisland.app.service.IslandNotificationListener
import com.sisland.app.service.IslandTileService
import com.sisland.app.state.Phase
import com.sisland.app.state.Preview

class MainActivity : ComponentActivity() {
    private var unrestricted by mutableStateOf(false)
    private val previewMeasurement by lazy { DisplayMeasurement(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val s by island.state.collectAsStateWithLifecycle()
            var page by rememberSaveable { mutableStateOf("main") }
            val initial = !s.onboarded && s.phase != Phase.UNSUPPORTED
            fun back() { island.save(); page = if (page=="apps") "options" else "main" }
            BackHandler(page != "main") { back() }
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, background = Paper,
                onBackground = Ink, surface = Color.White, onSurface = Ink)) {
                Surface(modifier = Modifier.fillMaxSize(), color = Paper) {
                    val reserve = if (page == "calibrate" && s.accessibilityReady) when (s.preview) {
                        Preview.EXPANDED -> (s.calibration.cardHeight+s.calibration.top-16).coerceAtLeast(100).dp
                        Preview.ACTIVE, Preview.IDLE -> 36.dp
                        else -> 0.dp
                    } else 0.dp
                    Box(Modifier.safeDrawingPadding().padding(top=reserve), contentAlignment = Alignment.TopCenter) {
                        key(page, initial, s.phase == Phase.UNSUPPORTED) {
                            Column(Modifier.widthIn(max = 580.dp).fillMaxWidth()
                                .verticalScroll(rememberScrollState()).padding(22.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                when {
                                    s.phase == Phase.UNSUPPORTED -> UnsupportedScreen { refreshPreview() }
                                    !s.loaded -> CircularProgressIndicator()
                                    initial || page == "setup" -> OnboardingScreen(s, unrestricted, ::settings) {
                                        island.finishSetup(); page = "main"
                                    }
                                    page == "calibrate" -> CalibrationScreen(s, island, ::refreshPreview, ::back)
                                    page == "options" -> OptionsScreen(s,island,{page="apps"},::back)
                                    page == "apps" -> AppRules(s.options,island::options,::back)
                                    page == "diagnostics" -> Diagnostics(s,unrestricted,::back)
                                    else -> HomeScreen(s, island, { page = "setup" }, {
                                        refreshPreview(); page = "calibrate"
                                    }, ::requestTile, {page="options"}, {page="diagnostics"})
                                }
                                if (s.saveFailed && s.phase != Phase.UNSUPPORTED) {
                                    Text("설정을 저장하거나 불러오지 못했어요. 현재 조정값은 미리보기에만 적용돼요.", color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = island::save) { Text("저장 다시 시도") }
                                }
                            }
                        }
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
        val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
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
