package mihon.feature.video

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test

class VideoLibraryTest {
    @Test
    fun `linked same-name seasons never fetch siblings when source returns series metadata`() = runTest {
        val child = title.copy(
            id = 100,
            url = "/series/s1",
            parentId = title.id,
            parentUrl = title.url,
            fetchType = FetchType.Seasons,
        )
        val metadata = child.toSource().apply { fetch_type = FetchType.Seasons }
        val episode = SEpisode.create().apply {
            url = "/episode/1"
            name = "Episode 1"
        }
        coEvery { store.save(any()) } answers { firstArg() }
        coEvery { source.getAnimeEpisodeUpdate(any(), any(), true, true) } returns
            SAnimeEpisodeUpdate(metadata, listOf(episode))
        VideoLibrary(store, manager).refresh(child)
        coVerify(exactly = 0) { source.getAnimeSeasonUpdate(any(), any(), any(), any()) }
        coVerify {
            store.save(match { it.id == child.id && it.parentId == title.id && it.fetchType == FetchType.Episodes })
        }
        coVerify { store.syncEpisodes(child.id, match { it.single().url == episode.url }, false) }
    }

    @Test
    fun `ownership uses source and parent identity while names and covers may match`() {
        val parent = title.copy(fetchType = FetchType.Seasons)
        val child = title.copy(id = 100, url = "/series/s1", parentId = parent.id, parentUrl = parent.url)
        videoSeasonBelongsTo(parent, child) shouldBe true
        videoSeasonBelongsTo(parent, child.copy(parentId = 99, parentUrl = "/other")) shouldBe false
        videoSeasonBelongsTo(parent, child.copy(sourceId = 99)) shouldBe false
        videoSeasonBelongsTo(parent, child.copy(parentId = null, parentUrl = null)) shouldBe true
        videoSeasonNeedsNumber(parent, child, listOf(child)) shouldBe true
        videoSeasonNeedsNumber(parent, child.copy(title = "Part 3"), listOf(child.copy(title = "Part 3"))) shouldBe
            false
    }
    private val store = mockk<VideoStore>()
    private val source = mockk<AnimeSource>()
    private val manager = mockk<VideoExtensionManager> { every { source(7) } returns this@VideoLibraryTest.source }
    private val title = VideoTitle(
        id = 42,
        sourceId = 7,
        url = "/series",
        title = "Saved series",
        cover = "https://example.org/cover.jpg",
        favorite = true,
        kind = VideoKind.MOVIE,
    )

    init {
        coEvery { store.title(any()) } returns null
        coEvery { store.seasons(any()) } returns emptyList()
        coEvery { store.syncSeasons(any(), any()) } answers {
            val parent = firstArg<VideoTitle>()
            videoSeasonsInWatchingOrder(secondArg()).mapIndexed { index, season ->
                season.copy(
                    id = season.id.takeIf {
                        it != 0L
                    } ?: (100L + index),
                    parentId = parent.id,
                    favorite = false,
                )
            }
        }
        coEvery { store.episodes(any()) } returns emptyList()
        coEvery { store.syncEpisodes(any(), any(), any()) } returns Unit
        coEvery { source.getAnimeEpisodeUpdate(any(), any(), true, true) } returns
            SAnimeEpisodeUpdate(SAnime.create(), emptyList())
    }

    @Test
    fun `uninitialized detail title falls back for a title outside the library`() {
        val unsaved = title.copy(favorite = false)
        val merged = unsaved.withDetails(SAnime.create())
        merged.title shouldBe unsaved.title
        merged.url shouldBe unsaved.url
        merged.favorite shouldBe false
    }

    @Test
    fun `metadata only legacy response preserves identity and still saves episodes`() = runTest {
        val details = SAnime.create().apply {
            description = "Updated description"
            initialized = true
        }
        val episode = SEpisode.create().apply {
            url = "/series/1"
            name = "Episode 1"
        }
        val prior = VideoEpisode(
            id = 9,
            titleId = title.id,
            url = episode.url,
            name = episode.name,
            number = 1f,
            position = 25_000,
            duration = 100_000,
        )
        coEvery { store.episodes(title.id) } returns listOf(prior)
        coEvery { source.getAnimeEpisodeUpdate(any(), any(), true, true) } returns
            SAnimeEpisodeUpdate(details, listOf(episode))
        coEvery { store.save(any()) } answers { firstArg() }
        coEvery { store.syncEpisodes(any(), any()) } returns Unit

        VideoLibrary(store, manager).refresh(title) shouldBe emptyList()

        coVerify {
            store.save(
                match {
                    it.id == 42L && it.url == "/series" && it.title == "Saved series" &&
                        it.favorite && it.kind == VideoKind.MOVIE && it.cover == title.cover &&
                        it.description == "Updated description" && it.initialized
                },
            )
        }
        coVerify { store.syncEpisodes(42, match { it.single().url == "/series/1" && it.single().number == 1f }) }
        coVerify {
            source.getAnimeEpisodeUpdate(
                match { it.url == "/series" },
                match {
                    it.single().url == prior.url
                },
                true,
                true,
            )
        }
    }

