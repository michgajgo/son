package com.sisland.app.overlay

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.graphics.Paint
import android.graphics.Typeface
import android.net.*
import android.os.*
import android.telephony.*
import android.media.AudioManager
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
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
                              wide: Boolean, noticeApps: List<String>, frame: () -> Frame) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (options.ink) {
        StatusInk.AUTO -> systemDark
        StatusInk.WHITE -> true
        StatusInk.BLACK -> false
    }
    val badges = remember(service,noticeApps) {
        noticeApps.map { pkg -> runCatching {
            service.packageManager.getApplicationIcon(pkg).toBitmap(48,48).asImageBitmap()
        }.getOrNull() }
    }
    val audio = remember { service.getSystemService(AudioManager::class.java) }
    var ringer by remember { mutableIntStateOf(AudioManager.RINGER_MODE_NORMAL) }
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
            ringer = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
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
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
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
            val space = left-12*u
            val font = 17*u*min(1f,space/paint.measureText(label))
            paint.textSize=font
            val length=paint.measureText(label)
            val slots=((space-length)/(16*u)).toInt().coerceIn(0,2)
            val count=min(slots,badges.size)
            val start=-(length+16*u*count)/2
            text(label,start+length/2,font,ink)
            val edge=(13*u).roundToInt().coerceAtLeast(1)
            for (i in 0 until count) {
                val x=start+length+(10+16*i)*u
                val icon=badges[i]
                if (icon!=null) drawImage(icon,dstOffset=IntOffset((x-edge/2).roundToInt(),-edge/2),
                    dstSize=IntSize(edge,edge),alpha=amount)
                else drawCircle(ink,2.8f*u,Offset(x,0f))
            }
        }
        val data=options.networkLabel && connection!=Connection.OTHER && right>71*u
        val quiet=ringer!=AudioManager.RINGER_MODE_NORMAL && right > (if (data) 88 else 65)*u
        val width=(if (data) 75f else 52f) + if (quiet) 15f else 0f
        val unit=min(u,(right-10*u)/width)
        translate(size.width-right/2f-width*unit/2f+(if (quiet) 15*unit else 0f),y) {
            scale(unit,unit,Offset.Zero) {
                if (quiet) {
                    val stroke=Stroke(1.6f,cap=StrokeCap.Round)
                    if (ringer==AudioManager.RINGER_MODE_VIBRATE) {
                        drawRoundRect(ink,Offset(-11f,-5f),Size(6f,10f),CornerRadius(1.4f),stroke)
                        for (x in listOf(-14f,-2f)) drawLine(ink,Offset(x,-2.5f),Offset(x,2.5f),1.4f,StrokeCap.Round)
                    } else {
                        drawPath(Path().apply {
                            moveTo(-13f,3f); lineTo(-11.7f,.7f); lineTo(-11.7f,-1.5f)
                            cubicTo(-11.7f,-7f,-4.3f,-7f,-4.3f,-1.5f)
                            lineTo(-4.3f,.7f); lineTo(-3f,3f); close()
                        },ink,style=stroke)
                        drawCircle(ink,1.2f,Offset(-8f,5.8f))
                        drawLine(ink,Offset(-14f,-6f),Offset(-2f,6f),1.8f,StrokeCap.Round)
                    }
                }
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
