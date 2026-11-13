package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class VideoEpisodeOrderSettingsTest {
    private val episodes = (1L..5L).map { number ->
        VideoEpisode(
            id = number,
            titleId = 1,
            url = "/$number",
            name = "Episode $number",
            number = number.toFloat(),
            uploaded = number * 1_000,
            fetched = (6 - number) * 1_000,
        )
    }

    @Test
    fun `default source order is latest first for both provider conventions`() {
        listOf(episodes, episodes.reversed()).forEach { source ->
            val stored = videoEpisodesWithSourceOrder(source)
            VideoEpisodeSettings().apply(stored, emptyMap()).map { it.id } shouldBe listOf(5L, 4L, 3L, 2L, 1L)
            VideoEpisodeSettings(Manga.CHAPTER_SORT_ASC).apply(stored, emptyMap()).map { it.id } shouldBe
                listOf(1L, 2L, 3L, 4L, 5L)
        }
    }

    @Test
    fun `Comics sort modes and direction toggles retain independent filter and display bits`() {
        val initial = VideoEpisodeSettings(Manga.CHAPTER_SHOW_BOOKMARKED or Manga.CHAPTER_DISPLAY_NUMBER)
        val byNumber = initial.withSort(Manga.CHAPTER_SORTING_NUMBER)
        byNumber.sort shouldBe Manga.CHAPTER_SORTING_NUMBER
        byNumber.descending shouldBe false
        byNumber.withSort(Manga.CHAPTER_SORTING_NUMBER).descending shouldBe true
        byNumber.bookmarked shouldBe 1
        byNumber.displayNumber shouldBe true
        VideoEpisodeSettings(Manga.CHAPTER_SORTING_UPLOAD_DATE).apply(episodes, emptyMap()).map { it.id } shouldBe
            listOf(5L, 4L, 3L, 2L, 1L)
        VideoEpisodeSettings(Manga.CHAPTER_SORTING_ALPHABET or Manga.CHAPTER_SORT_ASC)
            .apply(episodes, emptyMap()).map { it.id } shouldBe listOf(1L, 2L, 3L, 4L, 5L)
    }

    @Test
    fun `previous downloads resume and autoplay keep watching order regardless of display direction`() {
        val stored = videoEpisodesWithSourceOrder(episodes).map {
            it.copy(watched = it.id == 1L, position = if (it.id == 4L) 500 else 0)
        }
        listOf(VideoEpisodeSettings(), VideoEpisodeSettings(Manga.CHAPTER_SORT_ASC)).forEach { settings ->
            val displayed = settings.apply(stored, emptyMap())
            previousVideoEpisodes(displayed, 3).map { it.id } shouldBe listOf(1L, 2L)
            videoEpisodesToDownload(displayed, 1).single().id shouldBe 2L
            videoEpisodesToDownload(displayed, 5).map { it.id } shouldBe listOf(2L, 3L, 4L, 5L)
            videoEpisodesToDownload(displayed, -1).map { it.id } shouldBe listOf(2L, 3L, 4L, 5L)
            resumeVideoEpisode(displayed)?.id shouldBe 2L
            adjacentVideoEpisode(displayed, 3, 1)?.id shouldBe 4L
            previousVideoEpisodes(displayed, 1) shouldBe emptyList()
        }
    }

    @Test
    fun `migration resets source ascending as requested and preserves explicit other sorts and filters`() {
        LegacyVideoEpisodeSettings().migrate().flags shouldBe 0L
        LegacyVideoEpisodeSettings(sort = 0, descending = false).migrate().descending shouldBe true
        val explicit = LegacyVideoEpisodeSettings(
            sort = 1,
            descending = false,
            downloaded = 2,
            bookmarked = 1,
            unwatched = 1,
            displayNumber = true,
        ).migrate()
        explicit.sort shouldBe Manga.CHAPTER_SORTING_NUMBER
        explicit.descending shouldBe false
        explicit.downloaded shouldBe 2
        explicit.bookmarked shouldBe 1
        explicit.unwatched shouldBe 1
        explicit.displayNumber shouldBe true
        LegacyVideoEpisodeSettings(sort = 2, descending = true).migrate().let {
            it.sort shouldBe Manga.CHAPTER_SORTING_UPLOAD_DATE
            it.descending shouldBe true
        }
        val fetched = LegacyVideoEpisodeSettings(sort = 3, descending = true).migrate()
        fetched.sort shouldBe VIDEO_LEGACY_SORT_FETCHED
        fetched.apply(episodes, emptyMap()).map { it.id } shouldBe listOf(1L, 2L, 3L, 4L, 5L)
    }
}
