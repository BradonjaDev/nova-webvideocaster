package dev.bradonja.novacast.core

object TimeFormat {
    /** `1:02:03` or `2:03`. Negative and unknown values render as `–:––`. */
    fun clock(ms: Long?): String {
        if (ms == null || ms < 0) return "–:––"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Remaining time in words, e.g. `noch 12 Min.`; null when it cannot be known. */
    fun remaining(positionMs: Long?, durationMs: Long?): String? {
        if (positionMs == null || durationMs == null || durationMs <= 0) return null
        val left = ((durationMs - positionMs).coerceAtLeast(0) + 59_999) / 60_000
        return if (left >= 60) "noch ${left / 60} Std. ${left % 60} Min." else "noch $left Min."
    }

    fun relative(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diff = (nowMs - timestampMs).coerceAtLeast(0)
        val minutes = diff / 60_000
        val hours = minutes / 60
        val days = hours / 24
        return when {
            minutes < 1 -> "gerade eben"
            minutes < 60 -> "vor $minutes Min."
            hours < 24 -> "vor $hours Std."
            days == 1L -> "gestern"
            days < 7 -> "vor $days Tagen"
            days < 35 -> "vor ${days / 7} Wo."
            else -> "vor ${days / 30} Mon."
        }
    }

    /** Fraction 0..1, or null when the duration is unknown. Never invented. */
    fun progress(positionMs: Long?, durationMs: Long?): Float? {
        if (positionMs == null || durationMs == null || durationMs <= 0) return null
        return (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    }
}
