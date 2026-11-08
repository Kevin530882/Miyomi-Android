package mihon.feature.video

import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime

internal data class VideoCatalogPage(
    val animes: List<SAnime>,
    val totalPages: Int,
    val totalIsExact: Boolean,
    val hasNextPage: Boolean,
)

/** Repage extension batches without discarding results or assuming the provider's batch size. */
internal class VideoCatalogPager(private val pageSize: Int = 10, private val fetch: suspend (Int) -> AnimesPage) {
    private val animes = linkedMapOf<String, SAnime>()
    private var nextSourcePage = 1
    private var hasMore = true

    suspend fun page(number: Int): VideoCatalogPage {
        require(number > 0)
        val end = number * pageSize
        // One extra result determines whether Next is available, including at an exact page boundary.
        while (animes.size <= end && hasMore) {
            val batch = fetch(nextSourcePage)
            val previousSize = animes.size
            batch.animes.forEach { animes[it.url] = it }
            hasMore = batch.hasNextPage && animes.size > previousSize
            nextSourcePage++
        }
        val knownCount = animes.size + if (hasMore) 1 else 0
        return VideoCatalogPage(
            animes = animes.values.drop((number - 1) * pageSize).take(pageSize),
            totalPages = ((knownCount + pageSize - 1) / pageSize).coerceAtLeast(1),
            totalIsExact = !hasMore,
            hasNextPage = animes.size > end || hasMore,
        )
    }
}
