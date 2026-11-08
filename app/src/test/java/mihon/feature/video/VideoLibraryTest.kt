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
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test

class VideoLibraryTest {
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
    fun `parent season refresh retains a saved season's categories and membership`() = runTest {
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
        refreshed.favorite shouldBe true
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
}
