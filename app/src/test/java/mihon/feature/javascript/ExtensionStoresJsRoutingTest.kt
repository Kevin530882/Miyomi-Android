package mihon.feature.javascript

import android.content.Context
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresViewModel
import eu.kanade.tachiyomi.extension.ExtensionManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mihon.domain.extension.interactor.AddExtensionStore
import mihon.domain.extension.interactor.GetExtensionStores
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExtensionStoresJsRoutingTest {
    @Test
    fun `comic store add uses JS persistence instead of the native parser`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val js = mockk<JsPackages>()
            val native = mockk<AddExtensionStore>()
            val extensions = mockk<ExtensionManager>(relaxed = true)
            val stores = mockk<GetExtensionStores> { every { subscribe() } returns flowOf(emptyList()) }
            val url = "https://repo.example/comic/index.json"
            coEvery { js.trySaveRepository(url, "comic") } returns true
            val viewModel = ExtensionStoresViewModel(
                stores,
                native,
                mockk(),
                mockk(),
                extensions,
                mockk<Context>(),
                mockk(),
                js,
            )
            viewModel.createRepo(url)
            coVerify(exactly = 1) { js.trySaveRepository(url, "comic") }
            coVerify(exactly = 0) { native(any()) }
            coVerify(exactly = 0) { extensions.findAvailableExtensions() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `comic store preserves native repository handling for non JS feeds`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val js = mockk<JsPackages>()
            val native = mockk<AddExtensionStore>()
            val extensions = mockk<ExtensionManager>(relaxed = true)
            val stores = mockk<GetExtensionStores> { every { subscribe() } returns flowOf(emptyList()) }
            val url = "https://repo.example/index.pb"
            coEvery { js.trySaveRepository(url, "comic") } returns false
            coEvery { native(url) } returns Result.success(Unit)
            val viewModel = ExtensionStoresViewModel(
                stores,
                native,
                mockk(),
                mockk(),
                extensions,
                mockk<Context>(),
                mockk(),
                js,
            )
            viewModel.createRepo(url)
            coVerify(exactly = 1) { native(url) }
            coVerify(exactly = 1) { extensions.findAvailableExtensions() }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
