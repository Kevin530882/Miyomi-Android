package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class UpdatesIndicatorsTest {
    @Test
    fun `tabs have separate seen boundaries and visible arrivals become seen on leaving`() {
        val video = listOf(100L, 200L, 300L)
        val comic = listOf(50L, 150L)
        unseenUpdateCount(video, 100, false) shouldBe 2
        unseenUpdateCount(comic, 100, false) shouldBe 1
        unseenUpdateCount(video + 400L, 100, true) shouldBe 0
        unseenUpdateCount(video + 400L, 400, false) shouldBe 0
        unseenUpdateCount(comic, 100, false) shouldBe 1
        unseenUpdateCount(List(150) { 200L }, 100, false) shouldBe 150
    }
}
