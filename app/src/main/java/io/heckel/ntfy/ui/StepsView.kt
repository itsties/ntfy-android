package io.heckel.ntfy.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Shows the progress of a task as individual steps, e.g. 2 of 4 completed. This is a bar like the regular
 * progress bar, but divided into segments, similar to how Android 16+ shows it in notifications.
 */
class StepsView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val completedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colors.primary(context) }
    private val remainingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Colors.primary(context)
        alpha = REMAINING_ALPHA
    }
    private val rect = RectF()
    private var value = 0
    private var max = 0

    fun setSteps(value: Int, max: Int) {
        this.value = value
        this.max = max
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = resolveSize((HEIGHT_DP * density).toInt() + paddingTop + paddingBottom, heightMeasureSpec)
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), height)
    }

    override fun onDraw(canvas: Canvas) {
        if (max <= 0) {
            return
        }
        val gap = GAP_DP * density
        val radius = RADIUS_DP * density
        val stepWidth = (width - gap * (max - 1)) / max
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (step in 0 until max) {
            val position = if (rtl) max - 1 - step else step
            val left = position * (stepWidth + gap)
            rect.set(left, paddingTop.toFloat(), left + stepWidth, (height - paddingBottom).toFloat())
            canvas.drawRoundRect(rect, radius, radius, if (step < value) completedPaint else remainingPaint)
        }
    }

    companion object {
        private const val HEIGHT_DP = 4
        private const val GAP_DP = 4
        private const val RADIUS_DP = 2
        private const val REMAINING_ALPHA = 60 // Of 255
    }
}
