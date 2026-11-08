package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoSeekTest {
    @Test
    fun `screen scrubbing maps horizontal distance to bounded preview positions`() {
        VideoSeek.scrub(60_000, 300_000, 250f, 1000) shouldBe 90_000
        VideoSeek.scrub(60_000, 300_000, -250f, 1000) shouldBe 30_000
        VideoSeek.scrub(60_000, 300_000, -1000f, 1000) shouldBe 0
        VideoSeek.scrub(290_000, 300_000, 1000f, 1000) shouldBe 300_000
        VideoSeek.scrub(10_000, 30_000, 500f, 1000) shouldBe 25_000
        VideoSeek.scrub(10_000, -1, 500f, 1000) shouldBe 10_000
        VideoSeek.scrub(10_000, 30_000, 500f, 0) shouldBe 10_000
    }

    @Test
    fun `double tap seeks ten seconds in either direction`() {
        VideoSeek.target(30_000, 120_000, backwards = true) shouldBe 20_000
        VideoSeek.target(30_000, 120_000, backwards = false) shouldBe 40_000
    }

    @Test
    fun `rewind clamps at the beginning and forward clamps at the end`() {
        VideoSeek.target(2_000, 120_000, backwards = true) shouldBe 0
        VideoSeek.target(110_000, 120_000, backwards = false) shouldBe 120_000
        VideoSeek.target(0, 0, backwards = false) shouldBe 0
    }

    @Test
    fun `unknown duration does not prevent seeking and repeated seeks accumulate`() {
        VideoSeek.target(30_000, -1, backwards = false) shouldBe 40_000
        var position = 30_000L
        repeat(2) { position = VideoSeek.target(position, 120_000, backwards = false) }
        position shouldBe 50_000
        repeat(2) { position = VideoSeek.target(position, 120_000, backwards = true) }
        position shouldBe 30_000
    }
}
