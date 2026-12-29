package mihon.feature.javascript

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import mihon.data.extension.service.RepositoryContentMismatch
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class JsRepositoryRoutingTest {
    private fun fixture(kind: String) = javaClass.getResourceAsStream("/extensions/shared-$kind-index.json")!!.use {
        it.readBytes().toString(Charsets.UTF_8)
    }

    @Test
    fun `published comic feed is detected with all forty entries and exact IDs`() {
        val entries = JsRepository.parseIfSupported(fixture("comic"))!!
        entries.size shouldBe 40
        entries.all { it.kind == "comic" && it.sourceId.toLong() > 0 } shouldBe true
        JsRepository.requireKind(entries, "comic", "https://repo.example/comic/index.json")
    }

    @Test
    fun `published video feed is detected with both entries`() {
        val entries = JsRepository.parseIfSupported(fixture("video"))!!
        entries.size shouldBe 2
        entries.all { it.kind == "video" } shouldBe true
        JsRepository.requireKind(entries, "video", "https://repo.example/video/index.json")
    }

    @Test
    fun `shared feed entries become normal browse listings split by media kind`() {
        val url = "https://repo.example/shared/index.json"
        val entries = JsRepository.parseIfSupported(fixture("comic"))!! +
            JsRepository.parseIfSupported(fixture("video"))!!
        val saved = listOf(SavedJsRepository(url, entries))

        val comics = JsRepository.availableExtensions(saved, "comic")
        val videos = JsRepository.availableExtensions(saved, "video")

        comics.size shouldBe 40
        videos.size shouldBe 2
        comics.all { it.isJavaScript && it.installPkgName == it.pkgName && it.store.indexUrl == url } shouldBe true
        videos.all { it.isJavaScript && it.sources.single().baseUrl.startsWith("https://") } shouldBe true
    }

    @Test
    fun `native catalogs remain on the native parser path`() {
        listOf(
            """[{"pkg":"eu.kanade.tachiyomi.extension.en.test","apk":"test.apk"}]""",
            """{"meta":{"name":"Native","signingKeyFingerprint":"abc"}}""",
            """{"name":"Native","extensionList":{"extensions":[]}}""",
            """{"extensions":[{"packageName":"native.package","resources":{"apkUrl":"test.apk"}}]}""",
            "\u000a\u0003abc",
            "<html>GitHub repository</html>",
        ).forEach { JsRepository.parseIfSupported(it) shouldBe null }
    }

    @Test
    fun `identified shared catalog with invalid API is rejected without native fallback`() {
        shouldThrow<IllegalArgumentException> {
            JsRepository.parseIfSupported(fixture("video").replace("\"apiVersion\":1", "\"apiVersion\":99"))
        }
    }

    @Test
    fun `wrong media reports the correct destination before repository persistence`() {
        val comic = JsRepository.parseIfSupported(fixture("comic"))!!
        shouldThrow<RepositoryContentMismatch> {
            JsRepository.requireKind(comic, "video", "https://repo.example/comic/index.json")
        }.video shouldBe false
        val video = JsRepository.parseIfSupported(fixture("video"))!!
        shouldThrow<RepositoryContentMismatch> {
            JsRepository.requireKind(video, "comic", "https://repo.example/video/index.json")
        }.video shouldBe true
    }

    @Test
    fun `both shared feed URLs route through the HTTPS download probe`() {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val kind = if (chain.request().url.encodedPath.startsWith("/comic/")) "comic" else "video"
            requests += kind
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(fixture(kind).toResponseBody()).build()
        }.build()
        JsRepository.probe(client, "https://repo.example/comic/index.json")!!.size shouldBe 40
        JsRepository.probe(client, "https://repo.example/video/index.json")!!.size shouldBe 2
        requests shouldBe listOf("comic", "video")
    }

    @Test
    fun `mixed catalog is allowed in both stores while preserving full saved entries`() {
        val entries = JsRepository.parseIfSupported(fixture("comic"))!! +
            JsRepository.parseIfSupported(fixture("video"))!!
        JsRepository.requireKind(entries, "comic", "https://repo.example/index.json")
        JsRepository.requireKind(entries, "video", "https://repo.example/index.json")
        val store = JsRepositoryStore({ null }, {})
        store.save("https://repo.example/index.json", entries)
        store.repositories.value.single().entries.size shouldBe 42
    }
}
