package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoOrderingTest {
    @Test
    fun `episode navigation follows chronology across season boundaries and stops at the ends`() {
        val first = episode("S01E02").copy(id = 90)
        val second = episode("S01E05", watched = true).copy(id = 4)
        val third = episode("S02E01").copy(id = 17)
        val queue = listOf(third, first, second)
        adjacentVideoEpisode(queue, first.id, 1) shouldBe second
        adjacentVideoEpisode(queue, second.id, 1) shouldBe third
        adjacentVideoEpisode(queue, third.id, -1) shouldBe second
        adjacentVideoEpisode(queue, first.id, -1) shouldBe null
        adjacentVideoEpisode(queue, third.id, 1) shouldBe null
        adjacentVideoEpisode(queue, -1, 1) shouldBe null
    }

    private fun episode(name: String, watched: Boolean = false) = VideoEpisode(
        titleId = 1,
        url = name,
        name = name,
        number = 1f,
        watched = watched,
    )

    @Test
    fun `season takes precedence over episode number and source ordering`() {
        val episodes = listOf(
            episode("Season 9 ep 1"),
            episode("Season 2 ep 1"),
            episode("Season 1 ep 2"),
            episode("Season 1 ep 1", watched = true),
        )
        orderedVideoEpisodes(episodes).map { it.name } shouldBe listOf(
            "Season 1 ep 1",
            "Season 1 ep 2",
            "Season 2 ep 1",
            "Season 9 ep 1",
        )
        resumeVideoEpisode(episodes)?.name shouldBe "Season 1 ep 2"
    }

    @Test
    fun `compact season episode notation sorts numerically including decimal episodes`() {
        val episodes = listOf("S10E01", "S02E01", "S01E10", "S01E02.5", "S01E02").map { episode(it) }
        orderedVideoEpisodes(episodes).map { it.name } shouldBe listOf(
            "S01E02",
            "S01E02.5",
            "S01E10",
            "S02E01",
            "S10E01",
        )
        orderedVideoEpisodes(listOf("2x01", "1x02", "1x01").map { episode(it) }).map { it.name } shouldBe
            listOf("1x01", "1x02", "2x01")
    }

    @Test
    fun `separate season entries use supplied season number or a named fallback`() {
        val seasons = listOf(
            VideoTitle(sourceId = 7, url = "/10", title = "Season 10"),
            VideoTitle(sourceId = 7, url = "/2", title = "Season 2"),
            VideoTitle(sourceId = 7, url = "/1", title = "Opening arc", seasonNumber = 1.0),
        )
        orderedVideoSeasons(seasons).map { it.url } shouldBe listOf("/1", "/2", "/10")
    }

    @Test
    fun `episodes without season names retain provider numbers and put unknown numbers last`() {
        val episodes = listOf(
            episode("Special").copy(number = -1f),
            episode("Finale").copy(number = 12f),
            episode("Beginning").copy(number = 1f),
        )
        orderedVideoEpisodes(episodes).map { it.name } shouldBe listOf("Beginning", "Finale", "Special")
    }
}
