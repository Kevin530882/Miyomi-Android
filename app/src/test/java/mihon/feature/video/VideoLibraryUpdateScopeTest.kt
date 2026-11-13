package mihon.feature.video

import androidx.work.Data
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoLibraryUpdateScopeTest {
    @Test
    fun `whole library Default and custom category scopes survive worker serialization`() {
        val scopes = listOf(
            VideoLibraryUpdateScope.All,
            VideoLibraryUpdateScope.Category("Default"),
            VideoLibraryUpdateScope.Category("Weekend"),
        )
        scopes.forEach { scope ->
            VideoLibraryUpdateWorker.decodeScope(VideoLibraryUpdateWorker.encodeScope(scope)) shouldBe scope
        }
        VideoLibraryUpdateWorker.decodeScope(Data.EMPTY) shouldBe null
        VideoLibraryUpdateWorker.decodeScope(Data.EMPTY, automatic = true) shouldBe VideoLibraryUpdateScope.All
        VideoLibraryUpdateWorker.decodeScope(Data.Builder().putString("scope", "category").build()) shouldBe null
    }

    @Test
    fun `Default and custom scopes match exactly the same membership shown in the library`() {
        val default = VideoTitle(sourceId = 1, url = "/default", title = "Default")
        val custom = default.copy(url = "/custom", categories = listOf("Weekend"))
        val multiple = default.copy(url = "/multiple", categories = listOf("Weekend", "Anime"))
        val titles = listOf(default, custom, multiple)
        titles.filter(VideoLibraryUpdateScope.Category("Default")::includes) shouldBe listOf(default)
        titles.filter(VideoLibraryUpdateScope.Category("Weekend")::includes) shouldBe listOf(custom, multiple)
        titles.filter(VideoLibraryUpdateScope.All::includes) shouldBe titles
    }
}
