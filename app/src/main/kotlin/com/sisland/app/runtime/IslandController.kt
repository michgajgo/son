package com.sisland.app.runtime

import android.app.ActivityOptions
import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sisland.app.DeviceGate
import com.sisland.app.R
import com.sisland.app.activity.Control
import com.sisland.app.activity.OpenFromIsland
import com.sisland.app.activity.TorchState
import com.sisland.app.live.DeviceTorch
import com.sisland.app.live.LiveHub
import com.sisland.app.live.SystemSignals
import com.sisland.app.overlay.Interactions
import com.sisland.app.overlay.PulseAction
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

private const val FINDER_PACKAGE = "com.sec.android.app.launcher"
private const val FINDER_ACTIVITY = "com.sec.android.app.launcher.search.SearchActivity"
private val serviceIssues = setOf(Reason.DISCONNECTED, Reason.TIMEOUT, Reason.POSITION, Reason.WINDOW, Reason.PERMISSION)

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
    private var permissionWatch: OverlaySession? = null
    private var tracker: CutoutTracker? = null
    private var hub: LiveHub? = null
    private var torch: DeviceTorch? = null
    private var guard: VisibilityGuard? = null
    private var banner: Job? = null
    private var launchWatch: Job? = null
    private var dwell: Dwell? = null
    private val delayedCharge = WakeCharge()
    private var sawKeyguard = false
    private var measuredForeground = ""
    private var retry: Job? = null
    private var backoff = 1000L
    private val interactions = Interactions(::perform,::expand,{ key ->
        if (current.visible && tracker?.locked() == false) hub?.hide(key)
    },::pulseAction,::openFinder)
    private val flow = MutableStateFlow(IslandState(userEnabled = preferences.userEnabled, phase = if (DeviceGate.supported()) Phase.OFF else Phase.UNSUPPORTED))
    val state = flow.asStateFlow()
    private val noticeSources = MutableStateFlow<List<NoticeSource>>(emptyList())
    val recentNotificationSources = noticeSources.asStateFlow()
    private val current get() = flow.value
    private val health = app.getSharedPreferences("service_health",0)
    private val issues = MutableStateFlow(health.getString("issues","").orEmpty().split(',')
        .mapNotNull { name -> serviceIssues.firstOrNull { it.name==name } }.take(3))
    val recentIssues = issues.asStateFlow()

    init {
        scope.launch {
            val result = runCatching { preferences.read() }
            result.getOrNull()?.let { (done, stored,options,backup) ->
                profiles.putAll(stored)
                flow.value = current.copy(onboarded = done, calibration = calibrationFor(current.measurement),options=options,hasBackup=backup)
            }
            flow.value = current.copy(loaded = true, saveFailed = result.isFailure)
            refresh()
            if (current.active) remeasure()
        }
    }

    fun accessibility(source: IslandAccessibilityService, connected: Boolean) {
        if (connected && !DeviceGate.supported()) { source.disableSelf(); return }
        if (connected) {
            val now = System.currentTimeMillis()
            flow.value = current.copy(restarted = now-health.getLong("connected",0L) in 0..86400000L)
            health.edit().putLong("connected",now).apply()
            if (service.get() != null && service.get() !== source && current.active) stop(Reason.DISCONNECTED)
            service = WeakReference(source)
        } else if (source === service.get()) service.clear() else return
        refresh()
    }

    fun notifications(source: IslandNotificationListener, connected: Boolean) {
        if (connected && (!DeviceGate.supported() || !current.userEnabled)) {
            runCatching { source.requestUnbind() }
            return
        }
        if (connected && current.phase == Phase.RUNNING && source !== listener.get()) {
            stop(Reason.DISCONNECTED)
        }
        if (connected) listener = WeakReference(source)
        else if (source === listener.get()) listener.clear() else return
        refresh()
    }

    fun notification(source: IslandNotificationListener, sbn: StatusBarNotification, removed: Boolean) {
        if (listener.get() !== source || current.phase != Phase.RUNNING) return
        val pulse=current.pulse
        if (pulse?.notice?.key == sbn.key) {
            if (sbn.notification.visibility==Notification.VISIBILITY_SECRET) {
                banner?.cancel()
                flow.value=current.copy(pulse=null,pulseExpanded=false,pulseClosing=false)
                render()
            } else if (removed) {
                dismiss(pulse)
            }
        }
        runCatching { if (removed) hub?.removed(sbn.key) else hub?.posted(sbn) }
    }

    private fun change(e: IslandEvent) {
        val previous = current
        val next = IslandReducer.apply(previous, e)
        flow.value = next
        if (previous.active && !next.active) {
            next.reason?.takeIf { it in serviceIssues }?.let { reason ->
                // A short list of issue categories, not apps, window titles or authentication data.
                issues.value = (listOf(reason)+issues.value.filterNot { it==reason }).take(3)
                health.edit().putString("issues",issues.value.joinToString(",") { it.name }).apply()
            }
            session?.close()
            session = null
            tracker = null
            hub = null
            noticeSources.value = emptyList()
            torch = null
            guard = null
            launchWatch?.cancel(); launchWatch=null
            banner?.cancel(); banner = null
            delayedCharge.remember(null,0L)
            sawKeyguard = false
            measuredForeground = ""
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
        if (current.userEnabled && current.accessibilityReady) {
            if (permissionWatch == null) permissionWatch = OverlaySession(0) {}.also { monitor.watch(it, ::refresh) }
        } else {
            permissionWatch?.close()
            permissionWatch = null
        }
        if (current.shouldRestore && retry == null) begin()
        if (current.phase == Phase.STARTING && current.connected) attach()
    }

    fun start() {
        if (!DeviceGate.supported() || !monitor.read().granted) return
        preferences.userEnabled = true
        change(IslandEvent.UserSwitch(true))
        refresh()
    }

    private fun begin() {
        change(IslandEvent.Enable)
        if (current.phase != Phase.STARTING || session != null) return
        val life = OverlaySession(current.session) { service.get()?.host?.remove() }
        session = life
        val waiting = scope.launch {
            var wait = 1000L
            while (!life.closed && current.phase == Phase.STARTING && !current.listenerReady) {
                runCatching { NotificationListenerService.requestRebind(monitor.notifications) }
                delay(wait)
                wait = (wait * 2).coerceAtMost(30000L)
                refresh()
            }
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
                    if (queue.ordered.firstOrNull()?.kind == com.sisland.app.activity.Kind.CALL ||
                        queue.ordered.any { it.staysInSourceApp() } ||
                        (current.pulse?.type == Mini.RECORD && queue.ordered.any {
                            it.face == com.sisland.app.activity.Face.RECORD || it.face == com.sisland.app.activity.Face.SCREEN
                        })) {
                        banner?.cancel()
                        dwell=null
                        flow.value = current.copy(pulse=null,pulseExpanded=false,pulseClosing=false)
                    }
                    change(IslandEvent.Activities(life.id, queue))
                }
                if (!life.closed) {
                    noticeSources.value=hub?.notificationSources().orEmpty()
                    render()
                }
            }, { current.options }, ::pulse, ::openFromTap, { if (!life.closed) stop(Reason.DISCONNECTED) })
            hub = feed
            feed.start()
            if (life.closed) return
            runCatching { SystemSignals(app,life,::pulse,::chargerChanged).watch() }
            runCatching {
                torch=DeviceTorch(app,life) { status,changed ->
                    flow.value=current.copy(torch=status)
                    if (!status.on && current.queue.expanded==TorchState.KEY) feed.expand(null)
                    feed.torch(status)
                    if (changed) pulse(if (status.on) Pulse(Mini.TORCH_ON,"켬") else Pulse(Mini.TORCH_OFF,"끔"))
                    else if (!status.available && current.pulse?.type==Mini.TORCH_ON) current.pulse?.let(::dismiss)
                    else render()
                }
                torch?.watch()
            }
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

    fun stop() {
        preferences.userEnabled = false
        permissionWatch?.close()
        permissionWatch = null
        retry?.cancel()
        retry = null
        backoff = 1000L
        change(IslandEvent.UserSwitch(false))
        listener.get()?.let { runCatching { it.requestUnbind() } }
        listener.clear()
        service.get()?.host?.remove()
    }

    // A window/token failure or a lost listener must never change the saved switch.
    private fun stop(reason: Reason) {
        change(IslandEvent.Stop(reason))
        if (!current.userEnabled || retry != null) return
        retry = scope.launch {
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30000L)
            retry = null
            refresh()
        }
    }
    fun remeasure() { tracker?.schedule() }
    fun hideForAuthentication(hidden: Boolean) {
        if (current.authenticating==hidden) return
        if (hidden) {
            banner?.cancel()
            flow.value = current.copy(authenticating=true,pulse=null,pulseExpanded=false,pulseClosing=false,preview=null)
            hub?.expand(null)
            render()
        } else {
            flow.value = current.copy(authenticating=false)
            remeasure()
        }
    }
    fun windowEvent(type: Int, pkg: String?, windowId: Int) {
        val g = guard ?: return
        val before=g.revision
        g.event(type,pkg,windowId)
        if (g.revision!=before) launchWatch?.cancel()
        remeasure()
    }
    fun focusChanged(source: IslandNotificationListener, active: Boolean) {
        if (source === listener.get()) pulse(if (active) Pulse(Mini.FOCUS_ON,"켬") else Pulse(Mini.FOCUS_OFF,"끔"))
    }

    private fun chargerChanged(level: Int?) {
        delayedCharge.remember(level,SystemClock.elapsedRealtime())
        if (level == null) {
            if (current.pulse?.type == Mini.CHARGE) {
                banner?.cancel()
                flow.value = current.copy(pulse=null)
                render()
            }
        } else if (current.reason == null && tracker?.asleep() == false) {
            delayedCharge.take(SystemClock.elapsedRealtime())?.let(::pulse)
        }
    }

    private fun pulse(p: Pulse) {
        if (current.phase != Phase.RUNNING || current.authenticating || current.reason!=null || current.preview!=null ||
            current.queue.expanded!=null || (current.keyguard && (!current.options.showLocked || !p.type.lockSafe)) ||
            current.queue.ordered.firstOrNull()?.kind == com.sisland.app.activity.Kind.CALL ||
            current.queue.ordered.any { it.staysInSourceApp() }) return
        if (current.pulse?.type == Mini.CHARGE && (p.type == Mini.UNLOCK || p.type == Mini.UNLOCK_CHECK)) return
        if (p.type == Mini.RECORD && current.queue.ordered.any { it.face == com.sisland.app.activity.Face.RECORD }) return
        if (current.pulse != null && !current.pulseClosing && (current.pulseExpanded || dwell?.paused == true ||
            (current.pulse?.type == Mini.NOTICE && p.type !in setOf(Mini.NOTICE,Mini.TORCH_ON,Mini.TORCH_OFF)))) return
        banner?.cancel()
        flow.value = current.copy(pulse=p,pulseExpanded=false,pulseClosing=false)
        render()
        if (!current.active) return
        dwell = Dwell(p.type.dwell(current.options),SystemClock.elapsedRealtime())
        schedule(p)
    }

    private fun schedule(p: Pulse) {
        val timer = dwell ?: return
        banner?.cancel()
        banner = scope.launch {
            delay(timer.remaining(SystemClock.elapsedRealtime()).coerceAtLeast(1L))
            if (current.pulse === p && !timer.paused) dismiss(p)
        }
    }

    private fun dismiss(p: Pulse) {
        if (current.pulse !== p || current.pulseClosing) return
        banner?.cancel()
        flow.value=current.copy(pulseClosing=true)
        render()
        banner=scope.launch {
            delay(110)
            if (current.pulse === p) {
                flow.value=current.copy(pulse=null,pulseClosing=false,pulseExpanded=false)
                render()
            }
        }
    }

    private fun pulseAction(p: Pulse, action: PulseAction) {
        if (current.pulse !== p || current.pulseClosing || current.preview != null) return
        when (action) {
            PulseAction.DOWN -> { banner?.cancel(); dwell?.pause(SystemClock.elapsedRealtime()) }
            PulseAction.UP -> if (!current.pulseExpanded) {
                dwell?.resume(SystemClock.elapsedRealtime()); schedule(p)
            }
            PulseAction.DISMISS -> dismiss(p)
            PulseAction.EXPAND -> if (p.type==Mini.TORCH_ON && tracker?.locked()==false && current.torch.on) {
                banner?.cancel()
                flow.value=current.copy(pulse=null,pulseExpanded=false,pulseClosing=false)
                hub?.expand(TorchState.KEY)
            } else if (p.notice != null && tracker?.locked() == false) {
                banner?.cancel(); dwell?.pause(SystemClock.elapsedRealtime())
                flow.value=current.copy(pulseExpanded=true); render()
            }
            PulseAction.OPEN -> if (current.visible && tracker?.locked() == false) {
                val notice = p.notice
                if (notice != null && hub?.openNotice(notice) == true) clearPulse()
                else {
                    if (notice != null)
                        android.widget.Toast.makeText(app,"이 알림을 열 수 없어요.",android.widget.Toast.LENGTH_SHORT).show()
                    dismiss(p)
                }
                if (p.type==Mini.TORCH_ON || p.type==Mini.TORCH_OFF) setTorch(!current.torch.on)
            }
        }
    }
    private fun clearPulse() {
        banner?.cancel()
        dwell=null
        flow.value=current.copy(pulse=null,pulseExpanded=false,pulseClosing=false)
        render()
    }
    private fun expand(key: String?) {
        if (tracker?.locked() != false || current.preview != null) return
        val p=current.pulse
        if (p!=null) dismiss(p) else if (key==null || current.queue.pages(false,
                hub?.foregroundKeys(guard?.foreground.orEmpty()).orEmpty()).any { it.key==key }) {
            hub?.expand(key)
        }
    }

    private fun measure(t: CutoutTracker) {
        if (tracker !== t || !current.active) return
        refresh()
        if (tracker !== t) return
        val id = current.session
        try {
            val m = t.read()
            val asleep = t.asleep()
            val keyguard = t.locked()
            val unlocked = !asleep && !keyguard && sawKeyguard
            if (!asleep) sawKeyguard = keyguard
            // Publish only the completed measurement. IME insets must not produce a hidden frame.
            val measuring = IslandReducer.apply(current, IslandEvent.Measuring(id))
            val measured = IslandReducer.apply(measuring, IslandEvent.Measured(id,measuring.revision,m,asleep))
            guard?.sync()
            val foreground=guard?.foreground.orEmpty()
            val changedApp=foreground!=measuredForeground
            measuredForeground=foreground
            val hidden = measured.reason ?: if (keyguard) null else guard?.reason(current.options,t.barsHidden())
            val remainingPulse = current.pulse?.takeIf { hidden==null && (!keyguard || it.type.lockSafe) }
            if (remainingPulse==null && current.pulse!=null) {
                banner?.cancel()
                dwell=null
            }
            flow.value = measured.copy(calibration = calibrationFor(m), reason=hidden, keyguard=keyguard,
                preview=if (keyguard) null else current.preview,
                pulse=remainingPulse,pulseExpanded=remainingPulse!=null && current.pulseExpanded,
                pulseClosing=remainingPulse!=null && current.pulseClosing)
            val expandedKey=current.queue.expanded
            if (expandedKey!=null && (hidden!=null || keyguard ||
                (changedApp && hub?.foregroundKeys(foreground)?.contains(expandedKey)==true))) hub?.expand(null)
            render()
            if (hidden == null && !asleep) {
                val charging = delayedCharge.take(SystemClock.elapsedRealtime())
                if (charging != null) pulse(charging)
                else if (unlocked && current.options.showLocked) {
                    pulse(Pulse(if (current.options.unlockCheck) Mini.UNLOCK_CHECK else Mini.UNLOCK,""))
                }
            }
        } catch (_: RuntimeException) { stop(Reason.WINDOW) }
    }

    fun preview(m: Measurement?) {
        if (!current.active && DeviceGate.supported())
            flow.value = current.copy(measurement = m, calibration = calibrationFor(m))
    }

    fun previewMode(mode: Preview?) {
        flow.value = current.copy(preview = mode, pulse = null)
        render()
    }

    private fun render() {
        val source = service.get() ?: return
        val life = session
        val c = current.calibration
        val scale = current.options.preset.scale
        val drift = if (current.preview == null && current.options.drift && current.queue.ordered.isEmpty()) current.drift else 0
        val calibration = c.copy(x=c.x+drift)
        val pill = current.measurement?.let { PillBoundsCalculator.calculate(it,calibration,scale,current.options.preset.widthScale) }
        val localPreview = current.preview != null && !current.active && current.permissions.accessibility
        // Only ordinary idle may finish a visual contraction. Protection/permission changes remove the window now.
        val settleIdle = !current.visible && current.phase==Phase.RUNNING && current.reason==null &&
            !current.keyguard && current.connected && current.permissions.granted && current.userEnabled &&
            current.options.transparent && source.host.attached
        if (current.authenticating || (!current.visible && !localPreview && !settleIdle) || pill == null || !DeviceGate.supported()) {
            source.host.remove()
            return
        }
        try {
            if (life?.closed == true || service.get() !== source) return
            val m = current.measurement ?: return
            source.host.show(pill, m, current, { if (life?.closed == false) remeasure() },
                { if (life?.closed == false) stop(Reason.POSITION) else source.host.remove() }, interactions,
                if (current.preview!=null || current.keyguard) emptySet() else hub?.foregroundKeys(guard?.foreground.orEmpty()).orEmpty(),
                hub?.noticeApps(current.keyguard).orEmpty())
            if (source.host.attached && !localPreview) backoff = 1000L
        } catch (_: RuntimeException) { stop(Reason.WINDOW) }
    }

    private fun failedOpen() {
        android.widget.Toast.makeText(app,"앱을 열지 못했어요. 앱이 설치되어 있고 실행 가능한지 확인해 주세요.",android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Only invoked synchronously by an unlocked, visible island's tap or open button. */
    private fun openFromTap(pkg: String, action: PendingIntent?): Boolean {
        val source=service.get() ?: return false
        val life=session ?: return false
        val g=guard ?: return false
        val t=tracker ?: return false
        if (life.closed || !source.host.attached || !current.visible || current.preview!=null ||
            t.locked() || current.options.blocked(pkg)) return false
        g.sync()
        if (g.reason(current.options,t.barsHidden())!=null) return false
        launchWatch?.cancel()
        val tap=OpenFromIsland(pkg,g.foreground,g.revision)
        val options=source.host.launchOptions(pending=true)
        fun launchPackage(): Boolean = runCatching {
            val intent=source.packageManager.getLaunchIntentForPackage(pkg)
            if (intent!=null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                source.startActivity(intent,source.host.launchOptions(pending=false).toBundle())
            } else if (Build.VERSION.SDK_INT>=33) {
                val sender=source.packageManager.getLaunchIntentSenderForPackage(pkg)
                source.startIntentSender(sender,null,0,0,0,options.toBundle())
            } else return false
            true
        }.getOrDefault(false)
        return tap.dispatch({
            runCatching {
                if (Build.VERSION.SDK_INT<31 || action==null || !action.isActivity || action.creatorPackage!=pkg) false else {
                    action.send(source,0,null,null,null,null,options.toBundle())
                    true
                }
            }.getOrDefault(false)
        },::launchPackage) {
            launchWatch=scope.launch {
                delay(850)
                if (life.closed || session!==life || t.locked() || current.authenticating || current.reason!=null ||
                    current.options.blocked(pkg) || current.preview!=null) return@launch
                g.sync()
                if (g.reason(current.options,t.barsHidden())!=null) return@launch
                tap.retryIfWaiting(g.foreground,g.revision) { if (!launchPackage()) failedOpen() }
            }
        }
    }

    /** Idle pill double tap: Samsung Finder slides up from the bottom. Unsupported devices show a notice. */
    private fun openFinder() {
        val source = service.get() ?: return
        if (!current.visible || current.preview != null || tracker?.locked() != false) return
        val opened = runCatching {
            val intent = Intent().setClassName(FINDER_PACKAGE,FINDER_ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val motion = ActivityOptions.makeCustomAnimation(source,R.anim.finder_enter,0)
            source.startActivity(intent,motion.toBundle())
            true
        }.getOrDefault(false)
        if (!opened) android.widget.Toast.makeText(app,"Finder를 열지 못했어요. 이 기기에서 Finder가 꺼져 있을 수 있어요.",android.widget.Toast.LENGTH_SHORT).show()
    }

    fun refreshTorchAccess() {
        // Some devices expose no flash characteristics before permission is granted.
        runCatching { torch?.watch() }
        render()
    }

    fun setTorch(on: Boolean, strength: Int?=null): Boolean {
        if (tracker?.locked()!=false || current.phase!=Phase.RUNNING || current.preview!=null) return false
        val ok=torch?.set(on,strength)==true
        if (!ok) {
            val granted=app.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED
            val text=if (granted) "지금은 손전등을 사용할 수 없어요." else "샘손 아일랜드 홈에서 손전등 제어를 허용해 주세요."
            android.widget.Toast.makeText(app,text,android.widget.Toast.LENGTH_SHORT).show()
        }
        return ok
    }

    private fun perform(key: String, control: Control, value: Long): Boolean {
        // Brightness follows a live drag. Keep the guard but avoid rechecking all service
        // permissions and reopening the torch from a late frame after the card has closed.
        if (key==TorchState.KEY && control==Control.SEEK) {
            return current.visible && current.preview==null && !current.keyguard && tracker?.locked()==false &&
                current.queue.expanded==key && torch?.set(true,value.toInt())==true
        }
        refresh()
        if (current.preview != null || current.keyguard) return false
        if (key==TorchState.KEY && current.visible) return when (control) {
            Control.CANCEL -> setTorch(false)
            Control.OPEN -> setTorch(!current.torch.on)
            else -> false
        }
        val ok = current.visible && tracker?.locked() == false && hub?.perform(key,control,value) == true
        if (control==Control.OPEN) {
            if (ok) expand(null) else if (current.visible) failedOpen()
        }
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
        if (current.visible || current.preview != null) render()
    }
    fun finishSetup() {
        flow.value = current.copy(onboarded = true)
        save()
    }
    fun adjustDockTransparency(percent: Int) {
        val old=current.options
        val level=percent.dockTransparencyRange()
        if (current.loaded && old.dockTransparency!=level)
            flow.value=current.copy(options=old.copy(dockTransparency=level))
    }
    fun options(o: Options) {
        banner?.cancel()
        dwell=null
        flow.value=current.copy(options=o,pulse=null,pulseExpanded=false,pulseClosing=false)
        noticeSources.value=hub?.notificationSources().orEmpty()
        if (current.preview != null && !current.active) render() else remeasure()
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
