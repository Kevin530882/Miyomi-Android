package mihon.feature.video

import android.content.Context
import androidx.lifecycle.ViewModelStore
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

class VideoGlobalSearchViewModelTest {
    private fun source(sourceId: Long) = mockk<AnimeSource> {
        every { id } returns sourceId
        every { name } returns "Source $sourceId"
        every { lang } returns "en"
        every { getFilterList() } returns AnimeFilterList()
        coEvery { getSearchAnime(1, any(), any()) } returns AnimesPage(
            listOf(
                SAnime.create().apply {
                    title = "Same title"
                    url = "/$sourceId"
                },
            ),
            false,
        )
    }

    @Test
    fun `All searches every enabled source and Pinned narrows it without losing cached navigation results`() = runTest {
        // Model production Main's serialized continuations, including concurrent IO completions.
        Dispatchers.setMain(Dispatchers.Default.limitedParallelism(1))
        val first = source(1)
        coEvery { first.getSearchAnime(1, any(), any()) } returns AnimesPage(emptyList(), false)
        val second = source(2)
        val hidden = source(3)
        val broken = source(4)
        coEvery { broken.getSearchAnime(any(), any(), any()) } throws NoClassDefFoundError("missing dependency")
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns mockk(relaxed = true)
        }
        val loadingReady = CompletableDeferred<Unit>()
        val manager = mockk<VideoExtensionManager> {
            every { installed } returns MutableStateFlow(
                listOf(
                    InstalledVideoExtension("test", "Test", 1, listOf(first, second, hidden, broken)),
                ),
            )
            every { hiddenSources } returns MutableStateFlow(setOf(3L))
            every { pinnedSources } returns MutableStateFlow(setOf(1L))
            coEvery { loadInstalled() } coAnswers { loadingReady.await() }
        }
        val preferences = mockk<SourcePreferences> {
            every { enabledLanguages.get() } returns setOf("en")
        }
        val model = VideoGlobalSearchViewModel(context, manager, mockk(), preferences)
        val lifecycle = ViewModelStore().also { it.put("search", model) }
        suspend fun awaitResults(count: Int) = withContext(Dispatchers.Default) {
            withTimeout(10_000) { while (model.results.size != count) delay(10) }
        }
        try {
            val screen = VideoGlobalSearchScreen("pokemon")
            model.initialize(screen)
            // Rotation/leaving during initial extension loading must resume on return.
            model.cancel()
            model.initialize(screen)
            loadingReady.complete(Unit)
            awaitResults(3)
            model.sources.map { it.id }.toSet() shouldBe setOf(1L, 2L, 4L)
            model.results.keys shouldBe setOf(1L, 2L, 4L)
            model.errors[4L] shouldBe "missing dependency"
            model.results[4L] shouldBe emptyList()
            model.sortedSources.map { it.id } shouldBe listOf(2L, 1L, 4L)
            model.initialize(screen)
            coVerify(exactly = 1) { first.getSearchAnime(1, "pokemon", any()) }
            coVerify(exactly = 1) { second.getSearchAnime(1, "pokemon", any()) }
            coVerify(exactly = 0) { hidden.getSearchAnime(any(), any(), any()) }
            model.selectFilter(SourceFilter.PinnedOnly)
            awaitResults(1)
            model.results.keys shouldBe setOf(1L)
        } finally {
            lifecycle.clear()
            Dispatchers.resetMain()
        }
    }
}
