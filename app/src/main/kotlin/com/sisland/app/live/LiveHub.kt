package com.sisland.app.live

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.os.SystemClock
import android.os.Build
import android.service.notification.StatusBarNotification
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
    private val disconnected: () -> Unit
) {
    private val clocks = setOf("com.sec.android.app.clockpackage", "com.samsung.android.app.clockpackage",
        "com.google.android.deskclock", "com.android.deskclock")
    private val phones = setOf("com.samsung.android.incallui", "com.samsung.android.dialer",
        "com.android.incallui", "com.android.phone", "com.google.android.dialer", "com.android.server.telecom")
    private val notificationKeys = mutableMapOf<String,String>()
    private val pending = mutableMapOf<String,Map<Control,PendingIntent>>()
    private val packages = mutableMapOf<String,String>()
    private var bootstrapping = true
    private var lastBanner = 0L
    private var nextId = 0L
    private var queue = ActivityQueue()
    private val music = MusicSessions(source, ComponentName(source, IslandNotificationListener::class.java),
        life, disconnected) { update("music", it) }

    fun start() {
        life.onClose {
            pending.clear(); packages.clear(); notificationKeys.clear(); queue = ActivityQueue()
        }
        try {
            source.activeNotifications?.forEach(::posted)
            bootstrapping = false
            if (!life.closed) music.start()
        } catch (_: SecurityException) { disconnected() }
    }
    private fun update(id: String, item: LiveItem?) {
        if (life.closed) return
        val next = if (item != null) queue.put(item) else queue.remove(id)
        if (next != queue) { queue = next; publish(next) }
    }
    fun removed(key: String) {
        val id = notificationKeys.remove(key) ?: return
        pending.remove(id)
        packages.remove(id)
        update(id,null)
    }
    fun posted(sbn: StatusBarNotification) {
        if (life.closed) return
        val n = sbn.notification
        val clock = sbn.packageName in clocks
        val phone = n.category == Notification.CATEGORY_CALL || sbn.packageName in phones
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            removed(sbn.key); return
        }
        val id = notificationKeys.getOrPut(sbn.key) { "n${++nextId}" }
        pending.remove(id)
        val item = runCatching { when {
            clock -> clockItem(sbn,id)
            phone -> callItem(sbn,id)
            else -> other(sbn,id)
        } }.getOrNull()
        if (item == null) { removed(sbn.key); return }
        val actions = pending[id].orEmpty().toMutableMap()
        if (clock) for (a in n.actions.orEmpty()) {
            val control = CallActions.clock(a.title?.toString().orEmpty()) ?: continue
            val intent = a.actionIntent ?: continue
            if (intent.creatorPackage == sbn.packageName) actions[control] = intent
        }
        n.contentIntent?.takeIf { it.creatorPackage == sbn.packageName }?.let { actions[Control.OPEN] = it }
        pending[id] = actions
        packages[id] = sbn.packageName
        val canOpen = Control.OPEN in actions || source.packageManager.getLaunchIntentForPackage(sbn.packageName) != null
        update(id,item.copy(controls = if (canOpen) actions.keys + Control.OPEN else actions.keys.toSet()))
    }

    private fun other(sbn: StatusBarNotification, id: String): LiveItem? {
        val n = sbn.notification
        val pkg = sbn.packageName
        val e = n.extras
        val now = SystemClock.elapsedRealtime()
        val options = preferences()
        val sensitive = Privacy.sensitive(pkg) || options.blocked(pkg)
        fun appLabel() = runCatching {
            val pm = source.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).take(22).toString()
        }.getOrDefault("앱")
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
                val label = when(mode) { Mini.SCREEN -> "화면 녹화 중"; Mini.HOTSPOT -> "핫스팟 켜짐"; else -> "음성 녹음 중" }
                if (!bootstrapping && id !in packages) mini(Pulse(mode,label))
                return LiveItem(id,Kind.PROGRESS,now,face = Face.valueOf(mode.name),label = label)
            }
        }
        if (sensitive) return null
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
        val ongoing = sbn.isOngoing && (n.category == Notification.CATEGORY_NAVIGATION || pkg in setOf(
            "com.sampleapp", "com.coupang.mobile.eats", "net.daum.android.map", "com.nhn.android.nmap", "com.android.providers.downloads"))
        if (rich || indefinite || (max > 0 && value in 0 until max) || ongoing) {
            return LiveItem(id,Kind.PROGRESS,now,face = Face.PROGRESS,label = appLabel(),
                percent = if (indefinite) null else Privacy.progress(value,max),richProgress = rich)
        }
        if (!bootstrapping && options.banners && id !in packages && !sbn.isOngoing &&
            n.category !in setOf(Notification.CATEGORY_SERVICE,Notification.CATEGORY_TRANSPORT,Notification.CATEGORY_SYSTEM) &&
            now - lastBanner > 1800 && System.currentTimeMillis() - sbn.postTime < 5000 &&
            n.visibility != Notification.VISIBILITY_SECRET) {
            lastBanner = now
            val description = Privacy.banner(pkg,options.hideText,n.visibility == Notification.VISIBILITY_PUBLIC,appLabel()) {
                e.getCharSequence(Notification.EXTRA_TITLE)?.take(48)?.toString().orEmpty()
            }
            mini(Pulse(Mini.NOTICE,description))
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
        val time = if (!incoming && chrono) LiveClock.reading(false, false, System.currentTimeMillis(),
            now, n.`when`, null, sbn.postTime) else null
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
        val paused = commands.any { it in setOf("재개","계속","다시 시작","resume","continue") } ||
            "일시정지됨" in hints || "일시 중지됨" in hints || "paused" in hints
        val ringing = n.category == Notification.CATEGORY_ALARM && (n.fullScreenIntent != null ||
            commands.any { it == "다시 울림" || it == "snooze" })
        val face = when {
            "스톱워치" in hints || "stopwatch" in hints || n.category == "stopwatch" -> Face.STOPWATCH
            down || "타이머" in hints || "timer" in hints -> Face.TIMER
            ringing -> Face.ALARM
            chrono && sbn.isOngoing -> Face.STOPWATCH
            else -> return null
        }
        if (!(sbn.isOngoing || chrono || paused || ringing || commands.isNotEmpty())) return null
        val now = SystemClock.elapsedRealtime()
        val seconds = if (face == Face.ALARM) null else LiveClock.parseSeconds(text) ?: LiveClock.parseSeconds(title)
        val time = if (face == Face.ALARM) null else LiveClock.reading(face == Face.TIMER, paused,
            System.currentTimeMillis(),now, n.`when`.takeIf { chrono },seconds,sbn.postTime)
        return LiveItem(id,Kind.TIMER,now,face = face,clock = time)
    }

    fun swipe(step: Int) {
        if (!life.closed) { queue = queue.swipe(step); publish(queue) }
    }
    fun expand(key: String?) {
        if (!life.closed) { queue = queue.expand(key); publish(queue) }
    }
    fun perform(id: String, control: Control, value: Long = 0): Boolean {
        if (life.closed || queue.ordered.none { it.key == id && control in it.controls }) return false
        if (id == "music") return music.perform(control,value)
        val action = pending[id]?.get(control)
        return runCatching {
            if (action != null) action.send()
            else if (control == Control.OPEN) {
                val pkg = packages[id] ?: return false
                source.startActivity(source.packageManager.getLaunchIntentForPackage(pkg) ?: return false)
            } else return false
            true
        }.getOrDefault(false)
    }
}
