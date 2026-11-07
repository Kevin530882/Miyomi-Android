package mihon.feature.video

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.HttpException
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class VideoStreamsTest {
    private val source = mockk<AnimeSource>()
    private val manager = mockk<VideoExtensionManager> { every { source(7) } returns this@VideoStreamsTest.source }
    private val streams = VideoStreams(mockk(), manager)
    private val title = VideoTitle(id = 1, sourceId = 7, url = "/movie/1", title = "A movie")
    private val episode = VideoEpisode(titleId = 1, url = "movie/1#metadata", name = "Movie", number = 1f)
    private val video = Video(videoUrl = "https://example.org/video.mp4", videoTitle = "720p")

    @Test
    fun `API 14 uses the legacy video list without probing a newer hoster endpoint`() = runTest {
        every { manager.sourceApiVersion(7) } returns 14.0
        coEvery { source.getVideoList(any<SEpisode>()) } returns listOf(video)
        streams.list(title, episode) shouldBe listOf(video)
        coVerify(exactly = 0) { source.getHosterList(any()) }
    }

    @Test
    fun `hoster HTTP failures retain their real cause and never request a legacy URL`() = runTest {
        every { manager.sourceApiVersion(7) } returns 16.0
        val failure = HttpException(403)
        coEvery { source.getHosterList(any()) } throws failure
        runCatching { streams.list(title, episode) }.exceptionOrNull() shouldBe failure
        coVerify(exactly = 0) { source.getVideoList(any<SEpisode>()) }
    }

    @Test
    fun `an empty hoster result never concatenates an opaque episode ID with the base host`() = runTest {
        every { manager.sourceApiVersion(7) } returns 16.0
        coEvery { source.getHosterList(any()) } returns emptyList()
        runCatching { streams.list(title, episode) }.exceptionOrNull()?.message shouldBe
            "This extension returned no stream servers. Check its source settings."
        coVerify(exactly = 0) { source.getVideoList(any<SEpisode>()) }
    }

    @Test
    fun `new sources retain working hosters when another hoster fails`() = runTest {
        every { manager.sourceApiVersion(7) } returns 17.0
        val broken = Hoster(hosterName = "Unavailable")
        val working = Hoster(hosterName = "Working", videoList = listOf(video))
        coEvery { source.getHosterList(any()) } returns listOf(broken, working)
        coEvery { source.getVideoList(broken) } throws HttpException(500)
        streams.list(title, episode) shouldBe listOf(video)
        coVerify(exactly = 0) { source.getVideoList(any<SEpisode>()) }
    }

    @Test
    fun `opaque stream MIME detection uses the extension client and supplied playback headers`() = runTest {
        val request = java.util.concurrent.atomic.AtomicReference<okhttp3.Request>()
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            request.set(chain.request())
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "application/vnd.apple.mpegurl")
                .body("".toResponseBody()).build()
        }.build()
        try {
            val stream = Video(
                videoUrl = "https://example.org/opaque?id=123",
                videoTitle = "HD",
                headers = okhttp3.Headers.Builder().set("Referer", "https://source.example/").build(),
            )
            streams.mimeType(stream, client) shouldBe "application/x-mpegURL"
            request.get().method shouldBe "HEAD"
            request.get().header("Referer") shouldBe "https://source.example/"
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }
}
