package com.sisland.app.runtime

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.service.IslandNotificationListener
import com.sisland.app.state.OverlaySession
import com.sisland.app.state.Permissions

class PermissionMonitor(private val context: Context) {
    val notifications = ComponentName(context, IslandNotificationListener::class.java)
    private val service = ComponentName(context, IslandAccessibilityService::class.java)

    fun read(): Permissions {
        val a = runCatching {
            context.getSystemService(AccessibilityManager::class.java)!!
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
                    val info = it.resolveInfo.serviceInfo
                    ComponentName(info.packageName, info.name) == service
                }
        }.getOrDefault(false)
        val n = runCatching {
            context.getSystemService(NotificationManager::class.java)!!
                .isNotificationListenerAccessGranted(notifications)
        }.getOrDefault(false)
        return Permissions(a, n)
    }

    fun watch(session: OverlaySession, changed: () -> Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { if (!session.closed) changed() }
        }
        val resolver = context.contentResolver
        session.onClose { resolver.unregisterContentObserver(observer) }
        for (key in listOf(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "enabled_notification_listeners")) {
            runCatching { resolver.registerContentObserver(Settings.Secure.getUriFor(key), false, observer) }
        }
    }
}
