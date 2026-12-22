package dev.bradonja.novacast.subtitles

/** Cast receivers want WebVTT. SubRip is close enough to convert losslessly for plain cues. */
object SubtitleConverter {
    private val TIMING = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})(.*)")

    fun isVtt(text: String): Boolean = text.removePrefix("\uFEFF").trimStart().startsWith("WEBVTT")

    fun looksLikeSrt(text: String): Boolean = TIMING.containsMatchIn(text) && !isVtt(text)

    /** Returns WebVTT, or null when [text] is neither SRT nor VTT. */
    fun toVtt(text: String): String? {
        val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (isVtt(clean)) return clean
        if (!TIMING.containsMatchIn(clean)) return null
        val out = StringBuilder("WEBVTT\n\n")
        for (block in clean.trim().split(Regex("\n{2,}"))) {
            val lines = block.lines().map { it.trimEnd() }.dropWhile { it.isBlank() }
            val timingIndex = lines.indexOfFirst { TIMING.matches(it.trim()) }
            if (timingIndex < 0) continue
            val m = TIMING.find(lines[timingIndex].trim())!!.groupValues
            out.append(stamp(m[1], m[2], m[3], m[4])).append(" --> ").append(stamp(m[5], m[6], m[7], m[8])).append('\n')
            val text = lines.drop(timingIndex + 1).filter { it.isNotBlank() }
            if (text.isEmpty()) { out.append('\n'); continue }
            // SRT font tags are not WebVTT; basic <i>/<b>/<u> are valid in both.
            text.forEach { out.append(it.replace(Regex("(?i)</?font[^>]*>"), "").replace(Regex("\\{\\\\an\\d}"), "")).append('\n') }
            out.append('\n')
        }
        return out.toString()
    }

    private fun stamp(h: String, m: String, s: String, ms: String) = "%02d:%s:%s.%s".format(h.toInt(), m, s, ms.padEnd(3, '0'))
}
