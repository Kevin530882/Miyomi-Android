package mihon.feature.video

import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException

class VideoCatalogPagerTest {
    @Test
    fun `homepage requests fifteen titles while infinite grid batches keep every overflow item`() = runTest {
        val home = VideoCatalogPager(pageSize = 15) { page ->
            AnimesPage(((page - 1) * 8 + 1..page * 8).map(::anime), page < 3)
        }
        home.page(1).animes.map { it.url } shouldBe (1..15).map { "/$it" }
        val grid = VideoCatalogPager(pageSize = 30) { page ->
            AnimesPage(((page - 1) * 20 + 1..minOf(page * 20, 75)).map(::anime), page < 4)
        }
        val results = (1..3).flatMap { grid.page(it).animes }.map { it.url }
        results shouldBe (1..75).map { "/$it" }
        grid.page(3).hasNextPage shouldBe false
    }

    private fun anime(number: Int) = SAnime.create().apply {
        url = "/$number"
        title = "Title $number"
    }

    @Test
    fun `large provider batch is split into tens without dropping overflow or refetching`() = runTest {
        val calls = mutableListOf<Int>()
        val pager = VideoCatalogPager { page ->
            calls += page
            AnimesPage((1..25).map(::anime), false)
        }
        pager.page(1).let {
            it.animes.map { anime -> anime.url } shouldBe (1..10).map { number -> "/$number" }
            it.totalPages shouldBe 3
            it.totalIsExact shouldBe true
            it.hasNextPage shouldBe true
        }
        pager.page(2).animes.map { it.url } shouldBe (11..20).map { "/$it" }
        pager.page(3).let {
            it.animes.map { anime -> anime.url } shouldBe (21..25).map { number -> "/$number" }
            it.hasNextPage shouldBe false
        }
        pager.page(1).animes.size shouldBe 10
        calls shouldBe listOf(1)
    }

    @Test
    fun `small provider batches fill ten results and unknown totals become exact at the end`() = runTest {
        val pager = VideoCatalogPager { page ->
            AnimesPage(((page - 1) * 7 + 1..minOf(page * 7, 23)).map(::anime), page < 4)
        }
        pager.page(1).let {
            it.animes.size shouldBe 10
            it.totalPages shouldBe 2
            it.totalIsExact shouldBe false
        }
        pager.page(2).animes.map { it.url } shouldBe (11..20).map { "/$it" }
        pager.page(3).let {
            it.animes.map { anime -> anime.url } shouldBe listOf("/21", "/22", "/23")
            it.totalPages shouldBe 3
            it.totalIsExact shouldBe true
            it.hasNextPage shouldBe false
        }
    }

    @Test
    fun `lookahead disables Next at an exact ten result boundary`() = runTest {
        val pager = VideoCatalogPager { page ->
            if (page == 1) AnimesPage((1..10).map(::anime), true) else AnimesPage(emptyList(), false)
        }
        pager.page(1).let {
            it.animes.size shouldBe 10
            it.totalPages shouldBe 1
            it.totalIsExact shouldBe true
            it.hasNextPage shouldBe false
        }
    }

    @Test
    fun `failed provider page can be retried without skipping its results`() = runTest {
        var fail = true
        val calls = mutableListOf<Int>()
        val pager = VideoCatalogPager { page ->
            calls += page
            if (page == 2 && fail) throw IOException("temporary error")
            AnimesPage(((page - 1) * 7 + 1..page * 7).map(::anime), page < 2)
        }
        try {
            pager.page(1)
            error("Expected provider failure")
        } catch (_: IOException) {
            fail = false
        }
        pager.page(1).animes.map { it.url } shouldBe (1..10).map { "/$it" }
        calls shouldBe listOf(1, 2, 2)
    }

    @Test
    fun `provider repeating the same page cannot loop forever or duplicate rows`() = runTest {
        val pager = VideoCatalogPager { AnimesPage((1..10).map(::anime), true) }
        pager.page(1).let {
            it.animes.size shouldBe 10
            it.hasNextPage shouldBe false
        }
    }
}
