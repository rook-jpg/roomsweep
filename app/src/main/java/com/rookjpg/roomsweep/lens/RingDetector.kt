package com.rookjpg.roomsweep.lens

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

/** One small bright dot, in normalised 0..1 frame coordinates. */
data class Dot(val x: Float, val y: Float, val areaPx: Int, val peakLuma: Int)

/** A ring of small lights with a dark centre. */
data class RingResult(
    val centreX: Float,
    val centreY: Float,
    val radius: Float,
    val dots: Int,
    val spread: Float,
    val confidence: Int
)

/**
 * Finds the pattern a night vision camera makes.
 *
 * A hidden camera with night vision carries a ring of infrared LEDs around its
 * lens. Through a phone sensor that ring shows up as several small bright dots
 * with a dark hole in the middle. Scoring the dots one at a time throws that
 * signature away: each dot is tiny, scores low, and gets dismissed as noise.
 *
 * So this looks at the arrangement instead. Dots of a similar size, sitting on a
 * circle, wrapping most of the way around, with nothing bright in the centre.
 * Random lights in a room do not do that.
 */
object RingDetector {

    const val MIN_DOTS = 5
    private const val MIN_DOT_AREA = 2
    private const val MAX_DOT_AREA = 80
    private const val MIN_DOT_PEAK = 200
    private const val MAX_SPREAD = 0.20
    private const val MIN_RADIUS = 0.02
    private const val MAX_RADIUS = 0.45
    private const val MIN_COVERAGE_DEGREES = 240.0

    fun find(candidates: List<Dot>): RingResult? {
        val dots = candidates.filter { it.peakLuma >= MIN_DOT_PEAK && it.areaPx in MIN_DOT_AREA..MAX_DOT_AREA }
        if (dots.size < MIN_DOTS) return null

        // One array of LEDs, so the dots should be of a similar size.
        val areas = dots.map { it.areaPx }.sorted()
        val median = areas[areas.size / 2].toDouble()
        if (median <= 0.0) return null
        val similar = dots.filter { it.areaPx >= median * 0.4 && it.areaPx <= median * 2.5 }
        if (similar.size < MIN_DOTS) return null

        val cx = similar.map { it.x.toDouble() }.average()
        val cy = similar.map { it.y.toDouble() }.average()

        val distances = similar.map { d ->
            val dx = d.x - cx
            val dy = d.y - cy
            sqrt(dx * dx + dy * dy)
        }
        val radius = distances.average()
        if (radius < MIN_RADIUS || radius > MAX_RADIUS) return null

        val spread = distances.map { abs(it - radius) / radius }.average()
        if (spread > MAX_SPREAD) return null

        // The dots have to wrap around the centre. A row of lights along one
        // edge of the frame is not a ring.
        val angles = similar.map { atan2(it.y - cy, it.x - cx) }.sorted()
        var largestGap = angles[0] + (2.0 * PI - angles[angles.size - 1])
        for (i in 1 until angles.size) largestGap = max(largestGap, angles[i] - angles[i - 1])
        val coverage = 2.0 * PI - largestGap
        if (coverage < Math.toRadians(MIN_COVERAGE_DEGREES)) return null

        val base = 58 + similar.size * 6
        val confidence = (base - spread * 80.0).toInt().coerceIn(0, 100)
        if (confidence < LensScoring.ALERT_THRESHOLD) return null

        return RingResult(
            centreX = cx.toFloat(),
            centreY = cy.toFloat(),
            radius = radius.toFloat(),
            dots = similar.size,
            spread = spread.toFloat(),
            confidence = confidence
        )
    }
}
