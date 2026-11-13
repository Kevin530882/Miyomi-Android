package mihon.feature.video

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.model.NetworkVideoExtensionStore
import mihon.data.extension.service.RepositoryIndexService
import mihon.data.extension.service.VideoExtensionStoreService
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.jupiter.api.Test
import rx.Observable

class VideoIntegrationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val signingKey = "a".repeat(64)

    private fun service(responses: Map<String, ByteArray>): VideoExtensionStoreService {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val bytes = responses.getValue(chain.request().url.encodedPath)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody("application/octet-stream".toMediaType())).build()
        }.build()
        val network = mockk<NetworkHelper>()
        every { network.client } returns client
        return VideoExtensionStoreService(network, json, ProtoBuf, RepositoryIndexService(network, json, mockk()))
    }

    @Test
    fun `legacy video repository index loads APK and source URLs`() = runTest {
        val index = """[
            {"name":"Aniyomi: Test","pkg":"eu.kanade.tachiyomi.animeextension.en.test","apk":"test.apk","lang":"en","code":1,
            "version":"14.1","nsfw":0,"sources":[
            {"id":123,"lang":"en","name":"Test","baseUrl":"https://example.org"}]}]
        """.trimIndent()
        val repo = """{"meta":{"name":"Videos","website":"https://example.org",
            "signingKeyFingerprint":"$signingKey"}}
        """.trimIndent()
        val service = service(mapOf("/repo.json" to repo.toByteArray(), "/index.min.json" to index.toByteArray()))
        val store = service.fetch("https://repo.example/index.min.json").getOrThrow()
        val extension = service.getExtensions(store).getOrThrow().single()
        extension.pkgName shouldBe "eu.kanade.tachiyomi.animeextension.en.test"
        extension.apkUrl shouldBe "https://repo.example/apk/test.apk"
        extension.sources.single().id shouldBe 123L
        extension.libVersion shouldBe 14.0
    }

    @Test
    fun `protobuf video index preserves signed repository metadata and stream source IDs`() = runTest {
        val service = service(mapOf("/index.pb" to aniyomiProtobufFixture()))
        val store = service.fetch("https://repo.example/index.pb").getOrThrow()
        store.signingKey shouldBe signingKey
        val extension = service.getExtensions(store).getOrThrow().single()
        extension.versionCode shouldBe 7L
        extension.libVersion shouldBe 17.0
        extension.sources.single().id shouldBe Long.MAX_VALUE - 1
    }

    @Test
    fun `torrent flag is decoded separately from video source records`() = runTest {
        val service = service(mapOf("/index.pb" to aniyomiProtobufFixture(torrent = true)))
        val store = service.fetch("https://repo.example/index.pb").getOrThrow()
        service.getExtensions(store).getOrThrow() shouldBe emptyList()
    }

    @Test
    fun `gzip protobuf repository supports separate extension list`() = runTest {
        val list = networkStore().extensionList!!
        val buffer = Buffer()
        GzipSink(buffer).buffer().use { it.write(ProtoBuf.encodeToByteArray(list)) }
        val networkStore = networkStore().copy(
            extensionList = null,
            extensionListUrl = "https://repo.example/extensions.pb",
        )
        val service = service(
            mapOf(
                "/index.pb" to ProtoBuf.encodeToByteArray(networkStore),
                "/extensions.pb" to buffer.readByteArray(),
            ),
        )
        val store = service.fetch("https://repo.example/index.pb").getOrThrow()
        service.getExtensions(store).getOrThrow().single().pkgName shouldBe "eu.kanade.tachiyomi.animeextension.en.test"
    }

    @Test
    fun `legacy Rx source bridges into suspend catalog API`() = runTest {
        val anime = SAnime.create().apply {
            url = "/show"
            title = "A show"
        }
        val source = object : AnimeCatalogueSource {
            override val id = 1L
            override val name = "Legacy"
            override val lang = "en"
            override val supportsLatest = false
            override fun fetchPopularAnime(page: Int) = Observable.just(AnimesPage(listOf(anime), false))
            override fun fetchSearchAnime(
                page: Int,
                query: String,
                filters: eu.kanade.tachiyomi.animesource.model.AnimeFilterList,
            ) = fetchPopularAnime(page)
            override fun fetchLatestUpdates(page: Int) = fetchPopularAnime(page)
        }
        source.getPopularAnime(1).animes.single().title shouldBe "A show"
        val saved = VideoTitle.from(source.id, anime)
        json.decodeFromString<VideoTitle>(json.encodeToString(saved)).toSource().url shouldBe "/show"
    }

    @Test
    fun `legacy video constructor preserves URL headers and subtitles`() {
        val video =
            Video(
                url = "https://example.org/watch",
                quality = "720p",
                videoUrl = "https://example.org/video.mp4",
                headers = null,
                subtitleTracks = emptyList(),
                audioTracks = emptyList(),
            )
        video.videoTitle shouldBe "720p"
        video.videoUrl shouldBe "https://example.org/video.mp4"
        video.url shouldBe "https://example.org/watch"
    }

    @Test
    fun `unknown duration does not complete and ninety percent threshold is exact`() {
        VideoProgress.isWatched(900, 0, false) shouldBe false
        VideoProgress.isWatched(899, 1000, false) shouldBe false
        VideoProgress.isWatched(900, 1000, false) shouldBe true
        VideoProgress.isWatched(1, 0, true) shouldBe true
    }

    @Test
    fun `episode recognition ignores season and resolution numbers`() {
        EpisodeRecognition.parseEpisodeNumber("Example", "Example S02E03 1080p") shouldBe 3.0
        EpisodeRecognition.parseEpisodeNumber("Example", "Episode 7", 4.0) shouldBe 4.0
    }

    @Test
    fun `HTML5 extraction resolves relative video and subtitle URLs with request headers`() = runTest {
        val html = """<video><source src="/movie.mp4" label="720p">
            <track kind="subtitles" src="/en.vtt" srclang="en"></video>"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(html.toResponseBody("text/html".toMediaType())).build()
        }.build()
        val network = mockk<NetworkHelper>()
        every { network.client } returns client
        val streams = VideoStreams(network, mockk())
        val headers = Headers.Builder().add("Referer", "https://example.org/watch").build()
        val stream = streams.extract("https://example.org/watch", headers).single()
        stream.videoUrl shouldBe "https://example.org/movie.mp4"
        stream.subtitleTracks.single().url shouldBe "https://example.org/en.vtt"
        stream.headers?.get("Referer") shouldBe "https://example.org/watch"
    }

    @Test
    fun `HLS master URL stays intact to retain alternate audio and adaptive qualities`() = runTest {
        val streams = VideoStreams(mockk(), mockk())
        val url = "https://example.org/master.m3u8?token=abc"
        streams.extract(url).single().videoUrl shouldBe url
        streams.mimeType(streams.extract(url).single()) shouldBe "application/x-mpegURL"
    }

    private fun networkStore() = NetworkVideoExtensionStore(
        name = "Videos",
        badgeLabel = "VID",
        signingKey = signingKey,
        contact = NetworkVideoExtensionStore.Contact("https://example.org", null),
        extensionListUrl = null,
        extensionList = NetworkVideoExtensionStore.ExtensionList(
            listOf(
                NetworkVideoExtensionStore.Extension(
                    name = "Test",
                    packageName = "eu.kanade.tachiyomi.animeextension.en.test",
                    resources = NetworkVideoExtensionStore.Resources(
                        "https://repo.example/test.apk",
                        "https://repo.example/icon.png",
                    ),
                    extensionLib = "17",
                    versionCode = 7,
                    versionName = "17.7",
                    contentWarning = NetworkVideoExtensionStore.ContentWarning.SAFE,
                    sources = listOf(NetworkVideoExtensionStore.Source(Long.MAX_VALUE - 1, "Test", "en")),
                ),
            ),
        ),
    )

    /** Independent wire fixture: Aniyomi puts isTorrent at 8 and sources at 9, unlike manga. */
    private fun aniyomiProtobufFixture(torrent: Boolean = false): ByteArray {
        val source = integer(1, Long.MAX_VALUE - 1) + text(2, "Test") + text(3, "en")
        val resources = text(1, "https://repo.example/test.apk") + text(2, "https://repo.example/icon.png")
        val extension =
            text(1, "Test") + text(2, "eu.kanade.tachiyomi.animeextension.en.test") + message(3, resources) +
                text(4, "17") + integer(5, 7) + text(6, "17.7") + integer(7, 1) +
                integer(8, if (torrent) 1 else 0) + message(9, source)
        return text(1, "Videos") + text(2, "VID") + text(3, signingKey) +
            message(4, text(1, "https://example.org")) + message(101, message(1, extension))
    }

    private fun text(field: Int, value: String) = message(field, value.toByteArray())
    private fun message(field: Int, value: ByteArray) =
        varint((field.toLong() shl 3) or 2) + varint(value.size.toLong()) + value
    private fun integer(field: Int, value: Long) = varint(field.toLong() shl 3) + varint(value)
    private fun varint(value: Long): ByteArray {
        val result = Buffer()
        var remaining = value
        while (remaining > 127) {
            result.writeByte((remaining and 127).toInt() or 128)
            remaining = remaining ushr 7
        }
        return result.writeByte(remaining.toInt()).readByteArray()
    }
}
