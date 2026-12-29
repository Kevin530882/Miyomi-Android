package eu.kanade.domain.base

import android.content.Context
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class ExtensionInstallerPreferenceTest {
    private val context = mockk<Context>()

    private fun store(
        initial: BasePreferences.ExtensionInstaller = BasePreferences.ExtensionInstaller.PRIVATE,
    ): PreferenceStore {
        val mode = TestPreference("extension_installer", BasePreferences.ExtensionInstaller.PRIVATE, initial)
        val migrated = TestPreference("migration", false, false)
        return mockk {
            every { getObjectFromString<BasePreferences.ExtensionInstaller>(any(), any(), any(), any()) } returns mode
            every { getBoolean(any(), any()) } returns migrated
        }
    }

    private class TestPreference<T>(private val name: String, private val default: T, initial: T) : Preference<T> {
        private val state = MutableStateFlow(initial)
        override fun key() = name
        override fun get() = state.value
        override fun set(value: T) {
            state.value = value
        }
        override fun delete() {
            state.value = default
        }
        override fun isSet() = true
        override fun defaultValue() = default
        override fun changes() = state
        override fun stateIn(scope: CoroutineScope) = state
    }

    @Test
    fun `new installs use the direct installer without system permission`() {
        val preference = ExtensionInstallerPreference(context, store())
        preference.get() shouldBe BasePreferences.ExtensionInstaller.PRIVATE
        preference.get().requiresSystemPermission shouldBe false
    }

    @Test
    fun `existing system installer selections switch to direct installation before the UI subscribes`() = runTest {
        for (installer in listOf(
            BasePreferences.ExtensionInstaller.LEGACY,
            BasePreferences.ExtensionInstaller.PACKAGEINSTALLER,
        )) {
            val preference = ExtensionInstallerPreference(context, store(installer))
            preference.changes().first() shouldBe BasePreferences.ExtensionInstaller.PRIVATE
            preference.get() shouldBe BasePreferences.ExtensionInstaller.PRIVATE
        }
    }

    @Test
    fun `migration runs only once and respects a later explicit installer selection`() {
        val store = store()
        ExtensionInstallerPreference(context, store).set(BasePreferences.ExtensionInstaller.LEGACY)
        ExtensionInstallerPreference(context, store).get() shouldBe BasePreferences.ExtensionInstaller.LEGACY
    }

    @Test
    fun `resetting installer selection returns to the direct installer`() {
        val preference = ExtensionInstallerPreference(context, store())
        preference.set(BasePreferences.ExtensionInstaller.LEGACY)
        preference.delete()
        preference.get() shouldBe BasePreferences.ExtensionInstaller.PRIVATE
    }
}
