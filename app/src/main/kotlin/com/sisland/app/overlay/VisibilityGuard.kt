package com.sisland.app.overlay

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.state.*

/** Window metadata only. No window root, nodes, text, screenshots, or input events. */
class VisibilityGuard(private val service: IslandAccessibilityService) {
    private var foreground = ""
    private var game = false
    private var keyboard = false
    fun watch(life: OverlaySession) {
        life.onClose { enable(false) }
        enable(true)
    }
    private fun enable(active: Boolean) {
        val info = service.serviceInfo ?: return
        info.eventTypes = if (active) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED else 0
        val mask = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.flags = if (active) info.flags or mask else info.flags and mask.inv()
        service.serviceInfo = info
    }
    fun event(type: Int, pkg: String?) {
        if (type!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg.isNullOrBlank() || pkg=="com.android.systemui" || pkg=="android") return
        if (pkg.contains("inputmethod") || pkg.contains("keyboard") || pkg=="com.samsung.android.honeyboard") return
        if (foreground != pkg) {
            foreground = pkg
            game = runCatching { service.packageManager.getApplicationInfo(pkg,0).category == ApplicationInfo.CATEGORY_GAME }.getOrDefault(false)
        }
    }
    fun reason(opts: Options, barsHidden: Boolean): Reason? {
        if (opts.blocked(foreground)) return Reason.PROTECTED
        keyboard = runCatching { service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(keyboard)
        if (keyboard) return Reason.KEYBOARD
        if (opts.fullscreen && foreground !in opts.allowed && (game || barsHidden)) return Reason.FULLSCREEN
        return null
    }
}
