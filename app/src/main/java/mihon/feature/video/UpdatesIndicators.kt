package mihon.feature.video

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import mihon.core.metro.AppCoroutineScope
import tachiyomi.domain.updates.repository.UpdatesRepository
import kotlin.time.Instant

internal data class UpdatesSeen(val video: Long, val comic: Long)

internal fun unseenUpdateCount(timestamps: List<Long>, lastSeen: Long, visible: Boolean): Int =
    if (visible) 0 else timestamps.count { it > lastSeen }

@Inject
@SingleIn(AppScope::class)
class UpdatesIndicators(
    context: Context,
    repository: UpdatesRepository,
    videoStore: VideoStore,
    @AppCoroutineScope scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("updates_seen", Context.MODE_PRIVATE)

    // Additive preference migration 0 -> 1. Existing history and old navigation preferences are untouched.
    private val baseline = System.currentTimeMillis().also { now ->
        if (prefs.getInt("schema", 0) < 1) {
            prefs.edit().putLong("video", now).putLong("comic", now).putInt("schema", 1).apply()
        }
    }
    private val seen = MutableStateFlow(UpdatesSeen(prefs.getLong("video", baseline), prefs.getLong("comic", baseline)))
    private val visible = MutableStateFlow<Int?>(null)
    private val comics = repository.subscribeAll(
        Instant.fromEpochMilliseconds(seen.value.comic),
        Long.MAX_VALUE,
        unread = null,
        started = null,
        bookmarked = null,
        hideExcludedScanlators = false,
        includedCategories = emptyList(),
        excludedCategories = emptyList(),
    )
    val counts = combine(videoStore.updateEntries, comics, seen, visible) { videos, comics, seen, active ->
        unseenUpdateCount(videos.map { it.episode.fetched }, seen.video, active == 0) to
            unseenUpdateCount(comics.map { it.dateFetch.toEpochMilliseconds() }, seen.comic, active == 1)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), 0 to 0)

    fun enter(tab: Int) {
        markSeen(tab)
        visible.value = tab
    }

    fun leave(tab: Int) {
        markSeen(tab)
        if (visible.value == tab) visible.value = null
    }

    private fun markSeen(tab: Int) {
        val time = System.currentTimeMillis()
        prefs.edit().putLong(if (tab == 0) "video" else "comic", time).apply()
        seen.value = if (tab == 0) seen.value.copy(video = time) else seen.value.copy(comic = time)
    }
}
