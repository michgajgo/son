package com.sisland.app.live

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.sisland.app.activity.*
import com.sisland.app.state.OverlaySession
import kotlinx.coroutines.*
import kotlin.math.roundToInt

class Cover(val image: Bitmap) : Artwork

class MusicSessions(private val context: Context, private val component: ComponentName,
    private val life: OverlaySession, private val denied: () -> Unit,
    private val publish: (LiveItem?) -> Unit) {
    private val manager = requireNotNull(context.getSystemService(MediaSessionManager::class.java))
    private val main = Handler(Looper.getMainLooper())
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessions = linkedMapOf<MediaSession.Token,Player>()
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        guarded { sync(list.orEmpty()) }
    }
    private var selected: Player? = null
    private var artJob: Job? = null
    private var cover: Cover? = null
    private var last: LiveItem? = null
    private fun guarded(block: () -> Unit) {
        if (life.closed) return
        try { block() } catch (_: SecurityException) { denied() }
        catch (_: RuntimeException) { select(null) }
    }
    fun start() {
        life.onClose {
            jobs.cancel()
            runCatching { manager.removeOnActiveSessionsChangedListener(changed) }
            sessions.values.forEach { it.stop() }
            sessions.clear(); selected = null; cover = null; last = null
        }
        guarded {
            manager.addOnActiveSessionsChangedListener(changed, component, main)
            sync(manager.getActiveSessions(component))
        }
    }
    private inner class Player(val controller: MediaController) : MediaController.Callback() {
        var state = PlaybackState.STATE_NONE
        var actions = 0L
        var position = 0L
        var updated = 0L
        var speed = 1f
        var duration = 0L
        private fun rememberState(s: PlaybackState?) {
            position = s?.position?.coerceAtLeast(0) ?: 0L
            updated = s?.lastPositionUpdateTime ?: 0L
            speed = s?.playbackSpeed ?: 1f
        }
        init { controller.playbackState?.let { state = it.state; actions = it.actions; rememberState(it) } }
        var title = "음악"
        val playing get() = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        val available get() = playing || state == PlaybackState.STATE_PAUSED
        override fun onPlaybackStateChanged(state: PlaybackState?) = guarded {
            if (sessions[controller.sessionToken] !== this) return@guarded
            val code = state?.state ?: PlaybackState.STATE_NONE
            val flags = state?.actions ?: 0L
            val expected = position + if (playing && updated > 0) (((state?.lastPositionUpdateTime ?: 0L)-updated)*speed).toLong() else 0L
            val seek = state != null && kotlin.math.abs(expected-state.position)>900
            if (this.state == code && actions == flags && !seek && state?.playbackSpeed == speed) return@guarded
            rememberState(state)
            if (this === selected) last = null
            val wasPlaying = playing
            this.state = code
            actions = flags
            choose(if (playing && !wasPlaying) this else null)
        }
        override fun onMetadataChanged(metadata: MediaMetadata?) = guarded {
            if (this === selected) metadataChanged(metadata)
        }
        override fun onSessionDestroyed() = guarded {
            if (sessions[controller.sessionToken] === this) {
                sessions.remove(controller.sessionToken); stop(); choose()
            }
        }
        fun stop() { runCatching { controller.unregisterCallback(this) } }
    }
    private fun sync(controllers: List<MediaController>) {
        val list = controllers.filter { ActivityPolicy.allows(it.packageName, Face.MUSIC) }
        val tokens = list.map { it.sessionToken }.toSet()
        (sessions.keys - tokens).forEach { sessions.remove(it)?.stop() }
        for (controller in list) {
            if (controller.sessionToken in sessions) continue
            val p = Player(controller)
            sessions[controller.sessionToken] = p
            controller.registerCallback(p,main)
        }
        choose(list.firstNotNullOfOrNull { sessions[it.sessionToken]?.takeIf { p -> p.playing } })
    }
    private fun choose(preferred: Player? = null) {
        select(preferred ?: selected?.takeIf { it.playing && it in sessions.values }
            ?: sessions.values.firstOrNull { it.playing } ?: sessions.values.firstOrNull { it.available })
    }
    private fun select(p: Player?) {
        if (p === selected) { if (p != null) emit(p); return }
        if (selected != null && p != null) publish(null)
        selected?.title = "음악"
        selected = p; artJob?.cancel(); cover = null; last = null
        if (p == null) publish(null) else metadataChanged(p.controller.metadata)
    }
    private fun metadataChanged(data: MediaMetadata?) {
        val p = selected ?: return
        artJob?.cancel(); cover = null
        p.duration = data?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        last = null
        p.title = (data?.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: data?.getText(MediaMetadata.METADATA_KEY_TITLE))?.take(96)?.toString()?.ifBlank { "음악" } ?: "음악"
        emit(p)
        val bitmap = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: data?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) ?: return
        artJob = jobs.launch {
            val small = withContext(Dispatchers.Default) {
                runCatching {
                    val scale = minOf(1f, 128f / maxOf(bitmap.width, bitmap.height))
                    Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                        (bitmap.height * scale).roundToInt().coerceAtLeast(1),true)
                }.getOrNull()
            }
            if (!life.closed && selected === p && small != null && !small.isRecycled) {
                cover = Cover(small); emit(p)
            }
        }
    }
    private fun emit(p: Player) {
        val control = if (p.playing) Control.PAUSE else Control.PLAY
        val flag = if (p.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        val allowed = p.actions and (PlaybackState.ACTION_PLAY_PAUSE or flag) != 0L
        val old = last?.track
        if (old != null && old.playing == p.playing && old.title == p.title && old.art === cover) return
        val controls = buildSet {
            if (allowed) add(control)
            if (p.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) add(Control.PREVIOUS)
            if (p.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) add(Control.NEXT)
            if (p.duration > 0 && p.actions and PlaybackState.ACTION_SEEK_TO != 0L) add(Control.SEEK)
            if (p.controller.sessionActivity != null || context.packageManager.getLaunchIntentForPackage(p.controller.packageName) != null) add(Control.OPEN)
        }
        val item = LiveItem("music",Kind.MEDIA,SystemClock.elapsedRealtime(), face = Face.MUSIC,
            controls = controls, track = Track(p.title,p.playing,cover,p.duration,p.position,p.updated,p.speed))
        last = item; publish(item)
    }
    fun perform(control: Control, value: Long): Boolean {
        val player = selected ?: return false
        if (life.closed || last?.controls?.contains(control) != true) return false
        return runCatching {
            val actions = player.controller.transportControls
            when(control) {
                Control.PLAY -> actions.play()
                Control.PAUSE -> actions.pause()
                Control.PREVIOUS -> actions.skipToPrevious()
                Control.NEXT -> actions.skipToNext()
                Control.SEEK -> actions.seekTo(value.coerceIn(0L,player.duration))
                Control.OPEN -> {
                    val intent = player.controller.sessionActivity
                    if (intent != null) intent.send() else context.startActivity(
                        context.packageManager.getLaunchIntentForPackage(player.controller.packageName) ?: return false)
                }
                else -> return false
            }
            true
        }.getOrDefault(false)
    }
}
