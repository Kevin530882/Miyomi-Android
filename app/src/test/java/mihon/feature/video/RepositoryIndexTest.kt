package mihon.feature.video

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import mihon.data.extension.model.NetworkVideoExtensionStore
import mihon.data.extension.service.RepositoryContentMismatch
import mihon.data.extension.service.parseLegacyRepository
import mihon.data.extension.service.readRepositoryJson
import mihon.data.extension.service.repositoryBase
import mihon.data.extension.service.repositoryContent
import mihon.data.extension.service.repositoryFormat
import mihon.domain.extension.model.ExtensionStore
import okio.Buffer
import org.junit.jupiter.api.Test

class RepositoryIndexTest {
    @Test
    fun `modern JSON skips a broken entry and preserves exact numeric and string source ids`() {
        val valid = """{"name":"Test","packageName":"eu.kanade.tachiyomi.animeextension.en.test",
            "resources":{"apkUrl":"https://example.org/test.apk","jarUrl":"https://example.org/test.jar"},
            "extensionLib":"16",
            "versionCode":"1","versionName":"16.1","contentWarning":"CONTENT_WARNING_SAFE",
            "sources":[{"id":"9223372036854775806","name":"Test","language":"en","homeUrl":"not a URL"},
            {"id":9223372036854775805,"name":"Other","language":"en"}],"unknown":true}"""
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val badLibrary = valid.replace("\"extensionLib\":\"16\"", "\"extensionLib\":\"broken\"")
        val list = readRepositoryJson<NetworkVideoExtensionStore.ExtensionList>(
            Buffer().writeUtf8("""{"extensions":[$valid,{},$badLibrary]}"""),
            json,
            video = true,
        )
        list.extensions.size shouldBe 1
        list.extensions.single().sources.map { it.id } shouldBe listOf(Long.MAX_VALUE - 1, Long.MAX_VALUE - 2)
        list.extensions.single().resources.iconUrl shouldBe ""
        list.extensions.single().resources.apkUrl shouldBe "https://example.org/test.apk"
        val comics = readRepositoryJson<mihon.data.extension.model.NetworkExtensionStore.ExtensionList>(
            Buffer().writeUtf8("""{"extensions":[$valid]}"""),
            json,
            video = false,
        )
        comics.extensions.single().resources.apkUrl shouldBe "https://example.org/test.apk"
    }

    @Test
    fun `whitespace JSON is accepted without dropping the leading protobuf field tag`() {
        val binary = byteArrayOf(10, 8, 75, 101, 105, 121, 111, 117, 115, 104)
        val protobuf = Buffer().write(binary)
        repositoryFormat(protobuf, Json) shouldBe 10.toByte()
        protobuf.readByteArray().toList() shouldBe binary.toList()
        val json = Buffer().writeUtf8(" \n\t[]")
        repositoryFormat(json, Json) shouldBe '['.code.toByte()
        json.readUtf8() shouldBe "[]"
    }
    private val store = ExtensionStore(
        "https://raw.githubusercontent.com/example/extensions/main/index.min.json",
        "Example",
        "Example",
        "key",
        ExtensionStore.Contact("", null),
        true,
        null,
    )
    private fun entry(id: String, pkg: String = "eu.kanade.tachiyomi.animeextension.all.test") = """
        {"name":"Aniyomi: Test","pkg":"$pkg","apk":"test.apk","lang":"all","code":11014,
        "version":"16.11014","unknown":true,"icon":"https://example.org/icon.png","size":123,
        "sources":[{"name":"Test","lang":"all","id":$id,"baseUrl":"not a site"}]}
    """.trimIndent()

    @Test
    fun `legacy arrays retain exact numeric and string Long ids and skip malformed entries`() {
        val extensions =
            parseLegacyRepository(
                Json,
                "[${entry("5181466391484419844")},{},${entry("\"5181466391484419845\"")}]",
                store,
            )
        extensions.map { it.sources.single().id } shouldBe listOf(5181466391484419844L, 5181466391484419845L)
        extensions.first().apply {
            name shouldBe "Test"
            libVersion shouldBe 16.0
            apkUrl shouldBe "https://raw.githubusercontent.com/example/extensions/main/apk/test.apk"
            iconUrl shouldBe "https://example.org/icon.png"
            size shouldBe 123L
            sources.single().baseUrl shouldBe "not a site"
        }
    }

    @Test
    fun `base and both index names have the same repository identity`() {
        val base = "https://raw.githubusercontent.com/example/extensions/main"
        listOf(base, "$base/", "$base/index.json", "$base/index.min.json", "$base/repo.json", "$base/index.pb")
            .forEach { repositoryBase(it) shouldBe base }
    }

    @Test
    fun `wrong content type is rejected and supported APIs are explicit`() {
        val extensions = parseLegacyRepository(Json, "[${entry("1")}]", store)
        shouldThrow<RepositoryContentMismatch> { repositoryContent(extensions, false, store.indexUrl) }.video shouldBe
            true
        listOf(14.0, 16.0, 17.0).forEach { extensions.first().copy(libVersion = it).isCompatible shouldBe true }
        extensions.first().copy(libVersion = 18.0).isCompatible shouldBe false
    }
}
