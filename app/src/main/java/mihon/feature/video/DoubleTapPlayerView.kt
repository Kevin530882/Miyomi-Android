package mihon.feature.video

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import eu.kanade.tachiyomi.R

/** Handle video-surface taps here so controller buttons and the scrubber keep their own touch events. */
@UnstableApi
class DoubleTapPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : PlayerView(context, attrs, defStyleAttr) {
    private var feedback: TextView? = null
    private val hideFeedback = Runnable { feedback?.visibility = View.GONE }
    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val current = player ?: return true
                if (!current.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) ||
                    !current.isCurrentMediaItemSeekable
                ) {
                    return true
                }
                val backwards = e.x < width / 2f
                current.seekTo(VideoSeek.target(current.currentPosition, current.duration, backwards))
                showSeekFeedback(backwards)
                return true
            }
        },
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (player == null || !useController) return super.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    private fun showSeekFeedback(backwards: Boolean) {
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
        label.text = context.getString(
            if (backwards) R.string.video_seek_back_feedback else R.string.video_seek_forward_feedback,
        )
        label.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_VERTICAL or if (backwards) Gravity.LEFT else Gravity.RIGHT,
        ).apply {
            leftMargin = width / 6
            rightMargin = width / 6
        }
        label.visibility = View.VISIBLE
        removeCallbacks(hideFeedback)
        postDelayed(hideFeedback, 700)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideFeedback)
        super.onDetachedFromWindow()
    }
}
