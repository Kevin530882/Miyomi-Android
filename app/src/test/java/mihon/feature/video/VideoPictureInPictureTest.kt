package mihon.feature.video

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VideoPictureInPictureTest {
    @Test
    fun `actual video dimensions and pixel aspect ratio determine the window`() {
        VideoPictureInPicture.aspectRatio(1920, 1080, 1f) shouldBe (1777 to 1000)
        VideoPictureInPicture.aspectRatio(720, 576, 1.4222223f) shouldBe (1777 to 1000)
    }

    @Test
    fun `extreme video sizes remain inside Android limits after integer rounding`() {
        VideoPictureInPicture.aspectRatio(Int.MAX_VALUE, 1, Float.MAX_VALUE) shouldBe (2390 to 1000)
        VideoPictureInPicture.aspectRatio(1, Int.MAX_VALUE, 1f) shouldBe (419 to 1000)
    }

    @Test
    fun `unknown zero negative and nonfinite sizes use sixteen by nine`() {
        listOf(
            Triple(0, 1080, 1f),
            Triple(1920, 0, 1f),
            Triple(-1, 100, 1f),
            Triple(1920, 1080, Float.NaN),
            Triple(1920, 1080, Float.POSITIVE_INFINITY),
            Triple(1920, 1080, 0f),
            Triple(1920, 1080, -1f),
        ).forEach { (width, height, pixelRatio) ->
            VideoPictureInPicture.aspectRatio(width, height, pixelRatio) shouldBe (1777 to 1000)
        }
    }

    @Test
    fun `orientation is only applied to a normal fullscreen window`() {
        VideoPictureInPicture.mayApplyLandscape(false, false, false) shouldBe true
        VideoPictureInPicture.mayApplyLandscape(true, false, false) shouldBe false
        VideoPictureInPicture.mayApplyLandscape(false, true, false) shouldBe false
        VideoPictureInPicture.mayApplyLandscape(false, false, true) shouldBe false
    }

    @Test
    fun `a stop while entering PiP retains playback even before the mode callback`() {
        stop(entering = true) shouldBe VideoPictureInPicture.StopAction.RETAIN
        stop(inPip = true, entering = true) shouldBe VideoPictureInPicture.StopAction.RETAIN
    }

    @Test
    fun `PiP dismissal closes but screen off and lock retain the session`() {
        stop(inPip = true) shouldBe VideoPictureInPicture.StopAction.CLOSE
        stop(inPip = true, interactive = false) shouldBe VideoPictureInPicture.StopAction.RETAIN
        stop(inPip = true, locked = true) shouldBe VideoPictureInPicture.StopAction.RETAIN
    }

    @Test
    fun `configuration changes never tear down playback`() {
        stop(changing = true) shouldBe VideoPictureInPicture.StopAction.RETAIN
        stop(inPip = true, changing = true, finishing = true) shouldBe VideoPictureInPicture.StopAction.RETAIN
        VideoPictureInPicture.closeOnDestroy(true, true) shouldBe false
        VideoPictureInPicture.closeOnDestroy(false, true) shouldBe false
    }

    @Test
    fun `normal background pauses and real back or finish closes`() {
        stop() shouldBe VideoPictureInPicture.StopAction.PAUSE
        stop(finishing = true) shouldBe VideoPictureInPicture.StopAction.CLOSE
        VideoPictureInPicture.closeOnDestroy(false, false) shouldBe false
        VideoPictureInPicture.closeOnDestroy(true, false) shouldBe true
    }

    private fun stop(
        inPip: Boolean = false,
        entering: Boolean = false,
        changing: Boolean = false,
        finishing: Boolean = false,
        interactive: Boolean = true,
        locked: Boolean = false,
    ) = VideoPictureInPicture.stopAction(inPip, entering, changing, finishing, interactive, locked)
}
