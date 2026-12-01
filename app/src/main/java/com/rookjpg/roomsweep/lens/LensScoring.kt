package com.rookjpg.roomsweep.lens

/**
 * Shape and brightness measurements for one bright blob found in a frame.
 *
 * This class deliberately has no Android dependencies so the scoring rules can be
 * unit tested on a plain JVM, which is the only way to prove the detector behaves
 * the way it claims without a phone in hand.
 */
data class BlobStats(
    val areaPx: Int,
    val widthPx: Int,
    val heightPx: Int,
    val peakLuma: Int,
    val blueMinusGreen: Float,
    val frameWidth: Int,
    val frameHeight: Int,
    val medianLuma: Int,
    val persistenceFrames: Int,
    val torchDelta: Int?
) {
    /** How much of the bounding box the blob actually fills. A circle is about 0.78. */
    val fillRatio: Float
        get() = if (widthPx <= 0 || heightPx <= 0) 0f
        else areaPx.toFloat() / (widthPx.toFloat() * heightPx.toFloat())

    val aspect: Float
        get() = if (heightPx <= 0) 99f else widthPx.toFloat() / heightPx.toFloat()

    val areaFraction: Float
        get() = areaPx.toFloat() / (frameWidth.coerceAtLeast(1) * frameHeight.coerceAtLeast(1)).toFloat()
}

/**
 * Turns blob measurements into a 0 to 100 confidence score.
 *
 * The rules exist because of how each kind of bright thing behaves:
 *
 * - A camera lens is a small, round, very bright spot. Its glass element reflects
 *   light back at the source, so it gets dramatically brighter when the torch is on
 *   and dim again when it is off.
 * - A phone or TV screen emits its own light. It is large, usually rectangular, and
 *   barely changes when the torch toggles.
 * - A lamp, window or white wall is large and stays bright regardless of the torch.
 * - Noise and specular flicker are bright for one frame and then gone.
 *
 * So size, roundness and the torch differential do most of the work.
 */
object LensScoring {

    /** Confidence at or above which the app is allowed to beep. */
    const val ALERT_THRESHOLD = 70

    fun score(b: BlobStats): Int {
        var s = 0

        // 1. How bright is it. A real glint clips the sensor.
        s += when {
            b.peakLuma >= 250 -> 28
            b.peakLuma >= 240 -> 22
            b.peakLuma >= 225 -> 12
            b.peakLuma >= 205 -> 5
            else -> -10
        }

        // 2. Roundness. Circles fill about 0.78 of their box. A screen fills nearly
        //    all of it because it is a rectangle.
        s += when {
            b.fillRatio in 0.45f..0.88f -> 20
            b.fillRatio in 0.25f..0.45f -> 10
            b.fillRatio > 0.88f -> 2
            else -> -5
        }

        // 3. Aspect ratio. Lenses are roughly square. LED strips, window frames and
        //    edges are long and thin.
        s += when {
            b.aspect in 0.70f..1.45f -> 14
            b.aspect in 0.45f..0.70f || b.aspect in 1.45f..2.20f -> 6
            else -> -12
        }

        // 4. Size. A lens is a small part of the frame unless you are touching it.
        //    Anything large is a light source, a screen or a reflection of one.
        s += when {
            b.areaFraction <= 0.0015f && b.areaPx >= 4 -> 14
            b.areaFraction <= 0.006f -> 8
            b.areaFraction <= 0.020f -> -20
            else -> -35
        }

        // 5. Colour cast. Infrared LEDs and many coated lens elements read as violet,
        //    which means blue sits clearly above green.
        s += when {
            b.blueMinusGreen >= 12f -> 10
            b.blueMinusGreen >= 5f -> 6
            else -> 0
        }

        // 6. Surroundings. IR illumination is seen in a dark room. If the whole frame
        //    is bright, this is almost certainly ordinary lighting.
        s += when {
            b.medianLuma <= 40 -> 10
            b.medianLuma <= 80 -> 6
            b.medianLuma <= 130 -> 2
            else -> -8
        }

        // 7. Persistence. A real lens stays put across frames. Sensor noise does not.
        s += (b.persistenceFrames * 6).coerceAtMost(18)

        // 8. Torch differential. This is the strongest single signal we have.
        b.torchDelta?.let { delta ->
            s += when {
                delta >= 40 -> 24
                delta >= 20 -> 16
                delta >= 10 -> 8
                delta >= 4 -> 0
                // Barely changed when the torch toggled, so it makes its own light.
                else -> -40
            }
        }

        // Brightness is a gate, not just a weight. A lens glint clips the sensor, so
        // something that never gets near white cannot be a candidate however good its
        // shape is. Without this, a well rounded dim blob could reach the threshold on
        // shape and persistence alone.
        val capped = if (b.peakLuma < 200) s.coerceAtMost(40) else s
        return capped.coerceIn(0, 100)
    }

    /** True when a blob is so large it cannot be a lens and is not worth scoring. */
    fun isObviouslyNotALens(b: BlobStats): Boolean = b.areaFraction > 0.04f

    fun describe(confidence: Int, torchDelta: Int?): String = when {
        confidence >= 85 -> "Possible lens. Bright, round and torch reactive."
        confidence >= ALERT_THRESHOLD -> "Candidate. Worth a closer look."
        confidence >= 45 && torchDelta != null && torchDelta < 4 ->
            "Screen or light source. It does not react to the torch."
        confidence >= 45 -> "Bright spot, but the shape or size is wrong for a lens."
        else -> "Clear."
    }
}