    @Test
    fun `metadata only season response preserves parent and fetches season entries`() = runTest {
        val parent = title.copy(fetchType = FetchType.Seasons)
        val season = SAnime.create().apply {
            url = "/series/season-1"
            title = "Season 1"
        }
        coEvery { source.getAnimeSeasonUpdate(any(), emptyList(), true, true) } returns
            SAnimeSeasonUpdate(SAnime.create(), listOf(season))
        coEvery { store.find(7, season.url) } returns null
        coEvery { store.save(any()) } answers { firstArg() }

        VideoLibrary(store, manager).refresh(parent).single().url shouldBe season.url

        coVerify { store.save(match { it.id == parent.id && it.url == parent.url && it.title == parent.title }) }
    }

    @Test
    fun `detail URL never changes catalog identity and nonfavorite title can be refreshed`() {
        val details = SAnime.create().apply {
            url = "/canonical"
            title = "Corrected name"
        }
        title.copy(favorite = false).withDetails(details).let {
            it.url shouldBe title.url
            it.title shouldBe "Corrected name"
        }
        title.withDetails(details).title shouldBe title.title
    }

    @Test
    fun `detail metadata memo and fetch type survive into later extension calls`() {
        val details = SAnime.create().apply {
            fetch_type = FetchType.Seasons
            memo = buildJsonObject { put("sourceToken", "opaque value") }
        }
        val updated = title.withDetails(details).toSource()
        updated.fetch_type shouldBe FetchType.Seasons
        updated.memo shouldBe details.memo
        updated.url shouldBe title.url
    }

    @Test
    fun `parent refresh retains season identity and categories while consolidating membership`() = runTest {
        val parent = title.copy(fetchType = FetchType.Seasons)
        val saved = title.copy(id = 99, url = "/series/season-1", categories = listOf("TV", "18+"))
        val season = SAnime.create().apply {
            url = saved.url
            title = "Season 1"
        }
        coEvery { source.getAnimeSeasonUpdate(any(), emptyList(), true, true) } returns
            SAnimeSeasonUpdate(SAnime.create(), listOf(season))
        coEvery { store.find(7, saved.url) } returns saved
        coEvery { store.save(any()) } answers { firstArg() }
        val refreshed = VideoLibrary(store, manager).refresh(parent).single()
        refreshed.id shouldBe saved.id
        refreshed.favorite shouldBe false
        refreshed.categories shouldBe saved.categories
    }

    @Test
    fun `metadata completing after a library edit retains the new membership and categories`() = runTest {
        val before = title.copy(favorite = false)
        val edited = title.copy(categories = listOf("18+"))
        coEvery { store.title(title.id) } returns edited
        coEvery { store.episodes(title.id) } returns emptyList()
        coEvery { source.getAnimeEpisodeUpdate(any(), any(), true, true) } returns
            SAnimeEpisodeUpdate(SAnime.create(), emptyList())
        coEvery { store.save(any()) } answers { firstArg() }
        coEvery { store.syncEpisodes(any(), any()) } returns Unit
        VideoLibrary(store, manager).refresh(before)
        coVerify { store.save(match { it.favorite && it.categories == listOf("18+") }) }
    }

