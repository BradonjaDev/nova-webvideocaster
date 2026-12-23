package dev.bradonja.novacast.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

enum class SearchEngine(val label: String, val template: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
}

enum class RoutingMode(val label: String, val description: String) {
    AUTO("Automatisch", "Direkt, wenn der Fernseher den Stream selbst abrufen kann – sonst über das Handy."),
    DIRECT("Immer direkt", "Der Fernseher lädt immer selbst. Manche Streams starten dann nicht."),
    PHONE("Immer über das Handy", "Jeder Webstream wird weitergeleitet. Das Handy muss an bleiben."),
}

enum class ThemeMode(val label: String) { SYSTEM("Wie System"), DARK("Dunkel"), LIGHT("Hell") }

@Serializable
data class Settings(
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val routingMode: RoutingMode = RoutingMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val blockPopups: Boolean = true,
    val blockRedirects: Boolean = true,
    val blockAdHosts: Boolean = true,
    val desktopSite: Boolean = false,
    val restoreTabs: Boolean = true,
    val autoResume: Boolean = true,
    val restrictServerToTv: Boolean = true,
    val skipSeconds: Int = 10,
    val keepBrowserHistory: Boolean = true,
    val quickConnect: Boolean = true,
    /** Name of the TV used last; empty until the first connection. */
    val lastDevice: String = "",
)

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsRepository(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsStore)

    val settings: Flow<Settings> = store.data.map(::read)

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs ->
            val next = transform(read(prefs))
            prefs[SEARCH] = next.searchEngine.name
            prefs[ROUTING] = next.routingMode.name
            prefs[THEME] = next.themeMode.name
            prefs[POPUPS] = next.blockPopups
            prefs[REDIRECTS] = next.blockRedirects
            prefs[AD_HOSTS] = next.blockAdHosts
            prefs[DESKTOP] = next.desktopSite
            prefs[RESTORE] = next.restoreTabs
            prefs[RESUME] = next.autoResume
            prefs[RESTRICT] = next.restrictServerToTv
            prefs[SKIP] = next.skipSeconds.coerceIn(5, 60)
            prefs[HISTORY] = next.keepBrowserHistory
            prefs[QUICK_CONNECT] = next.quickConnect
            prefs[LAST_DEVICE] = next.lastDevice
        }
    }

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            searchEngine = enumOr(p[SEARCH], d.searchEngine),
            routingMode = enumOr(p[ROUTING], d.routingMode),
            themeMode = enumOr(p[THEME], d.themeMode),
            blockPopups = p[POPUPS] ?: d.blockPopups,
            blockRedirects = p[REDIRECTS] ?: d.blockRedirects,
            blockAdHosts = p[AD_HOSTS] ?: d.blockAdHosts,
            desktopSite = p[DESKTOP] ?: d.desktopSite,
            restoreTabs = p[RESTORE] ?: d.restoreTabs,
            autoResume = p[RESUME] ?: d.autoResume,
            restrictServerToTv = p[RESTRICT] ?: d.restrictServerToTv,
            skipSeconds = p[SKIP] ?: d.skipSeconds,
            keepBrowserHistory = p[HISTORY] ?: d.keepBrowserHistory,
            quickConnect = p[QUICK_CONNECT] ?: d.quickConnect,
            lastDevice = p[LAST_DEVICE] ?: d.lastDevice,
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: fallback

    private companion object {
        val SEARCH = stringPreferencesKey("search_engine")
        val ROUTING = stringPreferencesKey("routing_mode")
        val THEME = stringPreferencesKey("theme_mode")
        val POPUPS = booleanPreferencesKey("block_popups")
        val REDIRECTS = booleanPreferencesKey("block_redirects")
        val AD_HOSTS = booleanPreferencesKey("block_ad_hosts")
        val DESKTOP = booleanPreferencesKey("desktop_site")
        val RESTORE = booleanPreferencesKey("restore_tabs")
        val RESUME = booleanPreferencesKey("auto_resume")
        val RESTRICT = booleanPreferencesKey("restrict_server_to_tv")
        val SKIP = intPreferencesKey("skip_seconds")
        val QUICK_CONNECT = booleanPreferencesKey("quick_connect")
        val LAST_DEVICE = stringPreferencesKey("last_device")
        val HISTORY = booleanPreferencesKey("keep_browser_history")
    }
}
