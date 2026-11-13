package mihon.feature.video

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

class VideoHomeRepositoryTest {
    private val first = source(1, "First")
    private val second = source(2, "Second")
    private val installed = MutableStateFlow(listOf(extension(first), extension(second)))
    private val manager = mockk<VideoExtensionManager> {
        every { installed } returns this@VideoHomeRepositoryTest.installed
        every { source(1) } returns first
        every { source(2) } returns second
        coEvery { loadInstalled() } returns Unit
    }

    private fun TestScope.repository() = VideoHomeRepository(manager, InMemoryPreferenceStore(), backgroundScope)

    @Test
    fun `source settings explicitly recreate its source before requesting the new catalog`() = runTest {
        coEvery { manager.reloadSource(1) } returns Unit
        val home = repository()
        home.activate()
        runCurrent()
        coEvery { first.getPopularAnime(1) } returns page("Updated settings")
        home.sourceSettingsChanged(1)
        runCurrent()
        coVerify(exactly = 1) { manager.reloadSource(1) }
        home.state.value.feed.featured?.title shouldBe "Updated settings"
    }

    @Test
    fun `returning from source settings invalidates cached failures immediately`() = runTest {
        coEvery { first.getPopularAnime(1) } throws IllegalStateException("Select library in extension settings")
        coEvery { first.getLatestUpdates(1) } throws IllegalStateException("Select library in extension settings")
        val home = repository()
        home.activate()
        runCurrent()
        home.state.value.feed.errors.size shouldBe 2
        coEvery { first.getPopularAnime(1) } returns page("Configured library")
        coEvery { first.getLatestUpdates(1) } returns page("Recent")
        home.invalidate(1)
        runCurrent()
        home.state.value.feed.errors shouldBe emptyList()
        home.state.value.feed.featured?.title shouldBe "Configured library"
        coVerify(exactly = 2) { first.getPopularAnime(1) }
    }

    @Test
    fun `dropdown includes only active sources and fetches their real listings`() = runTest {
        installed.value += extension(source(3, "Untrusted")).copy(error = "Untrusted")
        val home = repository()
        home.activate()
        runCurrent()
        home.state.value.sources.map { it.id } shouldBe listOf(1L, 2L)
        home.state.value.feed.rails.map { it.kind } shouldBe listOf(VideoHomeRailKind.POPULAR, VideoHomeRailKind.LATEST)
        home.state.value.feed.featured?.title shouldBe "First popular"
        coVerify(exactly = 1) {
            first.getPopularAnime(1)
            first.getLatestUpdates(1)
        }
        coVerify(exactly = 0) { second.getPopularAnime(any()) }
    }

    @Test
    fun `returning from another page and switching sources reuse cached catalogs`() = runTest {
        val home = repository()
        home.activate()
        runCurrent()
        home.select(2)
        runCurrent()
        home.state.value.feed.featured?.title shouldBe "Second popular"
        home.select(1)
        home.activate()
        runCurrent()
        home.state.value.feed.featured?.title shouldBe "First popular"
        coVerify(exactly = 1) {
            first.getPopularAnime(1)
            second.getPopularAnime(1)
        }
    }

    @Test
    fun `navigation return after cache expiry retains progressively loaded pages`() = runTest {
        var clock = 0L
        coEvery { first.getPopularAnime(any()) } answers {
            val page = firstArg<Int>()
            AnimesPage((1..20).map { anime("Page $page item $it") }, true)
        }
        val home = repository().apply { nowMillis = { clock } }
        home.activate()
        runCurrent()
        val initial = home.state.value.feed
        // Only the current page and bounded lookahead are fetched during initialization.
        initial.seeAll.size shouldBe 15
        coVerify(exactly = 1) { first.getPopularAnime(any()) }
        home.loadMore()
        runCurrent()
        val loaded = home.state.value.feed
        loaded.seeAll.size shouldBe 30
        clock = VideoHomeFeed.CACHE_DURATION_MS + 1
        home.activate()
        runCurrent()
        home.state.value.feed shouldBe loaded
        coVerify(exactly = 2) { first.getPopularAnime(any()) }
        home.refresh()
        runCurrent()
        home.state.value.feed.browsePage shouldBe 1
    }

    @Test
    fun `a slow previous source cannot overwrite the selected source`() = runTest {
        val gate = CompletableDeferred<AnimesPage>()
        coEvery { first.getPopularAnime(1) } coAnswers { gate.await() }
        val home = repository()
        home.activate()
        runCurrent()
        home.select(2)
        runCurrent()
        gate.complete(page("Delayed first"))
        runCurrent()
        home.state.value.selected?.id shouldBe 2L
        home.state.value.feed.featured?.title shouldBe "Second popular"
        home.select(1)
        runCurrent()
        home.state.value.feed.featured?.title shouldBe "Delayed first"
        coVerify(exactly = 1) { first.getPopularAnime(1) }
    }

    @Test
    fun `repeated selection shares the in flight request`() = runTest {
        val gate = CompletableDeferred<AnimesPage>()
        coEvery { first.getPopularAnime(1) } coAnswers { gate.await() }
        val home = repository()
        home.activate()
        runCurrent()
        repeat(5) {
            home.select(1)
            home.refresh()
        }
        runCurrent()
        coVerify(exactly = 1) { first.getPopularAnime(1) }
        gate.complete(page("First"))
        runCurrent()
        home.state.value.feed.loading shouldBe false
    }

