package mihon.feature.video

import androidx.lifecycle.ViewModelStore
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

class VideoSourceViewModelTest {
    private val source = mockk<AnimeSource> {
        every { name } returns "Example"
        every { supportsLatest } returns true
        every { getFilterList() } returns eu.kanade.tachiyomi.animesource.model.AnimeFilterList()
        coEvery { getPopularAnime(any()) } answers { page("popular", firstArg()) }
        coEvery { getLatestUpdates(any()) } answers { page("latest", firstArg()) }
        coEvery { getSearchAnime(any(), any(), any()) } answers { page(secondArg(), firstArg()) }
    }
    private val extensions = mockk<VideoExtensionManager> {
        every { installed } returns kotlinx.coroutines.flow.MutableStateFlow(
            listOf(
                InstalledVideoExtension("example", "Example", 1, listOf(source)),
            ),
        )
        every { source(1) } returns this@VideoSourceViewModelTest.source
    }

    private fun session(test: suspend (VideoSourceViewModel) -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        val model = VideoSourceViewModel(extensions)
        store.put("source", model)
        try {
            test(model)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `empty search starts without loading or selecting a mode`() = session { model ->
        model.initialize(VideoSourceScreen(1, startWithSearch = true))
        model.activeMode shouldBe null
        model.titles shouldBe emptyList()
        coVerify(exactly = 0) { source.getPopularAnime(any()) }
        coVerify(exactly = 0) { source.getSearchAnime(any(), any(), any()) }
    }

    @Test
    fun `navigation return retains loaded pages query mode and scroll holder without reloading`() = session { model ->
        val screen = VideoSourceScreen(1, initialQuery = "Harry")
        model.initialize(screen)
        awaitPage(model)
        model.titles.size shouldBe 30
        coVerify(exactly = 1) { source.getSearchAnime(any(), any(), any()) }
        model.loadMore()
        awaitPage(model)
        val titles = model.titles
        val scroll = model.grid
        model.initialize(screen)
        model.titles shouldBe titles
        model.titles.size shouldBe 60
        model.query shouldBe "Harry"
        model.activeMode shouldBe VideoSourceMode.SEARCH
        (model.grid === scroll) shouldBe true
        coVerify(exactly = 2) { source.getSearchAnime(any(), any(), any()) }
    }

    @Test
    fun `new mode cancels an old search and clears its results`() = session { model ->
        val gate = CompletableDeferred<AnimesPage>()
        coEvery { source.getSearchAnime(any(), "slow", any()) } coAnswers { gate.await() }
        model.initialize(VideoSourceScreen(1, initialQuery = "slow"))
        model.start(VideoSourceMode.POPULAR)
        awaitPage(model)
        gate.complete(page("stale", 1))
        model.activeMode shouldBe VideoSourceMode.POPULAR
        model.query shouldBe ""
        model.titles.all { it.title.startsWith("popular") } shouldBe true
    }

    @Test
    fun `session memory is bounded and a new search releases previous pages`() = session { model ->
        model.initialize(VideoSourceScreen(1))
        awaitPage(model)
        repeat(25) {
            model.loadMore()
            awaitPage(model)
        }
        model.titles.size shouldBe 600
        model.limited shouldBe true
        model.hasMore shouldBe false
        model.query = "new"
        model.start(VideoSourceMode.SEARCH)
        awaitPage(model)
        model.titles.size shouldBe 30
        model.limited shouldBe false
        model.titles.all { it.title.startsWith("new") } shouldBe true
    }

    private suspend fun awaitPage(model: VideoSourceViewModel) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (model.busy || model.activeMode == null) delay(1)
        }
        model.error shouldBe null
    }

    private fun page(prefix: String, number: Int) = AnimesPage(
        (1..40).map { index ->
            SAnime.create().apply {
                title = "$prefix $number $index"
                url = "/$prefix/$number/$index"
            }
        },
        true,
    )
}
