package com.sisland.app.runtime

import android.app.Application
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sisland.app.DeviceGate
import com.sisland.app.activity.Control
import com.sisland.app.live.LiveHub
import com.sisland.app.live.SystemSignals
import com.sisland.app.overlay.Interactions
import com.sisland.app.overlay.VisibilityGuard
import com.sisland.app.settings.Maintenance
import com.sisland.app.geometry.*
import com.sisland.app.overlay.CutoutTracker
import com.sisland.app.service.IslandAccessibilityService
import com.sisland.app.service.IslandNotificationListener
import com.sisland.app.settings.CalibrationRepository
import com.sisland.app.state.*
import java.lang.ref.WeakReference
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** All entry points (UI, service callbacks, observers) and state writes run on main. */
class IslandController(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val monitor = PermissionMonitor(app)
    private val preferences = CalibrationRepository(app)
    private val saveLock = Mutex()
    private val profiles = mutableMapOf<String, Calibration>()
    private val dirty = mutableMapOf<String, Calibration>()
    private var service = WeakReference<IslandAccessibilityService>(null)
    private var listener = WeakReference<IslandNotificationListener>(null)
    private var session: OverlaySession? = null
    private var tracker: CutoutTracker? = null
    private var hub: LiveHub? = null
    private var guard: VisibilityGuard? = null
    private var banner: Job? = null
    private val interactions = Interactions(::perform,::expand) { hub?.swipe(it) }
    private val flow = MutableStateFlow(IslandState(phase = if (DeviceGate.supported()) Phase.OFF else Phase.UNSUPPORTED))
    val state = flow.asStateFlow()
    private val current get() = flow.value

    init {
        scope.launch {
            val result = runCatching { preferences.read() }
            result.getOrNull()?.let { (done, stored,options,backup) ->
                profiles.putAll(stored)
                flow.value = current.copy(onboarded = done, calibration = calibrationFor(current.measurement),options=options,hasBackup=backup)
            }
            flow.value = current.copy(loaded = true, saveFailed = result.isFailure)
            if (current.active) remeasure()
        }
    }

    fun accessibility(source: IslandAccessibilityService, connected: Boolean) {
        if (connected && !DeviceGate.supported()) { source.disableSelf(); return }
        if (connected) {
            val diag = app.getSharedPreferences("service_health",0)
            val now = System.currentTimeMillis()
            flow.value = current.copy(restarted = now-diag.getLong("connected",0L) in 0..86400000L)
            diag.edit().putLong("connected",now).apply()
            if (service.get() != null && service.get() !== source && current.active) stop(Reason.DISCONNECTED)
            service = WeakReference(source)
        } else if (source === service.get()) service.clear() else return
        refresh()
    }

    fun notifications(source: IslandNotificationListener, connected: Boolean) {
        if (connected && (!DeviceGate.supported() || !current.active)) {
            runCatching { source.requestUnbind() }
            return
        }
        if (connected && current.phase == Phase.RUNNING && source !== listener.get()) {
            stop(Reason.DISCONNECTED)
            runCatching { source.requestUnbind() }
            return
        }
        if (connected) listener = WeakReference(source)
        else if (source === listener.get()) listener.clear() else return
        refresh()
    }

    fun notification(source: IslandNotificationListener, sbn: StatusBarNotification, removed: Boolean) {
        if (listener.get() !== source || current.phase != Phase.RUNNING) return
        if (removed) hub?.removed(sbn.key) else hub?.posted(sbn)
    }

    private fun change(e: IslandEvent) {
        val previous = current
        val next = IslandReducer.apply(previous, e)
        flow.value = next
        if (previous.active && !next.active) {
            session?.close()
            session = null
            tracker = null
            hub = null
            guard = null
            banner?.cancel(); banner = null
            val old = listener.get()
            listener.clear()
            flow.value = current.copy(listenerReady = false)
            if (old != null) runCatching { old.requestUnbind() }
        }
    }

    fun refresh() {
        if (!DeviceGate.supported()) return
        if (current.phase == Phase.UNSUPPORTED) flow.value = current.copy(phase = Phase.OFF)
        change(IslandEvent.Access(monitor.read(), service.get() != null, listener.get() != null))
        if (current.phase == Phase.STARTING && current.connected) attach()
    }

    fun start() {
        if (current.active || !DeviceGate.supported()) return
        refresh()
        change(IslandEvent.Enable)
        if (!current.active) return
        val life = OverlaySession(current.session) { service.get()?.host?.remove() }
        session = life
        monitor.watch(life, ::refresh)
        val waiting = scope.launch {
            repeat(3) {
                if (it > 0) delay(2000)
                if (life.closed || current.phase != Phase.STARTING) return@launch
                refresh()
                if (!life.closed && !current.listenerReady) runCatching { NotificationListenerService.requestRebind(monitor.notifications) }
            }
            delay(2000)
            if (!life.closed && current.phase == Phase.STARTING) stop(Reason.TIMEOUT)
        }
        life.onClose { waiting.cancel() }
    }

    private fun attach() {
        val life = session ?: return
        val source = service.get() ?: return
        change(IslandEvent.Ready(life.id))
        if (current.phase != Phase.RUNNING) return
        try {
            val t = CutoutTracker(source, life, ::measure, ::refresh)
            tracker = t
            guard = VisibilityGuard(source).also { it.watch(life) }
            t.watch()
            t.schedule()
            val notifications = listener.get() ?: return stop(Reason.DISCONNECTED)
            val feed = LiveHub(notifications, life, { queue ->
                if (!life.closed && queue != current.queue) {
                    change(IslandEvent.Activities(life.id, queue))
                    render()
                }
            }, { current.options }, ::pulse, { if (!life.closed) stop(Reason.DISCONNECTED) })
            hub = feed
            feed.start()
            if (life.closed) return
            runCatching { SystemSignals(app,life,::pulse).watch() }
            val driftJob = scope.launch {
                while (isActive) {
                    delay(60000)
                    if (current.options.drift && current.visible && current.queue.ordered.isEmpty() && current.pulse==null) {
                        flow.value = current.copy(drift = if(current.drift==1) -1 else 1)
                        render()
                    }
                }
            }
            life.onClose { driftJob.cancel() }
        } catch (_: RuntimeException) { stop(Reason.WINDOW) }
    }

    fun stop(reason: Reason? = null) { change(IslandEvent.Stop(reason)) }
    fun remeasure() { tracker?.schedule() }
    fun windowEvent(type: Int, pkg: String?) {
        val g = guard ?: return
        g.event(type,pkg)
        remeasure()
    }
    private fun pulse(p: Pulse) {
        if (current.phase != Phase.RUNNING || current.reason!=null || current.queue.expanded!=null ||
            current.queue.ordered.firstOrNull()?.kind == com.sisland.app.activity.Kind.CALL) return
        banner?.cancel()
        flow.value = current.copy(pulse=p)
        render()
        if (!current.active) return
        banner = scope.launch { delay(2600); flow.value=current.copy(pulse=null); render() }
    }
    private fun expand(key: String?) {
        if (current.pulse!=null) {
            banner?.cancel(); flow.value = current.copy(pulse=null); render()
        } else hub?.expand(key)
    }

    private fun measure(t: CutoutTracker) {
        if (tracker !== t || !current.active) return
        refresh()
        if (tracker !== t) return
        val id = current.session
        change(IslandEvent.Measuring(id))
        val revision = current.revision
        try {
            val m = t.read()
            change(IslandEvent.Measured(id, revision, m, t.locked()))
            if (id != current.session || revision != current.revision) return
            val hidden = current.reason ?: guard?.reason(current.options,t.barsHidden())
            flow.value = current.copy(calibration = calibrationFor(m),reason=hidden,pulse=if (hidden==null) current.pulse else null)
            if (hidden!=null && current.queue.expanded!=null) hub?.expand(null)
            render()
        } catch (_: RuntimeException) { stop(Reason.WINDOW) }
    }

    fun preview(m: Measurement?) {
        if (!current.active && DeviceGate.supported())
            flow.value = current.copy(measurement = m, calibration = calibrationFor(m))
    }

    private fun render() {
        val source = service.get() ?: return
        val life = session ?: return
        val c = current.calibration
        val scale = current.options.preset.scale
        val drift = if (current.options.drift && current.queue.ordered.isEmpty()) current.drift else 0
        val calibration = c.copy(x=c.x+drift,width=(c.width*scale).toInt(),height=(c.height*scale).toInt())
        val pill = current.measurement?.let { PillBoundsCalculator.calculate(it,calibration) }
        if (!current.visible || pill == null || !DeviceGate.supported()) {
            source.host.remove()
            return
        }
        try {
            if (!source.host.attached) refresh()
            if (life.closed || !current.visible) return
            val m = current.measurement ?: return
            source.host.show(pill, m, current, { if (!life.closed) remeasure() },
                { if (!life.closed) stop(Reason.POSITION) }, interactions)
        } catch (_: RuntimeException) { stop(Reason.WINDOW) }
    }

    private fun perform(key: String, control: Control, value: Long): Boolean {
        refresh()
        val ok = current.visible && tracker?.locked() == false && hub?.perform(key,control,value) == true
        if (ok && control==Control.OPEN) expand(null)
        return ok
    }

    private fun calibrationFor(m: Measurement?) = m?.let { profiles[it.screen.profile] } ?: Calibration()

    fun adjust(value: Calibration) {
        val key = current.measurement?.screen?.profile ?: return
        if (!current.loaded) return
        val safe = value.safe()
        profiles[key] = safe
        dirty[key] = safe
        flow.value = current.copy(calibration = safe)
        if (current.visible) render()
    }
    fun finishSetup() {
        flow.value = current.copy(onboarded = true)
        save()
    }
    fun options(o: Options) {
        flow.value=current.copy(options=o,pulse=null)
        remeasure()
        save()
    }
    fun maintain(mode: Maintenance) {
        scope.launch {
            saveLock.withLock {
                runCatching {
                    preferences.save(current.onboarded,dirty.toMap(),current.options)
                    val saved = preferences.maintain(mode)
                    dirty.clear(); profiles.clear(); profiles.putAll(saved.profiles)
                    flow.value = current.copy(options=saved.options,calibration=calibrationFor(current.measurement),
                        hasBackup=saved.hasBackup,saveFailed=false,drift=0)
                    remeasure()
                }.onFailure { flow.value = current.copy(saveFailed=true) }
            }
        }
    }
    fun save() {
        if (dirty.isEmpty() && !current.saveFailed && !current.onboarded) return
        scope.launch {
            saveLock.withLock {
                val snapshot = dirty.toMap()
                val result = runCatching { preferences.save(current.onboarded, snapshot,current.options) }
                if (result.isSuccess) snapshot.forEach { (key, value) -> if (dirty[key] == value) dirty.remove(key) }
                flow.value = current.copy(saveFailed = result.isFailure)
            }
        }
    }
}
