package com.rookjpg.roomsweep

import com.rookjpg.roomsweep.lens.Dot
import com.rookjpg.roomsweep.lens.RingDetector
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingDetectorTest {

    private fun ring(
        count: Int,
        radius: Double = 0.1,
        area: Int = 8,
        peak: Int = 250
    ): List<Dot> = (0 until count).map { i ->
        val angle = 2.0 * Math.PI * i / count
        Dot(
            x = (0.5 + radius * cos(angle)).toFloat(),
            y = (0.5 + radius * sin(angle)).toFloat(),
            areaPx = area,
            peakLuma = peak
        )
    }

    @Test
    fun sixDotsOnACircleAreDetected() {
        val result = RingDetector.find(ring(6))
        assertNotNull(result)
        assertTrue("confidence was ${result!!.confidence}", result.confidence >= 70)
        assertTrue(result.dots == 6)
    }

    @Test
    fun twelveDotsScoreHigherThanSix() {
        val six = RingDetector.find(ring(6))!!
        val twelve = RingDetector.find(ring(12))!!
        assertTrue(twelve.confidence > six.confidence)
    }

    @Test
    fun fourDotsIsNotEnough() {
        assertNull(RingDetector.find(ring(4)))
    }

    @Test
    fun dotsInAStraightLineAreNotARing() {
        val line = (0 until 6).map { i ->
            Dot(0.2f + i * 0.1f, 0.5f, 8, 250)
        }
        assertNull(RingDetector.find(line))
    }

    @Test
    fun anArcOfDotsIsNotARing() {
        val arc = (0 until 6).map { i ->
            val angle = Math.toRadians(-80.0 + i * 32.0)
            Dot(
                (0.5 + 0.1 * cos(angle)).toFloat(),
                (0.5 + 0.1 * sin(angle)).toFloat(),
                8,
                250
            )
        }
        assertNull(RingDetector.find(arc))
    }

    @Test
    fun twoClustersAreNotARing() {
        val scattered = listOf(
            Dot(0.20f, 0.20f, 8, 250), Dot(0.22f, 0.21f, 8, 250), Dot(0.21f, 0.19f, 8, 250),
            Dot(0.80f, 0.80f, 8, 250), Dot(0.81f, 0.79f, 8, 250), Dot(0.79f, 0.82f, 8, 250)
        )
        assertNull(RingDetector.find(scattered))
    }

    @Test
    fun dotsOfVeryDifferentSizesAreNotOneArray() {
        val mixed = ring(6).mapIndexed { i, dot ->
            if (i < 4) dot.copy(areaPx = 60) else dot.copy(areaPx = 5)
        }
        assertNull(RingDetector.find(mixed))
    }

    @Test
    fun aTinyRingIsRejected() {
        assertNull(RingDetector.find(ring(6, radius = 0.01)))
    }

    @Test
    fun dimDotsAreIgnored() {
        assertNull(RingDetector.find(ring(6, peak = 120)))
    }

    @Test
    fun aRingWiderThanHalfTheFrameIsRejected() {
        assertNull(RingDetector.find(ring(6, radius = 0.5)))
    }
}
