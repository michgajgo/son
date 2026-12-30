package com.sisland.app.overlay

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.state.*

/** Window metadata only. No window root, nodes, text, screenshots, or input events. */
class VisibilityGuard(private val service: IslandAccessibilityService) {
    var foreground = ""
        private set
    var revision = 0L
        private set
    private var game = false
    fun watch(life: OverlaySession, opts: Options) {
        life.onClose { enable(false) }
        configure(opts)
    }
    fun configure(opts: Options) = enable(true, opts.hideKeyboard)
    private fun enable(active: Boolean, keyboard: Boolean = false) {
        val info = service.serviceInfo ?: return
        info.eventTypes = if (active) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or (if (keyboard) AccessibilityEvent.TYPE_WINDOWS_CHANGED else 0) else 0
        val mask = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.flags = if (active) info.flags or mask else info.flags and mask.inv()
        service.serviceInfo = info
    }
    fun event(type: Int, pkg: String?, windowId: Int) {
        if (type!=AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg.isNullOrBlank()) return
        // Even a sheet from the same package invalidates a pending retry.
        revision++
        if (pkg=="com.android.systemui" || pkg=="android") return
        if (pkg.contains("inputmethod") || pkg.contains("keyboard") || pkg=="com.samsung.android.honeyboard") return
        // An overlay, toast or input window must not replace the foreground app.
        val windowType = runCatching { service.windows.firstOrNull { it.id == windowId }?.type }.getOrNull()
        if (windowType != null && windowType != AccessibilityWindowInfo.TYPE_APPLICATION) return
        if (foreground != pkg) {
            foreground = pkg
            game = runCatching { service.packageManager.getApplicationInfo(pkg,0).category == ApplicationInfo.CATEGORY_GAME }.getOrDefault(false)
        }
    }
    fun reason(opts: Options, barsHidden: Boolean): Reason? {
        if (opts.hideOverlayIn(foreground)) return Reason.PROTECTED
        val keyboard = opts.hideKeyboard && runCatching {
            service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)
        return opts.visibility(foreground,game,barsHidden,keyboard)
    }
}
