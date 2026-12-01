package com.rookjpg.roomsweep.lens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Draws the candidate box and its confidence on top of the camera preview.
 *
 * The box arrives in normalised 0..1 coordinates so it does not matter what
 * resolution the analyser worked at. Colour carries meaning: red is a strong
 * candidate, amber is borderline, grey means it was measured and rejected.
 */
class DetectionOverlay(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 44f
        isFakeBoldText = true
    }

    private var box: RectF? = null
    private var confidence = 0
    private var rotation = 0

    fun update(box: RectF?, confidence: Int, rotation: Int) {
        this.box = box
        this.confidence = confidence
        this.rotation = rotation
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val source = box ?: return
        if (width == 0 || height == 0) return

        val colour = when {
            confidence >= 85 -> Color.parseColor("#FFFF3B30")
            confidence >= LensScoring.ALERT_THRESHOLD -> Color.parseColor("#FFFFB020")
            else -> Color.parseColor("#FF7A8494")
        }
        stroke.color = colour
        fill.color = Color.argb(48, Color.red(colour), Color.green(colour), Color.blue(colour))
        label.color = colour

        val mapped = mapToView(source)
        canvas.drawRect(mapped, fill)
        canvas.drawRect(mapped, stroke)

        val text = "$confidence%"
        val textY = if (mapped.top > 56f) mapped.top - 14f else mapped.top + 52f
        canvas.drawText(text, mapped.left, textY, label)
    }

    /** Maps a normalised box onto the view, accounting for the sensor rotation. */
    private fun mapToView(source: RectF): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        return when (((rotation % 360) + 360) % 360) {
            90 -> RectF(
                (1f - source.bottom) * w,
                source.left * h,
                (1f - source.top) * w,
                source.right * h
            )
            180 -> RectF(
                (1f - source.right) * w,
                (1f - source.bottom) * h,
                (1f - source.left) * w,
                (1f - source.top) * h
            )
            270 -> RectF(
                source.top * w,
                (1f - source.right) * h,
                source.bottom * w,
                (1f - source.left) * h
            )
            else -> RectF(
                source.left * w,
                source.top * h,
                source.right * w,
                source.bottom * h
            )
        }
    }
}
