package mihon.feature.javascript

import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.source.model.SChapter
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test

class JsSourcesTest {
    private val pkg =
        JsPackage("miyomi.comic.en.test", "900000000000000001", "Test", "comic", "https://example.invalid", "")
    private val host = mockk<JsPackages>()

    @Test
    fun `comic adapter maps catalogs and both page representations`() = runTest {
        every {
            host.call(pkg, "getPopular", JsonPrimitive(1))
        } returns Json.parseToJsonElement(
            """
            {"items":[{"url":"/title","title":"Example"}],"hasNextPage":true}
            """.trimIndent(),
        )
        val source = JsComicSource(pkg, host)
        source.id shouldBe 900000000000000001L
        source.getPopularManga(1).let {
            it.mangas.single().title shouldBe "Example"
            it.hasNextPage shouldBe true
        }
        every {
            host.call(pkg, "getPages", JsonPrimitive("/chapter"))
        } returns Json.parseToJsonElement(
            """
            ["https://example.invalid/1.png",{"url":"https://example.invalid/2.png","headers":{"Referer":"https://example.invalid"}}]
            """.trimIndent(),
        )
        val chapter = SChapter.create().also { it.url = "/chapter" }
        source.getPageList(chapter).map { it.imageUrl } shouldBe
            listOf("https://example.invalid/1.png", "https://example.invalid/2.png")
    }

    @Test
    fun `same chapter slug uses each parent title without changing identity`() = runTest {
        val source = JsComicSource(pkg, host)
        val chapter = SChapter.create().also { it.url = "chapter-1" }
        for (title in listOf("/manga/first/", "/manga/second/")) {
            every {
                host.call(pkg, "getPages", JsonPrimitive("chapter-1"), JsonPrimitive(title))
            } returns Json.parseToJsonElement("""[{"url":"https://example.invalid${title}page.png"}]""")
            source.getPageListWithTitle(chapter, title).single().imageUrl shouldBe
                "https://example.invalid${title}page.png"
            chapter.url shouldBe "chapter-1"
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `video adapter preserves stream headers`() = runTest {
        val videoPackage = pkg.copy(kind = "video")
        every {
            host.call(videoPackage, "getStreams", JsonPrimitive("/episode"))
        } returns Json.parseToJsonElement(
            """
            [{"url":"https://example.invalid/video.m3u8","label":"HD","headers":{"Referer":"https://example.invalid"}}]
            """.trimIndent(),
        )
        val episode = SEpisode.create().also { it.url = "/episode" }
        val stream = JsVideoSource(videoPackage, host).getVideoList(episode).single()
        stream.videoTitle shouldBe "HD"
        stream.headers?.get("Referer") shouldBe "https://example.invalid"
    }
}
