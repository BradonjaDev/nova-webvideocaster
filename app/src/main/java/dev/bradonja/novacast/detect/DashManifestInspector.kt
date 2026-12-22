package dev.bradonja.novacast.detect

/** What a DASH MPD says about itself. A light scan, not a full parser: enough to label and to refuse DRM. */
data class DashInfo(val drm: String?, val maxHeight: Int?, val isLive: Boolean, val durationSec: Double?, val allHevc: Boolean)

object DashManifestInspector {
    private val HEIGHT = Regex("\\bheight=\"(\\d{2,5})\"")
    private val CODECS = Regex("\\bcodecs=\"([^\"]+)\"")
    private val DURATION = Regex("mediaPresentationDuration=\"([^\"]+)\"")
    private val ISO = Regex("^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?)?$")

    fun inspect(xml: String): DashInfo? {
        if (!xml.contains("<MPD", ignoreCase = true)) return null
        val lower = xml.lowercase()
        val drm = when {
            "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" in lower -> "Widevine"
            "9a04f079-9840-4286-ab92-e65be0885f95" in lower -> "PlayReady"
            "94ce86fb-07ff-4f43-adb8-93d2fa968ca2" in lower -> "FairPlay"
            // Clear Key (e2719d58…) is an open scheme the receiver handles; anything else protected is DRM.
            "<contentprotection" in lower && "e2719d58-a985-b3c9-781a-b030af78d30e" !in lower -> "DRM"
            else -> null
        }
        val videoCodecs = CODECS.findAll(xml).map { it.groupValues[1].lowercase() }
            .filter { c -> listOf("avc", "hvc", "hev", "vp0", "vp9", "av01", "dvh").any(c::startsWith) }.toList()
        return DashInfo(
            drm = drm,
            maxHeight = HEIGHT.findAll(xml).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull(),
            isLive = Regex("type=\"dynamic\"").containsMatchIn(xml),
            durationSec = DURATION.find(xml)?.groupValues?.get(1)?.let(::isoDuration),
            allHevc = videoCodecs.isNotEmpty() && videoCodecs.all { it.startsWith("hvc") || it.startsWith("hev") || it.startsWith("dvh") },
        )
    }

    internal fun isoDuration(value: String): Double? {
        val m = ISO.find(value.trim()) ?: return null
        val (d, h, min, s) = m.destructured
        if (d.isEmpty() && h.isEmpty() && min.isEmpty() && s.isEmpty()) return null
        return (d.toDoubleOrNull() ?: 0.0) * 86400 + (h.toDoubleOrNull() ?: 0.0) * 3600 +
            (min.toDoubleOrNull() ?: 0.0) * 60 + (s.toDoubleOrNull() ?: 0.0)
    }
}
