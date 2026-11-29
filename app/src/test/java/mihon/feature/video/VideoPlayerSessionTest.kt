package mihon.feature.video

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.exoplayer.ExoPlayer
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoPlayerSessionTest {
    @BeforeEach
    fun mainDispatcher() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterEach
    fun restoreDispatcher() {
        Dispatchers.resetMain()
    }

    private val context = mockk<Context> {
        every { getSharedPreferences(any(), any()) } returns mockk(relaxed = true)
    }

    @Test
    fun `Play after a deliberately closed session starts playing rather than restoring a stale pause`() = runTest {
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getBoolean("active", false) } returns false
            every { getLong("episode", -1) } returns 42L
            every { getBoolean("playing", true) } returns false
        }
        val context = mockk<Context> { every { getSharedPreferences(any(), any()) } returns prefs }
        val session = VideoPlayerSession(context, backgroundScope)
        session.open(42)
        session.desiredPlaying shouldBe true
    }

    @Test
    fun `process recovery restores a still-active paused session position and stream`() = runTest {
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getBoolean("active", false) } returns true
            every { getLong("episode", -1) } returns 42L
            every { getLong("position", 0) } returns 3456L
            every { getInt("stream", 0) } returns 2
            every { getBoolean("playing", true) } returns false
        }
        val context = mockk<Context> { every { getSharedPreferences(any(), any()) } returns prefs }
        val session = VideoPlayerSession(context, backgroundScope)
        session.open(42)
        session.desiredPlaying shouldBe false
        session.resumePosition shouldBe 3456L
        session.selectedStream shouldBe 2
    }

    @Test
    fun `returning after a load failure retains the error until explicit retry`() = runTest {
        val session = VideoPlayerSession(context, backgroundScope)
        session.episodeId = 42
        session.error = "Source request failed"
        session.open(42)
        session.error shouldBe "Source request failed"
        session.loadJob shouldBe null
    }

    @Test
    fun `returning to a paused episode retains the player frame streams speed and zoom without preparing`() = runTest {
        val session = VideoPlayerSession(context, backgroundScope)
        val player = mockk<ExoPlayer>(relaxed = true)
        session.episodeId = 42
        session.player = player
        session.desiredPlaying = false
        session.selectedStream = 3
        session.zoomed = true
        session.open(42)
        session.player shouldBe player
        session.desiredPlaying shouldBe false
        session.selectedStream shouldBe 3
        session.zoomed shouldBe true
        verify(exactly = 0) {
            player.prepare()
            player.release()
            player.play()
            player.seekTo(any())
        }
    }

    @Test
    fun `returning while stream resolution is pending retains that request`() = runTest {
        val session = VideoPlayerSession(context, backgroundScope)
        val pending = Job()
        session.episodeId = 42
        session.loadJob = pending
        session.open(42)
        session.loadJob shouldBe pending
        pending.isActive shouldBe true
        pending.cancel()
    }

    @Test
    fun `closing a session cancels loading and releases the only player`() = runTest {
        val session = VideoPlayerSession(context, backgroundScope)
        val player = mockk<ExoPlayer>(relaxed = true)
        val pending = Job()
        session.player = player
        session.loadJob = pending
        session.close()
        pending.isCancelled shouldBe true
        session.player shouldBe null
        session.episodeId shouldBe -1L
        verify(exactly = 1) { player.release() }
    }
}
