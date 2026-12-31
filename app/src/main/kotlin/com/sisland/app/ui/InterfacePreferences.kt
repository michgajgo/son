package com.sisland.app.ui

import android.animation.ValueAnimator
import android.app.UiModeManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import java.util.concurrent.Executor

internal val LocalReduceMotion = compositionLocalOf { false }

@Composable
internal fun rememberReducedMotion(): Boolean {
    val resolver=LocalContext.current.contentResolver
    fun disabled() = !ValueAnimator.areAnimatorsEnabled() ||
        runCatching { Settings.Global.getFloat(resolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f }.getOrDefault(false)
    var reduced by remember(resolver) { mutableStateOf(disabled()) }
    DisposableEffect(resolver) {
        val observer=object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced=disabled() }
        }
        val registered=runCatching { resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),false,observer) }.isSuccess
        reduced=disabled()
        onDispose { if (registered) resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

@Composable
internal fun rememberOpaqueGlass(): Boolean {
    val context=LocalContext.current
    val view=LocalView.current
    val access=remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    val mode=remember(context) { context.getSystemService(UiModeManager::class.java) }
    var exploring by remember(access) { mutableStateOf(access?.isTouchExplorationEnabled==true) }
    var highContrast by remember(mode) { mutableStateOf(Build.VERSION.SDK_INT>=34 && mode!=null && Contrast34.high(mode)) }
    var software by remember(view) { mutableStateOf(view.isAttachedToWindow && !view.isHardwareAccelerated) }
    DisposableEffect(access) {
        val listener=AccessibilityManager.TouchExplorationStateChangeListener { exploring=it }
        access?.addTouchExplorationStateChangeListener(listener)
        exploring=access?.isTouchExplorationEnabled==true
        onDispose { access?.removeTouchExplorationStateChangeListener(listener) }
    }
    DisposableEffect(mode,context) {
        val stop=if (Build.VERSION.SDK_INT>=34 && mode!=null) runCatching {
            Contrast34.listen(mode,context.mainExecutor) { highContrast=it }
        }.getOrNull() else null
        onDispose { stop?.invoke() }
    }
    DisposableEffect(view) {
        val listener=object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { software=!v.isHardwareAccelerated }
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        view.addOnAttachStateChangeListener(listener)
        onDispose { view.removeOnAttachStateChangeListener(listener) }
    }
    return software || exploring || highContrast
}

@RequiresApi(34)
private object Contrast34 {
    fun high(mode: UiModeManager) = mode.contrast>=.5f
    fun listen(mode: UiModeManager, executor: Executor, changed: (Boolean)->Unit): ()->Unit {
        val listener=UiModeManager.ContrastChangeListener { changed(it>=.5f) }
        mode.addContrastChangeListener(executor,listener)
        changed(high(mode))
        return { mode.removeContrastChangeListener(listener) }
    }
}
