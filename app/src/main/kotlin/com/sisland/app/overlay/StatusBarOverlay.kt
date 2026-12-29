package com.sisland.app.overlay

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.*
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.net.*
import android.os.*
import android.telephony.*
import android.view.Display
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import com.sisland.app.geometry.Frame
import com.sisland.app.state.*
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlin.math.min

private enum class Connection { WIFI, MOBILE, OTHER }
private fun NetworkCapabilities?.connection() = when {
    this == null -> Connection.OTHER
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Connection.WIFI
    hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Connection.MOBILE
    else -> Connection.OTHER
}

private fun clock(clock24: Boolean) = Calendar.getInstance().run {
    statusTime(get(Calendar.HOUR_OF_DAY),get(Calendar.MINUTE),clock24)
}

// Called only with the explicit brightness option. No image crosses the callback boundary.
private fun AccessibilityService.sampleTop(sampleY: Int,result: (Color?) -> Unit) {
    if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
    runCatching {
        takeScreenshot(Display.DEFAULT_DISPLAY,mainExecutor,object : AccessibilityService.TakeScreenshotCallback {
            override fun onFailure(errorCode: Int) = result(null)
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                val dark = runCatching {
                    screenshot.hardwareBuffer.use { buffer ->
                        val source = Bitmap.wrapHardwareBuffer(buffer,screenshot.colorSpace) ?: return@use null
                        try {
                            // When masking, sample below our own opaque strip, not the last frame's color.
                            val row=if (sampleY>0) sampleY.coerceAtMost(source.height-1) else source.width/50
                            val strip = Bitmap.createBitmap(source,source.width/10,row,source.width*8/10,1)
                            try {
                                val line = strip.copy(Bitmap.Config.ARGB_8888,false) ?: return@use null
                                try {
                                    val samples = listOf(3,7,11,15,85,89,93,97).map {
                                        Color(line.getPixel(line.width*it/100,0)).copy(alpha=1f)
                                    }.sortedBy { it.luminance() }
                                    samples[4]
                                } finally { line.recycle() }
                            } finally { strip.recycle() }
                        } finally { source.recycle() }
                    }
                }.getOrNull()
                result(dark)
            }
        })
    }.onFailure { result(null) }
}

private class Bars(val update: (Int)->Unit) : TelephonyCallback(),TelephonyCallback.SignalStrengthsListener {
    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = update(signalStrength.level.coerceIn(0,4))
}
private class Radio(val update: (String?)->Unit) : TelephonyCallback(),TelephonyCallback.DisplayInfoListener {
    override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
        update(when {
            info.networkType == TelephonyManager.NETWORK_TYPE_NR ||
                info.overrideNetworkType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
                info.overrideNetworkType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G"
            info.networkType == TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
            else -> null
        })
    }
}

