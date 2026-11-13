package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class VideoSeasonOrderingTest {
    private val episodes = listOf(
        VideoEpisode(1, 10, "/episode/1", "Episode 1", 1f, watched = true, seasonOrder = 1, sourceOrder = 1),
        VideoEpisode(2, 10, "/episode/2", "Episode 2", 2f, seasonOrder = 1, sourceOrder = 0),
        VideoEpisode(3, 20, "/episode/1", "Episode 1", 1f, seasonOrder = 2, sourceOrder = 1),
        VideoEpisode(4, 20, "/episode/2", "Episode 2", 2f, seasonOrder = 2, sourceOrder = 0),
    )

    @Test
    fun `display reverses seasons and episodes without changing playback or previous meaning`() {
        VideoEpisodeSettings().apply(episodes, emptyMap()).map { it.id } shouldBe listOf(4L, 3L, 2L, 1L)
        VideoEpisodeSettings(Manga.CHAPTER_SORT_ASC).apply(episodes, emptyMap()).map { it.id } shouldBe
            listOf(1L, 2L, 3L, 4L)
        resumeVideoEpisode(episodes.reversed())?.id shouldBe 2L
        previousVideoEpisodes(episodes.reversed(), 3).map { it.id } shouldBe listOf(1L, 2L)
        videoEpisodesToDownload(episodes.reversed(), 5).map { it.id } shouldBe listOf(2L, 3L, 4L)
        adjacentVideoEpisode(episodes.reversed(), 2, 1)?.id shouldBe 3L
    }

    @Test
    fun `source order is retained for ambiguous names and complete explicit numbering is numeric`() {
        val unknown = listOf("Opening arc", "Final arc", "Specials").mapIndexed { i, name ->
            VideoTitle(sourceId = 7, url = "/$i", title = name)
        }
        videoSeasonsInWatchingOrder(unknown).map { it.title } shouldBe unknown.map { it.title }
        val numbered = listOf("Part 4", "Season 1", "Part 3").mapIndexed { i, name ->
            VideoTitle(sourceId = 7, url = "/$i", title = name)
        }
        videoSeasonsInWatchingOrder(numbered).map { it.title } shouldBe listOf("Season 1", "Part 3", "Part 4")
        videoSeasonsInWatchingOrder(unknown).map { it.seasonOrder } shouldBe listOf(1L, 2L, 3L)
    }

    @Test
    fun `series counts and latest watched sorts include every season`() {
        val parent = VideoTitle(100, 7, "/series", "Series", favorite = true)
        val entry = VideoLibraryEntry(parent, episodes, emptyList())
        entry.episodes.size shouldBe 4
        entry.episodes.count { !it.watched } shouldBe 3
        val filtered = VideoEpisodeSettings(Manga.CHAPTER_SHOW_UNREAD).apply(episodes, emptyMap())
        filtered.map { it.id } shouldBe listOf(4L, 3L, 2L)
    }
}
