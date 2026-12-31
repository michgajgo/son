package com.sisland.app.activity

/** Applies before reading extras, creating a banner or accepting a media session. */
object ActivityPolicy {
    const val SYSTEM_UI = "com.android.systemui"
    const val NOW_BRIEF = "com.samsung.android.smartsuggestions"
    private val blocked = setOf(
        NOW_BRIEF, "com.samsung.android.app.cocktailbarservice",
        "com.samsung.android.app.routines", "com.samsung.android.bixby.agent",
        "com.samsung.android.smartmirroring", "com.samsung.android.mcfds", "com.samsung.android.oneconnect"
    )
    private val systemFaces = setOf(Face.TIMER,Face.STOPWATCH,Face.CALL,Face.INCOMING,Face.SCREEN,Face.RECORD,Face.HOTSPOT)
    fun excluded(pkg: String) = pkg in blocked
    private val briefChannels = setOf("nowbrief","nowbriefnotification","nowbriefnotifications","nowbriefchannel")
    fun excludesNotification(publisher: String, operator: String?, channel: String?, contentOwner: String?): Boolean {
        if (excluded(publisher)) return true
        if (publisher != SYSTEM_UI && publisher != "android") return false
        return operator == NOW_BRIEF || contentOwner == NOW_BRIEF ||
            channel?.lowercase()?.filter { it.isLetterOrDigit() } in briefChannels
    }
    fun allows(pkg: String, face: Face?) = !excluded(pkg) && (pkg != SYSTEM_UI || face in systemFaces)
    // Indeterminate background work and media transport notifications are not delivery trips.
    fun progressCandidate(pkg: String, ongoing: Boolean, navigation: Boolean, rich: Boolean,
                          indefinite: Boolean, value: Int, max: Int, transport: Boolean): Boolean {
        if (transport || !allows(pkg, Face.PROGRESS)) return false
        if (pkg == "android" || pkg.startsWith("com.samsung.android.") || pkg.startsWith("com.sec.android.")) return false
        val trip = ongoing && (navigation || pkg in trips)
        val knownDownload = pkg == "com.android.providers.downloads"
        return trip || (rich && ongoing) || (indefinite && knownDownload) ||
            (!indefinite && max > 0 && value in 0 until max && (value > 0 || knownDownload))
    }
    private val trips = setOf("com.sampleapp","com.coupang.mobile.eats","net.daum.android.map","com.nhn.android.nmap")
    private val distance = Regex("""(?<![\d.,])([0-9]{1,4}(?:[.,][0-9]{1,2})?)\s*(km|m)(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
    fun distance(hint: String): String? {
        val match = distance.find(hint) ?: return null
        return match.groupValues[1] + match.groupValues[2].lowercase()
    }
}

/** The only strings permitted on a compact activity, including detached bubbles. */
fun LiveItem.compactValue(now: Long): String? = when (face) {
    Face.TIMER, Face.STOPWATCH -> clock?.seconds(now)?.let(LiveClock::format)
    Face.CALL, Face.RECORD, Face.SCREEN -> clock?.seconds(now)?.let {
        if (face == Face.SCREEN && clock.countdown) it.takeIf { n -> n > 0 }?.toString()
        else (it/60).toString().padStart(2,'0') + ":" + (it%60).toString().padStart(2,'0')
    }
    Face.PROGRESS -> distance?.let(ActivityPolicy::distance) ?: percent?.coerceIn(0,100)?.let { "$it%" }
    else -> null
}
