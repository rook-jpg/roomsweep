package com.rookjpg.roomsweep.lens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Draws the candidate box over the camera preview.
 *
 * The mapping is approximate: it accounts for the 90 degree steps the sensor
 * reports, not for lens distortion or the exact preview crop.
 */
class DetectionOverlay(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#FFFF3B30")
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#33FF3B30")
    }

    private var cluster: RectF? = null
    private var frameWidth = 0
    private var frameHeight = 0
    private var rotationDegrees = 0

    fun update(box: RectF?, width: Int, height: Int, rotation: Int) {
        cluster = box
        frameWidth = width
        frameHeight = height
        rotationDegrees = rotation
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val box = cluster ?: return
        if (frameWidth <= 0 || frameHeight <= 0) return

        val mapped = mapToView(box)
        canvas.drawRect(mapped, fillPaint)
        canvas.drawRect(mapped, strokePaint)
    }

    private fun mapToView(box: RectF): RectF {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()

        return when (rotationDegrees) {
            90 -> {
                val scaleX = viewWidth / frameHeight.toFloat()
                val scaleY = viewHeight / frameWidth.toFloat()
                RectF(
                    (frameHeight - box.bottom) * scaleX,
                    box.left * scaleY,
                    (frameHeight - box.top) * scaleX,
                    box.right * scaleY
                )
            }

            180 -> {
                val scaleX = viewWidth / frameWidth.toFloat()
                val scaleY = viewHeight / frameHeight.toFloat()
                RectF(
                    (frameWidth - box.right) * scaleX,
                    (frameHeight - box.bottom) * scaleY,
                    (frameWidth - box.left) * scaleX,
                    (frameHeight - box.top) * scaleY
                )
            }

            270 -> {
                val scaleX = viewWidth / frameHeight.toFloat()
                val scaleY = viewHeight / frameWidth.toFloat()
                RectF(
                    box.top * scaleX,
                    (frameWidth - box.right) * scaleY,
                    box.bottom * scaleX,
                    (frameWidth - box.left) * scaleY
                )
            }

            else -> {
                val scaleX = viewWidth / frameWidth.toFloat()
                val scaleY = viewHeight / frameHeight.toFloat()
                RectF(
                    box.left * scaleX,
                    box.top * scaleY,
                    box.right * scaleX,
                    box.bottom * scaleY
                )
            }
        }
    }
}
