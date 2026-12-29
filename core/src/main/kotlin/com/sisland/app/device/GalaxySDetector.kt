package com.sisland.app.device

import java.util.Locale

enum class Verdict { SUPPORTED, NOT_SAMSUNG, INVALID_MODEL, UNLISTED }

object GalaxySDetector {
    private val families = setOf("921","926","928","721", "931","936","937","938","731", "942","947","948","741")
    private val future = Regex("[79][5-9][0-9]")
    private val regional = Regex("SM-S([0-9]{3})(?:[A-Z][0-9]?|[0-9])?(?:/DS)?")
    // Exact carrier identifiers only; similar SC numbers may belong to other product lines.
    private val carriers = setOf("SC-51E","SCG25","SC-52E","SCG26","SCG30",
        "SC-51F","SCG31","SC-52F","SCG32", "SC-51G","SCG36","SC-52G","SCG38","SC-53G","SCG37")
    fun check(manufacturer: String, model: String): Verdict {
        if (!manufacturer.trim().equals("samsung", ignoreCase = true)) return Verdict.NOT_SAMSUNG
        val name = model.trim().uppercase(Locale.ROOT)
        if (name in carriers) return Verdict.SUPPORTED
        val family = regional.matchEntire(name)?.groupValues?.get(1) ?: return Verdict.INVALID_MODEL
        return if (family in families || future.matches(family)) Verdict.SUPPORTED else Verdict.UNLISTED
    }
}
