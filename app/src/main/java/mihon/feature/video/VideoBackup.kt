package mihon.feature.video

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
data class VideoBackupEntry(
    val title: VideoTitle,
    val episodes: List<VideoEpisode> = emptyList(),
    val tracking: List<VideoTracking> = emptyList(),
)

@Serializable
data class VideoBackupData(
    val version: Int = 1,
    val entries: List<VideoBackupEntry> = emptyList(),
    val repositories: List<VideoRepository> = emptyList(),
    val categories: List<String> = emptyList(),
)

@Inject
class VideoBackup(private val store: VideoStore, private val manager: VideoExtensionManager, private val json: Json) {
    suspend fun create(options: BackupOptions): String? {
        val data = VideoBackupData(
            version = 2,
            entries = if (options.videos) store.backupEntries(options) else emptyList(),
            repositories = if (options.extensionStores) manager.repositories.value else emptyList(),
            categories = if (options.videos &&
                options.categories
            ) {
                store.categoryNames().filterNot { it == "Default" }
            } else {
                emptyList()
            },
        )
        return data.takeIf {
            it.entries.isNotEmpty() || it.repositories.isNotEmpty() || it.categories.isNotEmpty()
        }?.let { json.encodeToString(it) }
    }

    suspend fun restore(payload: String, options: RestoreOptions) {
        val parsed = json.decodeFromString<VideoBackupData>(payload)
        require(parsed.version in 1..2) { "Unsupported video backup version" }
        val data = if (parsed.version == 1) {
            parsed.copy(
                entries = parsed.entries.map {
                    it.copy(title = it.title.copy(categories = it.title.legacyLibraryCategories()))
                },
            )
        } else {
            parsed
        }
        if (options.videos) {
            if (options.categories) {
                data.categories.forEach { name ->
                    if (name !in store.categoryNames()) store.createCategory(name)
                }
            }
            store.restoreEntries(data.entries, options.categories)
        }
        if (options.extensionStores) {
            data.repositories.forEach { repo ->
                require(
                    repo.indexUrl.toHttpUrl().scheme == "https" && repo.signingKey.matches(Regex("[a-fA-F0-9]{64}")),
                ) {
                    "Invalid video repository in backup"
                }
                val existing = manager.repositories.value.firstOrNull { it.indexUrl == repo.indexUrl }
                require(existing == null || existing.signingKey.equals(repo.signingKey, true)) {
                    "Video repository signing key differs from the configured repository"
                }
                if (existing == null) manager.addRepository(repo)
            }
        }
    }
}

internal fun mergeVideoEpisode(existing: VideoEpisode?, restored: VideoEpisode): VideoEpisode {
    if (existing == null) return restored
    return restored.copy(
        id = existing.id,
        titleId = existing.titleId,
        position = if (restored.watchedMillis >= existing.watchedMillis) restored.position else existing.position,
        duration = maxOf(existing.duration, restored.duration),
        watched = existing.watched || restored.watched,
        bookmark = existing.bookmark || restored.bookmark,
        watchedMillis = maxOf(existing.watchedMillis, restored.watchedMillis),
        fetched = maxOf(existing.fetched, restored.fetched),
        lastWatched = maxOf(existing.lastWatched, restored.lastWatched),
    )
}
