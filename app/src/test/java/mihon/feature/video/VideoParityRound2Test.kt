package mihon.feature.video

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class VideoParityRound2Test {
    private fun episode(id: Long, watched: Boolean = false, bookmark: Boolean = false) = VideoEpisode(
        id = id,
        titleId = 5,
        url = "/$id",
        name = "Episode $id",
        number = id.toFloat(),
        watched = watched,
        bookmark = bookmark,
    )

    @Test
    fun `source star rating is not repeated in the prose below the rating info line`() {
        parseVideoDescription("\u2605\u2605\u2605\u2605\u2605 9\n\nAn adventure.").prose shouldBe "An adventure."
    }

    @Test
    fun `legacy Anime category subtitles remain classification tags when kind was never set`() {
        val title = VideoTitle(sourceId = 7, url = "/a", title = "A", categories = listOf("Anime"))
        title.kind shouldBe VideoKind.DEFAULT
        title.classificationKind() shouldBe VideoKind.ANIME
        title.copy(categories = listOf("Movie/Series")).classificationKind() shouldBe VideoKind.MOVIE
        title.copy(categories = listOf("18+")).classificationKind() shouldBe VideoKind.ADULT
        title.copy(categories = listOf("Watch later")).classificationKind() shouldBe VideoKind.DEFAULT
    }

    @Test
    fun `R2 metadata becomes labeled lines while prose stays a paragraph`() {
        val parsed = parseVideoDescription(
            "An adventure across the seas.\n\n" +
                "**Type:** TV | **Country:** Japan | **Premiered:** Fall 1999\n" +
                "**Studio:** Toei Animation\n**Other name(s):** OP, ONE PIECE",
        )
        parsed.prose shouldBe "An adventure across the seas."
        parsed.details shouldBe
            listOf(
                "Type" to "TV",
                "Country" to "Japan",
                "Premiered" to "Fall 1999",
                "Studio" to "Toei Animation",
                "Other name(s)" to "OP, ONE PIECE",
            )
    }

    @Test
    fun `missing and malformed metadata safely fall back to readable text`() {
        parseVideoDescription(null) shouldBe VideoDescription("", emptyList())
        parseVideoDescription("Just normal prose.\nAnother paragraph.").prose shouldBe
            "Just normal prose.\nAnother paragraph."
        val parsed = parseVideoDescription("**Type:** TV | broken field\nodd | **Country:** Japan")
        parsed.details shouldBe listOf("Type" to "TV", null to "broken field", null to "odd", "Country" to "Japan")
        parsed.details.all { (label, value) -> '*' !in label.orEmpty() && '*' !in value && '|' !in value } shouldBe true
    }

    @Test
    fun `old JSON opens with safe defaults and bookmarks and notes round trip in backups`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<VideoTitle>("""{"sourceId":2,"url":"/a","title":"A","favorite":true}""")
        old.notes shouldBe ""
        val oldEpisode = json.decodeFromString<VideoEpisode>(
            """{"titleId":5,"url":"/e","name":"E","number":1.0,"watched":true,"position":12345}""",
        )
        oldEpisode.bookmark shouldBe false
        oldEpisode.watched shouldBe true
        oldEpisode.position shouldBe 12345L
        val backup =
            VideoBackupData(
                entries = listOf(
                    VideoBackupEntry(old.copy(notes = "My notes"), listOf(episode(1, bookmark = true)), emptyList()),
                ),
            )
        json.decodeFromString<VideoBackupData>(json.encodeToString(backup)) shouldBe backup
    }

    @Test
    fun `restoring and migrating progress preserve bookmarks from either side`() {
        val local = episode(1, bookmark = true).copy(position = 5000, watchedMillis = 4000, lastWatched = 10)
        val incoming = episode(2).copy(position = 1000, watchedMillis = 800)
        mergeVideoEpisode(local, incoming).bookmark shouldBe true
        mergeVideoEpisode(incoming, local).bookmark shouldBe true
        migrationEpisodeProgress(incoming, local).bookmark shouldBe true
        migrationEpisodeProgress(incoming, local).lastWatched shouldBe incoming.lastWatched
    }

    @Test
    fun `default episode display is latest first while download counts use watching order`() {
        val episodes = (1L..30).map { episode(it, watched = it == 1L, bookmark = it == 3L) }
        VideoEpisodeSettings().apply(episodes, emptyMap()) shouldBe episodes.reversed()
        VideoEpisodeSettings(
            tachiyomi.domain.manga.model.Manga.CHAPTER_SHOW_BOOKMARKED,
        ).apply(episodes, emptyMap()).map {
            it.id
        } shouldBe
            listOf(3L)
        videoEpisodesToDownload(episodes, 1).map { it.id } shouldBe listOf(2L)
        videoEpisodesToDownload(episodes, 5).map { it.id } shouldBe (2L..6).toList()
        videoEpisodesToDownload(episodes, 10).size shouldBe 10
        videoEpisodesToDownload(episodes, 25).size shouldBe 25
        videoEpisodesToDownload(episodes, -1).size shouldBe 29
        videoEpisodesToDownload(episodes, -2).map { it.id } shouldBe listOf(3L)
    }

    @Test
    fun `update filters combine watched bookmarks sources and categories`() {
        val title = VideoTitle(id = 5, sourceId = 7, url = "/a", title = "A", categories = listOf("Anime"))
        val update = VideoUpdate(title, episode(1, bookmark = true))
        VideoUpdatesFilters(
            unwatched = 1,
            bookmarked = 1,
            sources = setOf(7),
            categories = setOf("Anime"),
        ).matches(update, emptyMap()) shouldBe
            true
        VideoUpdatesFilters(categories = setOf("Other")).matches(update, emptyMap()) shouldBe false
        VideoUpdatesFilters(unwatched = 2).matches(update, emptyMap()) shouldBe false
    }

    @Test
    fun `queue order prioritizes dragged groups and leaves newly enqueued entries stable`() {
        videoQueuePriorities(listOf(9, 2, 5, 1), emptyList()) shouldBe setOf(9L, 2L)
        videoQueuePriorities(listOf(9, 2, 5, 1), listOf(5, 1, 9, 2)) shouldBe setOf(5L, 1L)
        videoQueuePriorities(listOf(9, 9, 2, 5), listOf(100, 5)) shouldBe setOf(5L, 9L)
    }

    @Test
    fun `hero advances each six seconds wraps and survives its own animation scroll state`() = runTest {
        var page = 0
        var scrolling = false
        val timer = launch {
            autoAdvanceVideoHero({ 3 }, { page }, { scrolling }) {
                scrolling = true
                page = it
                scrolling = false
            }
        }
        advanceTimeBy(5999)
        runCurrent()
        page shouldBe 0
        advanceTimeBy(1)
        runCurrent()
        page shouldBe 1
        advanceTimeBy(6000)
        runCurrent()
        page shouldBe 2
        advanceTimeBy(6000)
        runCurrent()
        page shouldBe 0
        scrolling = true
        advanceTimeBy(6000)
        runCurrent()
        page shouldBe 0
        scrolling = false
        advanceTimeBy(6000)
        runCurrent()
        page shouldBe 1
        timer.cancelAndJoin()
        advanceTimeBy(12000)
        runCurrent()
        page shouldBe 1
        val resumed = launch { autoAdvanceVideoHero({ 3 }, { page }, { false }) { page = it } }
        advanceTimeBy(6000)
        runCurrent()
        page shouldBe 2
        resumed.cancelAndJoin()
    }
}
