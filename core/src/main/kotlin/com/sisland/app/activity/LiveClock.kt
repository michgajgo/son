package com.sisland.app.activity

/** Monotonic anchor: wall-clock changes never make a live interval jump. */
data class ClockReading(val anchorMs: Long, val countdown: Boolean, val paused: Boolean = false,
                        val androidCountdown: Boolean = false) {
    fun seconds(elapsed: Long): Long = when {
        paused -> anchorMs
        countdown -> anchorMs - elapsed
        else -> elapsed - anchorMs
    }.coerceAtLeast(0).let { (it + if (countdown) { if (androidCountdown) 1 else 999 } else 0) / 1000 }

    fun nextDelay(elapsed: Long): Long {
        val diff = if (countdown) anchorMs - elapsed else elapsed - anchorMs
        if (paused || (countdown && diff <= 0)) return 0
        return when {
            countdown && androidCountdown -> if (seconds(elapsed)==0L) 0 else (diff+1)%1000+1
            countdown -> (diff-1)%1000+1
            else -> 1000-Math.floorMod(diff,1000L)
        }
    }
}

object LiveClock {
    // One UI can send an elapsedRealtime deadline in a standalone Chronometer
    // without setting either of the framework Notification countdown flags.
    fun fromView(base: Long, elapsed: Long, wall: Long, countsDown: Boolean, timer: Boolean): ClockReading? {
        if (base <= 0L) return null
        val delta = if (base > 1_000_000_000_000L) base - wall else base - elapsed
        val down = countsDown || (timer && delta > 0L)
        if (down && delta !in -3000L..604800000L || !down && delta !in -604800000L..0L) return null
        return ClockReading(elapsed + delta, down)
    }

    private val duration = Regex("""(?<![\d:])(?:(\d{1,3}):)?(\d{1,2}):([0-5]\d)(?:[.,]\d{1,3})?(?![\d:])""")
    private val colon = Regex("""\s*:\s*""")
    private val korean = Regex("""(?<!\d)(?=\d+\s*(?:시간|분|초))(?:(\d{1,3})\s*시간\s*)?(?:(\d{1,2})\s*분\s*)?(?:(\d{1,2})\s*초)?""")
    private val english = Regex("""(?<![\p{L}\d])(?=\d+\s*(?:h(?:ours?|rs?)?|m(?:in(?:utes?|s)?)?|s(?:ec(?:onds?|s)?)?)\b)(?:(\d{1,3})\s*(?:h(?:ours?|rs?)?)\b\s*)?(?:(\d{1,2})\s*(?:m(?:in(?:utes?|s)?)?)\b\s*)?(?:(\d{1,2})\s*(?:s(?:ec(?:onds?|s)?)?)\b)?""", RegexOption.IGNORE_CASE)
    // Accept only an explicit recorder start countdown. Elapsed "00:03" is not a countdown.
    private val startsIn = Regex("""(?:starts? in|starting in)\s*([1-3])\s*(?:s\b|seconds?\b)|(?<![\d:])([1-3])\s*초\s*(?:후|뒤).*?시작""", RegexOption.IGNORE_CASE)
    fun recordingCountdown(text: String): Int? {
        val match = startsIn.find(text) ?: return null
        return (match.groups[1] ?: match.groups[2])?.value?.toIntOrNull()
    }
    fun parseSeconds(text: String): Int? {
        val normalized = buildString(text.length) {
            for (ch in text) {
                if (Character.getType(ch) == Character.FORMAT.toInt()) continue
                val digit=ch.digitToIntOrNull()
                append(when {
                    digit!=null -> '0'+digit
                    ch=='：' -> ':'
                    ch.isWhitespace() -> ' '
                    else -> ch
                })
            }
        }.replace(colon, ":")
        val m = duration.find(normalized) ?: korean.find(normalized) ?: english.find(normalized) ?: return null
        val (h, min, sec) = m.destructured
        val minutes = min.toIntOrNull() ?: 0
        val seconds = sec.toIntOrNull() ?: 0
        if (h.isEmpty() && min.isEmpty() && sec.isEmpty() || h.isNotEmpty() && minutes >= 60 || seconds >= 60) return null
        return (h.toIntOrNull() ?: 0) * 3600 + minutes * 60 + seconds
    }
    fun format(seconds: Long): String {
        fun two(n: Long) = n.toString().padStart(2,'0')
        val h = seconds / 3600
        return (if (h > 0) "$h:" else "") + two(seconds / 60 % 60) + ":" + two(seconds % 60)
    }
    fun reading(countdown: Boolean, paused: Boolean, wall: Long, elapsed: Long,
                chronoWall: Long?, textSec: Int?, posted: Long): ClockReading? {
        if (!paused && chronoWall != null) {
            val delta = chronoWall - wall
            if (delta in -604800000L..604800000L && (countdown || delta <= 0))
                return ClockReading(elapsed + delta, countdown)
        }
        if (textSec == null || textSec !in 0..3599999) return null
        val ms = textSec * 1000L
        if (paused) return ClockReading(ms, countdown, true)
        val base = elapsed - (wall - posted).coerceIn(0L,604800000L)
        return ClockReading(if (countdown) base + ms else base - ms, countdown)
    }

