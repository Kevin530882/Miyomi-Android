package mihon.feature.video

import eu.kanade.presentation.history.HistoryUiModel
import eu.kanade.presentation.history.mergeMediaHistory
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.domain.history.model.HistoryWithRelations
import kotlin.time.Instant

class UnifiedHistoryTest {
    private val comic = HistoryUiModel.Item(
        HistoryWithRelations(1, 1, 1, "Comic", 1.0, Instant.fromEpochMilliseconds(2000), 100, mockk()),
    )
    private fun video(
        timestamp: Long,
    ) = VideoHistoryEntry(
        VideoTitle(id = 1, sourceId = 1, url = "/show", title = "Video"),
        VideoEpisode(id = 1, titleId = 1, url = "/episode", name = "Pilot", number = 1f, lastWatched = timestamp),
    )

    @Test fun `comic and video events interleave chronologically under shared date headers`() {
        val timeline = mergeMediaHistory(listOf(comic), listOf(video(3000), video(1000)), "")
        timeline.filterNot { it is HistoryUiModel.Header }.map {
            when (it) {
                is HistoryUiModel.Item -> it.item.title
                is HistoryUiModel.VideoItem -> it.entry.episode.lastWatched
                else -> error("Unexpected header")
            }
        } shouldBe listOf(3000L, "Comic", 1000L)
        timeline.filterIsInstance<HistoryUiModel.Header>().size shouldBe 1
    }

    @Test fun `history search matches video titles or episode names`() {
        mergeMediaHistory(
            emptyList(),
            listOf(video(3000)),
            "pilot",
        ).filterIsInstance<HistoryUiModel.VideoItem>().size shouldBe
            1
        mergeMediaHistory(emptyList(), listOf(video(3000)), "missing") shouldBe emptyList()
    }
}
