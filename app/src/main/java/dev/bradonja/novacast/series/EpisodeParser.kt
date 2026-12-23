package dev.bradonja.novacast.series

import dev.bradonja.novacast.core.EpisodeInfoParser
import dev.bradonja.novacast.core.UrlUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLDecoder

@Serializable
data class PageLink(val href: String = "", val text: String = "", val title: String = "")

@Serializable
data class LinkScan(val url: String = "", val title: String = "", val image: String = "", val links: List<PageLink> = emptyList())

data class EpisodeRef(val season: Int?, val number: Int, val url: String, val title: String?)

/** The episodes one page links to. [key] identifies the series across its pages. */
data class EpisodePage(
    val key: String,
    val title: String,
    val pageUrl: String,
    val imageUrl: String?,
    val episodes: List<EpisodeRef>,
    /** Pages of seasons, including ones whose episodes this page does not list. */
    val seasonUrls: Map<Int, String>,
)

/**
 * Finds a series' episodes in the ordinary links of a page. It knows no particular website: it
 * looks for season and episode numbers in addresses (`/staffel-1/folge-3`, `s01e03`, `1x03`,
 * `?episode=3`) and, where addresses say nothing, in link texts (`Folge 3: …`).
 */
object EpisodeParser {
    private data class Place(val key: String, val season: Int?, val episode: Int?)

    private val SEASON = Regex("(?:^|[/_-])(?:staffel|season|saison|s)[-_/]?(\\d{1,2})(?=$|[/_-]|e\\d)")
    private val EPISODE = Regex("(?:^|[/_-]|(?<=\\d))(?:folge|episode|ep|e)[-_/]?(\\d{1,4})(?=$|[/_.-])")
    private val CROSS = Regex("(?<=[/_-])(\\d{1,2})x(\\d{1,3})(?=$|[/_.-])")
    private val QUERY_EPISODE = Regex("(?:^|&)(?:episode|folge|ep)=(\\d{1,4})(?=&|$)")
    private val QUERY_SEASON = Regex("(?:^|&)(?:season|staffel)=(\\d{1,2})(?=&|$)")
    private val BARE_LABEL = Regex("(?i)^(?:s\\d+\\s*)?(?:staffel|season|folge|episode|ep\\.?|e)?\\s*\\d+$")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /** Read-only snapshot of a page's own links, evaluated by the app like the media scan. */
    const val SCRIPT = """(function(){try{
var m=function(p){var e=document.querySelector('meta[property="'+p+'"]');return e?(e.content||''):''};
var o={url:location.href,title:m('og:title')||document.title||'',image:m('og:image'),links:[]};
var a=document.querySelectorAll('a[href]');
for(var i=0;i<a.length&&o.links.length<1500;i++){if(a[i].host!==location.host)continue;
o.links.push({href:a[i].href,text:(a[i].textContent||'').replace(/\s+/g,' ').trim().slice(0,160),title:(a[i].title||'').slice(0,160)})}
return JSON.stringify(o)}catch(e){return '{}'}})()"""

    fun decode(raw: String?): LinkScan? = runCatching {
        if (raw.isNullOrBlank() || raw == "null") return null
        json.decodeFromString<LinkScan>(if (raw.startsWith("\"")) json.decodeFromString<String>(raw) else raw)
    }.getOrNull()

    /** Same address for comparison: without fragment and trailing slash. */
    fun normalize(url: String): String = UrlUtils.stripFragment(url.trim()).trimEnd('/')

    /** Null when the page does not list at least two episodes of one recognisable series. */
    fun parse(scan: LinkScan): EpisodePage? {
        val pageUrl = normalize(scan.url).takeIf(UrlUtils::isHttpUrl) ?: return null
        val host = UrlUtils.host(pageUrl) ?: return null
        val links = scan.links.filter { UrlUtils.isHttpUrl(it.href) && UrlUtils.host(it.href) == host }
        return byAddress(scan, pageUrl, links) ?: byText(scan, pageUrl, host, links)
    }

