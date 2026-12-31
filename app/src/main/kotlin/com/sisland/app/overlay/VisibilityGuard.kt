package com.sisland.app.overlay

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.sisland.app.activity.ForegroundWindows
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.state.*

/** Window metadata only. No window root, nodes, text, screenshots, or input events. */
class VisibilityGuard(private val service: IslandAccessibilityService) {
    private val windows = ForegroundWindows()
    val foreground get() = windows.foreground
    val revision get() = windows.revision
    private var categorized = ""
    private var game = false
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
    fun event(type: Int, pkg: String?, windowId: Int) = sync(type,pkg,windowId)

    fun sync(type: Int = 0, pkg: String? = null, windowId: Int = -1) {
        val current = runCatching { service.windows }.getOrDefault(emptyList())
        val apps = current.filter { it.type==AccessibilityWindowInfo.TYPE_APPLICATION }
        val focused = apps.firstOrNull { it.isFocused } ?: apps.firstOrNull { it.isActive }
        val eventWindow = current.firstOrNull { it.id==windowId }
        if (type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !pkg.isNullOrBlank() &&
            pkg!="com.android.systemui" && pkg!="android" && pkg!="com.samsung.android.honeyboard" &&
            !pkg.contains("inputmethod") && !pkg.contains("keyboard") &&
            (eventWindow==null || eventWindow.type==AccessibilityWindowInfo.TYPE_APPLICATION)) {
            windows.record(windowId,pkg)
            // Some devices dispatch a window-state event before publishing its window metadata.
            if (focused==null || focused.id==windowId || eventWindow==null) {
                windows.select(windowId,pkg)
                return
            }
        }
        windows.sync(focused?.id)
    }
    fun reason(opts: Options, barsHidden: Boolean): Reason? {
        if (categorized!=foreground) {
            categorized=foreground
            game = runCatching { service.packageManager.getApplicationInfo(foreground,0).category == ApplicationInfo.CATEGORY_GAME }
                .getOrDefault(false)
        }
        val keyboard = opts.hideKeyboard && runCatching {
            service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)
        return opts.visibility(foreground,game,barsHidden,keyboard)
    }
}
