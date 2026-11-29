package mihon.feature.video

import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.core.content.ContextCompat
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
    private val session get() = appGraph.videoPlayerSession
    private var player: ExoPlayer?
        get() = session.player
        set(value) {
            session.player = value
        }
    private var error: String?
        get() = session.error
        set(value) {
            session.error = value
        }
    private var streams: List<Video>
        get() = session.streams
        set(value) {
            session.streams = value
        }
    private var chooseStream: Boolean
        get() = session.chooseStream
        set(value) {
            session.chooseStream = value
        }
    private var episode: VideoEpisode?
        get() = session.episode
        set(value) {
            session.episode = value
        }
    private var title: VideoTitle?
        get() = session.title
        set(value) {
            session.title = value
        }
    private var queue: List<VideoEpisode>
        get() = session.queue
        set(value) {
            session.queue = value
        }
    private var streamRefreshAttempts: Int
        get() = session.streamRefreshAttempts
        set(value) {
            session.streamRefreshAttempts = value
        }
    private var selectedStream: Int
        get() = session.selectedStream
        set(value) {
            session.selectedStream = value
        }
    private var resumePosition: Long
        get() = session.resumePosition
        set(value) {
            session.resumePosition = value
        }
    private var playerView: PlayerView? = null
    private var inPictureInPicture by mutableStateOf(false)
    private var enteringPictureInPicture by mutableStateOf(false)
    private var wasInPictureInPicture = false
    private val pipUi get() = inPictureInPicture || enteringPictureInPicture

    private val pipAction = "app.miyomi.PLAYBACK_TOGGLE"
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == pipAction) player?.let { if (it.playWhenReady) it.pause() else it.play() }
        }
    }

    init {
        registerSecureActivity(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(pipAction), ContextCompat.RECEIVER_NOT_EXPORTED)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        inPictureInPicture = isInPictureInPictureMode
        wasInPictureInPicture = inPictureInPicture
        applyLandscape()
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this) { leaveFullscreenOrFinish() }
        savedInstanceState?.getLong("episode", intent.getLongExtra("episode", -1))?.let {
            intent.putExtra("episode", it)
        }
        setComposeContent {
            androidx.compose.material3.Surface(color = Color.Black, contentColor = Color.White) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = {
                            (
                                LayoutInflater.from(
                                    it,
                                ).inflate(R.layout.video_player, null, false) as PlayerView
                                ).apply {
                                playerView = this
                                keepScreenOn = true
                                controllerAutoShow = false
                                setShowSubtitleButton(true)
                                findViewById<View>(R.id.video_player_previous).setOnClickListener { moveEpisode(-1) }
                                findViewById<View>(R.id.video_player_next).setOnClickListener { moveEpisode(1) }
                                setFullscreenButtonClickListener { enterFloatingWindow() }
                                findViewById<View>(R.id.video_player_back).setOnClickListener {
                                    leaveFullscreenOrFinish()
                                }
                                findViewById<View>(R.id.video_player_streams).setOnClickListener {
                                    chooseStream = streams.isNotEmpty()
                                }
                                findViewById<View>(R.id.video_player_quality).setOnClickListener {
                                    showQualityDialog()
                                }
                                findViewById<ImageButton>(androidx.media3.ui.R.id.exo_fullscreen).apply {
                                    setImageResource(R.drawable.ic_video_pip)
                                    contentDescription = getString(R.string.video_player_floating)
                                    visibility =
                                        if (packageManager.hasSystemFeature(
                                                PackageManager.FEATURE_PICTURE_IN_PICTURE,
                                            )
                                        ) {
                                            View.VISIBLE
                                        } else {
                                            View.GONE
                                        }
                                }
                                (this as DoubleTapPlayerView).onZoomChanged = { session.zoomed = it }
                                resizeMode = if (session.zoomed && !pipUi) {
                                    androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                } else {
                                    androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                                setControllerVisibilityListener(
                                    PlayerView.ControllerVisibilityListener { visibility ->
                                        if (!pipUi &&
                                            !(this as DoubleTapPlayerView).isGestureScrubbing
                                        ) {
                                            session.controlsVisible = visibility == View.VISIBLE
                                        }
                                    },
                                )
                                if (session.controlsVisible && !pipUi) showController() else hideController()
                            }
                        },
                        update = {
                            it.player = player
                            it.useController = !pipUi
                            it.resizeMode = if (pipUi || !session.zoomed) {
                                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                            } else {
                                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            }
                            if (pipUi) it.hideController()
                            it.findViewById<ImageButton>(
                                androidx.media3.ui.R.id.exo_fullscreen,
                            ).apply {
                                setImageResource(R.drawable.ic_video_pip)
                                contentDescription = getString(R.string.video_player_floating)
                            }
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
                    if (!pipUi && player == null &&
                        error == null
                    ) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                    error?.takeUnless { pipUi }?.let { message ->
                        Column(
                            Modifier.align(Alignment.Center).widthIn(max = 480.dp)
                                .background(Color.Black.copy(alpha = 0.85f)).padding(24.dp),
                        ) {
                            VideoErrorToast(message)
                            Button(onClick = {
                                resumePosition = player?.currentPosition ?: resumePosition
                                streams = emptyList()
                                streamRefreshAttempts = 0
                                startPlayback()
                            }) { Text("Retry") }
                        }
                    }
                }
                if (chooseStream && !pipUi) {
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

    private fun leaveFullscreenOrFinish() {
        finish()
    }

    private fun applyLandscape() {
        if (VideoPictureInPicture.mayApplyLandscape(isInPictureInPictureMode, enteringPictureInPicture, isFinishing) &&
            requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isInPictureInPictureMode && !enteringPictureInPicture) wasInPictureInPicture = false
        applyLandscape()
        hideSystemBars()
    }

    private fun hideSystemBars() {
        if (isInPictureInPictureMode || pipUi) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isInPictureInPictureMode) return
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        session.onChanged = {
            intent.putExtra("episode", session.episodeId)
            updatePictureInPictureParams()
            if (player?.isPlaying == true) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        session.backgrounded = false
        session.open(intent.getLongExtra("episode", -1))
        if (session.pausedForBackground) player?.play()
        session.pausedForBackground = false
    }

    private fun canEnterPictureInPicture(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && !isFinishing &&
            pipAllowed() && error == null && player?.let {
                it.playWhenReady && it.playbackState in listOf(Player.STATE_READY, Player.STATE_BUFFERING)
            } == true

    private fun pictureInPictureParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        val size = player?.videoSize
        val (numerator, denominator) = VideoPictureInPicture.aspectRatio(
            size?.width ?: 0,
            size?.height ?: 0,
            size?.pixelWidthHeightRatio ?: 1f,
        )
        builder.setAspectRatio(Rational(numerator, denominator))
        val bounds = Rect()
        (playerView?.videoSurfaceView ?: playerView)?.takeIf { it.getGlobalVisibleRect(bounds) && !bounds.isEmpty }
            ?.let { builder.setSourceRectHint(bounds) }
        val playing = player?.playWhenReady == true
        val toggle = PendingIntent.getBroadcast(
            this,
            0,
            Intent(pipAction).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.setActions(
            listOf(
                RemoteAction(
                    Icon.createWithResource(
                        this,
                        if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    ),
                    getString(if (playing) R.string.video_player_pause else R.string.video_player_play),
                    getString(if (playing) R.string.video_player_pause else R.string.video_player_play),
                    toggle,
                ),
            ),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Button and Home use the same explicit entry path; never race an automatic entry.
            builder.setAutoEnterEnabled(false)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun pipAllowed(): Boolean = (getSystemService(APP_OPS_SERVICE) as AppOpsManager)
        .checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(), packageName) ==
        AppOpsManager.MODE_ALLOWED

    private fun enterFloatingWindow(): Boolean {
        if (isInPictureInPictureMode || enteringPictureInPicture) return true
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            showPipFailure(getString(R.string.video_player_pip_unsupported))
            return false
        }
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || isFinishing) {
            showPipFailure(getString(R.string.video_player_pip_not_resumed))
            return false
        }
        if (!pipAllowed()) {
            android.app.AlertDialog.Builder(this).setMessage(R.string.video_player_pip_disabled)
                .setPositiveButton(R.string.video_player_open_settings) { _, _ ->
                    val setting = Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", "package:$packageName".toUri())
                    startActivity(
                        setting.takeIf { it.resolveActivity(packageManager) != null }
                            ?: Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                "package:$packageName".toUri(),
                            ),
                    )
                }.setNegativeButton(android.R.string.cancel, null).show()
            return false
        }
        enteringPictureInPicture = true
        (playerView as? DoubleTapPlayerView)?.prepareForPictureInPicture()
        return try {
            val entered = enterPictureInPictureMode(pictureInPictureParams())
            if (!entered) {
                cancelPipEntry(getString(R.string.video_player_pip_rejected))
            }
            // Android reveals the existing Activity underneath. Starting/reordering another
            // Activity here races the PiP transition and can bring the pinned task forward.
            entered
        } catch (error: RuntimeException) {
            cancelPipEntry(error.message ?: error.javaClass.simpleName)
            false
        }
    }

    private fun cancelPipEntry(reason: String) {
        enteringPictureInPicture = false
        playerView?.apply {
            useController = true
            resizeMode = if (session.zoomed) {
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            } else {
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            if (session.controlsVisible) showController() else hideController()
        }
        showPipFailure(reason)
    }

    private fun showPipFailure(reason: String) {
        android.widget.Toast.makeText(
            this,
            getString(R.string.video_player_pip_failed, reason),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }

    private fun updatePictureInPictureParams() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && !isFinishing) {
            try {
                setPictureInPictureParams(pictureInPictureParams())
            } catch (error: RuntimeException) {
                showPipFailure(error.message ?: error.javaClass.simpleName)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (canEnterPictureInPicture()) enterFloatingWindow()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        enteringPictureInPicture = false
        if (isInPictureInPictureMode) {
            wasInPictureInPicture = true
            (playerView as? DoubleTapPlayerView)?.prepareForPictureInPicture()
        } else {
            (playerView as? DoubleTapPlayerView)?.resetGesture()
        }
        playerView?.apply {
            resizeMode = if (isInPictureInPictureMode || !session.zoomed) {
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            } else {
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            useController = !isInPictureInPictureMode
            if (isInPictureInPictureMode || !session.controlsVisible) hideController() else showController()
        }
        // Expansion resumes this Activity; onResume applies landscape only outside PiP.
        // Dismissal is handled by onStop, never inferred from a transient lifecycle state.
    }

    private fun startPlayback() = session.startPlayback()
    private fun moveEpisode(direction: Int) = session.moveEpisode(direction)
    private fun persist(sync: Boolean) = session.persist(sync)

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("position", player?.currentPosition ?: resumePosition)
        outState.putInt("stream", selectedStream)
        outState.putLong("episode", session.episodeId)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        persist(sync = true)
        (playerView as? DoubleTapPlayerView)?.resetGesture()
        val interactive = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        val locked = (getSystemService(KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        when (
            VideoPictureInPicture.stopAction(
                inPip = isInPictureInPictureMode || wasInPictureInPicture,
                enteringPip = enteringPictureInPicture,
                changingConfigurations = isChangingConfigurations,
                finishing = isFinishing,
                interactive = interactive,
                locked = locked,
            )
        ) {
            VideoPictureInPicture.StopAction.RETAIN -> Unit
            VideoPictureInPicture.StopAction.CLOSE -> {
                session.close()
                if (!isFinishing) finish()
            }
            VideoPictureInPicture.StopAction.PAUSE -> {
                session.backgrounded = true
                session.pausedForBackground = player?.playWhenReady ?: session.desiredPlaying
                player?.pause()
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        session.onChanged = null
        if (VideoPictureInPicture.closeOnDestroy(isFinishing, isChangingConfigurations)) session.close()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == pipAction) return
        setIntent(intent)
        session.open(intent.getLongExtra("episode", -1))
        applyLandscape()
    }

    companion object {
        fun intent(
            context: Context,
            episodeId: Long,
        ) = Intent(
            context,
            VideoPlayerActivity::class.java,
        ).putExtra(
            "episode",
            episodeId,
        ).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
