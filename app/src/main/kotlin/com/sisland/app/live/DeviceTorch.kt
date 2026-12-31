package com.sisland.app.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics as Info
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.sisland.app.activity.TorchState
import com.sisland.app.state.OverlaySession

/** No camera session. CameraManager's callbacks are authoritative, including Quick Settings changes. */
class DeviceTorch(private val context: Context, private val life: OverlaySession,
                  private val publish: (TorchState, Boolean) -> Unit) : CameraManager.TorchCallback() {
    private val manager=context.getSystemService(CameraManager::class.java)
    private var selected: String?=null
    private var state=TorchState()
    private var received=false
    private var defaultLevel=1
    private var observing=false
    private var turningOff=false

    fun watch() {
        if (life.closed || observing) return
        val cameras=manager ?: return
        val camera=cameras.cameraIdList.firstNotNullOfOrNull { id ->
            val details=runCatching { cameras.getCameraCharacteristics(id) }.getOrNull()
            if (details?.get(Info.FLASH_INFO_AVAILABLE)==true && details.get(Info.LENS_FACING)==Info.LENS_FACING_BACK)
                id to details else null
        } ?: return
        selected=camera.first
        if (Build.VERSION.SDK_INT>=33) {
            val max=(camera.second.get(Info.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1).coerceAtLeast(1)
            defaultLevel=(camera.second.get(Info.FLASH_INFO_STRENGTH_DEFAULT_LEVEL) ?: 1).coerceIn(1,max)
            state=state.copy(maximum=max,strength=defaultLevel)
        }
        cameras.registerTorchCallback(this,Handler(Looper.getMainLooper()))
        observing=true
        life.onClose { cameras.unregisterTorchCallback(this) }
    }

    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
        if (life.closed || cameraId!=selected) return
        // A queued enable callback must not reopen brightness control while our off is pending.
        if (turningOff && enabled) return
        val changed=received && state.on!=enabled
        turningOff=false
        received=true
        val level=if (enabled && Build.VERSION.SDK_INT>=33 && state.maximum>1)
            runCatching { manager?.getTorchStrengthLevel(cameraId) }.getOrNull() ?: defaultLevel else defaultLevel
        state=state.copy(available=true,on=enabled,strength=state.level(level))
        publish(state,changed)
    }

    override fun onTorchStrengthLevelChanged(cameraId: String, newStrengthLevel: Int) {
        if (life.closed || cameraId!=selected || !state.on || turningOff) return
        state=state.copy(strength=state.level(newStrengthLevel))
        publish(state,false)
    }

    override fun onTorchModeUnavailable(cameraId: String) {
        if (life.closed || cameraId!=selected) return
        turningOff=false
        state=state.copy(available=false,on=false)
        publish(state,false)
    }

    fun set(enabled: Boolean, strength: Int?): Boolean {
        val id=selected ?: return false
        val cameras=manager ?: return false
        if (!state.available || life.closed || context.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            if (strength!=null) {
                if (!enabled || !state.on || turningOff || state.maximum<=1 || Build.VERSION.SDK_INT<33) return false
                cameras.turnOnTorchWithStrengthLevel(id,state.level(strength))
            } else {
                cameras.setTorchMode(id,enabled)
                turningOff=!enabled
            }
            true
        }.getOrDefault(false)
    }
}
