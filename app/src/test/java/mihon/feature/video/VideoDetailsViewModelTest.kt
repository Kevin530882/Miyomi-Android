package mihon.feature.video

import androidx.lifecycle.ViewModelStore
import eu.kanade.tachiyomi.animesource.model.FetchType
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class VideoDetailsViewModelTest {
    private val store = mockk<VideoStore>()
    private val library = mockk<VideoLibrary>()
    private val extensions = mockk<VideoExtensionManager>()
    private val parent =
        VideoTitle(1, 7, "/series", "Series", favorite = true, fetchType = FetchType.Seasons, contentInitialized = true)
    private val season =
        VideoTitle(
            2,
            7,
            "/season",
            "Season 1",
            parentId = 1,
            parentUrl = "/series",
            seasonOrder = 1,
            contentInitialized = true,
        )
    private val episode = VideoEpisode(3, 2, "/episode", "Episode 1", 1f, seasonOrder = 1)
    private val snapshots =
        MutableStateFlow<VideoDetailsData?>(VideoDetailsData(parent, listOf(episode), listOf(season), emptyList()))
    private val viewModels = ViewModelStore()

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { store.detailsFlow(1) } returns snapshots
        coEvery { extensions.loadInstalled() } returns Unit
        coEvery { library.refresh(any()) } returns emptyList()
    }

    @AfterEach
    fun cleanup() {
        viewModels.clear()
        Dispatchers.resetMain()
    }

    private fun model() = VideoDetailsViewModel(store, library, extensions).also { viewModels.put("details", it) }

    @Test
    fun `initialized series reopens from memory with expansion and scroll retained and no requests`() = runTest {
        val model = model()
        model.initialize(1, null)
        model.data?.episodes shouldBe listOf(episode)
        model.expanded shouldBe emptySet()
        model.toggle(season)
        model.listState.requestScrollToItem(8, 37)
        model.initialize(1, null)
        model.expanded shouldBe setOf(2L)
        model.listState.firstVisibleItemIndex shouldBe 8
        model.listState.firstVisibleItemScrollOffset shouldBe 37
        model.busy shouldBe false
        coVerify(exactly = 0) { library.refresh(any()) }
    }

    @Test
    fun `episode entry point expands its containing season`() = runTest {
        val model = model()
        model.initialize(1, 3)
        model.expanded shouldBe setOf(2L)
        coVerify(exactly = 0) { library.refresh(any()) }
    }

    @Test
    fun `uncached expansion fetches only that season and exposes a section error then retry`() = runTest {
        val uncached = season.copy(contentInitialized = false)
        snapshots.value = VideoDetailsData(parent, emptyList(), listOf(uncached), emptyList())
        coEvery { library.refresh(uncached) } throws IllegalStateException("Offline")
        val model = model()
        model.initialize(1, null)
        model.toggle(uncached)
        model.seasonErrors[2] shouldBe "Offline"
        model.loadingSeasons shouldBe emptySet()
        model.busy shouldBe false
        coVerify(exactly = 0) { library.refresh(parent) }
        coEvery { library.refresh(uncached) } coAnswers {
            snapshots.value = VideoDetailsData(parent, listOf(episode), listOf(season), emptyList())
            emptyList()
        }
        model.loadSeason(uncached)
        model.seasonErrors shouldBe emptyMap()
        model.data?.episodes shouldBe listOf(episode)
        model.toggle(season)
        model.toggle(season)
        coVerify(exactly = 2) { library.refresh(uncached) }
    }

    @Test
    fun `never initialized series loads once without a page refresh indicator`() = runTest {
        val uninitialized = parent.copy(contentInitialized = false)
        snapshots.value = VideoDetailsData(uninitialized, emptyList(), emptyList(), emptyList())
        val model = model()
        model.initialize(1, null)
        model.initialize(1, null)
        coVerify(exactly = 1) { library.refresh(uninitialized) }
        model.refreshing shouldBe false
    }
}
