package com.rookjpg.roomsweep.lens

/** What a bright blob most likely is. */
enum class Kind {
    CAMERA_LENS,
    DEVICE_LENS,
    SCREEN,
    LIGHT,
    PERSON,
    UNKNOWN
}

/** A human readable verdict for one blob. */
data class Detection(
    val kind: Kind,
    val label: String,
    val reason: String,
    val alert: Boolean
)

/**
 * Shape and brightness measurements for one bright blob.
 * Deliberately free of Android types so scoring can be unit tested on a plain JVM.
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
    val torchDelta: Int? = null,
    val redMinusBlue: Float = 0f
) {
    val fillRatio: Float
        get() = if (widthPx <= 0 || heightPx <= 0) 0f else areaPx.toFloat() / (widthPx * heightPx).toFloat()

    val aspect: Float
        get() = if (heightPx <= 0) 99f else widthPx.toFloat() / heightPx.toFloat()

    val areaFraction: Float
        get() {
            val total = frameWidth * frameHeight
            return if (total <= 0) 0f else areaPx.toFloat() / total.toFloat()
        }
}

object LensScoring {

    const val ALERT_THRESHOLD = 70

    /** Cheap rejection before any scoring work. */
    fun isObviouslyNotALens(b: BlobStats): Boolean =
        b.areaFraction > 0.04f || b.widthPx < 2 || b.heightPx < 2

    fun score(b: BlobStats): Int {
        var s = 0

        s += when {
            b.peakLuma >= 250 -> 28
            b.peakLuma >= 240 -> 22
            b.peakLuma >= 225 -> 12
            b.peakLuma >= 205 -> 5
            else -> -10
        }

        s += when {
            b.fillRatio in 0.45f..0.88f -> 20
            b.fillRatio in 0.25f..0.45f -> 10
            b.fillRatio > 0.88f -> 2
            else -> -5
        }

        s += when {
            b.aspect in 0.7f..1.45f -> 14
            b.aspect in 0.45f..0.7f -> 6
            b.aspect in 1.45f..2.2f -> 6
            // A long thin run of pixels is an LED strip, a window edge or a seam,
            // never a lens, so it is penalised hard rather than mildly.
            else -> -30
        }

        s += when {
            b.areaFraction <= 0.0015f && b.areaPx >= 4 -> 14
            b.areaFraction <= 0.006f -> 8
            b.areaFraction <= 0.02f -> 0
            else -> -35
        }

        s += when {
            b.blueMinusGreen >= 12f -> 10
            b.blueMinusGreen >= 5f -> 6
            else -> 0
        }

        s += when {
            b.medianLuma <= 40 -> 10
            b.medianLuma <= 80 -> 6
            b.medianLuma <= 130 -> 2
            else -> -8
        }

        s += minOf(18, b.persistenceFrames * 6)

        b.torchDelta?.let { delta ->
            s += when {
                delta >= 40 -> 24
                delta >= 20 -> 16
                delta >= 10 -> 8
                delta >= 4 -> 0
                else -> -40
            }
        }

        // A glint clips the sensor, so something that never nears white cannot qualify.
        val capped = if (b.peakLuma < 200) s.coerceAtMost(40) else s
        return capped.coerceIn(0, 100)
    }

    /**
     * Turns measurements into a plain English verdict.
     *
     * Only a lens sets alert = true. A screen, a lamp or a person is named on screen
     * but stays silent, which is what stops the phone beeping at everything bright.
     */
    fun classify(b: BlobStats, confidence: Int): Detection {
        // Anything this big is furniture, a lamp or a screen, never a lens.
        if (b.areaFraction > 0.02f) {
            return when {
                b.redMinusBlue > 18f ->
                    Detection(Kind.PERSON, "Possible person", "Large warm shape filling the view", false)
                b.fillRatio > 0.85f ->
                    Detection(Kind.SCREEN, "Screen or display", "Large solid bright rectangle", false)
                else ->
                    Detection(Kind.LIGHT, "Light source", "Large bright area, far too big for a lens", false)
            }
        }

        // It makes its own light: a lamp, a standby LED, glare off metal.
        val torch = b.torchDelta
        if (torch != null && torch < 4) {
            return Detection(
                Kind.LIGHT,
                "Light or reflection",
                "Unchanged when the torch pulsed, so it is not reflecting the torch",
                false
            )
        }

        // Warm skin tones, bigger than a lens, not clipped white.
        if (b.redMinusBlue > 22f && b.areaFraction > 0.004f && b.peakLuma < 250) {
            return Detection(Kind.PERSON, "Possible person", "Warm skin toned area, not a glass glint", false)
        }

        val round = b.fillRatio in 0.35f..0.9f && b.aspect in 0.6f..1.7f
        if (!round) {
            return Detection(Kind.UNKNOWN, "Bright object", "Reflective, but the wrong shape for a lens", false)
        }

        if (confidence < ALERT_THRESHOLD) {
            return Detection(Kind.UNKNOWN, "Something bright", "Weak signal, move closer to check it", false)
        }

        // Two kinds of lens look almost identical. Cameras usually sit in a dark room
        // ringed with infrared LEDs, which read as a violet tint. A phone or laptop
        // lens is normally in a lit room with a screen nearby.
        return if (b.blueMinusGreen >= 8f || b.medianLuma <= 50) {
            Detection(
                Kind.CAMERA_LENS,
                "Possible camera lens",
                "Small round glint with an infrared tint in a dark room",
                true
            )
        } else {
            Detection(
                Kind.DEVICE_LENS,
                "Phone or device lens",
                "Small round glass glint, most likely a phone, laptop or tablet camera",
                true
            )
        }
    }
}