    @Test
    fun `category updates never widen to Default or custom neighbors or recurse into another category`() = runTest {
        val parent = title.copy(id = 1, categories = listOf("Weekend"), fetchType = FetchType.Seasons)
        val other = title.copy(id = 2, categories = listOf("Other"))
        val default = title.copy(id = 3, kind = VideoKind.DEFAULT, categories = emptyList())
        coEvery { manager.loadInstalled() } returns Unit
        coEvery { store.favorites() } returns listOf(parent, other, default)
        coEvery { store.episodes(any()) } returns emptyList()
        every { store.recordLibraryUpdate() } returns Unit
        val library = spyk(VideoLibrary(store, manager))
        coEvery { library.refresh(parent) } returns listOf(other)
        coEvery { library.refresh(other) } returns emptyList()
        coEvery { library.refresh(default) } returns emptyList()
        val progress = mutableListOf<VideoLibraryUpdateProgress>()
        library.update(VideoLibraryUpdateScope.Category("Weekend"), onProgress = { progress += it })
        coVerify(exactly = 1) { library.refresh(parent) }
        coVerify(exactly = 0) { library.refresh(other) }
        coVerify(exactly = 0) { library.refresh(default) }
        progress.last().current shouldBe 1
        progress.last().total shouldBe 1
        library.update(VideoLibraryUpdateScope.Category("Default"))
        coVerify(exactly = 1) { library.refresh(default) }
        coVerify(exactly = 0) { library.refresh(other) }
        library.update(VideoLibraryUpdateScope.All)
        coVerify(exactly = 1) { library.refresh(other) }
    }

    @Test
    fun `series refresh processes every season sequentially and continues after a section fails`() = runTest {
        val parent = title.copy(fetchType = FetchType.Seasons, contentInitialized = true)
        val first = SAnime.create().apply {
            url = "/one"
            title = "Season 1"
        }
        val second = SAnime.create().apply {
            url = "/two"
            title = "Season 2"
        }
        coEvery { source.getAnimeSeasonUpdate(any(), any(), true, true) } returns
            SAnimeSeasonUpdate(SAnime.create(), listOf(first, second))
        coEvery { store.find(7, any()) } returns null
        coEvery { store.save(any()) } answers { firstArg() }
        val calls = mutableListOf<String>()
        coEvery { source.getAnimeEpisodeUpdate(any(), any(), true, true) } coAnswers {
            val anime = firstArg<SAnime>()
            calls += anime.url
            if (anime.url == "/one") error("Offline season")
            SAnimeEpisodeUpdate(anime, emptyList())
        }
        val failure = runCatching { VideoLibrary(store, manager).refresh(parent) }.exceptionOrNull()
        (failure is VideoSeasonRefreshException) shouldBe true
        calls shouldBe listOf("/one", "/two")
        coVerify { store.syncEpisodes(101, emptyList(), true) }
    }

    @Test
    fun `resume initialization fetches only missing seasons before choosing a next episode`() = runTest {
        val parent = title.copy(fetchType = FetchType.Seasons, contentInitialized = true)
        val cached = title.copy(id = 11, url = "/cached", contentInitialized = true, parentId = parent.id)
        val missing = cached.copy(id = 12, url = "/missing", contentInitialized = false)
        coEvery { store.title(parent.id) } returns parent
        coEvery { store.seasons(parent.id) } returns listOf(cached, missing)
        val library = spyk(VideoLibrary(store, manager))
        coEvery { library.refresh(missing) } returns emptyList()
        library.ensureEpisodes(parent)
        coVerify(exactly = 0) { library.refresh(parent) }
        coVerify(exactly = 0) { library.refresh(cached) }
        coVerify(exactly = 1) { library.refresh(missing) }
        coEvery { library.refresh(missing) } throws IllegalStateException("Offline")
        runCatching { library.ensureEpisodes(parent) }.exceptionOrNull()?.message shouldBe "Offline"
    }

    @Test
    fun `cancel releases the updater lock and concurrent requests do not start a second update`() = runTest {
        coEvery { manager.loadInstalled() } returns Unit
        coEvery { store.favorites() } returns listOf(title)
        coEvery { store.episodes(any()) } returns emptyList()
        every { store.recordLibraryUpdate() } returns Unit
        val library = spyk(VideoLibrary(store, manager))
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<List<VideoTitle>>()
        coEvery { library.refresh(title) } coAnswers {
            started.complete(Unit)
            gate.await()
        }
        val update = launch { library.update(VideoLibraryUpdateScope.All) }
        started.await()
        library.isUpdating.value shouldBe true
        val rejected = runCatching { library.update(VideoLibraryUpdateScope.All) }.exceptionOrNull()
        (rejected is VideoLibraryUpdateAlreadyRunning) shouldBe true
        update.cancelAndJoin()
        library.isUpdating.value shouldBe false
        coEvery { library.refresh(title) } returns emptyList()
        library.update(VideoLibraryUpdateScope.All).errors shouldBe emptyList()
        library.isUpdating.value shouldBe false
    }
}
