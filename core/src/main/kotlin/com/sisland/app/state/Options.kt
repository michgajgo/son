package com.sisland.app.state

enum class Preset(val title: String, val scale: Float) { SLIM("작게",.84f), NORMAL("추천 비율",1f), LARGE("크게",1.12f) }
enum class Side { LEFT, RIGHT, NONE }
enum class Mini { CHARGE, LOW, HEADSET, SILENT, VIBRATE, SOUND, RECORD, SCREEN, HOTSPOT, COMPLETE, NOTICE, UNLOCK, TORCH_ON, TORCH_OFF, FOCUS_ON, FOCUS_OFF, SAVED, UNLOCK_CHECK }
// No generated toString(): transient text must never enter a diagnostic dump.
class Pulse(val type: Mini, val caption: String, val level: Int? = null, val elapsedSec: Long? = null)
data class Options(val preset: Preset = Preset.NORMAL, val side: Side = Side.RIGHT,
    val sensitivity: Int = 100, val hideText: Boolean = true, val banners: Boolean = true,
    val transparent: Boolean = false, val drift: Boolean = true, val fullscreen: Boolean = true,
    val blocked: Set<String> = emptySet(), val allowed: Set<String> = emptySet(),
    val hideKeyboard: Boolean = false, val secureCapture: Boolean = false,
    val spectrum: Boolean = false, val cleanStatus: Boolean = false, val showLocked: Boolean = true,
    val unlockCheck: Boolean = false, val cleanLockStatus: Boolean = false) {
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
    private val markers = listOf("bank","kakaopay","samsungpay","samsungwallet","toss","viva.republica","payco","wooribank","shinhan","kbstar","kftc","nhsmart","finance","authenticator","password","bitwarden","keepass","onepassword","lastpass","dashlane","samsungpass","securefolder","com.android.settings","permissioncontroller","wallet","com.ahnlab","otp","security")
    fun sensitive(pkg: String): Boolean = markers.any { pkg.contains(it,true) }
    private val secret = Regex("[0-9]|인증|암호|비밀번호|otp|code|password",RegexOption.IGNORE_CASE)
    fun banner(pkg: String, hidden: Boolean, public: Boolean, title: () -> String): String {
        if (sensitive(pkg)) return ""
        if (hidden || !public) return ""
        val t = title().trim().take(48)
        return if (t.isBlank() || secret.containsMatchIn(t)) "" else t
    }
    fun progress(value: Int, maximum: Int): Int? = if (maximum <= 0 || value < 0) null
        else (value.toLong() * 100 / maximum).coerceIn(0,100).toInt()
}
