package eu.kanade.presentation.more

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import android.view.ViewGroup
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.PathParser
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import eu.kanade.tachiyomi.R
import org.xmlpull.v1.XmlPullParser

/** Draw the actual brand vector contours, then hold until startup has completed. */
class MiyomiSplashView(context: Context, private val isReady: () -> Boolean) : View(context) {
    // The drawable is vector XML; its paths are intentionally read for the splash animation.
    @SuppressLint("ResourceType")
    private val paths = buildList {
        resources.getXml(R.drawable.ic_miyomi_splash).use { xml ->
            while (xml.eventType != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == "path") {
                    xml.getAttributeValue("http://schemas.android.com/apk/res/android", "pathData")?.let {
                        add(PathParser.createPathFromPathData(it))
                    }
                }
                xml.next()
            }
        }
    }
    private val contours = paths.flatMap { path ->
        buildList {
            val measure = PathMeasure(path, false)
            do {
                val contour = Path()
                measure.getSegment(0f, measure.length, contour, true)
                add(contour to measure.length)
            } while (measure.nextContour())
        }
    }
    private val totalLength = contours.sumOf { it.second.toDouble() }.toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.miyomi_icon_foreground)
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private var exiting = false
    private val checkReady = object : Runnable {
        override fun run() {
            if (progress >= 1f && isReady()) {
                exiting = true
                animate().alpha(0f).setDuration(350).withEndAction {
                    (parent as? ViewGroup)?.removeView(this@MiyomiSplashView)
                }.start()
            } else if (!exiting && isAttachedToWindow) {
                postOnAnimation(this)
            }
        }
    }

    init {
        setBackgroundColor(ContextCompat.getColor(context, R.color.miyomi_startup_background))
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Miyomi"
    }

    fun start() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            doOnEnd {
                progress = 1f
                invalidate()
            }
            start()
        }
        postOnAnimation(checkReady)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val logoWidth = minOf(width * 0.45f, 144 * resources.displayMetrics.density)
        val scale = logoWidth / 348f
        canvas.save()
        canvas.translate((width - logoWidth) / 2, (height - 307f * scale) / 2)
        canvas.scale(scale, scale)
        var remaining = totalLength * progress
        paint.style = Paint.Style.STROKE
        paint.alpha = 255
        contours.forEach { (path, length) ->
            if (remaining > 0) {
                val segment = Path()
                PathMeasure(path, false).getSegment(0f, minOf(length, remaining), segment, true)
                canvas.drawPath(segment, paint)
            }
            remaining -= length
        }
        if (progress > 0.8f) {
            paint.style = Paint.Style.FILL
            paint.alpha = ((progress - 0.8f) / 0.2f * 255).toInt().coerceIn(0, 255)
            paths.forEachIndexed { index, path ->
                if (index == paths.lastIndex) path.fillType = Path.FillType.EVEN_ODD
                canvas.drawPath(path, paint)
            }
        }
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animate().cancel()
        removeCallbacks(checkReady)
        super.onDetachedFromWindow()
    }
}
