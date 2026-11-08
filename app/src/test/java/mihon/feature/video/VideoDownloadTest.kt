package mihon.feature.video

import androidx.media3.exoplayer.offline.Download
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class VideoDownloadTest {
    private val metadata = VideoDownloadMetadata(
        episodeId = 42,
        sourceId = 7,
        label = "720p",
        headers = mapOf("Referer" to "https://source.example"),
        audio = listOf(OfflineTrack("https://source.example/audio.aac", "ja")),
        subtitles = listOf(OfflineTrack("https://source.example/sub.vtt", "en", "text/vtt")),
    )

    @Test
    fun `offline playback requires completed video audio and subtitle resources`() {
        metadata.isComplete(mapOf("42:video" to Download.STATE_COMPLETED)) shouldBe false
        val completed = metadata.ids.associateWith { Download.STATE_COMPLETED }
        metadata.isComplete(completed) shouldBe true
        listOf(
            Download.STATE_DOWNLOADING,
            Download.STATE_FAILED,
            Download.STATE_STOPPED,
            Download.STATE_REMOVING,
        ).forEach {
            metadata.isComplete(completed + ("42:audio:0" to it)) shouldBe false
        }
        metadata.isComplete(completed - "42:subtitle:0") shouldBe false
    }

    @Test
    fun `download metadata retains source headers quality and sidecar identity across restarts`() {
        Json.decodeFromString<VideoDownloadMetadata>(Json.encodeToString(metadata)) shouldBe metadata
        metadata.ids shouldBe listOf("42:video", "42:audio:0", "42:subtitle:0")
        metadata.copy(audio = emptyList(), subtitles = emptyList())
            .isComplete(mapOf("42:video" to Download.STATE_COMPLETED)) shouldBe true
    }
}
