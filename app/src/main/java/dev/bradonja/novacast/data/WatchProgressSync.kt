package dev.bradonja.novacast.data

import dev.bradonja.novacast.core.EpisodeInfo

/** What a tracking service needs to know about one viewing. */
data class WatchProgress(
    val title: String,
    val episode: EpisodeInfo,
    val pageUrl: String?,
    val positionMs: Long?,
    val durationMs: Long?,
    val completed: Boolean,
)

/**
 * Extension point for optional list services (AniList, MyAnimeList via MAL-Sync, …).
 * Nothing is implemented against these services yet; the app runs with [None]. An implementation
 * must use the service's official API with the user's own login and may never block playback.
 */
interface WatchProgressSync {
    val displayName: String
    val isConnected: Boolean
    suspend fun onProgress(progress: WatchProgress)

    object None : WatchProgressSync {
        override val displayName = "Keine Synchronisierung"
        override val isConnected = false
        override suspend fun onProgress(progress: WatchProgress) = Unit
    }
}
