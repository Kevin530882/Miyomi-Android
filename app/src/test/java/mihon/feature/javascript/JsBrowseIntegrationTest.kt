package mihon.feature.javascript

import eu.kanade.domain.extension.interactor.GetExtensionsByType
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Test

class JsBrowseIntegrationTest {
    private val url = "https://raw.githubusercontent.com/Kevin530882/Miyomi-Extensions/main/comic/index.json"
    private val entry = JsRepository.Entry(
        "miyomi.comic.test.source", "9223372036854775807", "Test JS comic", "comic", 2, 1,
        "packages/test.json", "a".repeat(64), 123, nsfw = 0, baseUrl = "https://source.example",
    )
    private val listing = JsRepository.availableExtensions(
        listOf(SavedJsRepository(url, listOf(entry))),
        "comic",
    ).single()

    private fun loaded(version: Long = 1, update: Boolean = false) = Extension.Loaded(
        name = entry.name,
        pkgName = entry.pkg,
        versionName = version.toString(),
        versionCode = version,
        libVersion = 1.6,
        lang = "en",
        contentWarning = ContentWarning.SAFE,
        isShared = false,
        signatures = emptyList(),
        pkgFactory = null,
        sources = emptyList(),
        hasUpdate = update,
        store = listing.store,
        isJavaScript = true,
        sourceRepositoryUrl = url,
    )

    private fun catalog(
        installed: List<Extension.Loaded>,
        available: Extension.Available = listing,
    ) = GetExtensionsByType(
        mockk<SourcePreferences> {
            every { enabledLanguages.changes() } returns flowOf(setOf("en"))
            every { enabledContentWarnings.get() } returns ContentWarning.entries.toSet()
        },
        mockk<ExtensionManager> {
            every { loadedExtensionsFlow } returns flowOf(installed)
            every { notLoadedExtensionsFlow } returns flowOf(emptyList())
            every { availableExtensionsFlow } returns MutableStateFlow(listOf(available))
        },
    )

    @Test
    fun `multi source shared package stays one install row with its complete language source set`() = runTest {
        val group = listing.copy(
            pkgName = "miyomi.group." + "a".repeat(24),
            sourcePkgName = "miyomi.group." + "a".repeat(24),
            lang = "all",
            sources = listOf(listing.sources.single(), listing.sources.single().copy(id = 2, lang = "es")),
        )
        val rows = catalog(emptyList(), group).subscribe().first().available
        rows.size shouldBe 1
        rows.single().installPkgName shouldBe group.pkgName
        rows.single().sources.map { it.id } shouldBe listOf(Long.MAX_VALUE, 2L)
    }

    @Test
    fun `normal browse source row keeps the real package ID for installation`() = runTest {
        val result = catalog(emptyList()).subscribe().first()
        val row = result.available.single()
        row.pkgName shouldBe "${entry.pkg}-${entry.sourceId}"
        row.installPkgName shouldBe entry.pkg
        row.sources.single().id shouldBe Long.MAX_VALUE
        row.isJavaScript shouldBe true
    }

    @Test
    fun `installed JS updates appear once in Updates rather than also in Available`() = runTest {
        val result = catalog(listOf(loaded(update = true))).subscribe().first()
        result.updates.map { it.pkgName } shouldBe listOf(entry.pkg)
        result.available shouldBe emptyList()
    }

    @Test
    fun `installed current JS version stays in Installed without offering Install again`() = runTest {
        val result = catalog(listOf(loaded(version = 2))).subscribe().first()
        result.loaded.map { it.pkgName } shouldBe listOf(entry.pkg)
        result.available shouldBe emptyList()
        result.updates shouldBe emptyList()
    }

    @Test
    fun `JS updates pin their origin and cannot use a native signing identity`() {
        val installed = loaded()
        val other = listing.copy(
            versionCode = 99,
            store = listing.store.copy(indexUrl = "https://other.example/index.json"),
        )
        installed.findUpdate(listOf(other, listing)) shouldBe listing
        installed.findUpdate(listOf(listing.copy(isJavaScript = false))) shouldBe null
        installed.signatures shouldBe emptyList()
        listing.store.signingKey.startsWith("javascript:") shouldBe true
        listing.store.signingKey.matches(Regex("[a-fA-F0-9]{64}")) shouldBe false
    }

    @Test
    fun `old saved catalogues without optional browse metadata survive restart`() {
        val old = """{"version":1,"repositories":[{"indexUrl":"$url","entries":[{
            "pkg":"${entry.pkg}","sourceId":"${entry.sourceId}","name":"Legacy", "kind":"comic",
            "versionCode":1,"apiVersion":1,"packageUrl":"packages/test.json",
            "packageSha256":"${entry.packageSha256}","packageSize":123,"nsfw":0}]}]}"""
        val store = JsRepositoryStore({ old }, {})
        store.loadError shouldBe null
        val saved = store.repositories.value.single()
        saved.entries.single().sourceId shouldBe entry.sourceId
        JsRepository.availableExtensions(listOf(saved), "comic").single().installPkgName shouldBe entry.pkg
    }

    @Test
    fun `repository card and Browse rows retain the published repository name after restart`() {
        val raw = javaClass.getResourceAsStream("/extensions/shared-comic-index.json")!!.use {
            it.readBytes().toString(Charsets.UTF_8)
        }
        val repository = JsRepository.parseRepositoryIfSupported(raw, url)!!
        repository.name shouldBe "Miyomi comic local candidates"
        var saved: String? = null
        JsRepositoryStore({ saved }, { saved = it }).save(url, repository.entries, repository.name)
        val restored = JsRepositoryStore({ saved }, {}).repositories.value
        val store = JsRepository.availableExtensions(restored, "comic").first().store
        store.name shouldBe repository.name
        store.contact.website shouldBe "https://github.com/Kevin530882/Miyomi-Extensions"
    }
}
