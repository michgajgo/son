package com.sisland.app.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sisland.app.DeviceGate
import com.sisland.app.island
import com.sisland.app.state.Phase
import com.sisland.app.ui.MainActivity
import kotlinx.coroutines.*

class IslandTileService : TileService() {
    private var job: Job? = null
    override fun onStartListening() {
        super.onStartListening()
        island.refresh()
        job?.cancel()
        job = CoroutineScope(Dispatchers.Main.immediate).launch {
            island.state.collect { s ->
                runCatching {
                    qsTile?.apply {
                        state = when {
                            !DeviceGate.supported() -> Tile.STATE_UNAVAILABLE
                            s.userEnabled -> Tile.STATE_ACTIVE
                            else -> Tile.STATE_INACTIVE
                        }
                        subtitle = when {
                            !DeviceGate.supported() -> "미지원 기기"
                            !s.permissions.granted -> "권한 설정"
                            s.phase == Phase.STARTING -> "연결 중"
                            s.visible -> "켜짐"
                            s.active -> "일시 숨김"
                            else -> "꺼짐"
                        }
                        updateTile()
                    }
                }
            }
        }
    }
    override fun onStopListening() { job?.cancel(); job = null; super.onStopListening() }
    override fun onDestroy() { job?.cancel(); super.onDestroy() }
    override fun onClick() {
        super.onClick()
        if (island.state.value.userEnabled) { island.stop(); return }
        if (isLocked) unlockAndRun { startOrRecover() } else startOrRecover()
    }
    private fun startOrRecover() {
        island.refresh()
        if (DeviceGate.supported() && island.state.value.permissions.granted) {
            island.start()
            return
        }
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else launchOnOlderAndroid(intent)
        }
    }

    // The PendingIntent overload does not exist before Android 14.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchOnOlderAndroid(intent: Intent) {
        if (Build.VERSION.SDK_INT<34) startActivityAndCollapse(intent)
    }
}