@Composable
internal fun StatusBarOverlay(service: AccessibilityService, height: Int, options: Options, locked: Boolean,
                              wide: Boolean, windowChange: Int, frame: () -> Frame) {
    val systemDark = isSystemInDarkTheme()
    val sample = options.ink == StatusInk.AUTO && options.sampleBrightness && !locked && !options.secureCapture
    var measured by remember(sample,options.maskStatus) { mutableStateOf<Color?>(null) }
    LaunchedEffect(sample,windowChange,height,options.maskStatus) {
        if (!sample) return@LaunchedEffect
        delay(420)
        val job = coroutineContext[ kotlinx.coroutines.Job ]
        service.sampleTop(if (options.maskStatus) height+2 else 0) { if (job?.isCancelled != true) measured=it }
        // Ignore late callbacks after the app changes or the overlay is removed.
        kotlinx.coroutines.awaitCancellation()
    }
    val dark = when (options.ink) {
        StatusInk.AUTO -> measured?.let { it.luminance()<.18f } ?: (locked || systemDark)
        StatusInk.WHITE -> true
        StatusInk.BLACK -> false
    }
    val network = remember { service.getSystemService(ConnectivityManager::class.java) }
    val phone = remember { service.getSystemService(TelephonyManager::class.java) }
    val power = remember { service.getSystemService(PowerManager::class.java) }
    var time by remember(options.clock24) { mutableStateOf(clock(options.clock24)) }
    var level by remember { mutableStateOf<Int?>(null) }
    var charging by remember { mutableStateOf(false) }
    var saver by remember { mutableStateOf(power?.isPowerSaveMode==true) }
    var connection by remember { mutableStateOf(Connection.OTHER) }
    var strength by remember { mutableStateOf<Int?>(null) }
    var radio by remember { mutableStateOf<String?>(null) }
    var carrier by remember { mutableStateOf("") }
    DisposableEffect(service,options.clock24,options.carrier,options.networkLabel) {
        var alive = true
        fun refresh() {
            time = clock(options.clock24)
            saver = power?.isPowerSaveMode==true
            carrier = if (options.carrier) runCatching { phone?.networkOperatorName.orEmpty().take(6) }.getOrDefault("") else ""
        }
        refresh()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (!alive) return
                if (intent.action==Intent.ACTION_BATTERY_CHANGED) {
                    level = Privacy.progress(intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),intent.getIntExtra(BatteryManager.EXTRA_SCALE,100))
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1)
                    charging = status==BatteryManager.BATTERY_STATUS_CHARGING ||
                        (status==BatteryManager.BATTERY_STATUS_FULL && intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0)
                } else refresh()
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(service,receiver,filter,ContextCompat.RECEIVER_NOT_EXPORTED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                if (alive) { connection=caps.connection(); refresh() }
            }
            override fun onLost(n: Network) { if (alive) connection=Connection.OTHER }
        }
        runCatching {
            if (network!=null) {
                connection=network.getNetworkCapabilities(network.activeNetwork).connection()
                network.registerDefaultNetworkCallback(callback,Handler(Looper.getMainLooper()))
            }
        }
        val bars = Bars { if (alive) strength=it }
        val data = Radio { if (alive) radio=it }
        runCatching { phone?.registerTelephonyCallback(service.mainExecutor,bars) }
        if (options.networkLabel) runCatching { phone?.registerTelephonyCallback(service.mainExecutor,data) }
        onDispose {
            alive=false
            runCatching { service.unregisterReceiver(receiver) }
            runCatching { network?.unregisterNetworkCallback(callback) }
            runCatching { phone?.unregisterTelephonyCallback(bars) }
            runCatching { phone?.unregisterTelephonyCallback(data) }
        }
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        typeface=Typeface.create("sans-serif",Typeface.BOLD)
        fontFeatureSettings="tnum"
    } }
    val visibility by animateFloatAsState(if (wide) 0f else 1f,spring(.82f,380f),label="상태바")
    Canvas(Modifier.fillMaxWidth().height(with(LocalDensity.current) { height.toDp() })) {
        if (options.maskStatus) {
            val background=measured?.takeIf { it.luminance()>.008f } ?: if (dark) Color(0xFF202025) else Color(0xFFF4F6FA)
            drawRect(background)
        }
        val amount=visibility.coerceIn(0f,1f)
        if (amount<=0f) return@Canvas
        val ink=(if (dark) Color.White else Color.Black).copy(alpha=amount)
        val f=frame()
        val u=size.width/393f
        val y=f.main.box.centerY.takeIf { it>=10*u && it<=size.height-10*u } ?: size.height/2f
        val left=if (f.bounds.top>=size.height) 126f*u else f.bounds.left.toFloat()
        val right=if (f.bounds.top>=size.height) 126f*u else size.width-f.bounds.right
        if (min(left,right)<42*u) return@Canvas
        fun text(label: String,x: Float,px: Float,color: Color) {
            paint.textSize=px; paint.color=color.toArgb()
            drawContext.canvas.nativeCanvas.drawText(label,x,-(paint.ascent()+paint.descent())*.5f,paint)
        }
        translate(left/2f,y) {
            val label=if (carrier.isNotBlank() && left>92*u) "$carrier  $time" else time
            paint.textSize=17*u
            text(label,0f,17*u*min(1f,(left-12*u)/paint.measureText(label)),ink)
        }
        val data=options.networkLabel && connection!=Connection.OTHER && right>71*u
        val width=if (data) 75f else 52f
        val unit=min(u,(right-10*u)/width)
        translate(size.width-right/2f-width*unit/2f,y) {
            scale(unit,unit,Offset.Zero) {
                for (i in 0..3) {
                    val h=5f+2.45f*i
                    val opacity=strength?.let { if (i<it) 1f else .25f } ?: .48f
                    drawRoundRect(ink.copy(alpha=amount*opacity),Offset(4.6f*i,6f-h),Size(3.3f,h),CornerRadius(1.5f))
                }
                if (data && connection==Connection.WIFI) {
                    for (r in listOf(6f,10f)) drawArc(ink,223f,94f,false,Offset(30f-r,5f-r),Size(2*r,2*r),
                        style=Stroke(2.5f,cap=StrokeCap.Round))
                    drawCircle(ink,1.9f,Offset(30f,4f))
                } else if (data) text(radio ?: "↕",30f,10.4f,ink)
                val color=when {
                    charging -> Color(0xFF32D574).copy(amount)
                    (level ?: 100)<=15 -> Color(0xFFFF453A).copy(amount)
                    saver || (level ?: 100)<=20 -> Color(0xFFFFCC24).copy(amount)
                    else -> ink
                }
                val x=width-30f
                val cell=Path().apply { addRoundRect(RoundRect(Rect(x,-6.8f,x+27f,6.8f),CornerRadius(4.6f))) }
                val number=level?.toString() ?: "–"
                val tx=x+if (charging) 10.8f else 13.5f
                fun digits(c: Color) {
                    text(number,tx,if (charging && level==100) 9.2f else 10.8f,c)
                    if (charging) drawPath(Path().apply {
                        moveTo(x+23f,-5f); lineTo(x+19f,.6f); lineTo(x+22f,.6f)
                        lineTo(x+21f,5f); lineTo(x+25f,-1f); lineTo(x+22f,-1f); close()
                    },c)
                }
                drawPath(cell,ink.copy(alpha=amount*.24f))
                drawPath(cell,ink.copy(alpha=amount*.55f),style=Stroke(.7f))
                drawRoundRect(ink.copy(alpha=amount*.6f),Offset(x+28f,-2.6f),Size(1.8f,5.2f),CornerRadius(.9f))
                digits(ink)
                clipPath(cell) {
                    clipRect(x,-7f,x+27f*(level ?: 0)/100f,7f) {
                        drawPath(cell,color)
                        digits((if (color.luminance()>.18f) Color.Black else Color.White).copy(amount))
                    }
                }
            }
        }
    }
}
