package mihon.feature.video

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.TriState

class VideoHomeParityTest {
    private fun history(title: Long, episode: Long, time: Long, position: Long = 200, watched: Boolean = false) =
        VideoHistoryEntry(
            VideoTitle(id = title, sourceId = title, url = "/$title", title = "Title $title"),
            VideoEpisode(
                id = episode, titleId = title, url = "/$episode", name = "Episode", number = 1f,
                position = position, duration = 1000, lastWatched = time, watched = watched,
            ),
        )

    @Test
    fun `continue watching keeps the latest unfinished episode per title across sources`() {
        val entries =
            listOf(history(1, 11, 10), history(2, 21, 15), history(1, 12, 20), history(3, 31, 25, watched = true))
        continueWatching(entries).map { it.episode.id } shouldBe listOf(12L, 21L)
    }

    @Test
    fun `continue watching excludes completion threshold and unstarted episodes and caps the result`() {
        val entries =
            (1L..25L).map { history(it, it, it) } + history(30, 30, 100, position = 950) +
                history(31, 31, 101, position = 0)
        val result = continueWatching(entries)
        result.size shouldBe 20
        result.first().title.id shouldBe 25
        result.last().title.id shouldBe 6
    }

    @Test
    fun `video filters include exclude and ignore independently`() {
        matchesVideoFilter(TriState.DISABLED.ordinal, false) shouldBe true
        matchesVideoFilter(TriState.ENABLED_IS.ordinal, true) shouldBe true
        matchesVideoFilter(TriState.ENABLED_IS.ordinal, false) shouldBe false
        matchesVideoFilter(TriState.ENABLED_NOT.ordinal, false) shouldBe true
        matchesVideoFilter(TriState.ENABLED_NOT.ordinal, true) shouldBe false
    }

    @Test
    fun `browse pagination retains every provider result without duplicating the hero`() = runTest {
        val source = source()
        coEvery { source.getPopularAnime(1) } returns page(1..20, true)
        coEvery { source.getPopularAnime(2) } returns page(21..40, false)
        val home = VideoHomeRepository(manager(source), InMemoryPreferenceStore(), backgroundScope)
        home.activate()
        runCurrent()
        home.state.value.feed.heroTitles.map { it.title } shouldBe (1..5).map { "Title $it" }
        home.state.value.feed.seeAll.size shouldBe 15
        home.loadMore()
        withTimeout(5000) { home.state.first { it.feed.seeAll.size == 30 } }
        home.loadMore()
        withTimeout(5000) { home.state.first { it.feed.seeAll.size == 40 } }
        home.state.value.feed.seeAll.map { it.title } shouldBe (1..40).map { "Title $it" }
        home.state.value.feed.browseHasNext shouldBe false
        coVerify(exactly = 1) {
            source.getPopularAnime(1)
            source.getPopularAnime(2)
        }
    }

    @Test
    fun `hero details fetch only on demand and cache successful and failed requests`() = runTest {
        val source = source()
        val detail = anime(1).apply {
            genre = "Drama"
            description = "A synopsis"
        }
        coEvery { source.getAnimeEpisodeUpdate(any(), emptyList(), true, false) } returns
            eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate(detail, emptyList())
        val home = VideoHomeRepository(manager(source), InMemoryPreferenceStore(), backgroundScope)
        home.activate()
        runCurrent()
        coVerify(exactly = 0) { source.getAnimeEpisodeUpdate(any(), emptyList(), true, false) }
        val title = home.state.value.feed.heroTitles.first()
        home.loadDetails(title)
        home.loadDetails(title)
        home.details.value["1:${title.url}"]?.genre shouldBe "Drama"
        coVerify(exactly = 1) { source.getAnimeEpisodeUpdate(any(), emptyList(), true, false) }
        coEvery { source.getAnimeEpisodeUpdate(any(), emptyList(), true, false) } throws
            IllegalStateException("Unavailable")
        val missing = title.copy(url = "/missing")
        home.loadDetails(missing)
        home.loadDetails(missing)
        home.details.value.containsKey("1:/missing") shouldBe true
        home.details.value["1:/missing"] shouldBe null
        coVerify(exactly = 2) { source.getAnimeEpisodeUpdate(any(), emptyList(), true, false) }
    }

    @Test
    fun `a failed latest rail cannot keep the page loading or suppress popular`() = runTest {
        val source = source()
        coEvery { source.getLatestUpdates(1) } throws IllegalStateException("Unavailable")
        val home = VideoHomeRepository(manager(source), InMemoryPreferenceStore(), backgroundScope)
        home.activate()
        runCurrent()
        home.state.value.feed.loading shouldBe false
        home.state.value.feed.heroTitles.size shouldBe 5
        home.state.value.feed.rails.map { it.kind } shouldBe listOf(VideoHomeRailKind.POPULAR)
        home.state.value.feed.errors.size shouldBe 1
    }

    @Test
    fun `hero requests season metadata without fetching a season list`() = runTest {
        val source = source()
        val details = anime(1).apply { description = "Series description" }
        coEvery { source.getAnimeSeasonUpdate(any(), emptyList(), true, false) } returns
            eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate(details, emptyList())
        val home = VideoHomeRepository(manager(source), InMemoryPreferenceStore(), backgroundScope)
        val title = VideoTitle.from(
            1,
            anime(1),
        ).copy(fetchType = eu.kanade.tachiyomi.animesource.model.FetchType.Seasons)
        home.loadDetails(title)
        home.details.value["1:/1"]?.description shouldBe "Series description"
        coVerify(exactly = 1) { source.getAnimeSeasonUpdate(any(), emptyList(), true, false) }
        coVerify(exactly = 0) { source.getAnimeEpisodeUpdate(any(), any(), any(), any()) }
    }

    private fun source() = mockk<AnimeSource> {
        every { id } returns 1
        every { name } returns "Source"
        every { lang } returns "en"
        every { supportsLatest } returns true
        coEvery { getPopularAnime(1) } returns page(1..10, false)
        coEvery { getLatestUpdates(1) } returns page(11..20, false)
    }

    private fun manager(source: AnimeSource) = mockk<VideoExtensionManager> {
        every { installed } returns
            MutableStateFlow(listOf(InstalledVideoExtension("example.source", "Source", 1, listOf(source))))
        every { source(1) } returns source
        coEvery { loadInstalled() } returns Unit
    }

    private fun page(range: IntRange, more: Boolean) = AnimesPage(range.map(::anime), more)
    private fun anime(number: Int) = SAnime.create().apply {
        url = "/$number"
        title = "Title $number"
    }
}
