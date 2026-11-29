package mihon.feature.video

import android.content.Context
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
import mihon.data.extension.service.repositoryBase
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class RepositoryUrlFormsTest {
    @Test
    fun `a Comics protobuf store added as Videos reports the correct content type`() = runTest {
        val bytes = javaClass.getResourceAsStream("/extensions/keiyoushi-madara.pb.gz")!!.use { it.readBytes() }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { this@mockk.client } returns client }
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val service =
            VideoExtensionStoreService(network, json, ProtoBuf, RepositoryIndexService(network, json, mockk()))
        val fetched = service.fetch("https://repo.example/index.pb")
        val failure = fetched.exceptionOrNull() ?: service.getExtensions(fetched.getOrThrow()).exceptionOrNull()
        failure?.javaClass shouldBe mihon.data.extension.service.RepositoryContentMismatch::class.java
        (failure as mihon.data.extension.service.RepositoryContentMismatch).video shouldBe false
    }

    @Test
    fun `real Keiyoushi gzip protobuf preserves package version and absolute release URL`() = runTest {
        val bytes = javaClass.getResourceAsStream("/extensions/keiyoushi-madara.pb.gz")!!.use { it.readBytes() }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { this@mockk.client } returns client }
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val indexes = RepositoryIndexService(network, json, mockk())
        val service = ExtensionStoreService(network, json, ProtoBuf, indexes)
        val store = service.fetch("https://repo.example/index.pb").getOrThrow()
        store.name shouldBe "Keiyoushi"
        val entry = service.getExtensions(store).getOrThrow().single()
        entry.pkgName shouldBe "eu.kanade.tachiyomi.extension.en.madarascans"
        entry.versionName shouldBe "1.6.7"
        entry.libVersion shouldBe 1.6
        entry.apkUrl.startsWith("https://github.com/keiyoushi/extensions/releases/download/") shouldBe true
        entry.sources.single().lang shouldBe "en"
    }

    @Test
    fun `explicit legacy stub follows repo metadata to the real catalog for both media types`() = runTest {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            requests += path
            val body = when (path) {
                "/index.min.json" -> "[]"
                "/repo.json" -> """{"index_v2":"https://repo.example/index.json","meta":{"name":"Real store","website":"https://example.org","signingKeyFingerprint":"${"a".repeat(
                    64,
                )}"}}"""
                "/index.json" -> """{"name":"Real store","badgeLabel":"REAL","signingKey":"${"a".repeat(
                    64,
                )}","contact":{"website":"https://example.org"},"extensionList":{"extensions":[]}}"""
                else -> error("Unexpected request: $path")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { this@mockk.client } returns client }
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val indexes = RepositoryIndexService(network, json, mockk())
        val url = "https://repo.example/index.min.json"
        ExtensionStoreService(network, json, ProtoBuf, indexes).fetch(url).getOrThrow().isLegacy shouldBe false
        VideoExtensionStoreService(network, json, ProtoBuf, indexes).fetch(url).getOrThrow().isLegacy shouldBe false
        requests.count { it == "/index.json" } shouldBe 2
    }

    private val base = "https://raw.githubusercontent.com/example/extensions/main"
    private val index = """[{"name":"Test","pkg":"eu.kanade.tachiyomi.animeextension.en.test","apk":"test.apk",
        "lang":"en","code":1,"version":"16.1","sources":[]}]"""
    private val metadata = """{"index_v2":null,"meta":{"name":"Test repo","website":"https://example.org",
        "shortName":null,"signingKeyFingerprint":"${"a".repeat(64)}"}}"""

    @Test
    fun `full index base raw and GitHub default or named branch resolve and validate`() = runTest {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val body = when {
                chain.request().url.host == "api.github.com" -> """{"default_branch":"main"}"""
                path.endsWith("repo.json") -> metadata
                path.endsWith("index.min.json") || path.endsWith("index.json") -> index
                else -> error("Unexpected index request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val network = mockk<NetworkHelper> { every { this@mockk.client } returns client }
        val context = mockk<Context>()
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val indexes = RepositoryIndexService(network, json, context)
        val service = VideoExtensionStoreService(network, json, ProtoBuf, indexes)
        listOf(
            "$base/index.min.json",
            "$base/index.json",
            base,
            "$base/",
            "https://github.com/example/extensions",
            "https://github.com/example/extensions/tree/main",
        ).forEach { url ->
            val store = service.fetch(url).getOrThrow()
            repositoryBase(store.indexUrl) shouldBe base
            store.name shouldBe "Test repo"
            service.getExtensions(store).getOrThrow().single().apkUrl shouldBe "$base/apk/test.apk"
        }
    }
}
