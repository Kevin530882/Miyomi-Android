package eu.kanade.tachiyomi.extension.util

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.base.ExtensionInstallerPreference
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExtensionInstallerTest {
    @TempDir lateinit var directory: File

    private val store = ExtensionStore(
        "https://example.org/index.pb",
        "Test",
        "Test",
        "a".repeat(64),
        ExtensionStore.Contact("https://example.org", null),
        false,
        null,
    )
    private val extension = Extension.Available(
        "Test", "example.extension", "1.6.2", 2, 1.6, "en",
        ContentWarning.SAFE, emptyList(), "https://github.com/example/extensions/raw/repo/app.apk", "", store,
    )

    private fun installer(scope: kotlinx.coroutines.CoroutineScope): ExtensionInstaller {
        val context = mockk<Context> { every { cacheDir } returns directory }
        val preference = mockk<ExtensionInstallerPreference>()
        val preferences = mockk<BasePreferences> { every { extensionInstaller } returns preference }
        val network = mockk<NetworkHelper>()
        every { network.client } returns OkHttpClient.Builder().addInterceptor { chain ->
            chain.request().url.host shouldBe "raw.githubusercontent.com"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                .body("missing".toResponseBody()).build()
        }.build()
        return ExtensionInstaller(scope, context, preferences, network)
    }

    @Test
    fun `missing APK reports status and URL and leaves no partial file`() = runTest {
        val installer = installer(backgroundScope)
        val step = installer.downloadAndInstall(extension).first { it is InstallStep.Error } as InstallStep.Error
        step.message shouldBe
            "Download failed: HTTP 404 at https://raw.githubusercontent.com/example/extensions/repo/app.apk"
        directory.listFiles().orEmpty().size shouldBe 0
    }

    @Test
    fun `completion of an older attempt cannot remove the replacement attempt's install state`() = runTest {
        val installer = installer(backgroundScope)
        val old = installer.downloadAndInstall(extension)
        val oldCollector = backgroundScope.launch { old.takeWhile { it != InstallStep.Idle }.collect() }
        runCurrent()
        val replacement = installer.downloadAndInstall(extension)
        // Cancel invokes the old flow's onCompletion after the replacement registered its state.
        oldCollector.cancel()
        runCurrent()
        installer.updateInstallStep(extension.pkgName.hashCode().toLong(), InstallStep.Installing)
        replacement.first() shouldBe InstallStep.Installing
    }
}
