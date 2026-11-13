package mihon.feature.video

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mihon.core.metro.AppCoroutineScope

/** Application scope lets the final progress write finish after the player activity closes. */
@Inject
@SingleIn(AppScope::class)
class VideoPlayback(
    private val store: VideoStore,
    private val tracking: VideoTrackingClient,
    private val preferences: BasePreferences,
    private val extensions: VideoExtensionManager,
    private val sourcePreferences: SourcePreferences,
    @AppCoroutineScope private val scope: CoroutineScope,
) {
    private val lock = Mutex()

    fun save(
        episode: VideoEpisode,
        position: Long,
        duration: Long,
        ended: Boolean,
        sync: Boolean,
        playedMillis: Long = 0,
    ) = scope.launch {
        if (preferences.incognitoMode.get()) return@launch
        val sourceId = store.title(episode.titleId)?.sourceId
        val seriesId = store.parentTitle(episode.titleId)?.id ?: episode.titleId
        val pkg = extensions.installed.value.firstOrNull { ext -> ext.sources.any { it.id == sourceId } }?.pkg
        if (pkg in sourcePreferences.incognitoExtensions.get()) return@launch
        lock.withLock {
            val watched = VideoProgress.isWatched(position, duration, ended)
            store.progress(episode.id, position, duration, watched, playedMillis)
            if (position > 0) tracking.recordPlayback(seriesId)
            if (watched) tracking.recordCompletion(seriesId)
        }
        if (sync) tracking.sync(seriesId)
    }
}
