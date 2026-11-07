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
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

@Inject
@SingleIn(AppScope::class)
class VideoLibrary(private val store: VideoStore, private val extensions: VideoExtensionManager) {
    suspend fun refresh(title: VideoTitle): List<VideoTitle> = withContext(Dispatchers.IO) {
        if (title.sourceId == DIRECT_VIDEO_SOURCE) return@withContext emptyList()
        val source = extensions.source(title.sourceId)
        if (title.fetchType == FetchType.Seasons) {
            val result = source.getAnimeSeasonUpdate(title.toSource(), emptyList(), true, true)
            store.save((store.title(title.id) ?: title).withDetails(result.anime))
            result.seasons.map { season ->
                val existing = store.find(title.sourceId, season.url)
                store.save(
                    existing?.withDetails(season) ?: VideoTitle.from(title.sourceId, season).copy(
                        kind = title.kind,
                        categories = title.categories,
                    ),
                )
            }
        } else {
            val result = source.getAnimeEpisodeUpdate(
                title.toSource(),
                store.episodes(title.id).map {
                    it.toSource()
                },
                true,
                true,
            )
            store.save((store.title(title.id) ?: title).withDetails(result.anime))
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
            )
            emptyList()
        }
    }

    suspend fun updateAll(): List<String> {
        extensions.refresh()
        return store.favorites().filter { it.updateStrategy == AnimeUpdateStrategy.ALWAYS_UPDATE }.mapNotNull { title ->
            try {
                val seasons = refresh(title)
                // Explicitly saved seasons have their own update subscriptions.
                seasons.filter { it.favorite }.forEach { refresh(it) }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "${title.title}: ${e.message}"
            }
        }
    }
}

class VideoLibraryUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val errors = applicationContext.appGraph.videoLibrary.updateAll()
        applicationContext.appGraph.videoTracking.syncPending()
        if (errors.isEmpty()) Result.success() else Result.retry()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "video_library_updates",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<VideoLibraryUpdateWorker>(12, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}
