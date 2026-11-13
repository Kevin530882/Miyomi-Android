package mihon.feature.video

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.FetchType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

@Inject
@SingleIn(AppScope::class)
class VideoLibrary(private val store: VideoStore, private val extensions: VideoExtensionManager) {
    private val sourceLocks = java.util.concurrent.ConcurrentHashMap<Long, Mutex>()
    private val updateLock = Mutex()
    private val _isUpdating = MutableStateFlow(false)
    val isUpdating = _isUpdating.asStateFlow()

    suspend fun refresh(title: VideoTitle): List<VideoTitle> = withContext(Dispatchers.IO) {
        if (title.sourceId == DIRECT_VIDEO_SOURCE) return@withContext emptyList()
        sourceLocks.getOrPut(title.sourceId) { Mutex() }.withLock {
            refreshInternal(store.title(title.id) ?: title)
        }
    }

    /** Resolve missing seasons before choosing "next"; a missing early season must not be skipped. */
    suspend fun ensureEpisodes(title: VideoTitle): List<VideoEpisode> {
        var current = store.title(title.id) ?: title
        if (!current.contentInitialized && current.sourceId != DIRECT_VIDEO_SOURCE) {
            refresh(current)
            current = store.title(title.id) ?: current
        }
        if (current.fetchType == FetchType.Seasons) {
            for (season in store.seasons(current.id).filterNot { it.contentInitialized }) refresh(season)
        }
        return store.episodes(current.id)
    }

    private suspend fun refreshInternal(title: VideoTitle, newSeason: Boolean = false): List<VideoTitle> {
        val source = extensions.source(title.sourceId)
        return if (title.parentId == null && title.fetchType == FetchType.Seasons) {
            val previous = store.seasons(title.id)
            val result = source.getAnimeSeasonUpdate(title.toSource(), previous.map { it.toSource() }, true, true)
            val parent = store.save(
                (store.title(title.id) ?: title).withDetails(result.anime).copy(
                    fetchType = FetchType.Seasons,
                ),
            )
            val seasons = result.seasons.distinctBy { it.url }.map { season ->
                val existing = store.find(title.sourceId, season.url)
                existing?.withDetails(season) ?: VideoTitle.from(title.sourceId, season).copy(
                    kind = title.kind,
                    categories = title.categories,
                )
            }
            val linked = store.syncSeasons(parent, seasons)
            // One request group at a time through the source's own client/rate limiter. Never fan out seasons.
            val failures = mutableMapOf<Long, String>()
            for (season in linked) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                try {
                    refreshInternal(
                        season,
                        newSeason = title.contentInitialized && previous.none {
                            it.id == season.id
                        },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures[season.id] = "${season.title}: ${e.message}"
                }
            }
            if (failures.isNotEmpty()) throw VideoSeasonRefreshException(failures)
            linked
        } else {
            val result = source.getAnimeEpisodeUpdate(
                (if (title.parentId != null) title.copy(fetchType = FetchType.Episodes) else title).toSource(),
                store.episodes(title.id).map {
                    it.toSource()
                },
                true,
                true,
            )
            val details = (store.title(title.id) ?: title).withDetails(result.anime)
            // Legacy sources return series metadata for a season URL. A linked season remains a leaf.
            val updated = store.save(
                if (title.parentId !=
                    null
                ) {
                    details.copy(fetchType = FetchType.Episodes)
                } else {
                    details
                },
            )
            if (updated.parentId == null && updated.fetchType == FetchType.Seasons) return refreshInternal(updated)
            store.syncEpisodes(
                title.id,
                result.episodes.map { episode ->
                    val number = EpisodeRecognition.parseEpisodeNumber(
                        title.title,
                        episode.name,
                        episode.episode_number.toDouble(),
                    )
                    VideoEpisode.from(title.id, episode).copy(
                        number = if (number < 0 && result.episodes.size == 1 &&
                            title.kind == VideoKind.MOVIE
                        ) {
                            1f
                        } else {
                            number.toFloat()
                        },
                    )
                },
                newSeason || (title.notifyOnInitialize && !title.contentInitialized),
            )
            emptyList()
        }
    }

    suspend fun update(
        scope: VideoLibraryUpdateScope,
        onStarted: suspend () -> Unit = {},
        onProgress: (VideoLibraryUpdateProgress) -> Unit = {},
    ): VideoLibraryUpdateResult {
        if (!updateLock.tryLock()) throw VideoLibraryUpdateAlreadyRunning()
        _isUpdating.value = true
        try {
            onStarted()
            extensions.loadInstalled()
            val titles = store.favorites().filter {
                it.updateStrategy == AnimeUpdateStrategy.ALWAYS_UPDATE && scope.includes(it)
            }.sortedBy { it.title }
            val errors = mutableListOf<String>()
            val updates = mutableListOf<VideoUpdate>()
            if (titles.isEmpty()) onProgress(VideoLibraryUpdateProgress(0, 0, null))
            titles.forEachIndexed { index, title ->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                onProgress(VideoLibraryUpdateProgress(index, titles.size, title))
                val latest = store.title(title.id) ?: title
                if (latest.parentId != null || !latest.favorite || !scope.includes(latest)) {
                    onProgress(VideoLibraryUpdateProgress(index + 1, titles.size, null))
                    return@forEachIndexed
                }
                try {
                    val previous = store.episodes(title.id).map { it.id }.toSet()
                    refresh(title)
                    // Parent episodes aggregate all linked seasons; each library series has one queue entry.
                    updates += store.episodes(title.id).filter { it.id !in previous && it.fetched > 0 }
                        .map { VideoUpdate(title, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "${title.title}: ${e.message}"
                }
                onProgress(VideoLibraryUpdateProgress(index + 1, titles.size, null))
            }
            store.recordLibraryUpdate()
            return VideoLibraryUpdateResult(errors, updates)
        } finally {
            _isUpdating.value = false
            updateLock.unlock()
        }
    }
}

internal class VideoSeasonRefreshException(val failures: Map<Long, String>) :
    IllegalStateException(failures.values.joinToString("\n"))
