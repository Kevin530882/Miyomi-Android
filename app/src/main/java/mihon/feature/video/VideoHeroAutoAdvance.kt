package mihon.feature.video

import kotlinx.coroutines.delay

/** Visibility and user touches own cancellation; the animation must not cancel its own timer. */
internal suspend fun autoAdvanceVideoHero(
    pageCount: () -> Int,
    currentPage: () -> Int,
    scrolling: () -> Boolean,
    advance: suspend (Int) -> Unit,
) {
    while (pageCount() > 1) {
        delay(6000)
        if (!scrolling()) advance((currentPage() + 1) % pageCount())
    }
}

/** Preserve enqueue order for new entries; a saved drag order takes precedence. */
internal fun videoQueuePriorities(queued: List<Long>, order: List<Long>): Set<Long> = queued.distinct()
    .sortedBy { order.indexOf(it).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
    .take(2).toSet()
