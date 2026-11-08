package mihon.feature.video

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import eu.kanade.tachiyomi.R
import kotlin.math.abs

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
    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0L
    private var seekPosition = 0L
    private var dragDown: MotionEvent? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val hideFeedback = Runnable { feedback?.visibility = View.GONE }
    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onLongPress(e: MotionEvent) {
                val current = player ?: return
                if (scrubbing || !current.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) return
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
                if (boosting || currentEvent.pointerCount != 1 || !canSeek(current) ||
                    current.duration <= 0
                ) {
                    return false
                }
                val dx = currentEvent.x - downX
                val dy = currentEvent.y - downY
                if (!scrubbing && (abs(dx) < touchSlop || abs(dx) <= abs(dy))) return false
                scrubbing = true
                seekPosition = VideoSeek.scrub(startPosition, current.duration, dx, width)
                val delta = (seekPosition - startPosition) / 1000
                showFeedback(
                    "${timestamp(seekPosition)}  (${if (delta >= 0) "+" else ""}${delta}s)",
                    Gravity.CENTER,
                    persistent = true,
                )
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
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDown?.recycle()
                dragDown = MotionEvent.obtain(event)
                downX = event.x
                downY = event.y
                startPosition = player?.currentPosition ?: 0
            }
            MotionEvent.ACTION_MOVE -> {
                val down = dragDown
                val current = player
                val dx = event.x - downX
                val dy = event.y - downY
                // A horizontal drag may begin over the center transport buttons. Keep the
                // toolbar and bottom timeline/buttons in charge of their own touch events.
                val edge = 80 * resources.displayMetrics.density
                if (down != null && current != null && useController && canSeek(current) &&
                    current.duration > 0 && !boosting && event.pointerCount == 1 &&
                    downY in edge..(height - edge) && abs(dx) > touchSlop && abs(dx) > abs(dy)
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

    fun resetGesture() {
        if (boosting) player?.setPlaybackSpeed(1f)
        if (boosting || scrubbing) {
            removeCallbacks(hideFeedback)
            postDelayed(hideFeedback, 300)
        }
        boosting = false
        scrubbing = false
    }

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
        return "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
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
        super.onDetachedFromWindow()
    }
}
