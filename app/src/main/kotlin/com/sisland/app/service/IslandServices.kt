package com.sisland.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import com.sisland.app.island
import com.sisland.app.overlay.OverlayHost

class IslandAccessibilityService : AccessibilityService() {
    val host by lazy { OverlayHost(this) }
    override fun onServiceConnected() {
        super.onServiceConnected()
        island.accessibility(this, true)
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        island.remeasure()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.windowChanges == AccessibilityEvent.WINDOWS_CHANGE_BOUNDS) return
        island.windowEvent(event.eventType,event.packageName?.toString())
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) host.backgroundChanged()
    }
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean {
        island.accessibility(this, false)
        host.remove()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        island.accessibility(this, false)
        host.remove()
        super.onDestroy()
    }
}

class IslandNotificationListener : NotificationListenerService() {
    private var focus: Boolean? = null
    override fun onListenerConnected() {
        island.notifications(this, true)
        focus = runCatching { currentInterruptionFilter }.getOrNull()?.let(::inFocus)
    }
    private fun inFocus(filter: Int) = filter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL &&
        filter != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        val next = inFocus(interruptionFilter)
        if (focus != null && focus != next) island.focusChanged(this,next)
        focus = next
    }
    override fun onListenerDisconnected() { island.notifications(this, false) }
    override fun onNotificationPosted(sbn: StatusBarNotification) = island.notification(this, sbn, false)
    override fun onNotificationRemoved(sbn: StatusBarNotification) = island.notification(this, sbn, true)
    override fun onDestroy() {
        island.notifications(this, false)
        super.onDestroy()
    }
}

class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) context.island.refresh()
    }
}
