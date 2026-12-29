package com.sisland.app.state

enum class Preset(val title: String, val scale: Float) { SLIM("초슬림 18 Pro",.84f), NORMAL("기본",1f), LARGE("크게",1.12f) }
enum class Side { LEFT, RIGHT, NONE }
enum class Mini { CHARGE, LOW, HEADSET, SILENT, VIBRATE, SOUND, RECORD, SCREEN, HOTSPOT, NOTICE }
// No generated toString(): transient text must never enter a diagnostic dump.
class Pulse(val type: Mini, val caption: String, val level: Int? = null)
data class Options(val preset: Preset = Preset.NORMAL, val side: Side = Side.RIGHT,
    val sensitivity: Int = 100, val hideText: Boolean = true, val banners: Boolean = true,
    val transparent: Boolean = false, val drift: Boolean = true, val fullscreen: Boolean = true,
    val blocked: Set<String> = emptySet(), val allowed: Set<String> = emptySet()) {
    fun blocked(pkg: String) = pkg in blocked || (pkg !in allowed && Privacy.sensitive(pkg))
}
object Privacy {
    private val markers = listOf("bank","kakaopay","samsungpay","samsungwallet","toss","viva.republica","payco","wooribank","shinhan","kbstar","kftc","nhsmart","finance","authenticator","password","bitwarden","keepass","onepassword","lastpass","dashlane","samsungpass","securefolder","com.android.settings","permissioncontroller","wallet","com.ahnlab","otp","security")
    fun sensitive(pkg: String): Boolean = markers.any { pkg.contains(it,true) }
    private val secret = Regex("[0-9]|인증|암호|비밀번호|otp|code|password",RegexOption.IGNORE_CASE)
    fun banner(pkg: String, hidden: Boolean, public: Boolean, app: String, title: () -> String): String {
        if (sensitive(pkg)) return "새 알림"
        if (hidden || !public) return "$app · 새 알림"
        val t = title().trim().take(48)
        return if (t.isBlank() || secret.containsMatchIn(t)) "$app · 새 알림" else "$app · $t"
    }
    fun progress(value: Int, maximum: Int): Int? = if (maximum <= 0 || value < 0) null
        else (value.toLong() * 100 / maximum).coerceIn(0,100).toInt()
}
