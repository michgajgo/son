package com.sisland.app.overlay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.audiofx.Visualizer
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.*

/** Android permits the output mix only with explicit audio access. No PCM or mic input. */
private fun outputSpectrum(context: Context, publish: (FloatArray) -> Unit): Visualizer? {
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
    val visualizer = runCatching { Visualizer(0) }.getOrNull() ?: return null
    return try {
        check(visualizer.setCaptureSize(Visualizer.getCaptureSizeRange().last()) == Visualizer.SUCCESS)
        val listener = object : Visualizer.OnDataCaptureListener {
            override fun onWaveFormDataCapture(v: Visualizer, bytes: ByteArray, rate: Int) = Unit
            override fun onFftDataCapture(v: Visualizer, bytes: ByteArray, rate: Int) {
                if (bytes.size < 128) return
                publish(FloatArray(6) { band ->
                    var peak = 0
                    for (bin in (1 shl band) until (2 shl band)) {
                        val x = bytes[bin*2].toInt()
                        val y = bytes[bin*2+1].toInt()
                        peak = max(peak,x*x+y*y)
                    }
                    (ln(1f+peak)/8f).coerceIn(0f,1f)
                })
            }
        }
        check(visualizer.setDataCaptureListener(listener,min(24000,Visualizer.getMaxCaptureRate()),false,true) == Visualizer.SUCCESS)
        check(visualizer.setEnabled(true) == Visualizer.SUCCESS)
        visualizer
    } catch (_: RuntimeException) {
        runCatching { visualizer.release() }
        null
    }
}

@Composable
internal fun Wave(playing: Boolean,spectrum: Boolean,small: Boolean = false) {
    val context = LocalContext.current
    val volume by produceState(false,playing) {
        val audio = context.getSystemService(AudioManager::class.java)
        value = false
        while (isActive && playing) {
            value = runCatching { audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC)>0 &&
                !audio.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false)
            delay(450)
        }
    }
    val active = playing && volume
    var bins by remember { mutableStateOf<FloatArray?>(null) }
    DisposableEffect(active,spectrum) {
        var listening = true
        val visualizer = if (active && spectrum) outputSpectrum(context) { if (listening) bins=it } else null
        onDispose {
            listening = false
            runCatching { visualizer?.release() }
            bins = null
        }
    }
    val phase = remember { Animatable(0f) }
    val fallback by remember { derivedStateOf { bins == null } }
    LaunchedEffect(active,fallback) {
        if (active && fallback) while (isActive) {
            phase.snapTo(0f)
            phase.animateTo(2*PI.toFloat(),tween(4200,easing=LinearEasing))
        }
    }
    val levels = bins
    val moving = active && (levels == null || levels.any { it > 0f })
    val smoothed = List(6) { i -> animateFloatAsState(levels?.get(i) ?: 0f,spring(.89f,490f),label="주파수 $i") }
    Canvas(Modifier.size(if (small) 17.dp else 25.dp,if (small) 9.dp else 20.dp).graphicsLayer()) {
        val n = if (moving) 6 else 4
        for (i in 0 until n) {
            val x = size.width*(i+.5f)/n
            val p = phase.value
            val rhythm = .48f+.25f*sin(8*p-i*.83f)+.16f*sin((11+i%3)*p+i)+.1f*cos(3*p+i)
            val amplitude = if (!moving) .09f else .13f+.78f*(if (levels==null) rhythm else smoothed[i].value)
            val h = size.height*amplitude*.46f
            drawLine(lilac,Offset(x,center.y-h),Offset(x,center.y+h),
                min(size.width/n*.58f,2.3.dp.toPx()),StrokeCap.Round)
        }
    }
}
