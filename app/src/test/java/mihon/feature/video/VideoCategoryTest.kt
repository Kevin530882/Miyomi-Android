package mihon.feature.video

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class VideoCategoryTest {
    private val title = VideoTitle(sourceId = 1, url = "/title", title = "Title")

    @Test
    fun `new titles start in Default and custom categories are retained`() {
        title.libraryCategories() shouldBe listOf("Default")
        title.copy(categories = listOf("Documentaries", "Favorites")).libraryCategories() shouldBe
            listOf("Documentaries", "Favorites")
        title.copy(categories = listOf("Default", "Favorites", "Favorites")).libraryCategories() shouldBe
            listOf("Favorites")
        VideoKind.entries.size shouldBe 4
        title.copy(kind = VideoKind.ANIME, categories = listOf("Default")).libraryCategories() shouldBe
            listOf("Default")
    }

    @Test
    fun `legacy TV and Movies data normalize without breaking backup decoding`() {
        val restored = Json.decodeFromString<VideoTitle>(
            """{"sourceId":1,"url":"/title","title":"Title","kind":"TV","favorite":true}""",
        )
        restored.kind shouldBe VideoKind.MOVIE
        restored.libraryCategories() shouldBe listOf("Movie/Series")
        title.copy(categories = listOf("TV", "Movies", "18+")).legacyLibraryCategories() shouldBe
            listOf("Movie/Series", "18+")
        title.copy(categories = listOf("TV")).libraryCategories() shouldBe listOf("TV")
        Json.decodeFromString<VideoTitle>(Json.encodeToString(restored)).kind shouldBe VideoKind.MOVIE
    }
}
