package mihon.feature.video

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.core.metro.AppCoroutineScope
import kotlin.coroutines.cancellation.CancellationException

/** Owns the single playback session independently of either Activity and its surface. */
@Inject
@SingleIn(AppScope::class)
@UnstableApi
class VideoPlayerSession(private val context: Context, @AppCoroutineScope private val scope: CoroutineScope) {
    var player by mutableStateOf<ExoPlayer?>(null)
    var error by mutableStateOf<String?>(null)
    var streams by mutableStateOf<List<Video>>(emptyList())
    var chooseStream by mutableStateOf(false)
    var episode by mutableStateOf<VideoEpisode?>(null)
    var title by mutableStateOf<VideoTitle?>(null)
    var queue by mutableStateOf<List<VideoEpisode>>(emptyList())
    var switchingEpisode = false
    var loadJob: Job? = null
    var sampleJob: Job? = null
    var server: HttpServer? = null
    var streamRefreshAttempts = 0
    var selectedStream = 0
    var lastPlayingTick = 0L
    var resumePosition = 0L
    var episodeId = -1L
    var desiredPlaying = true
    var pausedForBackground = false
    var backgrounded = false
    var zoomed = false
    var controlsVisible = true
    var onChanged: (() -> Unit)? = null
    private val prefs = context.getSharedPreferences("video_player_resume", Context.MODE_PRIVATE)

    fun open(id: Long) {
        if (episodeId == id && (player != null || loadJob?.isActive == true || error != null)) return
        persist(sync = true)
        player?.release()
        player = null
        episode = null
        server?.stop()
        server = null
        pausedForBackground = false
        streamRefreshAttempts = 0
        episodeId = id
        val restore = prefs.getBoolean("active", false) && prefs.getLong("episode", -1) == id
        resumePosition = if (restore) prefs.getLong("position", 0) else 0
        selectedStream = if (restore) prefs.getInt("stream", 0) else 0
        desiredPlaying = if (restore) prefs.getBoolean("playing", true) else true
        streams = emptyList()
        startPlayback()
    }

    fun close() {
        persist(sync = true)
        loadJob?.cancel()
        sampleJob?.cancel()
        player?.release()
        player = null
        server?.stop()
        server = null
        episodeId = -1
        controlsVisible = true
        zoomed = false
        prefs.edit().putBoolean("active", false).apply()
        onChanged = null
    }

