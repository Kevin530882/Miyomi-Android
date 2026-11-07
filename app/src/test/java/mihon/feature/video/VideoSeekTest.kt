package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoSeekTest {
    @Test
    fun `left double tap rewinds five seconds and right advances fifteen`() {
        VideoSeek.target(30_000, 120_000, backwards = true) shouldBe 25_000
        VideoSeek.target(30_000, 120_000, backwards = false) shouldBe 45_000
    }

    @Test
    fun `rewind clamps at the beginning and forward clamps at the end`() {
        VideoSeek.target(2_000, 120_000, backwards = true) shouldBe 0
        VideoSeek.target(110_000, 120_000, backwards = false) shouldBe 120_000
        VideoSeek.target(0, 0, backwards = false) shouldBe 0
    }

    @Test
    fun `unknown duration does not prevent seeking and repeated seeks accumulate`() {
        VideoSeek.target(30_000, -1, backwards = false) shouldBe 45_000
        var position = 30_000L
        repeat(2) { position = VideoSeek.target(position, 120_000, backwards = false) }
        position shouldBe 60_000
        repeat(2) { position = VideoSeek.target(position, 120_000, backwards = true) }
        position shouldBe 50_000
    }
}
