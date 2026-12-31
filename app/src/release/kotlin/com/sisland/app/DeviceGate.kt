package com.sisland.app

import android.os.Build
import com.sisland.app.device.GalaxySDetector
import com.sisland.app.device.Verdict

object DeviceGate {
    val verdict = GalaxySDetector.check(Build.MANUFACTURER, Build.MODEL)
    fun supported() = verdict == Verdict.SUPPORTED
    fun debugOverride(): (() -> Unit)? = null
}
