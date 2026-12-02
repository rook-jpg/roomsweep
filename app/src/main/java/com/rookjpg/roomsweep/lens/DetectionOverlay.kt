package com.rookjpg.roomsweep.lens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Draws the candidate box and, above it, the plain English label plus confidence.
 * The box coordinates arrive normalised to 0..1 so the same numbers work at any
 * preview size.
 */
class DetectionOverlay(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.resources.displayMetrics.density * 14f
        isFakeBoldText = true
    }

    private val captionBackground = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var box: RectF? = null
    private var confidence = 0
    private var label = ""
    private var rotation = 0

    fun update(box: RectF?, confidence: Int, label: String, rotation: Int) {
        this.box = box
        this.confidence = confidence
        this.label = label
        this.rotation = rotation
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val normalised = box ?: return
        if (width <= 0 || height <= 0) return

        val mapped = mapToView(normalised)

        val colour = when {
            confidence >= 85 -> Color.parseColor("#FFFF3B30")
            confidence >= LensScoring.ALERT_THRESHOLD -> Color.parseColor("#FFFFB020")
            else -> Color.parseColor("#FF6B7684")
        }

        stroke.color = colour
        fill.color = Color.argb(40, Color.red(colour), Color.green(colour), Color.blue(colour))
        canvas.drawRect(mapped, fill)
        canvas.drawRect(mapped, stroke)

        val text = if (label.isEmpty()) "$confidence%" else "$label  $confidence%"
        val textWidth = caption.measureText(text)
        val pad = caption.textSize * 0.3f
        val baseline = (mapped.top - caption.textSize * 0.45f).coerceAtLeast(caption.textSize)

        captionBackground.color = Color.argb(200, 7, 9, 12)
        canvas.drawRect(
            mapped.left,
            baseline - caption.textSize,
            mapped.left + textWidth + pad * 2f,
            baseline + pad,
            captionBackground
        )

        caption.color = colour
        canvas.drawText(text, mapped.left + pad, baseline, caption)
    }

    private fun mapToView(b: RectF): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        return when (rotation) {
            90 -> RectF((1f - b.bottom) * w, b.left * h, (1f - b.top) * w, b.right * h)
            180 -> RectF((1f - b.right) * w, (1f - b.bottom) * h, (1f - b.left) * w, (1f - b.top) * h)
            270 -> RectF(b.top * w, (1f - b.right) * h, b.bottom * w, (1f - b.left) * h)
            else -> RectF(b.left * w, b.top * h, b.right * w, b.bottom * h)
        }
    }
}
