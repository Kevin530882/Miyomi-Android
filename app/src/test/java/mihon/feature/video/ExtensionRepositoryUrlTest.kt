package mihon.feature.video

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.service.ExtensionStoreService
import mihon.data.extension.service.RepositoryIndexService
import mihon.data.extension.service.VideoExtensionStoreService
import mihon.data.extension.service.extensionResourceUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class ExtensionRepositoryUrlTest {
    private val key = "a".repeat(64)
    private val network = mockk<NetworkHelper>()
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    init {
        every { network.client } returns OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when {
                request.url.host != "raw.githubusercontent.com" -> null
                request.url.encodedPath.endsWith("repo.json") ->
                    """{"meta":{"name":"Test","website":"https://example.org","signingKeyFingerprint":"$key"}}"""
                request.url.encodedPath.endsWith("index.min.json") ->
                    """[
                    {"name":"Comic","pkg":"eu.kanade.tachiyomi.extension.en.test","apk":"comic.apk","lang":"en","code":1,"version":"1.6.1"},
                    {"name":"Video","pkg":"eu.kanade.tachiyomi.animeextension.en.test","apk":"video.apk","lang":"en","code":1,"version":"14.1"}
                ]"""
                else -> null
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200).message("Test")
                .body(body.orEmpty().toResponseBody()).build()
        }.build()
    }

    @Test
    fun `all reported github raw routes use the same direct file without changing branch or path`() {
        listOf("Secozzi/aniyomi-extensions", "yuzono/anime-repo", "keiyoushi/extensions").forEach { repo ->
            extensionResourceUrl("https://github.com/$repo/raw/repo/index.pb") shouldBe
                "https://raw.githubusercontent.com/$repo/repo/index.pb"
        }
        val direct = "https://raw.githubusercontent.com/example/extensions/repo/index.pb"
        extensionResourceUrl(direct) shouldBe direct
        listOf(
            "https://example.org/raw/repo/index.pb",
            "https://github.com/example/extensions/releases/download/v1/app.apk",
            "https://github.com.evil.example/a/b/raw/repo/index.pb",
        ).forEach { url ->
            extensionResourceUrl(url) shouldBe url
        }
    }

    @Test
    fun `comic and video legacy repository discovery bypass a failing github redirect`() = runTest {
        val url = "https://github.com/example/extensions/raw/repo/index.min.json"
        val indexes = RepositoryIndexService(network, json, mockk())
        val comic = ExtensionStoreService(network, json, ProtoBuf, indexes)
        val video = VideoExtensionStoreService(network, json, ProtoBuf, indexes)
        val comicStore = comic.fetch(url).getOrThrow()
        val videoStore = video.fetch(url).getOrThrow()
        comicStore.indexUrl shouldBe "https://raw.githubusercontent.com/example/extensions/repo/index.min.json"
        videoStore.indexUrl shouldBe comicStore.indexUrl
        comicStore.signingKey shouldBe key
        videoStore.signingKey shouldBe key
        // Existing saved URLs also use the direct host even before metadata is persisted again.
        val saved = comicStore.copy(indexUrl = "https://github.com/example/extensions/raw/repo/repo.json")
        comic.getExtensions(saved).getOrThrow().single().pkgName shouldBe "eu.kanade.tachiyomi.extension.en.test"
        video.getExtensions(saved).getOrThrow().single().pkgName shouldBe "eu.kanade.tachiyomi.animeextension.en.test"
    }
}
