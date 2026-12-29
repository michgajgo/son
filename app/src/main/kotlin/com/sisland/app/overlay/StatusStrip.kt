package com.sisland.app.overlay

import android.content.*
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioManager
import android.net.*
import android.os.*
import android.text.format.DateFormat
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import com.sisland.app.state.Privacy
import java.text.SimpleDateFormat
import java.util.*

private enum class Connection { WIFI, MOBILE, OFFLINE }

private fun NetworkCapabilities?.connection() = when {
    this == null -> Connection.OFFLINE
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Connection.WIFI
    hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Connection.MOBILE
    else -> Connection.OFFLINE
}

private fun Context.clock(): String {
    val format = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm"
    return SimpleDateFormat(format,Locale.getDefault()).format(Date())
}

/** Paint our own passive strip. No SystemUI node traversal or carrier-name reads. */
@Composable
internal fun StatusStrip(height: Int, centerY: Float, wide: Boolean, locked: Boolean) {
    if (height <= 0) return
    val context = LocalContext.current
    val dark = locked || isSystemInDarkTheme()
    val fg = if (dark) Color.White else Color(0xFF19191D)
    val bg = if (dark) Color(0xFF171719) else Color(0xFFF7F7F4)
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val network = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    var time by remember { mutableStateOf(context.clock()) }
    var level by remember { mutableStateOf<Int?>(null) }
    var plugged by remember { mutableStateOf(false) }
    var mode by remember { mutableIntStateOf(audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL) }
    var connection by remember { mutableStateOf(Connection.OFFLINE) }
    DisposableEffect(context) {
        var alive = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (!alive) return
                when (intent.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        level = Privacy.progress(intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                            intent.getIntExtra(BatteryManager.EXTRA_SCALE,100))
                        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0
                    }
                    AudioManager.RINGER_MODE_CHANGED_ACTION -> mode = audio?.ringerMode ?: mode
                    else -> time = c.clock()
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context,receiver,filter,ContextCompat.RECEIVER_NOT_EXPORTED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                if (alive) connection = caps.connection()
            }
            override fun onLost(n: Network) { if (alive) connection = Connection.OFFLINE }
        }
        runCatching {
            if (network != null) {
                connection = network.getNetworkCapabilities(network.activeNetwork).connection()
                network.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
            }
        }
        onDispose {
            alive = false
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { network?.unregisterNetworkCallback(callback) }
        }
    }
    val type = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
    } }
    val visibility by animateFloatAsState(if (wide) 0f else 1f,spring(.82f,220f),label="상태 표시")
    Canvas(Modifier.fillMaxWidth().height(with(LocalDensity.current){height.toDp()})) {
        drawRect(bg,size=Size(size.width,height.toFloat()))
        val amount = visibility.coerceIn(0f,1f)
        if (amount == 0f) return@Canvas
        val u = size.width/393f
        val ink = fg.copy(alpha=amount)
        val y = centerY.coerceIn(0f,size.height)
        val offset = (1f-amount)*11f
        fun text(label: String, x: Float, sp: Float, color: Color, bold: Boolean) {
            type.textSize = sp*u
            type.color = color.toArgb()
            type.isFakeBoldText = bold
            drawContext.canvas.nativeCanvas.drawText(label,x*u,y-(type.descent()+type.ascent())*.5f,type)
        }
        text(time,41f-offset,16.5f,ink,true)
        translate((319f+offset)*u,y) {
            scale(u,u,Offset.Zero) {
                val stroke = Stroke(1.7f,cap=StrokeCap.Round,join=StrokeJoin.Round)
                if (mode == AudioManager.RINGER_MODE_VIBRATE) {
                    drawRoundRect(ink,Offset(4f,-5.5f),Size(6.5f,11f),CornerRadius(1.3f),style=stroke)
                    for (x in listOf(1f,13.5f)) drawLine(ink,Offset(x,-3f),Offset(x,3f),1.6f,StrokeCap.Round)
                } else {
                    drawPath(Path().apply {
                        moveTo(1f,-2.5f); lineTo(4f,-2.5f); lineTo(8f,-6f)
                        lineTo(8f,6f); lineTo(4f,2.5f); lineTo(1f,2.5f); close()
                    },ink)
                    if (mode == AudioManager.RINGER_MODE_SILENT) {
                        drawLine(bg,Offset(1f,-6f),Offset(13f,6f),3.6f,StrokeCap.Round)
                        drawLine(ink,Offset(1f,-6f),Offset(13f,6f),1.7f,StrokeCap.Round)
                    } else for (r in listOf(3f,6f)) {
                        drawArc(ink,-45f,90f,false,Offset(7.5f-r,-r),Size(r*2,r*2),style=stroke)
                    }
                }
                when(connection) {
                    Connection.WIFI -> {
                        for (r in listOf(6f,10f)) drawArc(ink,223f,94f,false,
                            Offset(26f-r,5f-r),Size(2*r,2*r),style=Stroke(2.5f,cap=StrokeCap.Round))
                        drawCircle(ink,1.9f,Offset(26f,4f))
                    }
                    Connection.MOBILE -> {
                        for (i in 0..1) {
                            val x = 22f+7f*i
                            val dir = if (i==0) -1f else 1f
                            drawPath(Path().apply {
                                moveTo(x,-5f*dir); lineTo(x,5f*dir)
                                moveTo(x-2.6f,2f*dir); lineTo(x,5f*dir); lineTo(x+2.6f,2f*dir)
                            },ink,style=stroke)
                        }
                    }
                    Connection.OFFLINE -> Unit
                }
                val battery = when {
                    plugged -> Color(0xFF28C66D).copy(amount)
                    (level ?: 100) <= 20 -> coral.copy(amount)
                    else -> ink
                }
                drawRoundRect(battery,Offset(38f,-6.6f),Size(26f,13.2f),CornerRadius(4.6f))
                drawRoundRect(ink.copy(alpha=amount*.52f),Offset(65.1f,-2.5f),Size(1.5f,5f),CornerRadius(.75f))
            }
        }
        text(level?.toString() ?: "–",370f+offset,10.8f,
            if (plugged || (level ?: 100)<=20) Color.White.copy(amount) else bg.copy(amount),true)
    }
}
