package mihon.feature.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Local player feedback; brightness never writes the system setting. */
internal class PlayerLevelIndicator(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var brightness = true
    private var level = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    fun update(brightness: Boolean, level: Float) {
        this.brightness = brightness
        this.level = level
        contentDescription = "${if (brightness) "Brightness" else "Volume"} ${(level * 100).roundToInt()}%"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Draw in density-independent coordinates so the pill has the same proportions on every device.
        canvas.save()
        canvas.scale(width / 64f, height / 190f)
        paint.style = Paint.Style.FILL
        paint.color = 0xCC202124.toInt()
        canvas.drawRoundRect(0f, 0f, 64f, 190f, 32f, 32f, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        if (brightness) {
            canvas.drawCircle(32f, 25f, 5f, paint)
            repeat(8) {
                val angle = it * Math.PI / 4
                canvas.drawLine(
                    32 + cos(angle).toFloat() * 9,
                    25 + sin(angle).toFloat() * 9,
                    32 + cos(angle).toFloat() * 12,
                    25 + sin(angle).toFloat() * 12,
                    paint,
                )
            }
        } else {
            canvas.drawPath(
                Path().apply {
                    moveTo(21f, 21f)
                    lineTo(27f, 21f)
                    lineTo(34f, 15f)
                    lineTo(34f, 35f)
                    lineTo(27f, 29f)
                    lineTo(21f, 29f)
                    close()
                },
                paint,
            )
            paint.style = Paint.Style.STROKE
            canvas.drawArc(29f, 16f, 44f, 34f, -60f, 120f, false, paint)
            paint.style = Paint.Style.FILL
        }
        paint.color = 0x55FFFFFF
        canvas.drawRoundRect(25f, 48f, 39f, 150f, 7f, 7f, paint)
        canvas.save()
        canvas.clipRect(25f, 150 - 102 * level, 39f, 150f)
        paint.color = Color.WHITE
        canvas.drawRoundRect(25f, 48f, 39f, 150f, 7f, 7f, paint)
        canvas.restore()
        paint.textSize = 13f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("${(level * 100).roundToInt()}%", 32f, 174f, paint)
        canvas.restore()
    }
}
