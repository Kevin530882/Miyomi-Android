package mihon.feature.javascript

import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class JsHostCompatibilityTest {
    @Test
    fun `tile descriptors survive URL fragments and reject partial permutations`() {
        val transform = JsImageTiles("tiles", 2, 2, listOf(3, 0, 2, 1))
        JsImageTiles.fromFragment(transform.fragment()) shouldBe transform
        val url = "https://fixture.invalid/image.png".toHttpUrl().newBuilder().fragment(transform.fragment()).build()
        JsImageTiles.fromFragment(url.fragment) shouldBe transform
        JsImageTiles.fromFragment("ordinary-fragment") shouldBe null
        for (json in listOf(
            """{"type":"tiles","columns":2,"rows":1,"tiles":[0,0]}""",
            """{"type":"tiles","columns":0,"rows":1,"tiles":[]}""",
            """{"type":"script","columns":1,"rows":1,"tiles":[0]}""",
        )) {
            shouldThrow<IllegalArgumentException> { Json.decodeFromString<JsImageTiles>(json) }
        }
    }

    @Test
    fun `page transform follows page identity through reader cache copies`() = runTest {
        val pkg = JsPackage("miyomi.comic.fixture", "123", "Fixture", "comic", "https://fixture.invalid", "")
        val host = mockk<JsPackages>()
        every { host.call(pkg, "getPages", JsonPrimitive("chapter-1"), JsonPrimitive("/title")) } returns
            Json.parseToJsonElement(
                """[{
                "url":"https://fixture.invalid/page.png","headers":{"Referer":"https://fixture.invalid/title"},
                "imageTransform":{"type":"tiles","columns":2,"rows":1,"tiles":[1,0]}
            }]""",
            )
        val source = JsComicSource(pkg, host)
        val page = source.getPageListWithTitle(SChapter.create().also { it.url = "chapter-1" }, "/title").single()
        val copy = Page(page.index, page.url, page.imageUrl)
        val method = source.javaClass.getDeclaredMethod("imageRequest", Page::class.java)
        method.isAccessible = true
        val request = method.invoke(source, copy) as okhttp3.Request
        request.url.toString() shouldBe "https://fixture.invalid/page.png"
        request.tag(JsImageTiles::class.java)!!.tiles shouldBe listOf(1, 0)
        request.header("Referer") shouldBe "https://fixture.invalid/title"
        copy.url shouldBe "chapter-1"
    }

    @Test
    fun `catalogue scanner preserves unicode escapes and rejects malformed tails`() {
        val rows = mutableListOf<String>()
        JsCreatorCatalogue.visit(
            """[{
            "id":"a","name":"Fixture \"quoted\" } 雪","service":"onlyfans","extra":[{"nested":true}]
        }]""".byteInputStream(),
        ) { row, _ -> rows += row.text("name") }
        rows shouldBe listOf("Fixture \"quoted\" } 雪")
        for (data in listOf("[{}]", "[] trailing", "[{", "[null]", "[{},]")) {
            shouldThrow<IllegalArgumentException> { JsCreatorCatalogue.visit(data.byteInputStream()) { _, _ -> } }
        }
    }

    @Test
    fun `large catalogue stays on disk and returns stable sorted pages`(@TempDir directory: File) {
        val payload = buildString {
            append('[')
            for (index in 0 until 20_000) {
                if (index > 0) append(',')
                append("""{"id":"$index","name":"Fixture $index","service":"onlyfans","favorited":$index,""")
                append(""""updated":$index,"unused":"${"x".repeat(200)}"}""")
            }
            append(']')
        }
        (payload.toByteArray().size > 4 * 1024 * 1024) shouldBe true
        var calls = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val catalogue = JsCreatorCatalogue(directory, client)
        val first = catalogue.query("fixture", "https://catalogue.invalid/creators", "", 1, "popular")
        first["items"]!!.jsonArray.size shouldBe 50
        first["items"]!!.jsonArray.first().toString().contains("19999") shouldBe true
        val second = catalogue.query("fixture", "https://catalogue.invalid/creators", "", 2, "popular")
        second["items"]!!.jsonArray.first().toString().contains("19949") shouldBe true
        calls shouldBe 1
        catalogue.query(
            "fixture",
            "https://catalogue.invalid/creators",
            "missing",
            1,
            "updated",
        )["items"]!!.jsonArray.size shouldBe
            0
        directory.listFiles()!!.single().length() shouldBe payload.toByteArray().size.toLong()
    }

    @Test
    fun `invalid refreshed catalogue does not overwrite previously cached bytes`(@TempDir directory: File) {
        var payload = """[{"id":"a","name":"Fixture","service":"onlyfans"}]"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(payload.toResponseBody()).build()
        }.build()
        val catalogue = JsCreatorCatalogue(directory, client)
        catalogue.query("fixture", "https://catalogue.invalid/creators", "", 1, "popular")
        val cached = directory.listFiles()!!.single()
        val previous = cached.readText()
        cached.setLastModified(1L)
        payload = "bad response"
        shouldThrow<IllegalArgumentException> {
            catalogue.query("fixture", "https://catalogue.invalid/creators", "", 1, "popular")
        }
        cached.readText() shouldBe previous
        directory.listFiles()!!.size shouldBe 1
    }

    @Test
    fun `stream adapter carries external captions and audio without dropping headers`() = runTest {
        val pkg = JsPackage("miyomi.video.fixture", "123", "Fixture", "video", "https://fixture.invalid", "")
        val host = mockk<JsPackages>()
        every { host.call(pkg, "getStreams", JsonPrimitive("/episode")) } returns Json.parseToJsonElement(
            """[{
                "url":"https://fixture.invalid/master.m3u8","headers":{"Referer":"https://fixture.invalid/"},
                "subtitles":[{"url":"https://fixture.invalid/en.vtt","label":"English"}],
                "audioTracks":[{"url":"https://fixture.invalid/audio.m3u8","language":"Japanese"}]
            }]""",
        )
        val stream = JsVideoSource(pkg, host).getVideoList(SEpisode.create().also { it.url = "/episode" }).single()
        stream.subtitleTracks.single().lang shouldBe "English"
        stream.audioTracks.single().lang shouldBe "Japanese"
        stream.headers!!["Referer"] shouldBe "https://fixture.invalid/"
    }
}