    private fun byAddress(scan: LinkScan, pageUrl: String, links: List<PageLink>): EpisodePage? {
        val placed = links.mapNotNull { link -> place(link.href)?.let { it to link } }
        val here = place(pageUrl)
        val pageKey = here?.key ?: pathKey(pageUrl)
        val groups = placed.filter { it.first.episode != null }.groupBy { it.first.key }
        val key = when {
            groups[pageKey].orEmpty().isNotEmpty() -> pageKey
            // An overview of many series has many small groups; only one clearly dominant group is a series page.
            else -> groups.maxByOrNull { it.value.size }?.takeIf { it.value.size >= 3 && it.value.size >= groups.values.sumOf(List<*>::size) * 0.6 }?.key
        } ?: return null

        val own = placed.filter { it.first.key == key }.toMutableList()
        if (here?.episode != null && here.key == key) own += here to PageLink(pageUrl)
        val episodes = own.filter { it.first.episode != null }
            .groupBy { it.first.season to it.first.episode!! }
            .map { (id, same) -> EpisodeRef(id.first, id.second, normalize(same.minBy { it.second.href.length }.second.href), bestTitle(same.map { it.second })) }
        val seasonUrls = own.filter { it.first.episode == null && it.first.season != null }
            .groupBy { it.first.season!! }.mapValues { (_, same) -> normalize(same.minBy { it.second.href.length }.second.href) }
        return page(scan, pageUrl, key, slugTitle(key), episodes, seasonUrls)
    }

    private fun byText(scan: LinkScan, pageUrl: String, host: String, links: List<PageLink>): EpisodePage? {
        val episodes = links.mapNotNull { link ->
            val text = link.text.ifBlank { link.title }
            val info = EpisodeInfoParser.parse(text)
            info.episode?.let { EpisodeRef(info.season, it, normalize(link.href), bestTitle(listOf(link))) }
        }.distinctBy { it.url }
        // Numbers in running text are weaker evidence, and repeated ones mean several series on one page.
        if (episodes.size < 3 || episodes.distinctBy { it.season to it.number }.size < episodes.size) return null
        val title = EpisodeInfoParser.parse(scan.title).seriesTitle ?: UrlUtils.displayHost(pageUrl)
        return page(scan, pageUrl, "$host#${title.lowercase()}", title, episodes, emptyMap())
    }

    private fun page(scan: LinkScan, pageUrl: String, key: String, title: String, episodes: List<EpisodeRef>, seasons: Map<Int, String>): EpisodePage? {
        if (episodes.size < 2 && seasons.size < 2) return null
        return EpisodePage(
            key, title, pageUrl, UrlUtils.resolve(pageUrl, scan.image),
            episodes.sortedWith(compareBy({ it.season ?: 0 }, { it.number })), seasons.toSortedMap(),
        )
    }

    private fun place(url: String): Place? {
        val uri = UrlUtils.parse(url) ?: return null
        val host = UrlUtils.host(url) ?: return null
        val path = uri.path.orEmpty().lowercase().trimEnd('/')
        CROSS.find(path)?.let { m -> return key(host, path, m.range.first)?.let { Place(it, m.groupValues[1].toInt(), m.groupValues[2].toInt()) } }
        val season = SEASON.find(path)
        val episode = EPISODE.find(path, season?.range?.last?.plus(1)?.coerceAtMost(path.length) ?: 0) ?: EPISODE.find(path)
        val query = uri.rawQuery.orEmpty().lowercase()
        val queryEpisode = QUERY_EPISODE.find(query)?.groupValues?.get(1)?.toInt()
        if (episode == null && queryEpisode != null) {
            val rest = query.split('&').filterNot { it.substringBefore('=') in setOf("episode", "folge", "ep", "season", "staffel") }.sorted().joinToString("&")
            return Place("$host$path" + if (rest.isEmpty()) "" else "?$rest", QUERY_SEASON.find(query)?.groupValues?.get(1)?.toInt() ?: season?.groupValues?.get(1)?.toInt(), queryEpisode)
        }
        if (season == null && episode == null) return null
        val start = listOfNotNull(season?.range?.first, episode?.range?.first).min()
        return key(host, path, start)?.let { Place(it, season?.groupValues?.get(1)?.toInt(), episode?.groupValues?.get(1)?.toInt()) }
    }

    /** Everything before the numbers names the series; without a name there is nothing to group by. */
    private fun key(host: String, path: String, end: Int): String? =
        path.substring(0, end).trimEnd('/', '-', '_').takeIf { it.trim('/').isNotEmpty() }?.let { host + it }

    private fun pathKey(url: String): String = UrlUtils.host(url) + UrlUtils.parse(url)?.path.orEmpty().lowercase().trimEnd('/')

    private fun slugTitle(key: String): String {
        val slug = key.substringBefore('?').substringAfterLast('/')
        val text = runCatching { URLDecoder.decode(slug, "UTF-8") }.getOrDefault(slug)
        return text.split('-', '_', ' ', '.').filter { it.isNotBlank() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }.ifBlank { slug }
    }

    private fun bestTitle(links: List<PageLink>): String? =
        links.flatMap { listOf(it.text, it.title) }.map { it.trim() }
            .filter { it.length in 3..120 && !BARE_LABEL.matches(it) && it.any(Char::isLetter) }
            .maxByOrNull { it.length }
}
