package mihon.feature.video

import android.content.Context
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.service.RepositoryIndexService
import mihon.data.extension.service.VideoExtensionStoreService
import mihon.data.extension.service.repositoryBase
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class RepositoryUrlFormsTest {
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