    fun startPlayback() {
        loadJob?.cancel()
        sampleJob?.cancel()
        persist(sync = false)
        player?.release()
        player = null
        lastPlayingTick = 0L
        error = null
        loadJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                val graph = context.appGraph
                val current =
                    graph.videoStore.episode(episodeId) ?: error("Episode was removed")
                episode = current
                val media = graph.videoStore.title(current.titleId) ?: error("Title was removed")
                title = media
                val parent = graph.videoStore.parentTitle(media.id) ?: media
                queue = orderedVideoEpisodes(graph.videoStore.episodes(parent.id))
                switchingEpisode = false
                val offline = graph.videoDownloads.offline(current.id)
                val playbackSource = if (offline == null) {
                    if (media.sourceId != DIRECT_VIDEO_SOURCE &&
                        graph.videoExtensions.installed.value.isEmpty()
                    ) {
                        graph.videoExtensions.loadInstalled()
                    }
                    if (streams.isEmpty()) streams = graph.videoStreams.list(media, current)
                    val stream = graph.videoStreams.resolve(media, streams[selectedStream.coerceIn(streams.indices)])
                    if (server == null && media.sourceId != DIRECT_VIDEO_SOURCE) {
                        server = (graph.videoExtensions.source(media.sourceId) as? AnimeHttpSource)?.createHttpServer()
                        withContext(Dispatchers.IO) { server?.start() }
                    }
                    val playable = if (stream.usesHttpServer()) {
                        val httpServer = server ?: error("This stream requires a source HTTP server")
                        check(httpServer.isRunning()) { "Source HTTP server could not start" }
                        stream.copyHttpServer(httpServer.listeningPort)
                    } else {
                        stream
                    }
                    val source = if (media.sourceId ==
                        DIRECT_VIDEO_SOURCE
                    ) {
                        null
                    } else {
                        graph.videoExtensions.source(media.sourceId) as? AnimeHttpSource
                    }
                    val headers = (source?.headers?.newBuilder() ?: okhttp3.Headers.Builder()).apply {
                        playable.headers?.forEach { (name, value) -> set(name, value) }
                    }.build()
                    val playbackClient = source?.client ?: graph.networkHelper.client
                    val dataSource = OkHttpDataSource.Factory(playbackClient)
                        .setDefaultRequestProperties(headers.toMap())
                    val item = MediaItem.Builder().setUri(playable.videoUrl)
                        .setSubtitleConfigurations(
                            playable.subtitleTracks.map { track ->
                                val path = track.url.substringBefore('?').lowercase()
                                val mime = when {
                                    path.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
                                    path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                                    else -> MimeTypes.TEXT_VTT
                                }
                                MediaItem.SubtitleConfiguration.Builder(
                                    track.url.toUri(),
                                ).setMimeType(mime).setLanguage(track.lang).setLabel(track.lang).build()
                            },
                        )
                    val mime = graph.videoStreams.mimeType(playable.copy(headers = headers), playbackClient)
                    mime?.let(item::setMimeType)
                    val factory = DefaultMediaSourceFactory(dataSource)
                    val primary = factory.createMediaSource(item.build())
                    val audio = playable.audioTracks.map {
                        factory.createMediaSource(MediaItem.fromUri(it.url))
                    }
                    if (audio.isEmpty()) primary else MergingMediaSource(true, primary, *audio.toTypedArray())
                } else {
                    val (request, metadata) = offline
                    val factory = DefaultMediaSourceFactory(graph.videoDownloads.offlineDataSource())
                    val subtitles = metadata.subtitles.map { track ->
                        MediaItem.SubtitleConfiguration.Builder(track.url.toUri()).setMimeType(track.mime)
                            .setLanguage(track.language).setLabel(track.language).build()
                    }
                    val item = request.toMediaItem().buildUpon().setSubtitleConfigurations(subtitles).build()
                    val primary = factory.createMediaSource(item)
                    val audio = metadata.audio.map { factory.createMediaSource(MediaItem.fromUri(it.url)) }
                    if (audio.isEmpty()) primary else MergingMediaSource(true, primary, *audio.toTypedArray())
                }
                player = ExoPlayer.Builder(context)
                    .setSeekBackIncrementMs(VideoSeek.BACK_MS)
                    .setSeekForwardIncrementMs(VideoSeek.FORWARD_MS)
                    .build().apply {
                        setAudioAttributes(AudioAttributes.DEFAULT, true)
                        setHandleAudioBecomingNoisy(true)
                        addListener(object : Player.Listener {
                            override fun onPlayerError(e: PlaybackException) {
                                val status = generateSequence<Throwable>(e) { it.cause }
                                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                                    .firstOrNull()?.responseCode
                                resumePosition = currentPosition.coerceAtLeast(0)
                                if (media.sourceId != DIRECT_VIDEO_SOURCE &&
                                    status in listOf(401, 403, 410) && streamRefreshAttempts < 2
                                ) {
                                    streamRefreshAttempts++
                                    streams = emptyList()
                                    scope.launch(Dispatchers.Main.immediate) {
                                        kotlinx.coroutines.yield()
                                        startPlayback()
                                    }
                                } else {
                                    error =
                                        "Unable to play video: ${e.errorCodeName}" +
                                        (status?.let { " (HTTP $it)" } ?: "")
                                }
                            }
                            override fun onPlaybackStateChanged(state: Int) {
                                onChanged?.invoke()
                                if (state == Player.STATE_ENDED) {
                                    persist(sync = true)
                                    scope.launch(Dispatchers.Main.immediate) {
                                        kotlinx.coroutines.yield()
                                        if (player === this@apply) {
                                            moveEpisode(1)
                                        }
                                    }
                                }
                            }
                            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                                if (!pausedForBackground && !backgrounded) desiredPlaying = playWhenReady
                                onChanged?.invoke()
                            }
                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                onChanged?.invoke()
                                persist(sync = false)
                            }
                            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                                onChanged?.invoke()
                            }
                        })
                        setMediaSource(
                            playbackSource,
                            resumePosition.takeIf { it > 0 } ?: if (current.watched) 0 else current.position,
                        )
                        prepare()
                        playWhenReady = desiredPlaying && !backgrounded
                    }
                onChanged?.invoke()
                sampleJob = scope.launch(Dispatchers.Main.immediate) {
                    while (true) {
                        delay(1000)
                        persist(sync = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Unable to play video"
            }
        }
    }

    fun moveEpisode(direction: Int) {
        if (switchingEpisode) return
        val next = adjacentVideoEpisode(queue, episode?.id ?: return, direction) ?: return
        switchingEpisode = true
        persist(sync = true)
        episode = null
        episodeId = next.id
        onChanged?.invoke()
        resumePosition = 0
        selectedStream = 0
        streams = emptyList()
        chooseStream = false
        streamRefreshAttempts = 0
        server?.stop()
        server = null
        startPlayback()
    }

    fun persist(sync: Boolean) {
        val current = player ?: return
        val media = episode ?: return
        if (current.playbackState == Player.STATE_IDLE) return
        prefs.edit().putBoolean("active", true).putLong("episode", episodeId)
            .putLong("position", current.currentPosition)
            .putInt("stream", selectedStream).putBoolean("playing", desiredPlaying).apply()
        val now = android.os.SystemClock.elapsedRealtime()
        val playedMillis = if (lastPlayingTick > 0) now - lastPlayingTick else 0L
        lastPlayingTick = if (current.isPlaying) now else 0L
        context.appGraph.videoPlayback.save(
            media,
            current.currentPosition,
            current.duration.coerceAtLeast(0),
            current.playbackState == Player.STATE_ENDED,
            sync,
            playedMillis,
        )
    }
}
