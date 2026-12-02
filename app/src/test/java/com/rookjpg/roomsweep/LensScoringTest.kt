package com.rookjpg.roomsweep

import com.rookjpg.roomsweep.lens.BlobStats
import com.rookjpg.roomsweep.lens.Kind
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
        redMinusBlue: Float = 0f
    ) = BlobStats(
        areaPx = areaPx,
        widthPx = widthPx,
        heightPx = heightPx,
        peakLuma = peakLuma,
        blueMinusGreen = blueMinusGreen,
        frameWidth = 160,
        frameHeight = 120,
        medianLuma = medianLuma,
        persistenceFrames = persistenceFrames,
        torchDelta = torchDelta,
        redMinusBlue = redMinusBlue
    )

    // ---------- scoring ----------

    @Test
    fun anInfraredLensScoresAtTheTop() {
        val stats = blob()
        assertTrue(LensScoring.score(stats) >= 90)
    }

    @Test
    fun aTorchReactiveGlintScoresAtTheTop() {
        val stats = blob(blueMinusGreen = 2f, medianLuma = 90, torchDelta = 55)
        assertTrue(LensScoring.score(stats) >= 90)
    }

    @Test
    fun aPhoneScreenScoresZero() {
        val stats = blob(areaPx = 5000, widthPx = 52, heightPx = 108, peakLuma = 250,
            blueMinusGreen = 0f, medianLuma = 150, torchDelta = 1)
        assertTrue(LensScoring.score(stats) < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun anLedStripIsNotACandidate() {
        val stats = blob(areaPx = 300, widthPx = 100, heightPx = 4, medianLuma = 30)
        assertTrue(LensScoring.score(stats) < LensScoring.ALERT_THRESHOLD)
    }

    @Test
    fun aDimBlobIsCapped() {
        val stats = blob(peakLuma = 180)
        assertTrue(LensScoring.score(stats) <= 40)
    }

    @Test
    fun somethingThatIgnoresTheTorchLosesToSomethingThatReacts() {
        val steady = blob(torchDelta = 0)
        val reactive = blob(torchDelta = 50)
        assertTrue(LensScoring.score(reactive) > LensScoring.score(steady) + 30)
    }

    // ---------- plain English classification ----------

    @Test
    fun anInfraredLensIsNamedAsAPossibleCamera() {
        val stats = blob()
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.CAMERA_LENS, verdict.kind)
        assertEquals("Possible camera lens", verdict.label)
        assertTrue(verdict.alert)
    }

    @Test
    fun aGlintInALitRoomIsNamedAsADeviceLens() {
        val stats = blob(blueMinusGreen = 2f, medianLuma = 90, torchDelta = 55)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.DEVICE_LENS, verdict.kind)
        assertEquals("Phone or device lens", verdict.label)
        assertTrue(verdict.alert)
    }

    @Test
    fun aScreenIsNamedButStaysSilent() {
        val stats = blob(areaPx = 5000, widthPx = 52, heightPx = 108, peakLuma = 250,
            blueMinusGreen = 0f, medianLuma = 150, torchDelta = 1)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.SCREEN, verdict.kind)
        assertEquals("Screen or display", verdict.label)
        assertFalse(verdict.alert)
    }

    @Test
    fun aLampIsNamedAsLightAndStaysSilent() {
        val stats = blob(areaPx = 300, widthPx = 20, heightPx = 16, blueMinusGreen = 2f,
            medianLuma = 120, torchDelta = 0)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.LIGHT, verdict.kind)
        assertFalse(verdict.alert)
    }

    @Test
    fun aLargeWarmShapeIsNamedAsAPersonAndStaysSilent() {
        val stats = blob(areaPx = 900, widthPx = 30, heightPx = 30, blueMinusGreen = 0f,
            medianLuma = 110, redMinusBlue = 30f)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.PERSON, verdict.kind)
        assertEquals("Possible person", verdict.label)
        assertFalse(verdict.alert)
    }

    @Test
    fun aSmallWarmPatchIsAlsoAPerson() {
        val stats = blob(areaPx = 120, widthPx = 12, heightPx = 10, peakLuma = 200,
            blueMinusGreen = 0f, medianLuma = 100, redMinusBlue = 30f)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.PERSON, verdict.kind)
        assertFalse(verdict.alert)
    }

    @Test
    fun aWeakSignalIsUnknownAndSilent() {
        val stats = blob(peakLuma = 210, blueMinusGreen = 0f, medianLuma = 140,
            persistenceFrames = 1, torchDelta = 10)
        val confidence = LensScoring.score(stats)
        assertTrue(confidence < LensScoring.ALERT_THRESHOLD)
        val verdict = LensScoring.classify(stats, confidence)
        assertEquals(Kind.UNKNOWN, verdict.kind)
        assertFalse(verdict.alert)
    }

    @Test
    fun anLedStripIsNamedAsABrightObjectNotALens() {
        val stats = blob(areaPx = 300, widthPx = 100, heightPx = 4, medianLuma = 30)
        val verdict = LensScoring.classify(stats, LensScoring.score(stats))
        assertEquals(Kind.UNKNOWN, verdict.kind)
        assertEquals("Bright object", verdict.label)
        assertFalse(verdict.alert)
    }

    @Test
    fun everyLabelIsShortEnoughToReadOnScreen() {
        val samples = listOf(
            blob(),
            blob(blueMinusGreen = 2f, medianLuma = 90, torchDelta = 55),
            blob(areaPx = 5000, widthPx = 52, heightPx = 108, medianLuma = 150),
            blob(areaPx = 300, widthPx = 20, heightPx = 16, medianLuma = 120, torchDelta = 0),
            blob(areaPx = 900, widthPx = 30, heightPx = 30, redMinusBlue = 30f, medianLuma = 110)
        )
        for (sample in samples) {
            val verdict = LensScoring.classify(sample, LensScoring.score(sample))
            assertTrue(verdict.label.length in 3..32)
            assertTrue(verdict.reason.length in 10..90)
        }
    }
}
