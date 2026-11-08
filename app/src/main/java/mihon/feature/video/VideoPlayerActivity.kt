package mihon.feature.video

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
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
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import kotlin.coroutines.cancellation.CancellationException

@UnstableApi
class VideoPlayerActivity : BaseActivity() {
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var error by mutableStateOf<String?>(null)
    private var streams by mutableStateOf<List<Video>>(emptyList())
    private var chooseStream by mutableStateOf(false)
    private var episode by mutableStateOf<VideoEpisode?>(null)
    private var title by mutableStateOf<VideoTitle?>(null)
    private var queue by mutableStateOf<List<VideoEpisode>>(emptyList())
    private var switchingEpisode = false
    private var loadJob: Job? = null
    private var sampleJob: Job? = null
    private var server: HttpServer? = null
    private var streamRefreshAttempts = 0
    private var selectedStream = 0
    private var lastPlayingTick = 0L
    private var resumePosition = 0L
    private var fullscreen by mutableStateOf(false)
    private var playerView: PlayerView? = null
    private var inPictureInPicture by mutableStateOf(false)

    init {
        registerSecureActivity(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        fullscreen = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this) { leaveFullscreenOrFinish() }
        resumePosition = savedInstanceState?.getLong("position") ?: 0L
        selectedStream = savedInstanceState?.getInt("stream") ?: 0
        savedInstanceState?.getLong("episode", intent.getLongExtra("episode", -1))?.let {
            intent.putExtra("episode", it)
        }
        setComposeContent {
            androidx.compose.material3.Surface(color = Color.Black, contentColor = Color.White) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().then(
                            if (inPictureInPicture) {
                                Modifier
                            } else {
                                Modifier.windowInsetsPadding(
                                    WindowInsets.displayCutout.union(WindowInsets.navigationBars),
                                )
                            },
                        ),
                        factory = {
                            (
                                LayoutInflater.from(
                                    it,
                                ).inflate(R.layout.video_player, null, false) as PlayerView
                                ).apply {
                                playerView = this
                                keepScreenOn = true
                                setShowSubtitleButton(true)
                                findViewById<View>(R.id.video_player_previous).setOnClickListener { moveEpisode(-1) }
                                findViewById<View>(R.id.video_player_next).setOnClickListener { moveEpisode(1) }
                                setFullscreenButtonClickListener { changeFullscreen(it) }
                                findViewById<View>(R.id.video_player_back).setOnClickListener {
                                    leaveFullscreenOrFinish()
                                }
                                findViewById<View>(R.id.video_player_streams).setOnClickListener {
                                    chooseStream = streams.isNotEmpty()
                                }
                                findViewById<View>(R.id.video_player_quality).setOnClickListener {
                                    showQualityDialog()
                                }
                                showController()
                            }
                        },
                        update = {
                            it.player = player
                            it.useController = !inPictureInPicture
                            if (inPictureInPicture) it.hideController()
                            it.setFullscreenButtonState(fullscreen)
                            it.findViewById<TextView>(R.id.video_player_title).text = title?.title.orEmpty()
                            it.findViewById<TextView>(R.id.video_player_episode).text = listOfNotNull(
                                title?.seasonNumber?.takeIf { season -> season >= 0 }?.let { season ->
                                    "Season ${season.toInt()}"
                                },
                                episode?.name?.takeIf { name -> name.isNotBlank() },
                            ).joinToString(" · ")
                            val index = queue.indexOfFirst { item -> item.id == episode?.id }
                            it.findViewById<View>(R.id.video_player_previous).apply {
                                isEnabled = index > 0
                                alpha = if (isEnabled) 1f else 0.35f
                            }
                            it.findViewById<View>(R.id.video_player_next).apply {
                                isEnabled = index >= 0 && index < queue.lastIndex
                                alpha = if (isEnabled) 1f else 0.35f
                            }
                            it.findViewById<View>(R.id.video_player_streams).isEnabled = streams.isNotEmpty()
                            it.findViewById<View>(R.id.video_player_quality).isEnabled = player != null
                        },
                        onRelease = {
                            it.player = null
                            playerView = null
                        },
                    )
                    if (player == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    error?.let { message ->
                        Column(
                            Modifier.align(Alignment.Center).widthIn(max = 480.dp)
                                .background(Color.Black.copy(alpha = 0.85f)).padding(24.dp),
                        ) {
                            Text(message)
                            Button(onClick = {
                                resumePosition = player?.currentPosition ?: resumePosition
                                streams = emptyList()
                                streamRefreshAttempts = 0
                                startPlayback()
                            }) { Text("Retry") }
                        }
                    }
                }
                if (chooseStream && !inPictureInPicture) {
                    AlertDialog(
                        onDismissRequest = { chooseStream = false },
                        title = { Text("Choose stream") },
                        text = {
                            androidx.compose.foundation.lazy.LazyColumn {
                                items(streams.size) { index ->
                                    TextButton(onClick = {
                                        resumePosition = player?.currentPosition ?: resumePosition
                                        streamRefreshAttempts = 0
                                        selectedStream = index
                                        chooseStream = false
                                        startPlayback()
                                    }) { Text(streams[index].videoTitle.ifBlank { "Stream ${index + 1}" }) }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { chooseStream = false }) { Text("Close") } },
                    )
                }
            }
        }
    }

    private fun showQualityDialog() {
        player?.let {
            TrackSelectionDialogBuilder(this, getString(R.string.video_player_quality), it, C.TRACK_TYPE_VIDEO)
                .build().show()
        }
    }

    private fun changeFullscreen(enabled: Boolean) {
        fullscreen = enabled
        requestedOrientation = if (enabled) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        playerView?.setFullscreenButtonState(enabled)
        hideSystemBars()
    }

    private fun leaveFullscreenOrFinish() {
        if (fullscreen) changeFullscreen(false) else finish()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isInPictureInPictureMode) return
        fullscreen = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        playerView?.setFullscreenButtonState(fullscreen)
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        if (player == null) {
            streams = emptyList()
            startPlayback()
        }
    }

    private fun canEnterPictureInPicture(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && !isFinishing &&
            error == null && player?.let {
                it.playWhenReady && it.playbackState in listOf(Player.STATE_READY, Player.STATE_BUFFERING)
            } == true

    private fun pictureInPictureParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        val size = player?.videoSize
        val ratio = if (size != null && size.height > 0) {
            (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(1f / 2.39f, 2.39f)
        } else {
            16f / 9f
        }
        // Rounding must keep very tall videos inside Android's minimum PiP aspect ratio.
        builder.setAspectRatio(Rational((ratio * 1000).toInt().coerceIn(419, 2390), 1000))
        val bounds = Rect()
        (playerView?.videoSurfaceView ?: playerView)?.takeIf { it.getGlobalVisibleRect(bounds) }
            ?.let { builder.setSourceRectHint(bounds) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(canEnterPictureInPicture())
        return builder.build()
    }

    private fun updatePictureInPictureParams() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            setPictureInPictureParams(pictureInPictureParams())
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ handles gesture navigation with the auto-enter params; older versions enter here.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canEnterPictureInPicture()) {
            enterPictureInPictureMode(pictureInPictureParams())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        (playerView as? DoubleTapPlayerView)?.resetGesture()
        playerView?.apply {
            useController = !isInPictureInPictureMode
            if (isInPictureInPictureMode) hideController() else showController()
        }
        if (!isInPictureInPictureMode) {
            fullscreen = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
            hideSystemBars()
        }
    }

    private fun startPlayback() {
        loadJob?.cancel()
        sampleJob?.cancel()
        persist(sync = false)
        (playerView as? DoubleTapPlayerView)?.resetGesture()
        player?.release()
        player = null
        lastPlayingTick = 0L
        error = null
        loadJob = lifecycleScope.launch {
            try {
                val graph = appGraph
                val current =
                    graph.videoStore.episode(intent.getLongExtra("episode", -1)) ?: error("Episode was removed")
                episode = current
                val media = graph.videoStore.title(current.titleId) ?: error("Title was removed")
                title = media
                queue = orderedVideoEpisodes(graph.videoStore.episodes(media.id))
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
                player = ExoPlayer.Builder(this@VideoPlayerActivity)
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
                                    lifecycleScope.launch {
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
                                updatePictureInPictureParams()
                                if (state == Player.STATE_ENDED) {
                                    persist(sync = true)
                                    lifecycleScope.launch {
                                        kotlinx.coroutines.yield()
                                        if (player === this@apply &&
                                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                                        ) {
                                            moveEpisode(1)
                                        }
                                    }
                                }
                            }
                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                updatePictureInPictureParams()
                                persist(sync = false)
                                if (isPlaying) {
                                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                } else {
                                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                }
                            }
                            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                                updatePictureInPictureParams()
                            }
                        })
                        setMediaSource(
                            playbackSource,
                            resumePosition.takeIf { it > 0 } ?: if (current.watched) 0 else current.position,
                        )
                        prepare()
                        playWhenReady = true
                    }
                updatePictureInPictureParams()
                sampleJob = lifecycleScope.launch {
                    while (true) {
                        delay(5000)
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

    private fun moveEpisode(direction: Int) {
        if (switchingEpisode) return
        val next = adjacentVideoEpisode(queue, episode?.id ?: return, direction) ?: return
        switchingEpisode = true
        persist(sync = true)
        intent.putExtra("episode", next.id)
        resumePosition = 0
        selectedStream = 0
        streams = emptyList()
        chooseStream = false
        streamRefreshAttempts = 0
        server?.stop()
        server = null
        startPlayback()
    }

    private fun persist(sync: Boolean) {
        val current = player ?: return
        val media = episode ?: return
        if (current.playbackState == Player.STATE_IDLE) return
        val now = android.os.SystemClock.elapsedRealtime()
        val playedMillis = if (lastPlayingTick > 0) now - lastPlayingTick else 0L
        lastPlayingTick = if (current.isPlaying) now else 0L
        appGraph.videoPlayback.save(
            media,
            current.currentPosition,
            current.duration.coerceAtLeast(0),
            current.playbackState == Player.STATE_ENDED,
            sync,
            playedMillis,
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("position", player?.currentPosition ?: resumePosition)
        outState.putInt("stream", selectedStream)
        outState.putLong("episode", intent.getLongExtra("episode", -1))
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        resumePosition = player?.currentPosition ?: resumePosition
        persist(sync = true)
        loadJob?.cancel()
        sampleJob?.cancel()
        (playerView as? DoubleTapPlayerView)?.resetGesture()
        player?.release()
        player = null
        lastPlayingTick = 0L
        server?.stop()
        server = null
        super.onStop()
    }

    companion object {
        fun intent(
            context: Context,
            episodeId: Long,
        ) = Intent(context, VideoPlayerActivity::class.java).putExtra("episode", episodeId)
    }
}
