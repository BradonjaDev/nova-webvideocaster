package dev.bradonja.novacast.core

/** Season/episode hints pulled out of a page title or URL. Nothing here is guessed beyond the text. */
data class EpisodeInfo(val seriesTitle: String?, val season: Int?, val episode: Int?) {
    val label: String?
        get() = when {
            season != null && episode != null -> "S$season · F$episode"
            episode != null -> "Folge $episode"
            else -> null
        }
}

object EpisodeInfoParser {
    private val SXE = Regex("(?i)\\bS(\\d{1,2})\\s*[.\\-_/ ]?\\s*E(\\d{1,4})\\b")
    private val SEASON_EPISODE = Regex("(?i)\\b(?:season|staffel)\\s*(\\d{1,2})\\D{1,12}?(?:episode|folge|ep\\.?)\\s*(\\d{1,4})\\b")
    private val X_FORMAT = Regex("\\b(\\d{1,2})x(\\d{1,3})\\b")
    private val EPISODE = Regex("(?i)\\b(?:episode|folge|ep\\.?|e|#)\\s*[-_ ]?(\\d{1,4})\\b")
    private val SLUG_BREAK = Regex("[_+/]")
    private val LEADING_VERB = Regex("(?i)^(watch|schau|anschauen)\\s+")
    private val SITE_SUFFIX = Regex("\\s+[|–—-]\\s+[^|–—-]{2,40}$")
    private val TRAILING_NOISE = Regex("(?i)[\\s\\-–—|:,]*(watch online|online|stream|ger ?sub|ger ?dub|eng ?sub|sub|dub|hd|anime)?[\\s\\-–—|:,]*$")

    fun parse(title: String?, url: String? = null): EpisodeInfo {
        val text = title?.trim().orEmpty()
        match(text)?.let { (range, season, episode) ->
            return EpisodeInfo(cleanSeries(text.substring(0, range.first)) ?: cleanSeries(text.substring(range.last + 1)), season, episode)
        }
        val slug = url?.let { UrlUtils.parse(it)?.path }?.replace(SLUG_BREAK, "-").orEmpty()
        match(slug.replace('-', ' '))?.let { (_, season, episode) ->
            return EpisodeInfo(cleanSeries(text), season, episode)
        }
        return EpisodeInfo(cleanSeries(text), null, null)
    }

    private fun match(text: String): Triple<IntRange, Int?, Int>? {
        SXE.find(text)?.let { return Triple(it.range, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        SEASON_EPISODE.find(text)?.let { return Triple(it.range, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        X_FORMAT.find(text)?.let { return Triple(it.range, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        EPISODE.find(text)?.let { return Triple(it.range, null, it.groupValues[1].toInt()) }
        return null
    }

    private fun cleanSeries(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        s = SITE_SUFFIX.replace(s, "")
        s = TRAILING_NOISE.replace(s, "").trim(' ', '-', '–', '—', '|', ':', ',')
        s = s.replace(LEADING_VERB, "")
        return s.takeIf { it.length >= 2 }
    }
}
