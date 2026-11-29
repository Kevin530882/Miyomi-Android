package mihon.feature.video

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.provider.Settings
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import eu.kanade.tachiyomi.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** Handle video-surface taps here so controller buttons and the scrubber keep their own touch events. */
@UnstableApi
class DoubleTapPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : PlayerView(context, attrs, defStyleAttr) {
    private var feedback: TextView? = null
    private var boosting = false
    private var scrubbing = false
    val isGestureScrubbing get() = scrubbing
    var onZoomChanged: ((Boolean) -> Unit)? = null
    private var multiTouch = false
    private var pinchScale = 1f
    private var pinchToggled = false
    private var controlsBeforeScrub = false
    private var scrubTimeline: DefaultTimeBar? = null
    private val scale = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                pinchScale = 1f
                pinchToggled = false
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                pinchScale *= detector.scaleFactor
                if (!pinchToggled && (pinchScale >= 1.15f || pinchScale <= 0.85f)) {
                    val fill = pinchScale >= 1.15f
                    resizeMode =
                        if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    onZoomChanged?.invoke(fill)
                    showFeedback(
                        context.getString(
                            if (fill) R.string.video_player_zoom_fill else R.string.video_player_zoom_original,
                        ),
                        Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                    )
                    removeCallbacks(hideFeedback)
                    postDelayed(hideFeedback, 1500)
                    pinchToggled = true
                }
                return true
            }
        },
    )
    private var adjustingLevel = false
    private var brightnessGesture = false
    private var startLevel = 0f
    private var levelIndicator: PlayerLevelIndicator? = null
    private var controllerTimeout = 5000
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val activity: Activity?
        get() = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
    private val hideLevel = Runnable {
        levelIndicator?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction {
            levelIndicator?.visibility = View.GONE
        }?.start()
    }
    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0L
    private var seekPosition = 0L
    private var dragDown: MotionEvent? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val hideFeedback = Runnable {
        feedback?.animate()?.alpha(0f)?.setDuration(180)?.withEndAction { feedback?.visibility = View.GONE }?.start()
    }
    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onLongPress(e: MotionEvent) {
                val current = player ?: return
                if (scrubbing || adjustingLevel ||
                    !current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)
                ) {
                    return
                }
                boosting = true
                current.setPlaybackSpeed(2f)
                showFeedback("2.0×", Gravity.TOP or Gravity.CENTER_HORIZONTAL, persistent = true)
            }

            override fun onScroll(
                first: MotionEvent?,
                currentEvent: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                val current = player ?: return false
                if (boosting || currentEvent.pointerCount != 1) {
                    return false
                }
                val dx = currentEvent.x - downX
                val dy = currentEvent.y - downY
                if (!scrubbing && !adjustingLevel) {
                    if (maxOf(abs(dx), abs(dy)) < touchSlop) return false
                    if (abs(dy) > abs(dx)) {
                        adjustingLevel = true
                    } else {
                        if (!canSeek(current) || current.duration <= 0) return false
                        scrubbing = true
                        controllerTimeout = controllerShowTimeoutMs
                        controlsBeforeScrub = isControllerFullyVisible
                        controllerShowTimeoutMs = 0
                        setControllerAnimationEnabled(false)
                        hideController()
                    }
                }
                if (adjustingLevel) {
                    adjustLevel(dy)
                    return true
                }
                seekPosition = VideoSeek.scrub(startPosition, current.duration, dx, width)
                showScrubFeedback(current.duration)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val current = player ?: return true
                if (!canSeek(current)) {
                    return true
                }
                val backwards = e.x < width / 2f
                current.seekTo(VideoSeek.target(current.currentPosition, current.duration, backwards))
                showSeekFeedback(backwards)
                return true
            }
        },
    )

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (useController && event.pointerCount > 1) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDown?.recycle()
                dragDown = MotionEvent.obtain(event)
                downX = event.x
                downY = event.y
                startPosition = player?.currentPosition ?: 0
                captureLevel()
            }
            MotionEvent.ACTION_MOVE -> {
                val down = dragDown
                val current = player
                val dx = event.x - downX
                val dy = event.y - downY
                // A horizontal drag may begin over the center transport buttons. Keep the
                // toolbar and bottom timeline/buttons in charge of their own touch events.
                val edge = 80 * resources.displayMetrics.density
                val horizontal = abs(dx) > abs(dy)
                if (down != null && current != null && useController &&
                    (
                        !horizontal || (
                            canSeek(
                                current,
                            ) && current.duration > 0
                            )
                        ) && !boosting && event.pointerCount == 1 &&
                    downY in edge..(height - edge) && maxOf(abs(dx), abs(dy)) > touchSlop
                ) {
                    gestures.onTouchEvent(down)
                    down.recycle()
                    dragDown = null
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                dragDown?.recycle()
                dragDown = null
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (player == null || !useController) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            resetGesture()
            downX = event.x
            downY = event.y
            startPosition = player?.currentPosition ?: 0
            captureLevel()
        }
        scale.onTouchEvent(event)
        if (event.pointerCount > 1 || multiTouch) {
            if (!multiTouch) {
                resetGesture()
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                gestures.onTouchEvent(cancel)
                cancel.recycle()
                multiTouch = true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                multiTouch = false
            }
            return true
        }
        gestures.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                if (scrubbing) player?.takeIf(::canSeek)?.seekTo(seekPosition)
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> resetGesture()
        }
        return true
    }

    private fun canSeek(current: Player) = current.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) &&
        current.isCurrentMediaItemSeekable

    fun prepareForPictureInPicture() {
        resetGesture()
        removeCallbacks(hideFeedback)
        removeCallbacks(hideLevel)
        feedback?.animate()?.cancel()
        feedback?.visibility = View.GONE
        levelIndicator?.animate()?.cancel()
        levelIndicator?.visibility = View.GONE
        scrubTimeline?.visibility = View.GONE
        useController = false
        hideController()
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    fun resetGesture() {
        if (boosting) player?.setPlaybackSpeed(1f)
        if (boosting || scrubbing) {
            removeCallbacks(hideFeedback)
            postDelayed(hideFeedback, 300)
        }
        if (scrubbing) {
            scrubTimeline?.visibility = View.GONE
            feedback?.visibility = View.GONE
            if (controlsBeforeScrub) showController() else hideController()
            controllerShowTimeoutMs = controllerTimeout
            setControllerAnimationEnabled(true)
        }
        if (adjustingLevel) {
            removeCallbacks(hideLevel)
            postDelayed(hideLevel, 250)
        }
        boosting = false
        scrubbing = false
        adjustingLevel = false
    }

    private fun captureLevel() {
        brightnessGesture = downX < width / 2f
        startLevel = if (brightnessGesture) {
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                ?: (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
        } else {
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        }
    }

    private fun adjustLevel(dy: Float) {
        val level = (startLevel - dy / (height * 0.7f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val actual = if (brightnessGesture) {
            activity?.window?.let { window ->
                window.attributes = window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
            }
            level
        } else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val volume = (level * max).roundToInt()
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
        val overlay = overlayFrameLayout ?: return
        val indicator = levelIndicator ?: PlayerLevelIndicator(context).also {
            overlay.addView(it, FrameLayout.LayoutParams(dp(64), dp(190), Gravity.CENTER_VERTICAL or Gravity.LEFT))
            levelIndicator = it
        }
        indicator.layoutParams = (indicator.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = Gravity.CENTER_VERTICAL or if (brightnessGesture) Gravity.LEFT else Gravity.RIGHT
            leftMargin = dp(28)
            rightMargin = dp(28)
        }
        indicator.animate().cancel()
        indicator.alpha = 1f
        indicator.visibility = View.VISIBLE
        indicator.update(brightnessGesture, actual)
        removeCallbacks(hideLevel)
    }

    private fun showScrubFeedback(duration: Long) {
        showFeedback(
            "${timestamp(seekPosition)} / ${timestamp(duration)}",
            Gravity.BOTTOM or Gravity.LEFT,
            persistent = true,
        )
        feedback?.apply {
            setBackgroundColor(Color.TRANSPARENT)
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
            layoutParams =
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.LEFT,
                ).apply {
                    leftMargin = dp(12)
                    bottomMargin = dp(12)
                }
        }
        val overlay = overlayFrameLayout ?: return
        val bar = scrubTimeline ?: DefaultTimeBar(context).also {
            overlay.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(12), Gravity.BOTTOM))
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            scrubTimeline = it
        }
        bar.visibility = View.VISIBLE
        bar.setDuration(duration)
        bar.setPosition(seekPosition)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun showSeekFeedback(backwards: Boolean) {
        showFeedback(
            context.getString(
                if (backwards) R.string.video_seek_back_feedback else R.string.video_seek_forward_feedback,
            ),
            Gravity.CENTER_VERTICAL or if (backwards) Gravity.LEFT else Gravity.RIGHT,
        )
    }

    private fun showFeedback(text: String, alignment: Int, persistent: Boolean = false) {
        val overlay = overlayFrameLayout ?: return
        val label = feedback ?: TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            val padding = (12 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(0xAA000000.toInt())
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            overlay.addView(this)
            feedback = this
        }
        label.animate().cancel()
        label.alpha = 1f
        label.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xAA000000.toInt())
            cornerRadius = dp(6).toFloat()
        }
        label.text = text
        label.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            alignment,
        ).apply {
            leftMargin = width / 6
            rightMargin = width / 6
            topMargin = (32 * resources.displayMetrics.density).toInt()
        }
        label.visibility = View.VISIBLE
        removeCallbacks(hideFeedback)
        if (!persistent) postDelayed(hideFeedback, 700)
    }

    private fun timestamp(position: Long): String {
        val seconds = position / 1000
        return "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus) resetGesture()
        super.onWindowFocusChanged(hasWindowFocus)
    }

    override fun onDetachedFromWindow() {
        dragDown?.recycle()
        dragDown = null
        resetGesture()
        removeCallbacks(hideFeedback)
        removeCallbacks(hideLevel)
        levelIndicator?.animate()?.cancel()
        super.onDetachedFromWindow()
    }
}
