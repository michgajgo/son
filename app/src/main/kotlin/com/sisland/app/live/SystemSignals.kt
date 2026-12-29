package com.sisland.app.live

import android.Manifest
import android.bluetooth.BluetoothHeadset
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.hardware.camera2.CameraManager
import android.os.*
import androidx.core.content.ContextCompat
import com.sisland.app.state.*

class SystemSignals(private val context: Context, private val life: OverlaySession, private val mini: (Pulse) -> Unit, private val charger: (Int?) -> Unit) {
    private val audio = requireNotNull(context.getSystemService(AudioManager::class.java))
    private val handler = Handler(Looper.getMainLooper())
    private var ringer = audio.ringerMode
    private var charging: Boolean? = null
    private var low: Boolean? = null
    private var connectedAt = 0L
    private var recording = false

    fun watch() {
        val power = object : BroadcastReceiver() {
            override fun onReceive(context: Context, i: Intent) {
                if (life.closed) return
                when(i.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val pct = Privacy.progress(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,100)) ?: return
                        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0
                        val scarce = !plugged && (i.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW,false) || pct <= 20)
                        if (plugged != charging) charger(if (plugged) pct else null)
                        if (scarce && low == false) mini(Pulse(Mini.LOW,"배터리 부족",pct))
                        charging = plugged; low = scarce
                    }
                    AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                        val next = audio.ringerMode
                        if (next != ringer) mini(when(next) {
                            AudioManager.RINGER_MODE_SILENT -> Pulse(Mini.SILENT,"무음")
                            AudioManager.RINGER_MODE_VIBRATE -> Pulse(Mini.VIBRATE,"진동")
                            else -> Pulse(Mini.SOUND,"소리")
                        })
                        ringer = next
                    }
                }
            }
        }
        ContextCompat.registerReceiver(context,power,IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        },ContextCompat.RECEIVER_NOT_EXPORTED)
        life.onClose { context.unregisterReceiver(power) }
        val devices = object : AudioDeviceCallback() {
            private var initial = true
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (initial) { initial = false; return }
                if (life.closed) return
                if (addedDevices.any { it.isSink && (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) }) {
                    connectedAt = SystemClock.elapsedRealtime()
                    mini(Pulse(Mini.HEADSET,"블루투스 오디오 연결"))
                }
            }
        }
        audio.registerAudioDeviceCallback(devices,handler)
        life.onClose { audio.unregisterAudioDeviceCallback(devices) }
        val mic = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                if (life.closed) return
                val active = configs.isNotEmpty() && audio.mode == AudioManager.MODE_NORMAL
                if (active && !recording) mini(Pulse(Mini.RECORD,""))
                recording = active
            }
        }
        runCatching {
            audio.registerAudioRecordingCallback(mic,handler)
            life.onClose { audio.unregisterAudioRecordingCallback(mic) }
        }
        watchHeadsetBattery()
        watchTorch()
    }
    private fun watchTorch() {
        val cameras = context.getSystemService(CameraManager::class.java) ?: return
        val torch = object : CameraManager.TorchCallback() {
            private val enabled = mutableSetOf<String>()
            override fun onTorchModeChanged(cameraId: String, on: Boolean) {
                if (life.closed) return
                val before = enabled.isNotEmpty()
                if (on) enabled.add(cameraId) else enabled.remove(cameraId)
                if (before != enabled.isNotEmpty())
                    mini(if (before) Pulse(Mini.TORCH_OFF,"끔") else Pulse(Mini.TORCH_ON,"켬"))
            }
            override fun onTorchModeUnavailable(cameraId: String) { enabled.remove(cameraId) }
        }
        runCatching {
            cameras.registerTorchCallback(torch,handler)
            life.onClose { cameras.unregisterTorchCallback(torch) }
        }
    }

    @Suppress("DEPRECATION")
    private fun watchHeadsetBattery() {
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        val vendor = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (life.closed || connectedAt == 0L || SystemClock.elapsedRealtime()-connectedAt > 8000L) return
                runCatching {
                    val args = i.extras?.get(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS) as? Array<*> ?: return
                    fun num(index: Int) = (args.getOrNull(index) as? Number)?.toInt()
                    val pct = when(i.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD)) {
                        "+IPHONEACCEV" -> (1 until args.size step 2).firstOrNull { num(it) == 1 }
                            ?.let { num(it+1) }?.takeIf { it in 0..9 }?.let { (it+1)*10 }
                        "+XEVENT" -> if (args.firstOrNull() == "BATTERY") Privacy.progress(num(1) ?: -1,(num(2) ?: 0)-1) else null
                        else -> null
                    }
                    if (pct != null) { connectedAt = 0; mini(Pulse(Mini.HEADSET,"이어폰 배터리",pct)) }
                }
            }
        }
        runCatching {
            val filter = IntentFilter(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT).apply {
                for (id in listOf(76,85)) addCategory("${BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY}.$id")
            }
            ContextCompat.registerReceiver(context,vendor,filter,Manifest.permission.BLUETOOTH_CONNECT,handler,ContextCompat.RECEIVER_EXPORTED)
            life.onClose { context.unregisterReceiver(vendor) }
        }
    }
}
