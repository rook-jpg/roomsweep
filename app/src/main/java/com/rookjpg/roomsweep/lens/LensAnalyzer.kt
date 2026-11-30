package com.rookjpg.roomsweep.lens

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/** What one analysed frame told us. */
data class LensResult(
    val brightFraction: Float,
    val cluster: RectF?,
    val note: String,
    val frameWidth: Int,
    val frameHeight: Int
)

/**
 * Looks for the two things a hidden camera actually gives away optically.
 *
 * [Mode.IR_BLOOM] runs with the torch off. Night vision cameras surround the
 * lens with infrared LEDs. Most phone sensors still register 850 nm and 940 nm
 * light even through an IR cut filter, and it renders as a small clipped bright
 * patch, often violet or white. A dark room plus one small bright patch is a
 * real signal.
 *
 * [Mode.TORCH_GLINT] runs with the torch on. A glass lens reflects the torch
 * straight back at you, like a cat's eye, producing a compact specular glint
 * that a plastic surface or fabric does not.
 *
 * Both are heuristics, not proof. The result is deliberately called a candidate.
 */
class LensAnalyzer(
    private val mode: Mode,
    private val onResult: (LensResult) -> Unit
) : ImageAnalysis.Analyzer {

    enum class Mode { IR_BLOOM, TORCH_GLINT }

    override fun analyze(image: ImageProxy) {
        val width = image.width
        val height = image.height
        val result = try {
            val bitmap: Bitmap = image.toBitmap()
            analyse(bitmap, mode)
        } catch (t: Throwable) {
            LensResult(0f, null, "Could not read this frame (${t.javaClass.simpleName})", width, height)
        } finally {
            image.close()
        }
        onResult(result)
    }

    private fun analyse(bitmap: Bitmap, mode: Mode): LensResult {
        val width = bitmap.width
        val height = bitmap.height
        if (width < 16 || height < 16) {
            return LensResult(0f, null, "Frame too small to analyse", width, height)
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val step = 3
        var sampled = 0
        var hits = 0
        var lumaSum = 0L
        var minX = width
        var maxX = -1
        var minY = height
        var maxY = -1

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val pixel = pixels[y * width + x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val luma = (r * 299 + g * 587 + b * 114) / 1000

                lumaSum += luma
                sampled++

                if (isCandidate(r, g, b, luma, mode)) {
                    hits++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += step
            }
            y += step
        }

        if (sampled == 0) {
            return LensResult(0f, null, "Empty frame", width, height)
        }

        val brightFraction = hits.toFloat() / sampled.toFloat()
        val averageLuma = (lumaSum / sampled).toInt()

        if (hits == 0) {
            val hint = if (mode == Mode.IR_BLOOM) {
                "No IR bloom in view. Keep the room dark and turn slowly."
            } else {
                "No glint in view. Sweep across glass, vents and smoke detectors."
            }
            return LensResult(brightFraction, null, hint, width, height)
        }

        // A large bright area is almost always a lamp, a window or a TV, not a lens.
        if (brightFraction > 0.06f) {
            return LensResult(
                brightFraction,
                null,
                "View is too bright to judge. Dim the room or avoid pointing at a light.",
                width,
                height
            )
        }

        val boxWidth = (maxX - minX + 1).toFloat()
        val boxHeight = (maxY - minY + 1).toFloat()
        val boxArea = boxWidth * boxHeight
        val approxBrightPixels = hits.toFloat() * step.toFloat() * step.toFloat()
        val fillRatio = if (boxArea <= 0f) 0f else approxBrightPixels / boxArea

        // A tight, well filled cluster is what a lens or an LED ring looks like.
        // A diffuse glow smeared over a large box is not.
        if (fillRatio < 0.02f || boxArea < 9f) {
            return LensResult(
                brightFraction,
                null,
                "Bright area is too spread out to be a lens.",
                width,
                height
            )
        }

        val box = RectF(minX.toFloat(), minY.toFloat(), maxX + 1f, maxY + 1f)
        val note = buildString {
            append("Candidate in view")
            append(" (")
            append(if (mode == Mode.IR_BLOOM) "IR bloom" else "torch glint")
            append(", ambient ")
            append(averageLuma)
            append(")")
        }
        return LensResult(brightFraction, box, note, width, height)
    }

    private fun isCandidate(r: Int, g: Int, b: Int, luma: Int, mode: Mode): Boolean {
        return when (mode) {
            // Clipped bright pixels, plus the violet cast that IR LEDs often show.
            Mode.IR_BLOOM -> luma >= 238 || (luma >= 150 && b > g + 22 && b > 90)
            // Only truly clipped pixels: a specular return, not a bright surface.
            Mode.TORCH_GLINT -> luma >= 246 && r > 200 && g > 200 && b > 200
        }
    }
}
