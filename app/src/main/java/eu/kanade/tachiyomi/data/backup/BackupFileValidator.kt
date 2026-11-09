package eu.kanade.tachiyomi.data.backup

import android.net.Uri
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.source.service.SourceManager

@Inject
class BackupFileValidator(
    private val videoExtensions: mihon.feature.video.VideoExtensionManager,
    private val json: kotlinx.serialization.json.Json,
    private val sourceManager: SourceManager,
    private val trackerManager: TrackerManager,
    private val backupDecoder: BackupDecoder,
) {

    /**
     * Checks for critical backup file data.
     *
     * @return List of missing sources or missing trackers.
     */
    suspend fun validate(uri: Uri): Results {
        val trackerIds = mutableSetOf<Int>()
        val metadata = try {
            backupDecoder.decodeMetadata(uri, TrackedManga.serializer()) { manga ->
                manga.tracking.mapTo(trackerIds) { it.syncId }
            }
        } catch (e: Exception) {
            throw IllegalStateException(e)
        }
        val backup = metadata.backup
        validateExtensionManifest(backup.backupInstalledExtensions)
        require(metadata.extensionCount == backup.backupInstalledExtensions.size) { "Missing extension APKs in backup" }
        val bundledComicSources = backup.backupInstalledExtensions
            .filter { it.kind == eu.kanade.tachiyomi.data.backup.models.BackupExtensionKind.COMIC }
            .flatMap { it.sourceIds }.toSet()
        val bundledVideoSources = backup.backupInstalledExtensions
            .filter { it.kind == eu.kanade.tachiyomi.data.backup.models.BackupExtensionKind.VIDEO }
            .flatMap { it.sourceIds }.toSet()

        val videos = backup.backupVideos?.let { json.decodeFromString<mihon.feature.video.VideoBackupData>(it) }
        require(videos == null || videos.version in 1..2) { "Unsupported video backup version" }
        videos?.entries?.flatMap { it.tracking }?.forEach { trackerIds += it.trackerId.toInt() }
        val missingVideoSources = if (videos?.entries.isNullOrEmpty()) {
            emptyList()
        } else {
            videoExtensions.loadInstalled()
            val installed = videoExtensions.installed.value.flatMap { it.sources }.map { it.id }.toSet()
            videos!!.entries.map { it.title.sourceId }.distinct()
                .filter { it != -1L && it !in installed && it !in bundledVideoSources }.map { "Video source $it" }
        }

        val sources = backup.backupSources.associate { it.sourceId to it.name }
        val missingSources = sources
            .filterKeys { sourceManager.get(it) == null && it !in bundledComicSources }
            .map { (id, name) ->
                // Some backups store the id as the name, and sources without a stub were backed up with no name
                if (name.isBlank() || name.toLongOrNull() != null) {
                    sourceManager.getOrStub(id).toString()
                } else {
                    name
                }
            }
            .distinct()
            .sorted()

        val missingTrackers = trackerIds
            .mapNotNull { trackerManager.get(it.toLong()) }
            .filter { !it.isLoggedIn }
            .map { it.name }
            .sorted()

        return Results((missingSources + missingVideoSources).sorted(), missingTrackers)
    }

    data class Results(
        val missingSources: List<String>,
        val missingTrackers: List<String>,
    )

    // Only the field validation reads, so decoding skips the rest of each entry
    @Serializable
    private class TrackedManga(
        @ProtoNumber(18) val tracking: List<BackupTracking> = emptyList(),
    )
}