    @Test
    fun `cache expires after fifteen minutes and manual refresh bypasses it`() = runTest {
        var clock = 0L
        val home = repository().apply { nowMillis = { clock } }
        home.activate()
        runCurrent()
        clock = VideoHomeFeed.CACHE_DURATION_MS - 1
        home.select(1)
        runCurrent()
        coVerify(exactly = 1) { first.getPopularAnime(1) }
        clock++
        home.select(1)
        runCurrent()
        coVerify(exactly = 2) { first.getPopularAnime(1) }
        home.refresh()
        runCurrent()
        coVerify(exactly = 3) { first.getPopularAnime(1) }
    }

    @Test
    fun `latest failure still displays popular and sources without latest never request it`() = runTest {
        coEvery { first.getLatestUpdates(1) } throws IllegalStateException("Unavailable")
        every { second.supportsLatest } returns false
        val home = repository()
        home.activate()
        runCurrent()
        home.state.value.feed.featured?.title shouldBe "First popular"
        home.state.value.feed.errors.size shouldBe 1
        home.select(2)
        runCurrent()
        home.state.value.feed.rails.map { it.kind } shouldBe listOf(VideoHomeRailKind.POPULAR)
        coVerify(exactly = 0) { second.getLatestUpdates(any()) }
    }

    @Test
    fun `failed refresh keeps cached content visible and reports the error`() = runTest {
        val home = repository()
        home.activate()
        runCurrent()
        coEvery { first.getPopularAnime(1) } throws IllegalStateException("Offline")
        coEvery { first.getLatestUpdates(1) } throws IllegalStateException("Offline")
        home.refresh()
        runCurrent()
        home.state.value.feed.featured?.title shouldBe "First popular"
        home.state.value.feed.errors.size shouldBe 2
        home.state.value.feed.loading shouldBe false
    }

    @Test
    fun `extension updates invalidate only that source and removal selects a remaining source`() = runTest {
        val home = repository()
        home.activate()
        runCurrent()
        installed.value = listOf(extension(first).copy(versionCode = 2), extension(second))
        runCurrent()
        home.state.value.selected?.version shouldBe 2L
        coVerify(exactly = 2) { first.getPopularAnime(1) }
        installed.value = listOf(extension(second))
        runCurrent()
        home.state.value.selected?.id shouldBe 2
        home.state.value.feed.featured?.title shouldBe "Second popular"
    }

    @Test
    fun `empty catalogs are valid and genre rails use actual deduplicated metadata`() = runTest {
        coEvery { first.getPopularAnime(1) } returns AnimesPage(
            listOf(anime("One", "Action"), anime("One", "Action"), anime("Two", "Action"), anime("Three", "Action")),
            false,
        )
        coEvery { first.getLatestUpdates(1) } returns AnimesPage(emptyList(), false)
        val home = repository()
        home.activate()
        runCurrent()
        home.state.value.feed.rails.first().titles.size shouldBe 3
        home.state.value.feed.rails.last().genre shouldBe "Action"
        coEvery { first.getPopularAnime(1) } returns AnimesPage(emptyList(), false)
        home.refresh()
        runCurrent()
        home.state.value.feed.rails shouldBe emptyList()
        home.state.value.feed.errors shouldBe emptyList()
    }

    @Test
    fun `badges require explicit source metadata and do not invent quality or dubbing`() {
        videoHomeBadges(VideoTitle(sourceId = 1, url = "/shadow", title = "Shadow")) shouldBe emptyList()
        videoHomeBadges(VideoTitle(sourceId = 1, url = "/movie", title = "Example Dub 1080p", genre = "Movie")) shouldBe
            listOf("Dub", "1080P", "Movie")
    }

    @Test
    fun `session cache evicts older sources after eight catalogs`() = runTest {
        val sources = listOf(first, second) + (3..9).map { source(it.toLong(), "Source $it") }
        val byId = sources.associateBy { it.id }
        every { manager.source(any()) } answers { byId.getValue(firstArg()) }
        installed.value = sources.map(::extension)
        val home = repository()
        home.activate()
        runCurrent()
        (2L..9L).forEach {
            home.select(it)
            runCurrent()
        }
        home.select(1)
        runCurrent()
        coVerify(exactly = 2) { first.getPopularAnime(1) }
    }

    @Test
    fun `retry can recover source initialization when there is no selection`() = runTest {
        installed.value = emptyList()
        coEvery { manager.loadInstalled() } throws IllegalStateException("Source scan failed")
        val home = repository()
        home.activate()
        runCurrent()
        home.state.value.sourceError shouldBe "Source scan failed"
        coEvery { manager.loadInstalled() } coAnswers { installed.value = listOf(extension(first)) }
        home.refresh()
        runCurrent()
        home.state.value.sourceError shouldBe null
        home.state.value.feed.featured?.title shouldBe "First popular"
    }

    private fun source(id: Long, label: String) = mockk<AnimeSource> {
        every { this@mockk.id } returns id
        every { name } returns label
        every { lang } returns "en"
        every { supportsLatest } returns true
        coEvery { getPopularAnime(1) } returns page("$label popular")
        coEvery { getLatestUpdates(1) } returns page("$label latest")
    }

    private fun extension(source: AnimeSource) = InstalledVideoExtension(
        "example.${source.id}",
        source.name,
        1,
        listOf(source),
    )
    private fun page(title: String) = AnimesPage(listOf(anime(title)), false)
    private fun anime(title: String, genre: String? = null) = SAnime.create().apply {
        url = "/$title"
        this.title =
            title
        this.genre = genre
    }
}
