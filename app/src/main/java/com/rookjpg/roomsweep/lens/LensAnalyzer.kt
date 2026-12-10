package com.rookjpg.roomsweep.lens

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class LensResult(
    val confidence: Int,
    val box: RectF?,
    val label: String,
    val reason: String,
    val detail: String,
    val alert: Boolean,
    val torchOn: Boolean,
    val blobCount: Int
)

/**
 * Finds bright blobs in the camera frame, measures them, and lets [LensScoring]
 * decide whether each one looks like a lens.
 *
 * Three things here do the accuracy work:
 *
 * 1. The brightness threshold is adaptive. It is derived from the median brightness
 *    of the current frame, so a bright room and a dark room both behave sensibly
 *    instead of relying on one fixed number.
 * 2. Blobs are tracked across frames. A reflection that only exists for one frame
 *    scores lower than something that stays in the same place.
 * 3. When the torch toggles, the same region is measured again. A real lens gets
 *    much brighter or much dimmer. A screen does not.
 */
class LensAnalyzer(
    private val onResult: (LensResult) -> Unit
) : ImageAnalysis.Analyzer {

    @Volatile
    var torchOn: Boolean = false

    private val workWidth = 160
    private val workHeight = 120

    private var previousLuma: IntArray? = null
    private var previousTorchOn: Boolean = false
    private val tracks = ArrayList<Track>()

    private data class Track(var cx: Float, var cy: Float, var frames: Int, var lastSeenMs: Long)

    private data class RawBlob(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val area: Int,
        val peak: Int,
        val blueMinusGreen: Float,
        val redMinusBlue: Float
    )

    private data class Candidate(val stats: BlobStats, val confidence: Int, val raw: RawBlob)

    override fun analyze(image: ImageProxy) {
        try {
            val original = image.toBitmap()
            val scaled = Bitmap.createScaledBitmap(original, workWidth, workHeight, true)
            val w = scaled.width
            val h = scaled.height
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            if (scaled !== original) {
                scaled.recycle()
                original.recycle()
            }

            val luma = IntArray(pixels.size)
            for (i in pixels.indices) {
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                luma[i] = (r * 299 + g * 587 + b * 114) / 1000
            }

            val median = medianLuma(luma)
            val threshold = max(median + 55, 190)
            val blobs = findBlobs(pixels, luma, w, h, threshold)

            val now = System.currentTimeMillis()
            var best: Candidate? = null
            for (raw in blobs) {
                val candidate = evaluate(raw, luma, w, h, median, now) ?: continue
                if (best == null || candidate.confidence > best.confidence) best = candidate
            }
            pruneTracks(now)

            previousLuma = luma
            previousTorchOn = torchOn

            // A ring of small dots around a dark centre is the night vision
            // camera signature. Check for it before the single blob path, because
            // each dot on its own is too small to score well.
            val ring = RingDetector.find(
                blobs.map {
                    Dot(
                        x = ((it.left + it.right) / 2f) / w,
                        y = ((it.top + it.bottom) / 2f) / h,
                        areaPx = it.area,
                        peakLuma = it.peak
                    )
                }
            )

            val chosen = best
            if (ring != null) {
                onResult(
                    LensResult(
                        confidence = ring.confidence,
                        box = RectF(
                            ring.centreX - ring.radius,
                            ring.centreY - ring.radius,
                            ring.centreX + ring.radius,
                            ring.centreY + ring.radius
                        ),
                        label = "Infrared LED ring",
                        reason = ring.dots.toString() +
                            " small lights in a circle around a dark centre, which is the " +
                            "pattern of a night vision camera",
                        detail = "ring dots=${ring.dots} radius=${(ring.radius * 100).toInt()}% " +
                            "spread=${(ring.spread * 100).toInt()}%",
                        alert = true,
                        torchOn = torchOn,
                        blobCount = blobs.size
                    )
                )
            } else if (chosen == null) {
                onResult(
                    LensResult(
                        confidence = 0,
                        box = null,
                        label = "Clear",
                        reason = "Nothing bright enough in view",
                        detail = "",
                        alert = false,
                        torchOn = torchOn,
                        blobCount = blobs.size
                    )
                )
            } else {
                val detection = LensScoring.classify(chosen.stats, chosen.confidence)
                onResult(
                    LensResult(
                        confidence = chosen.confidence,
                        box = normalise(chosen.raw, w, h),
                        label = detection.label,
                        reason = detection.reason,
                        detail = describeDetail(chosen.stats),
                        alert = detection.alert,
                        torchOn = torchOn,
                        blobCount = blobs.size
                    )
                )
            }
        } catch (t: Throwable) {
            onResult(
                LensResult(
                    confidence = 0,
                    box = null,
                    label = "Camera problem",
                    reason = t.message ?: "unknown",
                    detail = "",
                    alert = false,
                    torchOn = torchOn,
                    blobCount = 0
                )
            )
        } finally {
            image.close()
        }
    }

    private fun evaluate(
        raw: RawBlob,
        luma: IntArray,
        w: Int,
        h: Int,
        median: Int,
        now: Long
    ): Candidate? {
        val base = BlobStats(
            areaPx = raw.area,
            widthPx = raw.right - raw.left + 1,
            heightPx = raw.bottom - raw.top + 1,
            peakLuma = raw.peak,
            blueMinusGreen = raw.blueMinusGreen,
            frameWidth = w,
            frameHeight = h,
            medianLuma = median,
            persistenceFrames = 0,
            torchDelta = null,
            redMinusBlue = raw.redMinusBlue
        )
        if (LensScoring.isObviouslyNotALens(base)) return null

        val cx = ((raw.left + raw.right) / 2f) / w.toFloat()
        val cy = ((raw.top + raw.bottom) / 2f) / h.toFloat()
        val persistence = updateTrack(cx, cy, now)
        val delta = torchDeltaFor(raw, luma, w)

        val stats = base.copy(persistenceFrames = persistence, torchDelta = delta)
        return Candidate(stats, LensScoring.score(stats), raw)
    }

    /**
     * Difference in average brightness of the blob's area compared with the previous
     * frame, but only when the torch state actually changed between the two frames.
     * Returns null when no comparison is possible, which is the normal case in IR mode.
     */
    private fun torchDeltaFor(raw: RawBlob, currentLuma: IntArray, w: Int): Int? {
        val previous = previousLuma ?: return null
        if (previousTorchOn == torchOn) return null
        if (previous.size != currentLuma.size) return null

        var sumNow = 0L
        var sumPrevious = 0L
        var count = 0
        var y = raw.top
        while (y <= raw.bottom) {
            var x = raw.left
            while (x <= raw.right) {
                val index = y * w + x
                if (index in currentLuma.indices && index < previous.size) {
                    sumNow += currentLuma[index]
                    sumPrevious += previous[index]
                    count++
                }
                x++
            }
            y++
        }
        if (count == 0) return null
        return abs(((sumNow - sumPrevious) / count).toInt())
    }

    private fun updateTrack(cx: Float, cy: Float, now: Long): Int {
        var match: Track? = null
        var bestDistance = 0.12f
        for (track in tracks) {
            val dx = track.cx - cx
            val dy = track.cy - cy
            val distance = sqrt(dx * dx + dy * dy)
            if (distance < bestDistance) {
                bestDistance = distance
                match = track
            }
        }
        if (match != null) {
            match.cx = cx
            match.cy = cy
            match.frames += 1
            match.lastSeenMs = now
            return match.frames
        }
        tracks.add(Track(cx, cy, 1, now))
        return 1
    }

    private fun pruneTracks(now: Long) {
        tracks.removeAll { now - it.lastSeenMs > 1200L }
    }

    private fun normalise(raw: RawBlob, w: Int, h: Int): RectF = RectF(
        raw.left.toFloat() / w.toFloat(),
        raw.top.toFloat() / h.toFloat(),
        (raw.right + 1).toFloat() / w.toFloat(),
        (raw.bottom + 1).toFloat() / h.toFloat()
    )

    private fun describeDetail(stats: BlobStats): String {
        val torch = stats.torchDelta?.let { "  torch ${it}" } ?: "  torch n/a"
        return "peak ${stats.peakLuma}  fill ${(stats.fillRatio * 100).toInt()}%  " +
            "size ${(stats.areaFraction * 1000).toInt()}/1000  seen ${stats.persistenceFrames}f" + torch
    }

    private fun medianLuma(luma: IntArray): Int {
        val histogram = IntArray(256)
        for (value in luma) histogram[value.coerceIn(0, 255)]++
        val half = luma.size / 2
        var running = 0
        for (i in 0..255) {
            running += histogram[i]
            if (running >= half) return i
        }
        return 255
    }

    private fun findBlobs(
        pixels: IntArray,
        luma: IntArray,
        w: Int,
        h: Int,
        threshold: Int
    ): List<RawBlob> {
        val visited = BooleanArray(luma.size)
        val stack = IntArray(luma.size)
        val out = ArrayList<RawBlob>()

        for (start in luma.indices) {
            if (visited[start] || luma[start] < threshold) continue

            var sp = 0
            stack[sp++] = start
            visited[start] = true

            var area = 0
            var peak = 0
            var minX = w
            var maxX = 0
            var minY = h
            var maxY = 0
            var blueGreenSum = 0L
            var redBlueSum = 0L

            while (sp > 0) {
                val index = stack[--sp]
                area++
                val x = index % w
                val y = index / w
                val value = luma[index]
                if (value > peak) peak = value
                val p = pixels[index]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                blueGreenSum += (b - g).toLong()
                redBlueSum += (r - b).toLong()
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                if (x > 0) {
                    val n = index - 1
                    if (!visited[n] && luma[n] >= threshold) { visited[n] = true; stack[sp++] = n }
                }
                if (x < w - 1) {
                    val n = index + 1
                    if (!visited[n] && luma[n] >= threshold) { visited[n] = true; stack[sp++] = n }
                }
                if (y > 0) {
                    val n = index - w
                    if (!visited[n] && luma[n] >= threshold) { visited[n] = true; stack[sp++] = n }
                }
                if (y < h - 1) {
                    val n = index + w
                    if (!visited[n] && luma[n] >= threshold) { visited[n] = true; stack[sp++] = n }
                }
            }

            if (area < 4) continue
            out.add(
                RawBlob(
                    left = minX,
                    top = minY,
                    right = maxX,
                    bottom = maxY,
                    area = area,
                    peak = peak,
                    blueMinusGreen = blueGreenSum.toFloat() / area.toFloat(),
                    redMinusBlue = redBlueSum.toFloat() / area.toFloat()
                )
            )
            if (out.size >= 40) break
        }
        return out
    }
}
