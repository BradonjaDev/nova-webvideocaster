package dev.bradonja.novacast.playback

import dev.bradonja.novacast.core.Routing
import dev.bradonja.novacast.detect.CompatIssue
import dev.bradonja.novacast.detect.CompatVerdict
import dev.bradonja.novacast.detect.StreamAnalysis

enum class DiagnosisAction { RETRY_VIA_PHONE, REOPEN_PAGE, TRY_OTHER_STREAM, CHECK_NETWORK, RETRY }

/** Why a cast failed (or will not be attempted), in words, with what to do next. */
data class CastDiagnosis(
    val title: String,
    val explanation: String,
    val actions: List<DiagnosisAction>,
    /** Raw facts for the "Details" section. Never contains cookies or full query strings. */
    val technical: List<String> = emptyList(),
    /** True when casting is refused outright rather than having failed. */
    val blocking: Boolean = false,
)

object CastDiagnostics {
    /** Verdict before anything is sent to the TV. Null means: go ahead. */
    fun beforeCast(analysis: StreamAnalysis): CastDiagnosis? = when (analysis.verdict) {
        CompatVerdict.BLOCKED_DRM -> CastDiagnosis(
            "Kopiergeschützter Stream",
            "Dieser Stream ist mit ${analysis.drmSystem ?: "DRM"} geschützt. NovaCast umgeht keinen Kopierschutz – nutze dafür die App des Anbieters.",
            listOf(DiagnosisAction.TRY_OTHER_STREAM), technical(analysis), blocking = true,
        )
        CompatVerdict.UNREACHABLE -> when {
            CompatIssue.EXPIRED_OR_FORBIDDEN in analysis.issues -> CastDiagnosis(
                "Link abgelaufen oder gesperrt",
                "Der Server verweigert den Zugriff (HTTP ${analysis.httpStatus}). Stream-Links gelten oft nur kurz. Öffne die Seite erneut, damit ein frischer Link erkannt wird.",
                listOf(DiagnosisAction.REOPEN_PAGE, DiagnosisAction.TRY_OTHER_STREAM), technical(analysis),
            )
            CompatIssue.NETWORK in analysis.issues -> CastDiagnosis(
                "Stream nicht erreichbar",
                "Der Medienserver antwortet nicht. Das liegt meist am Anbieter oder an der Internetverbindung.",
                listOf(DiagnosisAction.RETRY, DiagnosisAction.CHECK_NETWORK), technical(analysis),
            )
            else -> CastDiagnosis(
                "Stream nicht abrufbar",
                "Der Server meldet einen Fehler (HTTP ${analysis.httpStatus ?: "?"}).",
                listOf(DiagnosisAction.REOPEN_PAGE, DiagnosisAction.TRY_OTHER_STREAM), technical(analysis),
            )
        }
        CompatVerdict.NOT_MEDIA -> CastDiagnosis(
            "Kein abspielbares Video",
            "Unter dieser Adresse liegt keine Mediendatei, sondern z. B. eine Webseite oder Fehlermeldung.",
            listOf(DiagnosisAction.TRY_OTHER_STREAM), technical(analysis),
        )
        CompatVerdict.DIRECT, CompatVerdict.NEEDS_PROXY -> null
    }

    /** Explanation after the TV rejected or lost a stream. [detailedErrorCode] comes from the receiver. */
    fun afterFailure(analysis: StreamAnalysis?, routing: Routing, detailedErrorCode: Int?, statusCode: Int?): CastDiagnosis {
        val tech = technical(analysis) + listOfNotNull(
            detailedErrorCode?.let { "Receiver-Fehler: $it" }, statusCode?.let { "Cast-Status: $it" }, "Weg: ${routingLabel(routing)}",
        )
        val canProxy = routing == Routing.DIRECT
        val code = detailedErrorCode ?: 0
        return when {
            analysis?.issues?.contains(CompatIssue.HEVC_ONLY) == true || code == 103 || code == 104 || code == 110 -> CastDiagnosis(
                "Format wird nicht unterstützt",
                "Der Fernseher kann dieses Videoformat nicht dekodieren" +
                    (if (analysis?.issues?.contains(CompatIssue.HEVC_ONLY) == true) " (nur HEVC/H.265 verfügbar)" else "") +
                    ". NovaCast wandelt Videos nicht um. Wähle, falls vorhanden, eine andere Quelle.",
                listOf(DiagnosisAction.TRY_OTHER_STREAM), tech,
            )
            code in 200..299 -> CastDiagnosis(
                "Verschlüsselter Stream", "Der Stream verlangt eine Lizenz, die der Empfänger nicht erhält.",
                listOf(DiagnosisAction.TRY_OTHER_STREAM), tech,
            )
            code in 300..399 || code == 102 || code in 500..599 -> CastDiagnosis(
                "Der Fernseher erreicht den Stream nicht",
                if (canProxy) "Der Medienserver lehnt Anfragen des Fernsehers ab – häufig, weil er die Herkunftsseite prüft. Über das Handy weitergeleitet klappt es meist."
                else "Auch über das Handy kam kein Stream an. Der Link ist vermutlich abgelaufen.",
                if (canProxy) listOf(DiagnosisAction.RETRY_VIA_PHONE, DiagnosisAction.REOPEN_PAGE) else listOf(DiagnosisAction.REOPEN_PAGE, DiagnosisAction.CHECK_NETWORK), tech,
            )
            code in 400..499 -> CastDiagnosis(
                "Stream-Beschreibung fehlerhaft", "Der Empfänger konnte das Manifest dieses Streams nicht lesen.",
                if (canProxy) listOf(DiagnosisAction.RETRY_VIA_PHONE, DiagnosisAction.TRY_OTHER_STREAM) else listOf(DiagnosisAction.TRY_OTHER_STREAM), tech,
            )
            else -> CastDiagnosis(
                "Wiedergabe fehlgeschlagen",
                if (canProxy) "Der Fernseher konnte den Stream nicht starten. Ein zweiter Versuch über das Handy hilft oft."
                else "Der Fernseher konnte den Stream nicht starten.",
                if (canProxy) listOf(DiagnosisAction.RETRY_VIA_PHONE, DiagnosisAction.REOPEN_PAGE) else listOf(DiagnosisAction.REOPEN_PAGE, DiagnosisAction.RETRY), tech,
            )
        }
    }

    fun routingLabel(routing: Routing): String = when (routing) {
        Routing.DIRECT -> "direkt vom Server"
        Routing.PHONE_PROXY -> "über das Handy weitergeleitet"
        Routing.LOCAL_FILE -> "Datei vom Handy"
    }

    private fun technical(a: StreamAnalysis?): List<String> = a?.let {
        listOfNotNull(
            "Typ: ${it.type.label}" + (it.mimeType?.let { m -> " ($m)" } ?: ""),
            it.httpStatus?.let { s -> "HTTP: $s" },
            it.issues.takeIf(Set<CompatIssue>::isNotEmpty)?.joinToString(prefix = "Befunde: ") { issue -> issue.name },
        )
    }.orEmpty()
}