    /** Prefer an explicit chronometer; an unmarked `when` is only a last-resort timer deadline. */
    fun fromNotification(countdown: Boolean, paused: Boolean, wall: Long, elapsed: Long, posted: Long,
                         stamp: Long, explicitChronometer: Boolean, textSeconds: Int?, previous: ClockReading?,
                         custom: () -> ClockReading?): ClockReading? {
        val exact = stamp.takeIf { explicitChronometer && it > 0 && (!countdown || it >= posted-3000L) }
        return exact?.let { reading(countdown,paused,wall,elapsed,it,null,posted) }
            ?: reading(countdown,paused,wall,elapsed,null,textSeconds,posted)
            ?: custom()
            ?: stamp.takeIf { countdown && it > posted }?.let { reading(true,paused,wall,elapsed,it,null,posted) }
            ?: preserve(previous,countdown,paused,elapsed)
    }

    /** Timer titles and some paused chips keep the original duration instead of a fresh reading. */
    fun nativeTimer(paused: Boolean, wall: Long, now: Long, posted: Long, stamp: Long, explicit: Boolean,
                    seconds: Int?, previous: ClockReading?, chip: ClockReading?): ClockReading? {
        val old=previous?.takeIf { it.countdown }
        val age=(wall-posted).coerceIn(0L,1500L)
        if (paused) {
            return preserve(old,true,true,now-age)
                ?: reading(true,true,wall,now,null,seconds,posted)
        }
        val incoming=chip?.takeIf { it.countdown }?.copy(androidCountdown=true)
            ?: stamp.takeIf { explicit && it>posted }?.let {
                reading(true,false,wall,now,it,null,posted)?.copy(androidCountdown=true)
            }
            ?: reading(true,false,wall,now,null,seconds,posted)
            ?: stamp.takeIf { it>posted }?.let { reading(true,false,wall,now,it,null,posted) }
        val carried=preserve(old,true,false,if (old?.paused==true) now-age else now)
        // Never jump back to the duration in the paused (or newly resumed) notification.
        if (incoming==null || (carried!=null && carried.seconds(now)>0L &&
                (old?.paused==true || seconds!=null && chip==null && !explicit) &&
                incoming.seconds(now)>carried.seconds(now)+1)) return carried
        return incoming
    }

    /** A clock can update its controls without repeating its time in the next notification. */
    fun preserve(previous: ClockReading?, countdown: Boolean, paused: Boolean, now: Long): ClockReading? {
        if (previous == null || previous.countdown != countdown) return null
        if (previous.paused == paused) return previous
        val millis = if (previous.paused) previous.anchorMs
            else (if (countdown) previous.anchorMs - now else now - previous.anchorMs).coerceAtLeast(0)
        val anchor = when {
            paused -> millis
            countdown -> now + millis
            else -> now - millis
        }
        return previous.copy(anchorMs=anchor,paused=paused)
    }
}

object CallActions {
    fun identify(label: String): Control? = when (label.trim().lowercase()) {
        "받기", "응답", "전화 받기", "전화받기", "수락", "통화 수락", "answer", "accept" -> Control.ANSWER
        "거절", "수신 거절", "거부", "전화 거절", "decline", "reject" -> Control.DECLINE
        "종료", "통화 종료", "전화 끊기", "끊기", "hang up", "end call", "end" -> Control.END
        "스피커", "스피커폰", "스피커 켜기", "스피커 끄기", "스피커폰 켜기", "스피커폰 끄기", "speaker", "speaker on", "speaker off", "speakerphone" -> Control.SPEAKER
        "음소거", "음소거 해제", "마이크 끄기", "마이크 켜기", "mute", "unmute", "mute microphone", "unmute microphone" -> Control.MUTE
        else -> null
    }
    fun allowed(incoming: Boolean, control: Control): Boolean = if (incoming)
        control == Control.ANSWER || control == Control.DECLINE else control in setOf(Control.END,Control.MUTE,Control.SPEAKER)
    fun clock(label: String): Control? = when(label.trim().lowercase()) {
        "일시정지","일시 정지","일시 중지","pause" -> Control.PAUSE
        "재개","계속","계속하기","다시 시작","다시 시작하기","resume","continue" -> Control.RESUME
        "취소","종료","중지","정지","해제","알람 해제","알람 끄기","타이머 취소","cancel","stop","dismiss","dismiss alarm" -> Control.CANCEL
        else -> null
    }
}
