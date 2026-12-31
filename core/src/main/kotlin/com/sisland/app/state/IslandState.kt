package com.sisland.app.state

import com.sisland.app.activity.ActivityQueue
import com.sisland.app.activity.TorchState
import com.sisland.app.geometry.*

data class Permissions(val accessibility: Boolean = false, val notifications: Boolean = false) {
    val granted get() = accessibility && notifications
}
enum class Preview { IDLE, ACTIVE, EXPANDED }
enum class Phase { UNSUPPORTED, OFF, STARTING, RUNNING }
enum class Reason { PERMISSION, DISCONNECTED, TIMEOUT, POSITION, WINDOW, LOCKED, LANDSCAPE, MEASURING, NO_CUTOUT, PROTECTED, FULLSCREEN, KEYBOARD }

data class IslandState(
    val phase: Phase = Phase.OFF, val reason: Reason? = null, val session: Long = 0,
    val permissions: Permissions = Permissions(), val accessibilityReady: Boolean = false,
    val listenerReady: Boolean = false, val measurement: Measurement? = null,
    val revision: Long = 0, val calibration: Calibration = Calibration(),
    val queue: ActivityQueue = ActivityQueue(), val loaded: Boolean = false,
    val onboarded: Boolean = false, val saveFailed: Boolean = false,
    val options: Options = Options(), val pulse: Pulse? = null, val hasBackup: Boolean = false,
    val restarted: Boolean = false, val drift: Int = 0,
    val userEnabled: Boolean = false, val preview: Preview? = null, val keyguard: Boolean = false,
    val pulseExpanded: Boolean = false, val pulseClosing: Boolean = false, val torch: TorchState = TorchState(),
    val authenticating: Boolean = false
) {
    val active get() = phase == Phase.STARTING || phase == Phase.RUNNING
    val shouldRestore get() = userEnabled && loaded && phase == Phase.OFF && permissions.granted && accessibilityReady
    val connected get() = accessibilityReady && listenerReady
    val visible get() = phase == Phase.RUNNING && !authenticating && reason == null && measurement?.hole != null &&
        (!keyguard || options.showLocked) && (preview != null || !options.transparent || queue.ordered.isNotEmpty() ||
        pulse != null || options.useStatusStrip(keyguard) || (userEnabled && options.maskNowBar(keyguard)))
}

sealed interface IslandEvent {
    data class UserSwitch(val enabled: Boolean) : IslandEvent
    data object Enable : IslandEvent
    data class Stop(val reason: Reason? = null) : IslandEvent
    data class Access(val permissions: Permissions, val service: Boolean, val listener: Boolean) : IslandEvent
    data class Ready(val id: Long) : IslandEvent
    data class Measuring(val id: Long) : IslandEvent
    data class Measured(val id: Long, val revision: Long, val data: Measurement, val locked: Boolean) : IslandEvent
    data class Activities(val id: Long, val queue: ActivityQueue) : IslandEvent
}

object IslandReducer {
    fun apply(s: IslandState, e: IslandEvent): IslandState {
        if (s.phase == Phase.UNSUPPORTED) return s
        return when (e) {
            is IslandEvent.UserSwitch -> if (e.enabled) s.copy(userEnabled = true)
                else apply(s.copy(userEnabled = false), IslandEvent.Stop())
            IslandEvent.Enable -> when {
                s.active -> s
                !s.permissions.granted -> s.copy(reason = Reason.PERMISSION)
                else -> s.copy(phase = Phase.STARTING, session = s.session + 1, reason = null)
            }
            is IslandEvent.Stop -> s.copy(phase = Phase.OFF, reason = e.reason, pulse = null, pulseExpanded=false, pulseClosing=false, drift = 0, preview = null, keyguard = false,
                session = if (s.active) s.session + 1 else s.session, queue = ActivityQueue(),torch=TorchState())
            is IslandEvent.Access -> {
                val next = s.copy(permissions = e.permissions, accessibilityReady = e.service,
                    listenerReady = e.listener, reason = if (s.reason == Reason.PERMISSION && e.permissions.granted) null else s.reason)
                when {
                    s.active && !e.permissions.granted -> apply(next, IslandEvent.Stop(Reason.PERMISSION))
                    s.phase == Phase.RUNNING && !next.connected -> apply(next, IslandEvent.Stop(Reason.DISCONNECTED))
                    else -> next
                }
            }
            is IslandEvent.Ready -> if (s.phase == Phase.STARTING && s.session == e.id && s.connected && s.permissions.granted)
                s.copy(phase = Phase.RUNNING, reason = Reason.MEASURING) else s
            is IslandEvent.Measuring -> if (s.session == e.id && s.phase == Phase.RUNNING)
                s.copy(revision = s.revision + 1, reason = Reason.MEASURING) else s
            is IslandEvent.Measured -> if (s.session != e.id || s.revision != e.revision || s.phase != Phase.RUNNING) s
                else s.copy(measurement = e.data, reason = when {
                    e.locked -> Reason.LOCKED
                    !e.data.screen.portrait -> Reason.LANDSCAPE
                    e.data.hole == null -> Reason.NO_CUTOUT
                    else -> null
                })
            is IslandEvent.Activities -> if (s.phase == Phase.RUNNING && e.id == s.session && s.queue != e.queue) s.copy(queue = e.queue) else s
        }
    }
}
