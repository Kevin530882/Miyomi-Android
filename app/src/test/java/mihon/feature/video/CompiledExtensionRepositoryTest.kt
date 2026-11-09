package mihon.feature.video

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import mihon.data.extension.model.NetworkExtensionStore
import mihon.data.extension.model.NetworkVideoExtensionStore
import mihon.data.extension.model.toAvailableExtensions
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.Test

class CompiledExtensionRepositoryTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val store = ExtensionStore(
        "https://example.org/index.json",
        "Test",
        "Test",
        "a".repeat(64),
        ExtensionStore.Contact("https://example.org", null),
        false,
        null,
    )

    @Test fun `video repositories preserve compiled package metadata for each download format`() {
        for (format in listOf("jar", "dex", "zip")) {
            val list = json.decodeFromString<NetworkVideoExtensionStore.ExtensionList>(
                """
                {"extensions":[{
                  "name":"Test","packageName":"example.video","extensionLib":"17.0",
                  "versionCode":2,"versionName":"17.2","contentWarning":"SAFE","sources":[],
                  "entryClasses":["example.video.Factory"],
                  "resources":{"packageUrl":"https://example.org/test.$format","iconUrl":"",
                  "sha256":"hash","signingCertificate":"certificate","packageSignature":"signature"}
                }]}
                """.trimIndent(),
            )
            val extension = list.toAvailableExtensions(store).single()
            extension.apkUrl shouldBe "https://example.org/test.$format"
            extension.entryClasses shouldBe listOf("example.video.Factory")
            extension.sha256 shouldBe "hash"
            extension.signingCertificate shouldBe "certificate"
            extension.packageSignature shouldBe "signature"
        }
    }

    @Test fun `comic repositories accept compiled package URLs without changing the comic wire layout`() {
        val list = json.decodeFromString<NetworkExtensionStore.ExtensionList>(
            """
            {"extensions":[{
              "name":"Test","packageName":"example.comic","extensionLib":"1.6",
              "versionCode":2,"versionName":"1.6.2","contentWarning":"SAFE","sources":[],
              "entryClasses":["example.comic.Source"],
              "resources":{"dexUrl":"https://example.org/test.dex","iconUrl":"",
              "sha256":"hash","signingCertificate":"certificate","packageSignature":"signature"}
            }]}
            """.trimIndent(),
        )
        val extension = list.toAvailableExtensions(store).single()
        extension.apkUrl shouldBe "https://example.org/test.dex"
        extension.libVersion shouldBe 1.6
        extension.entryClasses shouldBe listOf("example.comic.Source")
    }
}
