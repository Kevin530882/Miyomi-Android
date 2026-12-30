package mihon.feature.javascript

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class JsPackageGroupingTest {
    private val group = "miyomi.group." + "a".repeat(24)
    private fun member(id: Long, language: String) = JsRepository.Entry(
        pkg = "miyomi.video.yuzono.s$id", sourceId = id.toString(), name = "MyReadingManga", kind = "video",
        versionCode = 1, apiVersion = 1, packageUrl = "packages/$id.json", packageSha256 = "a".repeat(64),
        packageSize = 100, language = language, nsfw = 1, contentWarning = "NSFW", packageGroup = group,
    )

    @Test
    fun `one upstream package exposes all language sources under one install identity`() {
        val rows = (1L..32L).map { member(it, if (it == 1L) "en" else "language-$it") }
        val available = JsRepository.availableExtensions(
            listOf(SavedJsRepository("https://repo.invalid/video/index.json", rows)),
            "video",
        )
        available.size shouldBe 1
        available.single().pkgName shouldBe group
        available.single().installPkgName shouldBe group
        available.single().sources.map { it.id } shouldBe (1L..32L).toList()
        available.single().lang shouldBe "all"
        available.single().versionCode shouldBe 32
        available.single().size shouldBe 3200
    }

    @Test
    fun `grouping never merges repositories and version increments remain visible`() {
        val rows = listOf(member(1, "en"), member(2, "es").copy(versionCode = 2))
        val listed = JsRepository.availableExtensions(
            listOf(
                SavedJsRepository("https://first.invalid/video/index.json", rows),
                SavedJsRepository("https://second.invalid/video/index.json", rows),
            ),
            "video",
        )
        listed.size shouldBe 2
        listed.map { it.versionCode } shouldBe listOf(3L, 3L)
        listed.map { it.store.indexUrl }.distinct().size shouldBe 2
    }
}
