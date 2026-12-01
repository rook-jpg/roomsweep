package com.rookjpg.roomsweep

import com.rookjpg.roomsweep.lens.BlobStats
import com.rookjpg.roomsweep.lens.LensScoring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensScoringTest {

    private fun blob(
        areaPx: Int = 60,
        widthPx: Int = 9,
        heightPx: Int = 9,
        peakLuma: Int = 255,
        blueMinusGreen: Float = 18f,
        medianLuma: Int = 25,
        persistenceFrames: Int = 3,
        torchDelta: Int? = null,
        frameWidth: Int = 160,
        frameHeight: Int = 120
    ) = BlobStats(
        areaPx = areaPx,
        widthPx = widthPx,
        heightPx = heightPx,
        peakLuma = peakLuma,
        blueMinusGreen = blueMinusGreen,
        frameWidth = frameWidth,
        frameHeight = frameHeight,
        medianLuma = medianLuma,
        persistenceFrames = persistenceFrames,
        torchDelta = torchDelta
    )

    @Test
    fun anIrLensInADarkRoomScoresHigh() {
        val score = LensScoring.score(blob())
        assertTrue("expected at least 70 but was $score", score >= LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aTorchReactiveGlintScoresHigh() {
        val score = LensScoring.score(blob(medianLuma = 90, torchDelta = 55))
        assertTrue("expected at least 70 but was $score", score >= LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aLargePhoneScreenIsRejected() {
        // Big, near rectangular, self emissive, bright room, no reaction to the torch.
        val screen = blob(
            areaPx = 4000,
            widthPx = 50,
            heightPx = 108,
            peakLuma = 250,
            blueMinusGreen = 0f,
            medianLuma = 150,
            torchDelta = 1
        )
        val score = LensScoring.score(screen)
        assertTrue("phone screen scored $score and would beep", score < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aSelfEmissiveSpotIsRejectedEvenWhenItIsSmallAndRound() {
        // A TV standby LED: small and round, but it does not brighten with the torch.
        val led = blob(medianLuma = 120, torchDelta = 0)
        val score = LensScoring.score(led)
        assertTrue("standby LED scored $score and would beep", score < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aLongThinStripIsRejected() {
        val strip = blob(areaPx = 300, widthPx = 100, heightPx = 4, peakLuma = 250, medianLuma = 30)
        val score = LensScoring.score(strip)
        assertTrue("LED strip scored $score and would beep", score < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aSingleFrameFlickerScoresLowerThanAPersistentBlob() {
        val flicker = LensScoring.score(blob(persistenceFrames = 1))
        val steady = LensScoring.score(blob(persistenceFrames = 3))
        assertTrue("flicker $flicker should score below steady $steady", flicker < steady)
    }

    @Test
    fun aDimBlobIsNotACandidate() {
        val score = LensScoring.score(blob(peakLuma = 180))
        assertTrue("dim blob scored $score", score < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun hugeBlobsAreSkippedBeforeScoring() {
        assertTrue(LensScoring.isObviouslyNotALens(blob(areaPx = 9000, widthPx = 120, heightPx = 100)))
        assertFalse(LensScoring.isObviouslyNotALens(blob()))
    }

    @Test
    fun scoreNeverLeavesTheZeroToOneHundredRange() {
        for (peak in intArrayOf(0, 150, 255)) {
            for (median in intArrayOf(0, 120, 255)) {
                for (delta in arrayOf(null, -50, 0, 5, 60)) {
                    val score = LensScoring.score(blob(peakLuma = peak, medianLuma = median, torchDelta = delta))
                    assertTrue("score $score out of range", score in 0..100)
                }
            }
        }
    }

    @Test
    fun descriptionNamesTheReason() {
        assertEquals("Possible lens. Bright, round and torch reactive.",
            LensScoring.describe(90, 55))
        assertTrue(LensScoring.describe(50, 0).contains("does not react to the torch"))
    }
}
