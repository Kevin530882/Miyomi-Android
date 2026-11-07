package mihon.feature.video

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.util.asJsoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl

@Inject
@SingleIn(AppScope::class)
class VideoStreams(private val network: NetworkHelper, private val extensions: VideoExtensionManager) {
    private val mimeHints = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun mimeType(video: Video, client: okhttp3.OkHttpClient? = null): String? = withContext(
        Dispatchers.IO,
    ) {
        val url = video.videoUrl.toHttpUrl()
        when {
            url.encodedPath.endsWith(".m3u8", true) -> "application/x-mpegURL"
            url.encodedPath.endsWith(".mp4", true) -> "video/mp4"
            mimeHints.containsKey(video.videoUrl) -> mimeHints[video.videoUrl]
            else -> try {
                val request = okhttp3.Request.Builder().url(url).head()
                    .headers(video.headers ?: Headers.Builder().build()).build()
                (client ?: network.client).newCall(request).awaitSuccess().use { response ->
                    response.header("Content-Type")?.substringBefore(';')?.let {
                        if (it.contains("mpegurl", true)) {
                            "application/x-mpegURL"
                        } else {
                            it.takeIf { type ->
                                type.startsWith("video/")
                            }
                        }
                    }
                }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Some hosts reject HEAD; Media3 can infer supported formats from the stream itself.
                null
            }
        }
    }

    @Suppress("DEPRECATION")
    suspend fun list(title: VideoTitle, episode: VideoEpisode): List<Video> = withContext(Dispatchers.IO) {
        if (title.sourceId == DIRECT_VIDEO_SOURCE) return@withContext extract(episode.url)
        val source = extensions.source(title.sourceId)
        // API 14 uses the episode video-list API. API 16+ uses hosters; a real
        // hoster/authentication failure must never be retried as a legacy episode URL.
        val hosters = if (extensions.sourceApiVersion(title.sourceId) >= 16) {
            source.getHosterList(episode.toSource()).also {
                require(it.isNotEmpty()) { "This extension returned no stream servers. Check its source settings." }
            }
        } else {
            null
        }
        val failures = mutableListOf<String>()
        val ordered = hosters?.let { if (source is AnimeHttpSource) with(source) { it.sortHosters() } else it }
        val videos = if (ordered == null) {
            source.getVideoList(episode.toSource())
        } else {
            ordered.flatMap {
                try {
                    it.videoList ?: source.getVideoList(it)
                } catch (
                    e: kotlin.coroutines.cancellation.CancellationException,
                ) {
                    throw e
                } catch (e: Exception) {
                    failures += "${it.hosterName}: ${e.message}"
                    emptyList()
                }
            }
        }
        require(videos.isNotEmpty()) { "This episode has no playable streams. ${failures.joinToString()}" }
        if (source is AnimeHttpSource) with(source) { videos.sortVideos() } else videos
    }

    @Suppress("DEPRECATION")
    suspend fun resolve(title: VideoTitle, video: Video): Video = withContext(Dispatchers.IO) {
        if (title.sourceId == DIRECT_VIDEO_SOURCE) return@withContext video
        val source = extensions.source(title.sourceId)
        val resolved = if (source is AnimeHttpSource) {
            val result = source.resolveVideo(video) ?: error("The source could not resolve this stream")
            if (result.videoUrl.isBlank() ||
                result.videoUrl == "null"
            ) {
                result.copy(videoUrl = source.getVideoUrl(video))
            } else {
                result
            }
        } else {
            video
        }
        val url = resolved.videoUrl.toHttpUrl()
        require(url.scheme in setOf("http", "https")) { "Only HTTP video streams are supported" }
        resolved.copy(headers = resolved.headers ?: (source as? AnimeHttpSource)?.headers)
    }

    /** HTML5/direct-link extractor for source implementations and manually opened streams. */
    suspend fun extract(
        url: String,
        headers: Headers = Headers.Builder().build(),
    ): List<Video> = withContext(Dispatchers.IO) {
        val parsed = url.toHttpUrl()
        if (parsed.encodedPath.endsWith(".mp4", true) || parsed.encodedPath.endsWith(".m3u8", true)) {
            return@withContext listOf(Video(videoUrl = url, videoTitle = "Auto", headers = headers))
        }
        network.client.newCall(GET(url, headers)).awaitSuccess().use { response ->
            val type = response.header("Content-Type").orEmpty()
            if (type.contains("mpegurl", true) || type.startsWith("video/")) {
                val finalUrl = response.request.url.toString()
                mimeHints[finalUrl] =
                    if (type.contains("mpegurl", true)) "application/x-mpegURL" else type.substringBefore(';')
                return@withContext listOf(Video(videoUrl = finalUrl, videoTitle = "Auto", headers = headers))
            }
            val document = response.asJsoup()
            val subtitles = document.select("track[kind=subtitles][src],track[kind=captions][src]").map {
                Track(it.absUrl("src"), it.attr("srclang").ifBlank { it.attr("label") })
            }
            document.select("video[src],video source[src]").map {
                Video(
                    videoUrl = it.absUrl("src"),
                    videoTitle = it.attr("label").ifBlank {
                        "Auto"
                    },
                    headers = headers,
                    subtitleTracks = subtitles,
                )
            }.also {
                require(it.isNotEmpty()) { "No HTML5 video found. Use the site's video extension for embedded hosts." }
            }
        }
    }
}
