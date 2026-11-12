package mihon.feature.video

import eu.kanade.domain.extension.interactor.extensionSearchQueryPredicate
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.StubSource

class VideoExtensionSearchParityTest {
    private val available = mockk<Extension.Available> {
        every { name } returns "Bundle"
        every { sources } returns
            listOf(Extension.Available.Source(123, "en", "Example Videos", "https://example.test"))
    }

    @Test
    fun `available video extensions use Comic comma OR source name URL and ID matching`() {
        listOf("bundle", "Example Videos", "example.test", "123", "missing, example.test").forEach {
            extensionSearchQueryPredicate(it)(available) shouldBe true
        }
        extensionSearchQueryPredicate("missing")(available) shouldBe false
        extensionSearchQueryPredicate(" , ")(available) shouldBe true
    }

    @Test
    fun `installed video source adapters preserve URL search without using Comic source objects`() {
        val installed = mockk<Extension.Loaded> {
            every { name } returns "Bundle"
            every { sources } returns listOf(StubSource(123, "en", "Example Videos"))
        }
        extensionSearchQueryPredicate("example.test") { "https://example.test" }(installed) shouldBe true
        extensionSearchQueryPredicate("123")(installed) shouldBe true
        extensionSearchQueryPredicate("missing")(installed) shouldBe false
    }
}
