package com.sisland.app.live

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.service.notification.StatusBarNotification
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.os.BundleCompat
import com.sisland.app.activity.*
import com.sisland.app.service.IslandNotificationListener
import com.sisland.app.state.*

/** Session-local only. Never keep the Notification, extras, caller or clock labels. */
class LiveHub(
    private val source: IslandNotificationListener,
    private val life: OverlaySession,
    private val publish: (ActivityQueue) -> Unit,
    private val preferences: () -> Options,
    private val mini: (Pulse) -> Unit,
    private val launch: (String,PendingIntent?) -> Boolean,
    private val disconnected: () -> Unit
) {
    private val samsungClocks = setOf("com.sec.android.app.clockpackage", "com.samsung.android.app.clockpackage")
    private val clocks = samsungClocks + setOf("com.google.android.deskclock", "com.android.deskclock")
    private val phones = setOf("com.samsung.android.incallui", "com.samsung.android.dialer",
        "com.android.incallui", "com.android.phone", "com.google.android.dialer", "com.android.server.telecom")
    private val shelf = NoticeShelf()
    fun noticeApps(locked: Boolean) = shelf.icons(preferences(),locked)
    fun notificationSources() = shelf.recent(preferences(),4)
    private val notificationKeys = mutableMapOf<String,String>()
    private val pending = mutableMapOf<String,Map<Control,PendingIntent>>()
    private val packages = mutableMapOf<String,String>()
    private var bootstrapping = true
    private var nextId = 0L
    private var lastAction: Pair<String,Control>? = null
    private var lastActionTime = 0L
    private var queue = ActivityQueue()
    private val frames = Choreographer.getInstance()
    private val main = Handler(Looper.getMainLooper())
    private val clockRemovals = mutableMapOf<String,Runnable>()
    private var scheduled = false
    private var pendingBanner: Pulse? = null
    private val flush = Choreographer.FrameCallback {
        scheduled = false
        val banner=pendingBanner
        pendingBanner=null
        if (!life.closed) publish(queue)
        if (!life.closed && banner!=null && preferences().banners &&
            !preferences().blocked(banner.notice?.pkg.orEmpty())) mini(banner)
    }
    private val music = MusicSessions(source, ComponentName(source, IslandNotificationListener::class.java),
        life, disconnected) { update("music", it) }

    fun start() {
        life.onClose {
            frames.removeFrameCallback(flush)
            pendingBanner=null
            clockRemovals.values.forEach { main.removeCallbacks(it) }
            clockRemovals.clear()
            shelf.clear(); pending.clear(); packages.clear(); notificationKeys.clear(); queue = ActivityQueue()
        }
        try {
            source.activeNotifications?.forEach { runCatching { posted(it) } }
            bootstrapping = false
            if (!life.closed) music.start()
        } catch (_: SecurityException) { disconnected() }
    }
    private fun update(id: String, item: LiveItem?) {
        if (life.closed) return
        val next = if (item != null) queue.put(item) else queue.remove(id)
        if (next == queue) return
        queue = next
        schedule()
    }
    private fun schedule() {
        if (!scheduled) {
            scheduled = true
            frames.postFrameCallback(flush)
        }
    }
    fun torch(state: TorchState) {
        val id=TorchState.KEY
        update(id,if (state.on) LiveItem(id,Kind.PROGRESS,SystemClock.elapsedRealtime(),face=Face.TORCH,torch=state) else null)
    }
    fun removed(key: String) {
        if (life.closed) return
        if (pendingBanner?.notice?.key==key) pendingBanner=null
        if (shelf.remove(key)) schedule()
        val previous=queue.ordered.firstOrNull { it.key==notificationKeys[key] }
        if (previous?.face!=Face.TIMER || previous.clock?.seconds(SystemClock.elapsedRealtime())==0L) {
            removeActivity(key)
            return
        }
        // One UI can withdraw a timer notice and immediately post its next version.
        // Do not flash the camera in that gap; a real removal still settles promptly.
        if (key !in clockRemovals) {
            val remove=Runnable { if (!life.closed) removeActivity(key) }
            clockRemovals[key]=remove
            main.postDelayed(remove,450L)
        }
    }
    private fun removeActivity(key: String) {
        clockRemovals.remove(key)?.let { main.removeCallbacks(it) }
        val id = notificationKeys.remove(key) ?: return
        pending.remove(id)
        packages.remove(id)
        update(id,null)
    }
    fun posted(sbn: StatusBarNotification) {
        if (life.closed) return
        clockRemovals.remove(sbn.key)?.let { main.removeCallbacks(it) }
        val n = sbn.notification
        val pkg = sbn.packageName
        val owner = n.contentIntent?.creatorPackage
        if (ActivityPolicy.excludesNotification(pkg,sbn.opPkg,n.channelId,owner) || preferences().blocked(pkg)) {
            if (shelf.remove(sbn.key)) schedule()
            if (pendingBanner?.notice?.key==sbn.key) pendingBanner=null
            removeActivity(sbn.key)
            return
        }
        val system = pkg == ActivityPolicy.SYSTEM_UI
        val phone = n.category == Notification.CATEGORY_CALL || pkg in phones
        val clock = pkg in clocks || (system && !phone && (owner in clocks || sbn.opPkg in clocks ||
            (sbn.isOngoing && (
            n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) ||
            n.category == "stopwatch" || n.channelId.orEmpty().lowercase().let {
                "timer" in it || "stopwatch" in it
            } || n.extras.getCharSequence(Notification.EXTRA_TITLE)?.take(80)?.toString()?.lowercase()?.let {
                "타이머" in it || "스톱워치" in it || "timer" in it || "stopwatch" in it
            } == true))))
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            removed(sbn.key); return
        }
        val ordinary = !clock && !phone && !sbn.isOngoing && n.visibility != Notification.VISIBILITY_SECRET &&
            n.category !in setOf(Notification.CATEGORY_SERVICE,Notification.CATEGORY_TRANSPORT,Notification.CATEGORY_SYSTEM)
        val showBadge=ordinary && !n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) &&
            n.extras.getInt(Notification.EXTRA_PROGRESS_MAX,0)<=0
        val receipt = if (showBadge) {
            val eventTime=n.`when`.takeIf { it>0 } ?: sbn.postTime
            shelf.post(sbn.key,NoticeSource(pkg,n.channelId),eventTime,
                n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0,preferences())
        } else {
            if (pendingBanner?.notice?.key==sbn.key) pendingBanner=null
            NoticeChange(shelf.remove(sbn.key),false)
        }
        if (receipt.changed) schedule()
        val id = notificationKeys.getOrPut(sbn.key) { "n${++nextId}" }
        if (id in queue.hidden) return
        pending.remove(id)
        val item = runCatching { when {
            clock -> clockItem(sbn,id)
            phone -> callItem(sbn,id)
            else -> other(sbn,id,receipt.newArrival)
        } }.getOrNull()
        if (item == null || !ActivityPolicy.allows(pkg,item.face)) { removeActivity(sbn.key); return }
        val actions = pending[id].orEmpty().toMutableMap()
        if (clock) for (a in n.actions.orEmpty()) {
            val control = CallActions.clock(a.title?.toString().orEmpty()) ?: continue
            val intent = a.actionIntent ?: continue
            if (intent.creatorPackage == sbn.packageName) actions[control] = intent
        }
        // SystemUI sometimes publishes a clock's or dialer's activity on its behalf.
        val delegated = when {
            system && clock -> clocks
            (system || pkg in phones) && phone -> phones
            else -> emptySet()
        }
        val activity=n.contentIntent?.takeIf { it.isActivityIntent() && (it.creatorPackage==pkg || it.creatorPackage in delegated) }
        if (activity!=null) actions[Control.OPEN]=activity
        pending[id] = actions
        fun launchable(name: String) = runCatching { source.packageManager.getLaunchIntentForPackage(name)!=null }.getOrDefault(false)
        val destination = activity?.creatorPackage ?: if (delegated.isNotEmpty() && !launchable(pkg))
            delegated.firstOrNull(::launchable) ?: pkg else pkg
        packages[id] = destination
        val canOpen = activity!=null || (Build.VERSION.SDK_INT>=33 && destination!=ActivityPolicy.SYSTEM_UI) || launchable(destination)
        val old = queue.ordered.firstOrNull { it.key == id }
        if (old?.face == Face.INCOMING && item.face != Face.INCOMING && queue.expanded == id) queue=queue.expand(null)
        update(id,item.copy(controls = if (canOpen) actions.keys + Control.OPEN else actions.keys.toSet()))
        if (item.face == Face.INCOMING && old?.face != Face.INCOMING) queue = queue.expand(id)
    }

    private fun other(sbn: StatusBarNotification, id: String, newArrival: Boolean): LiveItem? {
        val n = sbn.notification
        val pkg = sbn.packageName
        val e = n.extras
        val now = SystemClock.elapsedRealtime()
        val options = preferences()
        val sensitive = Privacy.sensitive(pkg) || options.blocked(pkg)
        if (!sensitive && sbn.isOngoing && (pkg == "android" || pkg.startsWith("com.android.") ||
                pkg.startsWith("com.samsung.") || pkg.startsWith("com.sec.") || pkg == "com.google.android.apps.recorder")) {
            val hints = "${n.channelId} ${e.getCharSequence(Notification.EXTRA_TITLE)?.take(80)}".lowercase()
            val mode = when {
                "hotspot" in hints || "핫스팟" in hints || "tethering" in hints -> Mini.HOTSPOT
                "screen record" in hints || "screen_record" in hints || "screenrecord" in hints || "화면 녹화" in hints -> Mini.SCREEN
                "voicenote" in pkg || "voice recorder" in hints || "음성 녹음" in hints -> Mini.RECORD
                else -> null
            }
            if (mode != null) {
                if (!bootstrapping && id !in packages && mode == Mini.HOTSPOT) mini(Pulse(mode,""))
                val recording = mode == Mini.RECORD || mode == Mini.SCREEN
                val clock = if (recording) {
                    val wall = System.currentTimeMillis()
                    val text = e.getCharSequence(Notification.EXTRA_TEXT)?.take(80)?.toString().orEmpty()
                    val seconds = if (mode == Mini.SCREEN) LiveClock.recordingCountdown("$hints $text") else null
                    val down = seconds != null || e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
                    val previous = queue.ordered.firstOrNull { it.key == id }?.clock
                    val paused = n.actions.orEmpty().any { CallActions.clock(it.title.toString()) == Control.RESUME }
                    val value = seconds ?: LiveClock.parseSeconds(text)
                    LiveClock.reading(down,paused,wall,now,n.`when`.takeIf { e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) },
                        value ?: if (paused) previous?.seconds(now)?.toInt() else null,sbn.postTime)
                        ?: previous?.takeIf { !it.countdown && !it.paused }
                        ?: LiveClock.reading(false,false,wall,now,null,previous?.takeIf { it.paused }?.seconds(now)?.toInt() ?: 0,sbn.postTime)
                } else null
                if (recording) {
                    val stop = n.actions.orEmpty().firstOrNull { a ->
                        a.title?.toString()?.trim()?.lowercase() in setOf("중지","정지","녹화 중지","녹음 중지","stop","stop recording") &&
                            a.actionIntent?.creatorPackage == pkg
                    }?.actionIntent
                    if (stop != null) pending[id] = mapOf(Control.CANCEL to stop)
                }
                return LiveItem(id,Kind.PROGRESS,now,face = Face.valueOf(mode.name),clock=clock)
            }
        }
        if (!sensitive && !sbn.isOngoing && (pkg == ActivityPolicy.SYSTEM_UI || pkg.startsWith("com.samsung.") ||
                pkg.startsWith("com.sec."))) {
            val hint = e.getCharSequence(Notification.EXTRA_TITLE)?.take(90)?.toString()?.lowercase().orEmpty()
            if ("screen recording saved" in hint || "화면 녹화 저장" in hint || "화면 녹화가 저장" in hint) {
                if (!bootstrapping) {
                    val seconds = LiveClock.parseSeconds(e.getCharSequence(Notification.EXTRA_TEXT)?.take(80)?.toString().orEmpty())?.toLong()
                        ?: queue.ordered.firstOrNull { it.face==Face.SCREEN }?.clock?.takeUnless { it.countdown }?.seconds(now)
                    mini(Pulse(Mini.SAVED,"화면 녹화 저장됨",elapsedSec=seconds))
                }
                return null
            }
        }
        if (sensitive || pkg == ActivityPolicy.SYSTEM_UI) return null
        var value = e.getInt(Notification.EXTRA_PROGRESS,-1)
        var max = e.getInt(Notification.EXTRA_PROGRESS_MAX)
        var indefinite = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        var rich = false
        if (Build.VERSION.SDK_INT >= 36 && e.getString(Notification.EXTRA_TEMPLATE) == Notification.ProgressStyle::class.java.name) {
            runCatching {
                val style = Notification.Builder.recoverBuilder(source,n).style as? Notification.ProgressStyle
                if (style != null) {
                    rich = true; value = style.progress; max = style.progressMax; indefinite = style.isProgressIndeterminate
                }
            }
        }
        val transport = n.category == Notification.CATEGORY_TRANSPORT || e.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (transport) return null
        if (!indefinite && max > 0 && value >= max) {
            if (!bootstrapping && queue.ordered.any { it.key == id && it.face == Face.PROGRESS })
                mini(Pulse(Mini.COMPLETE,""))
            return null
        }
        if (ActivityPolicy.progressCandidate(pkg,sbn.isOngoing,n.category==Notification.CATEGORY_NAVIGATION,
                rich,indefinite,value,max,transport)) {
            val navigation = n.category == Notification.CATEGORY_NAVIGATION || pkg == "net.daum.android.map" || pkg == "com.nhn.android.nmap"
            val distance = if (!navigation) null else listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
                .firstNotNullOfOrNull { field -> ActivityPolicy.distance(e.getCharSequence(field)?.take(96)?.toString().orEmpty()) }
            return LiveItem(id,Kind.PROGRESS,now,face = Face.PROGRESS,distance = distance,navigation = navigation,
                percent = if (indefinite) null else Privacy.progress(value,max),richProgress = rich)
        }
        if (!bootstrapping && options.banners && newArrival && id !in packages &&
            System.currentTimeMillis() - sbn.postTime in 0L..4999L) {
            val (title,body) = Privacy.publicNotice(options.hideText,n.visibility == Notification.VISIBILITY_PUBLIC) {
                fun text(field: String) = e.getCharSequence(field)?.take(512)?.toString().orEmpty()
                text(Notification.EXTRA_TITLE) to text(Notification.EXTRA_BIG_TEXT).ifBlank { text(Notification.EXTRA_TEXT) }
            }
            val app = runCatching { source.packageManager.run {
                getApplicationLabel(getApplicationInfo(pkg,0)).toString().take(32)
            } }.getOrDefault("새 알림")
            pendingBanner=Pulse(Mini.NOTICE,"",notice=Notice(sbn.key,pkg,app,title,body))
            schedule()
        }
        return null
    }

    private fun callItem(sbn: StatusBarNotification, id: String): LiveItem? {
        val n = sbn.notification
        val actions = n.actions.orEmpty().mapNotNull { a ->
            val intent = a.actionIntent ?: return@mapNotNull null
            if (intent.creatorPackage != sbn.packageName) return@mapNotNull null
            val control = CallActions.identify(a.title?.toString().orEmpty()) ?: return@mapNotNull null
            control to intent
        }.toMap()
        // CallStyle constants are compile-time values. Older dialers expose category/actions instead.
        val type = n.extras.getInt(Notification.EXTRA_CALL_TYPE)
        val incoming = type == Notification.CallStyle.CALL_TYPE_INCOMING ||
            (type == 0 && (Control.ANSWER in actions || Control.DECLINE in actions ||
                (n.category == Notification.CATEGORY_CALL && n.fullScreenIntent != null && Control.END !in actions)))
        val chrono = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        if (!incoming && type != Notification.CallStyle.CALL_TYPE_ONGOING && Control.END !in actions &&
            !(sbn.isOngoing && n.category == Notification.CATEGORY_CALL && chrono)) return null
        val valid = actions.filterKeys { CallActions.allowed(incoming,it) }
        pending[id] = valid
        val now = SystemClock.elapsedRealtime()
        val time = if (incoming) null else {
            val previous = queue.ordered.firstOrNull { it.key == id && it.face == Face.CALL }?.clock
            val wall = System.currentTimeMillis()
            val actual = if (chrono) LiveClock.reading(false,false,wall,now,n.`when`,null,sbn.postTime) else null
            actual ?: previous ?: LiveClock.reading(false,false,wall,now,null,0,sbn.postTime)
        }
        return LiveItem(id,Kind.CALL,now,face = if (incoming) Face.INCOMING else Face.CALL,
            clock = time,controls = valid.keys.toSet())
    }

    private fun clockItem(sbn: StatusBarNotification, id: String): LiveItem? {
        val n = sbn.notification
        val e = n.extras
        val chrono = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val down = e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        fun field(name: String) = e.getCharSequence(name)?.take(100)?.toString().orEmpty()
        val text = field(Notification.EXTRA_TEXT)
        val title = field(Notification.EXTRA_TITLE)
        val hints = "$title $text ${n.channelId}".lowercase()
        val commands = n.actions.orEmpty().map { it.title?.toString()?.trim()?.lowercase() }
        val controls = commands.mapNotNull { CallActions.clock(it.orEmpty()) }
        val pauseHint = Control.RESUME in controls ||
            "일시정지됨" in hints || "일시 중지됨" in hints || "일시 중지 중" in hints || "paused" in hints
        val now = SystemClock.elapsedRealtime()
        val previous = queue.ordered.firstOrNull { it.key == id }
        val ringing = n.category == Notification.CATEGORY_ALARM && (n.fullScreenIntent != null ||
            commands.any { it == "다시 울림" || it == "snooze" })
        val samsung = sbn.packageName in samsungClocks || sbn.packageName==ActivityPolicy.SYSTEM_UI &&
            (sbn.opPkg in samsungClocks || n.contentIntent?.creatorPackage in samsungClocks ||
                e.containsKey(ONE_UI_CHRONO) || e.containsKey(ONE_UI_DATA))
        val timerHint = down || n.category=="timer" || "타이머" in hints || "timer" in hints
        val ended = !sbn.isOngoing && controls.isEmpty() &&
            listOf("timer finished","timer ended","타이머 완료","타이머 종료").any { it in hints }
        if (ended && !ringing) return null
        val previousTimer = previous?.takeIf { it.face==Face.TIMER }
        val timer = timerHint || previousTimer!=null
        val customView by lazy(LazyThreadSafetyMode.NONE) {
            if (samsung) samsungClockView(source,n,now,timer,samsungClocks) else null
        }
        if (!(sbn.isOngoing || chrono || down || pauseHint || ringing || controls.isNotEmpty() ||
            (samsung && (customView?.clock?.countdown==true ||
                (timer && customView?.seconds!=null))) || (previousTimer!=null && timerHint))) return null
        val face = when {
            ringing -> Face.ALARM
            "스톱워치" in hints || "stopwatch" in hints || n.category == "stopwatch" -> Face.STOPWATCH
            timer || customView?.clock?.countdown == true -> Face.TIMER
            chrono && sbn.isOngoing -> Face.STOPWATCH
            customView?.clock?.countdown == false && sbn.isOngoing -> Face.STOPWATCH
            else -> return null
        }
        val prior = previous?.takeIf { it.face == face }
        val countdown = face == Face.TIMER
        val paused = pauseHint || (Control.PAUSE !in controls && !chrono && customView?.clock==null && prior?.clock?.paused==true)
        val time = if (face == Face.ALARM) null else {
            val wall = System.currentTimeMillis()
            val chip = if (samsung) sequenceOf("android.shortCriticalText", "chipExpandedText", "chipText",
                "nowbarPrimaryInfo", "secondaryInfo").map { key ->
                field(if (key.startsWith("android.")) key else ONE_UI + key)
            } else emptySequence()
            val textFields = chip + sequenceOf(text, field(Notification.EXTRA_BIG_TEXT)) +
                e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().asSequence()
                    .map { it.take(100).toString() } +
                if (countdown) emptySequence() else sequenceOf(title, field(Notification.EXTRA_SUB_TEXT), field(Notification.EXTRA_SUMMARY_TEXT))
            val liveCustom = customView?.clock?.takeIf { it.countdown == countdown }
            val seconds = customView?.seconds ?: textFields.firstNotNullOfOrNull(LiveClock::parseSeconds)
            val explicit = chrono && (!countdown || down || n.`when` > sbn.postTime)
            if (countdown) LiveClock.nativeTimer(paused,wall,now,sbn.postTime,n.`when`,explicit,seconds,prior?.clock,liveCustom)
            else liveCustom?.takeUnless { paused } ?: LiveClock.fromNotification(false,paused,wall,now,sbn.postTime,n.`when`,
                explicit,seconds,prior?.clock) {
                LiveClock.reading(countdown,paused,wall,now,null,customView?.seconds,sbn.postTime)
                    ?: LiveClock.preserve(liveCustom,countdown,paused,now)
            }
        }
        val duration = if (face == Face.TIMER && time != null) {
            maxOf(prior?.durationSec ?: 0L,time.seconds(now),1L)
        } else null
        return LiveItem(id,Kind.TIMER,now,face = face,clock = time,durationSec = duration)
    }

    internal data class ClockView(val clock: ClockReading?, val seconds: Int?)

    internal companion object {
        private const val ONE_UI = "android.ongoingActivityNoti."
        private const val ONE_UI_CHRONO = ONE_UI + "chronometerRemoteView"
        private const val ONE_UI_DATA = "android.ongoingActivityData"

        /** Some Samsung Clock versions publish the time only through the Now Bar chip. */
        @Suppress("DEPRECATION")
        fun samsungClockView(source: Context, n: Notification, now: Long, timer: Boolean,
                             samsungClocks: Set<String>): ClockView {
            var textSeconds: Int? = null
            var clock: ClockReading? = null
            val wall = System.currentTimeMillis()
            val sources = sequenceOf(n,n.publicVersion).filterNotNull().flatMap { notice ->
                val extras = notice.extras
                val chip = runCatching { BundleCompat.getParcelable(extras,ONE_UI_CHRONO,RemoteViews::class.java) }.getOrNull()
                val nested = runCatching { extras.getBundle(ONE_UI_DATA)?.let {
                    BundleCompat.getParcelable(it,ONE_UI_CHRONO,RemoteViews::class.java)
                } }.getOrNull()
                sequenceOf(chip,nested,notice.contentView,notice.bigContentView,notice.headsUpContentView).filterNotNull()
            }.distinct()
            for (remote in sources) {
                val remotePkg = remote.`package`
                if (remotePkg !in samsungClocks && remotePkg != ActivityPolicy.SYSTEM_UI && remotePkg != "android") continue
                val view = runCatching { remote.apply(source, FrameLayout(source)) }.getOrNull() ?: continue
                val children = ArrayDeque<View>().apply { add(view) }
                for (index in 0 until 64) {
                    val child = children.removeFirstOrNull() ?: break
                    if (child is Chronometer) {
                        val reading=LiveClock.fromView(child.base,now,wall,child.isCountDown,timer)
                        if (reading!=null && (clock==null || reading.countdown==timer)) clock=reading
                    } else if (textSeconds == null && child is TextView && child.visibility==View.VISIBLE) {
                        textSeconds = LiveClock.parseSeconds(child.text?.take(80)?.toString().orEmpty())
                    }
                    if (textSeconds==null && child.visibility==View.VISIBLE)
                        textSeconds=LiveClock.parseSeconds(child.contentDescription?.take(80)?.toString().orEmpty())
                    if (child is ViewGroup) {
                        for (childIndex in 0 until child.childCount.coerceAtMost(64 - children.size)) {
                            children.add(child.getChildAt(childIndex))
                        }
                    }
                }
                if (clock?.countdown==timer) break
            }
            return ClockView(clock,textSeconds)
        }
    }

    // API 30 cannot verify the pending intent type. Use the package launch route there.
    private fun PendingIntent.isActivityIntent() = Build.VERSION.SDK_INT>=31 && isActivity

    // Resolve only on a user tap. Do not keep intents or extras beyond the original notification.
    fun openNotice(notice: Notice): Boolean = runCatching {
        if (life.closed || preferences().blocked(notice.pkg)) return false
        val n = source.getActiveNotifications(arrayOf(notice.key))?.singleOrNull()
            ?.takeIf { it.packageName == notice.pkg }?.notification ?: return false
        if (n.visibility == Notification.VISIBILITY_SECRET) return false
        launch(notice.pkg,n.contentIntent)
    }.getOrDefault(false)

    fun foregroundKeys(pkg: String): Set<String> {
        if (pkg.isEmpty()) return emptySet()
        return queue.ordered.filter { item ->
            item.face!=Face.INCOMING && (if (item.key=="music") music.packageName else packages[item.key])==pkg
        }.mapTo(mutableSetOf()) { it.key }
    }

    private fun open(id: String): Boolean {
        if (id!="music") return launch(packages[id] ?: return false,pending[id]?.get(Control.OPEN))
        val pkg=music.packageName ?: return false
        val target=music.sessionActivity?.takeIf { it.isActivityIntent() && it.creatorPackage==pkg } ?: runCatching {
            source.activeNotifications?.firstNotNullOfOrNull { entry ->
                val n=entry.notification
                if (entry.packageName==pkg && (n.category==Notification.CATEGORY_TRANSPORT ||
                    n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION))) n.contentIntent?.takeIf { it.isActivityIntent() } else null
            }
        }.getOrNull()
        return launch(pkg,target)
    }

    fun hide(key: String) {
        if (life.closed) return
        queue = queue.hide(key)
        pending.remove(key)
        packages.remove(key)
        publish(queue)
    }
    fun expand(key: String?) {
        if (!life.closed) { queue = queue.expand(key); publish(queue) }
    }
    fun perform(id: String, control: Control, value: Long = 0): Boolean {
        if (life.closed || queue.ordered.none { it.key == id && control in it.controls }) return false
        val now = SystemClock.elapsedRealtime()
        if (control != Control.SEEK && lastAction == (id to control) && now-lastActionTime < 240) return control==Control.OPEN
        lastAction = id to control
        lastActionTime = now
        if (control == Control.OPEN) return open(id)
        if (id == "music") return music.perform(control,value)
        val action = pending[id]?.get(control) ?: return false
        return runCatching {
            action.send()
            true
        }.getOrDefault(false)
    }
}
