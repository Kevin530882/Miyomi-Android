package mihon.feature.video

import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.Test

class ExtensionUpdateEligibilityTest {
    private val store =
        ExtensionStore(
            "https://example.org/index.pb",
            "Repo",
            "Repo",
            "key",
            ExtensionStore.Contact("", null),
            false,
            null,
        )
    private val available = Extension.Available(
        "Test", "eu.kanade.tachiyomi.extension.en.test", "1.6.2", 2, 1.6, "en",
        ContentWarning.SAFE, emptyList(), "https://example.org/test.apk", "", store,
    )
    private val installed = Extension.Loaded(
        "Test", available.pkgName, "1.6.1", 1, 1.6, "en", ContentWarning.SAFE,
        true, listOf("key"), null, emptyList(), store = store,
    )

    @Test
    fun `only loaded compatible nonobsolete newer listings contribute to badges`() {
        installed.findUpdate(listOf(available)) shouldBe available
        installed.copy(versionCode = 2).findUpdate(listOf(available)) shouldBe null
        installed.copy(isObsolete = true).findUpdate(listOf(available)) shouldBe null
        installed.findUpdate(listOf(available.copy(libVersion = 1.8))) shouldBe null
        Extension.NotLoaded(
            "Test",
            available.pkgName,
            "1.6.1",
            1,
            true,
            ContentWarning.SAFE,
            listOf("key"),
            reason = Extension.NotLoaded.Reason.Malformed,
        ).findUpdate(listOf(available)) shouldBe null
    }

    @Test
    fun `same package prefers its installation repository over another publishers newer listing`() {
        val other = available.copy(versionCode = 9, store = store.copy(indexUrl = "https://another.org/index.pb"))
        installed.findUpdate(listOf(other, available)) shouldBe available
    }
}
