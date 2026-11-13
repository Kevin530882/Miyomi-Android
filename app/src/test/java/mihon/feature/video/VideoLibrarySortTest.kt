package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.random.Random

class VideoLibrarySortTest {
    private fun episode(id: Long, watched: Boolean = false, last: Long = 0, upload: Long = 0, fetched: Long = 0) =
        VideoEpisode(
            id, id, "/$id", "Episode $id", id.toFloat(), uploaded = upload,
            watched = watched, lastWatched = last, fetched = fetched,
        )

    private val entries = listOf(
        VideoLibraryEntry(VideoTitle(1, 1, "/a", "Zulu"), emptyList(), emptyList()),
        VideoLibraryEntry(
            VideoTitle(3_000_000_000L, 1, "/b", "Alpha"),
            listOf(episode(1, last = 4_000_000_000L, upload = 5_000_000_000L, fetched = 6_000_000_000L)),
            emptyList(),
        ),
        VideoLibraryEntry(
            VideoTitle(7, 1, "/c", "Beta"),
            listOf(
                episode(2, last = Long.MAX_VALUE, upload = 200, fetched = Long.MAX_VALUE),
                episode(3),
                episode(4, watched = true),
            ),
            emptyList(),
        ),
        VideoLibraryEntry(
            VideoTitle(9, 1, "/d", "Gamma"),
            listOf(
                episode(5, watched = true, last = 100, upload = 6_000_000_000L, fetched = 50),
                episode(6, watched = true),
            ),
            emptyList(),
        ),
    )

    @Test
    fun `all numeric and alphabetical modes sort empty lists large timestamps and counts in both directions`() {
        val expected = listOf(
            listOf(3_000_000_000L, 7, 9, 1),
            listOf(1L, 3_000_000_000L, 9, 7),
            listOf(1L, 9, 3_000_000_000L, 7),
            listOf(1L, 7, 3_000_000_000L, 9),
            listOf(1L, 9, 3_000_000_000L, 7),
            listOf(1L, 7, 3_000_000_000L, 9),
            listOf(1L, 9, 3_000_000_000L, 7),
            listOf(1L, 7, 9, 3_000_000_000L),
        )
        for (sort in expected.indices) {
            for (descending in listOf(false, true)) {
                val settings = VideoLibrarySettings(sort = sort, descending = descending)
                sortedVideoLibrary(entries, settings).map { it.title.id } shouldBe
                    if (descending) expected[sort].reversed() else expected[sort]
            }
        }
    }

    @Test
    fun `random stays stable across recomposition input order and ascending descending toggles`() {
        val settings = VideoLibrarySettings(sort = 8, randomSeed = 147)
        val order = sortedVideoLibrary(entries, settings)
        repeat(50) {
            sortedVideoLibrary(entries.shuffled(Random(it)), settings) shouldBe order
            sortedVideoLibrary(entries, settings.copy(descending = true)) shouldBe order.reversed()
        }
        (1..20).map { sortedVideoLibrary(entries, settings.copy(randomSeed = it)) }.distinct().size.let {
            (it > 1) shouldBe true
        }
    }

    @Test
    fun `rapid mode and category changes keep comparators consistent`() {
        repeat(2000) { iteration ->
            val category = entries.filterIndexed { index, _ -> iteration % 3 != 0 || index % 2 == 0 }
            val settings = VideoLibrarySettings(
                sort = iteration % 9,
                descending = iteration % 2 == 0,
                randomSeed = iteration / 18,
            )
            val result = sortedVideoLibrary(category.shuffled(Random(iteration)), settings)
            result shouldBe sortedVideoLibrary(category, settings)
            result.toSet() shouldBe category.toSet()
        }
    }

    @Test
    fun `season and episode comparators keep fractional keys and missing values type safe`() {
        val seasons = listOf(
            VideoTitle(1, 1, "/a", "Unknown"),
            VideoTitle(2, 1, "/b", "Season 3"),
            VideoTitle(3, 1, "/c", "Special", seasonNumber = 2.5),
            VideoTitle(4, 1, "/d", "Season 1", seasonNumber = 1.0),
        )
        // A partially numbered list retains the provider's watching order rather than guessing unknown positions.
        orderedVideoSeasons(seasons).map { it.id } shouldBe listOf(1L, 2, 3, 4)
        val episodes = listOf(
            episode(1).copy(name = "S2E1", number = -1f, uploaded = Long.MAX_VALUE),
            episode(2).copy(name = "S1E2", number = -1f),
            episode(3).copy(name = "S1E1", number = -1f),
        )
        orderedVideoEpisodes(episodes).map { it.id } shouldBe listOf(3L, 2, 1)
    }
}
