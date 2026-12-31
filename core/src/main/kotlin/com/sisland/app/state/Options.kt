package com.sisland.app.state

import com.sisland.app.geometry.MotionSettings

enum class Preset(val title: String, val scale: Float, val widthScale: Float=1f) {
    SLIM("작게",.84f), NORMAL("추천 비율",1f), LARGE("크게",1.12f),
    PRO17("17 프로",1f,1.08f), PRO18("18 프로",1f,.81f)
}
enum class Side { LEFT, RIGHT, NONE }
enum class Mini { CHARGE, LOW, HEADSET, SILENT, VIBRATE, SOUND, RECORD, SCREEN, HOTSPOT, COMPLETE, NOTICE, UNLOCK, TORCH_ON, TORCH_OFF, FOCUS_ON, FOCUS_OFF, SAVED, UNLOCK_CHECK }
// No generated toString(): transient text must never enter a diagnostic dump.
class Notice(val key: String, val pkg: String, val app: String, val title: String, val body: String)
class Pulse(val type: Mini, val caption: String, val level: Int? = null, val elapsedSec: Long? = null,
            val notice: Notice? = null, val previous: Mini? = null)
enum class StatusInk { AUTO, WHITE, BLACK }
const val DEFAULT_DOCK_TRANSPARENCY = 55
fun Int.dockTransparencyRange() = coerceIn(0,100)

data class Options(val preset: Preset = Preset.NORMAL, val side: Side = Side.RIGHT,
    val sensitivity: Int = 100, val hideText: Boolean = true, val banners: Boolean = true,
    val transparent: Boolean = true, val drift: Boolean = true, val fullscreen: Boolean = true,
    val blocked: Set<String> = emptySet(), val allowed: Set<String> = emptySet(),
    val hideKeyboard: Boolean = false, val secureCapture: Boolean = false,
    val spectrum: Boolean = false, val cleanStatus: Boolean = false, val showLocked: Boolean = true,
    val unlockCheck: Boolean = true, val cleanLockStatus: Boolean = false,
    val noticeMs: Int = 4500, val eventMs: Int = 3000, val clock24: Boolean = false,
    val carrier: Boolean = false, val networkLabel: Boolean = true, val ink: StatusInk = StatusInk.AUTO,
    val torchShortcut: Boolean = false, val referenceEvents: Boolean = true,
    val dockTransparency: Int = DEFAULT_DOCK_TRANSPARENCY,
    val nativeIconsHidden: Boolean = false, val motion: MotionSettings = MotionSettings()) {
    fun useStatusStrip(locked: Boolean) = if (locked) showLocked && cleanLockStatus else cleanStatus

    fun visibility(foreground: String, game: Boolean, barsHidden: Boolean, keyboard: Boolean): Reason? = when {
        blocked(foreground) -> Reason.PROTECTED
        hideKeyboard && keyboard -> Reason.KEYBOARD
        fullscreen && foreground !in allowed && (game || barsHidden) -> Reason.FULLSCREEN
        else -> null
    }
    fun blocked(pkg: String) = pkg in blocked || (pkg !in allowed && Privacy.sensitive(pkg))
}
object Privacy {
    private val markers = listOf("bank","kakaopay","samsungpay","samsungwallet","toss","viva.republica","payco","wooribank","shinhan","kbstar","kftc","nhsmart","finance","authenticator","password","bitwarden","keepass","onepassword","lastpass","dashlane","samsungpass","securefolder","permissioncontroller","wallet","com.ahnlab","otp","security")
    fun sensitive(pkg: String): Boolean = markers.any { pkg.contains(it,true) }
    private val secret = Regex("\\p{N}|인증|암호|비밀번호|일회용|보안문자|otp|code|password|verification|passkey",RegexOption.IGNORE_CASE)
    fun publicNotice(hidden: Boolean, public: Boolean, text: () -> Pair<String,String>): Pair<String,String> {
        val empty = "" to ""
        if (hidden || !public) return empty
        val (title,body) = text()
        if (secret.containsMatchIn(title) || secret.containsMatchIn(body)) return empty
        return title.trim().take(48) to body.trim().take(160)
    }
    fun banner(pkg: String, hidden: Boolean, public: Boolean, title: () -> String): String {
        if (sensitive(pkg)) return ""
        if (hidden || !public) return ""
        val t = title().trim().take(48)
        return if (t.isBlank() || secret.containsMatchIn(t)) "" else t
    }
    fun progress(value: Int, maximum: Int): Int? = if (maximum <= 0 || value < 0) null
        else (value.toLong() * 100 / maximum).coerceIn(0,100).toInt()
}
