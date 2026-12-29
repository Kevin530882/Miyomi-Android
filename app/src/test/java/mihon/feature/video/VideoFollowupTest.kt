package mihon.feature.video

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mihon.data.extension.service.VideoExtensionStoreService
import mihon.domain.extension.model.ContentWarning
import mihon.feature.javascript.JsPackage
import mihon.feature.javascript.JsPackages
import mihon.feature.javascript.JsRepository
import mihon.feature.javascript.SavedJsRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class VideoFollowupTest {
    @TempDir
    lateinit var directory: File

    private val repository = VideoRepository(
        "https://example.com/repo.json",
        "Test",
        "a".repeat(64),
        "https://example.com",
        false,
        "https://example.com/extensions.json",
    )

    private fun manager(
        service: VideoExtensionStoreService,
        scope: kotlinx.coroutines.CoroutineScope,
        scriptsOverride: JsPackages? = null,
        contentWarnings: Set<ContentWarning> = ContentWarning.entries.toSet(),
    ): VideoExtensionManager {
        val preferences = mockk<SharedPreferences> {
            every { getString("repositories", any()) } returns Json.encodeToString(listOf(repository))
            every { getStringSet(any(), any()) } returns emptySet()
            every { getLong("last_used_source", -1L) } returns -1L
        }
        val packageManager = mockk<PackageManager> {
            every { getInstalledPackages(any<Int>()) } returns emptyList()
        }
        val context = mockk<Context> {
            every { getSharedPreferences(any(), any()) } returns preferences
            every { filesDir } returns directory
            every { this@mockk.packageManager } returns packageManager
        }
        val sources = mockk<SourcePreferences> {
            every { enabledContentWarnings.get() } returns contentWarnings
        }
        val scripts = scriptsOverride ?: mockk<JsPackages> {
            every { packages } returns
                kotlinx.coroutines.flow.MutableStateFlow(emptyList<JsPackage>())
            every { repositories } returns
                kotlinx.coroutines.flow.MutableStateFlow(emptyList<SavedJsRepository>())
            every { availableExtensions(any()) } returns emptyList()
            coEvery { refreshRepositories() } returns emptyList()
        }
        return VideoExtensionManager(context, service, mockk(), Json, sources, scope, scripts)
    }

    private fun service() = mockk<VideoExtensionStoreService> {
        coEvery { fetch(repository.indexUrl) } returns Result.success(repository.toStore())
        coEvery { getExtensions(any()) } returns Result.success(emptyList())
    }

    @Test
    fun `normal video extension uninstall also removes a JavaScript package`() = runTest {
        val pkg = JsPackage(
            "miyomi.video.en.test",
            "900000000000000001",
            "Test JS",
            "video",
            "https://example.invalid",
            "",
        )
        val state = kotlinx.coroutines.flow.MutableStateFlow(listOf(pkg))
        val scripts = mockk<JsPackages> {
            every { packages } returns state
            every { repositories } returns
                kotlinx.coroutines.flow.MutableStateFlow(emptyList<SavedJsRepository>())
            every { remove(pkg) } answers { state.value = emptyList() }
        }
        val manager = manager(service(), backgroundScope, scripts)
        manager.loadInstalled()
        manager.installed.value.single().pkg shouldBe pkg.pkg
        manager.uninstall(pkg.pkg)
        manager.installed.value shouldBe emptyList()
    }

    @Test
    fun `available extensions load once including a cached empty catalog and refresh explicitly`() = runTest {
        val service = service()
        val manager = manager(service, backgroundScope)
        manager.ensureAvailableLoaded()
        manager.catalogState.value shouldBe VideoExtensionCatalogState(loaded = true)
        manager.ensureAvailableLoaded()
        coVerify(exactly = 1) { service.getExtensions(any()) }
        manager.refresh()
        coVerify(exactly = 2) { service.getExtensions(any()) }
    }

    @Test
    fun `shared video extension appears in browse and uses the JavaScript installer`() = runTest {
        val indexUrl = "https://repo.example/video/index.json"
        val entry = JsRepository.Entry(
            pkg = "miyomi.video.test.source",
            sourceId = "900000000000000002",
            name = "Test JS Video",
            kind = "video",
            versionCode = 2,
            apiVersion = 1,
            packageUrl = "packages/test.json",
            packageSha256 = "a".repeat(64),
            packageSize = 1,
            nsfw = 0,
            baseUrl = "https://example.invalid",
        )
        val listing = JsRepository.availableExtensions(
            listOf(SavedJsRepository(indexUrl, listOf(entry))),
            "video",
        ).single()
        val scripts = mockk<JsPackages> {
            every { packages } returns
                kotlinx.coroutines.flow.MutableStateFlow(emptyList<JsPackage>())
            every { repositories } returns
                kotlinx.coroutines.flow.MutableStateFlow(listOf(SavedJsRepository(indexUrl, listOf(entry))))
            every { availableExtensions("video") } returns listOf(listing)
            coEvery { refreshRepositories() } returns emptyList()
            coEvery { installRepositoryPackage(indexUrl, entry.pkg, "video") } just Runs
        }
        val manager = manager(service(), backgroundScope, scripts)

        manager.ensureAvailableLoaded()
        manager.available.value shouldBe listOf(listing)
        manager.install(listing)

        coVerify(exactly = 1) { scripts.installRepositoryPackage(indexUrl, entry.pkg, "video") }
    }

    @Test
    fun `shared video listings respect the same content filters after refresh`() = runTest {
        val entry = JsRepository.Entry(
            "miyomi.video.restricted", "900000000000000003", "Restricted", "video", 1, 1,
            "packages/restricted.json", "a".repeat(64), 123, nsfw = 1, baseUrl = "https://source.example",
        )
        val saved = listOf(SavedJsRepository("https://repo.example/index.json", listOf(entry)))
        val listing = JsRepository.availableExtensions(saved, "video").single()
        val scripts = mockk<JsPackages> {
            every { packages } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList<JsPackage>())
            every { repositories } returns kotlinx.coroutines.flow.MutableStateFlow(saved)
            every { availableExtensions("video") } returns listOf(listing)
            coEvery { refreshRepositories() } returns emptyList()
        }
        val manager = manager(service(), backgroundScope, scripts, setOf(ContentWarning.SAFE))
        manager.ensureAvailableLoaded()
        manager.available.value shouldBe emptyList()
    }

    @Test
    fun `first load exposes loading deduplicates callers and failures can retry`() = runTest {
        val service = service()
        val gate = CompletableDeferred<Unit>()
        coEvery { service.getExtensions(any()) } coAnswers {
            gate.await()
            Result.failure(IOException("Offline"))
        }
        val manager = manager(service, backgroundScope)
        val first = async { manager.ensureAvailableLoaded() }
        runCurrent()
        manager.catalogState.value.loading shouldBe true
        gate.complete(Unit)
        first.await()
        manager.catalogState.value shouldBe VideoExtensionCatalogState()
        manager.errors.value.isNotEmpty() shouldBe true
        val extension = mockk<Extension.Available> {
            every { libVersion } returns 14.0
            every { contentWarning } returns ContentWarning.SAFE
        }
        coEvery { service.getExtensions(any()) } returns Result.success(listOf(extension))
        val retry = async { manager.ensureAvailableLoaded() }
        val concurrent = async { manager.ensureAvailableLoaded() }
        retry.await()
        concurrent.await()
        manager.available.value shouldBe listOf(extension)
        manager.catalogState.value shouldBe VideoExtensionCatalogState(loaded = true)
        manager.errors.value shouldBe emptyList()
        coVerify(exactly = 2) { service.getExtensions(any()) }
    }

    @Test
    fun `video updates ignore duplicate refreshes and release their running state on cancellation`() = runTest {
        val store = mockk<VideoStore> { io.mockk.every { recordLibraryUpdate() } returns Unit }
        val extensions = mockk<VideoExtensionManager> { coEvery { loadInstalled() } returns Unit }
        val gate = CompletableDeferred<List<VideoTitle>>()
        coEvery { store.favorites() } coAnswers { gate.await() }
        val library = VideoLibrary(store, extensions)
        val update = async { library.update(VideoLibraryUpdateScope.All) }
        runCurrent()
        library.isUpdating.value shouldBe true
        val duplicate = runCatching { library.update(VideoLibraryUpdateScope.All) }.exceptionOrNull()
        (duplicate is VideoLibraryUpdateAlreadyRunning) shouldBe true
        coVerify(exactly = 1) { store.favorites() }
        update.cancelAndJoin()
        io.mockk.verify(exactly = 0) { store.recordLibraryUpdate() }
        library.isUpdating.value shouldBe false
        coEvery { store.favorites() } returns emptyList()
        library.update(VideoLibraryUpdateScope.All).errors shouldBe emptyList()
        io.mockk.verify(exactly = 1) { store.recordLibraryUpdate() }
        library.isUpdating.value shouldBe false
    }

    @Test
    fun `hero metadata contains at most three genres without type year or synopsis`() {
        val title =
            VideoTitle(
                sourceId = 1,
                url = "/film",
                title = "Film",
                genre = "Movie, Action, Drama, Mystery, Extra",
                description = "Stars and a synopsis stay off the hero",
                memo = JsonObject(mapOf("year" to JsonPrimitive("2024"))),
            )
        videoHeroMetadata(title) shouldBe "Action \u2022 Drama \u2022 Mystery"
        videoHeroMetadata(
            title.copy(genre = null, memo = JsonObject(mapOf("year" to JsonPrimitive("unknown")))),
        ) shouldBe ""
        videoHeroMetadata(
            title.copy(
                genre = null,
                memo = JsonObject(emptyMap()),
                fetchType = eu.kanade.tachiyomi.animesource.model.FetchType.Seasons,
            ),
        ) shouldBe ""
    }
}
