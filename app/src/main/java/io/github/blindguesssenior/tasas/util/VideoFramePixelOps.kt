package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaFormat
import java.nio.ByteBuffer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

internal data class LumaStats(val mean: Int, val max: Int)

internal class ArgbFrame(
    val width: Int,
    val height: Int,
    val pixels: IntArray
)

internal class YuvPlaneBuffer(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int
)

internal inline fun sampleGridLuma(
    width: Int,
    height: Int,
    gridSteps: Int = 16,
    pixelAt: (Int, Int) -> Int
): LumaStats? {
    if (width <= 0 || height <= 0) return null
    val stepX = (width / gridSteps.coerceAtLeast(1)).coerceAtLeast(1)
    val stepY = (height / gridSteps.coerceAtLeast(1)).coerceAtLeast(1)
    var sum = 0L
    var max = 0
    var count = 0
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val c = pixelAt(x, y)
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            sum += luma
            if (luma > max) max = luma
            count++
            x += stepX
        }
        y += stepY
    }
    return LumaStats(mean = (sum / count.coerceAtLeast(1)).toInt(), max = max)
}

internal fun sampleArgbLuma(pixels: IntArray, width: Int, height: Int, gridSteps: Int = 16): LumaStats? =
    if (width <= 0 || height <= 0 || pixels.size < width * height) null
    else sampleGridLuma(width, height, gridSteps) { x, y -> pixels[y * width + x] }

internal fun isPureBlackLuma(stats: LumaStats?): Boolean = stats != null && stats.max <= 2

internal fun isNearBlackLuma(stats: LumaStats?): Boolean = stats != null && stats.mean < 8 && stats.max < 32

internal fun sampleBitmapLuma(bitmap: Bitmap, gridSteps: Int = 16): LumaStats? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    val needsCopy = bitmap.config == Bitmap.Config.HARDWARE
    val readable = if (needsCopy) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        bitmap
    }
    return try {
        sampleGridLuma(readable.width, readable.height, gridSteps) { x, y -> readable.getPixel(x, y) }
    } finally {
        if (needsCopy && readable !== bitmap) {
            readable.recycle()
        }
    }
}

internal fun isPureBlackBitmap(bitmap: Bitmap): Boolean = isPureBlackLuma(sampleBitmapLuma(bitmap))

internal fun isNearBlackBitmap(bitmap: Bitmap): Boolean = isNearBlackLuma(sampleBitmapLuma(bitmap))

internal fun defaultRepresentativeTimestampsMs(durationMs: Long): List<Long> {
    if (durationMs <= 0L) return listOf(1_000L, 0L)
    if (durationMs < 2_000L) {
        return listOf(durationMs / 3L, durationMs / 2L, 0L).distinct()
    }
    return listOf(
        (durationMs * 15L) / 100L,
        durationMs / 2L,
        (durationMs * 35L) / 100L,
        1_000L
    ).map { it.coerceIn(0L, durationMs) }.distinct()
}

internal fun shouldDecodeExactFromPrevSync(
    width: Int,
    height: Int,
    prevSyncUs: Long,
    targetUs: Long,
    fastSync: Boolean,
    maxGapUsOverride: Long? = null
): Boolean {
    if (fastSync || prevSyncUs < 0L || targetUs < prevSyncUs) return false
    val maxGapUs = maxGapUsOverride ?: if (width.toLong() * height.toLong() <= 1920L * 1088L) {
        2_000_000L
    } else {
        450_000L
    }
    return (targetUs - prevSyncUs) <= maxGapUs
}

private object HdrToneMapLut {
    val pqEotf: FloatArray by lazy {
        val m1 = 2610.0 / 16384.0
        val m2 = 2523.0 / 32.0
        val c1 = 3424.0 / 4096.0
        val c2 = 2413.0 / 128.0
        val c3 = 2392.0 / 128.0
        FloatArray(1024) { i ->
            val v = i / 1023.0
            val vp = v.pow(1.0 / m2)
            val num = (vp - c1).coerceAtLeast(0.0)
            val den = (c2 - c3 * vp).coerceAtLeast(1e-6)
            val linearNits = (num / den).pow(1.0 / m1) * 10000.0
            (linearNits / 100.0).toFloat()
        }
    }

    val hlgEotf: FloatArray by lazy {
        val a = 0.17883277
        val b = 1.0 - 4.0 * a
        val c = 0.5 - a * ln(4.0 * a)
        FloatArray(1024) { i ->
            val e = i / 1023.0
            val scene = if (e <= 0.5) {
                (e * e) / 3.0
            } else {
                (exp((e - c) / a) + b) / 12.0
            }
            (scene * 5.0).toFloat()
        }
    }

    private val hableWhiteScale: Float = 1f / hableRaw(11.2f)

    private fun hableRaw(v: Float): Float {
        val a = 0.15f
        val b = 0.50f
        val c = 0.10f
        val d = 0.20f
        val e = 0.02f
        val f = 0.30f
        return ((v * (a * v + c * b) + d * e) / (v * (a * v + b) + d * f)) - e / f
    }

    fun hableToneMap(x: Float): Float =
        (hableRaw(x.coerceAtLeast(0f)) * hableWhiteScale).coerceIn(0f, 1f)

    fun linearToSrgb(linear: Float): Float {
        val v = linear.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }
}

/**
 * Converts 8-bit YUV_420_888 or 10-bit little-endian P010 planes to a downsampled ARGB pixel buffer
 * honoring crop rect, buffer position, SAR display aspect ratio, rotation (exact for 90/180/270),
 * color matrix (BT.601 / BT.709 / BT.2020), range, and PQ (ST.2084) / HLG -> SDR Hable tone mapping.
 */
internal fun convertYuvPlanesToArgb(
    yPlane: YuvPlaneBuffer,
    uPlane: YuvPlaneBuffer,
    vPlane: YuvPlaneBuffer,
    isP010: Boolean,
    cropLeft: Int,
    cropTop: Int,
    cropWidth: Int,
    cropHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
    rotationDegrees: Int = 0,
    colorStandard: Int = 0,
    colorRange: Int = 0,
    colorTransfer: Int = 0,
    sarWidth: Int = 1,
    sarHeight: Int = 1
): ArgbFrame {
    val safeCropW = cropWidth.coerceAtLeast(1)
    val safeCropH = cropHeight.coerceAtLeast(1)
    val sarRatio = if (sarWidth > 0 && sarHeight > 0) sarWidth.toFloat() / sarHeight.toFloat() else 1f
    val displayW = (safeCropW * sarRatio).coerceAtLeast(1f)
    val displayH = safeCropH.toFloat().coerceAtLeast(1f)

    val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
    val swapBounds = normalizedRotation == 90 || normalizedRotation == 270
    val boundW = (if (swapBounds) maxHeight else maxWidth).coerceAtLeast(1)
    val boundH = (if (swapBounds) maxWidth else maxHeight).coerceAtLeast(1)

    val scale = minOf(1f, boundW / displayW, boundH / displayH)
    val dstW = (displayW * scale).roundToInt().coerceIn(1, boundW)
    val dstH = (displayH * scale).roundToInt().coerceIn(1, boundH)

    val yBuf = yPlane.buffer
    val uBuf = uPlane.buffer
    val vBuf = vPlane.buffer
    val yBase = yBuf.position()
    val uBase = uBuf.position()
    val vBase = vBuf.position()
    val yLimit = yBuf.limit()
    val uLimit = uBuf.limit()
    val vLimit = vBuf.limit()
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    val uRowStride = uPlane.rowStride
    val uPixelStride = uPlane.pixelStride
    val vRowStride = vPlane.rowStride
    val vPixelStride = vPlane.pixelStride

    val fullRange = colorRange == MediaFormat.COLOR_RANGE_FULL
    val isBt2020 = colorStandard == MediaFormat.COLOR_STANDARD_BT2020
    val isPq = colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084
    val isHlg = colorTransfer == MediaFormat.COLOR_TRANSFER_HLG
    val useBt709 = colorStandard == MediaFormat.COLOR_STANDARD_BT709 ||
        (!isBt2020 && colorStandard <= 0 && (safeCropW >= 1280 || safeCropH >= 720))

    val pixels = IntArray(dstW * dstH)
    var outIdx = 0
    for (dy in 0 until dstH) {
        val sy = cropTop + (dy * safeCropH) / dstH
        val cy = sy shr 1
        val yRowBase = yBase + sy * yRowStride
        val uRowBase = uBase + cy * uRowStride
        val vRowBase = vBase + cy * vRowStride

        for (dx in 0 until dstW) {
            val sx = cropLeft + (dx * safeCropW) / dstW
            val cx = sx shr 1
            val yPos = yRowBase + sx * yPixelStride
            val uPos = uRowBase + cx * uPixelStride
            val vPos = vRowBase + cx * vPixelStride

            val yNorm: Float
            val uNorm: Float
            val vNorm: Float
            if (isP010) {
                val y10 = if (yPos >= yBase && yPos + 1 < yLimit) {
                    (((yBuf.get(yPos + 1).toInt() and 0xFF) shl 8) or (yBuf.get(yPos).toInt() and 0xFF)) ushr 6
                } else 64
                val u10 = if (uPos >= uBase && uPos + 1 < uLimit) {
                    (((uBuf.get(uPos + 1).toInt() and 0xFF) shl 8) or (uBuf.get(uPos).toInt() and 0xFF)) ushr 6
                } else 512
                val v10 = if (vPos >= vBase && vPos + 1 < vLimit) {
                    (((vBuf.get(vPos + 1).toInt() and 0xFF) shl 8) or (vBuf.get(vPos).toInt() and 0xFF)) ushr 6
                } else 512
                if (fullRange) {
                    yNorm = y10 / 1023f
                    uNorm = (u10 - 512) / 1023f
                    vNorm = (v10 - 512) / 1023f
                } else {
                    yNorm = (y10 - 64).coerceAtLeast(0) / 876f
                    uNorm = (u10 - 512) / 896f
                    vNorm = (v10 - 512) / 896f
                }
            } else {
                val y8 = if (yPos in yBase until yLimit) yBuf.get(yPos).toInt() and 0xFF else 16
                val u8 = if (uPos in uBase until uLimit) uBuf.get(uPos).toInt() and 0xFF else 128
                val v8 = if (vPos in vBase until vLimit) vBuf.get(vPos).toInt() and 0xFF else 128
                if (fullRange) {
                    yNorm = y8 / 255f
                    uNorm = (u8 - 128) / 255f
                    vNorm = (v8 - 128) / 255f
                } else {
                    yNorm = (y8 - 16).coerceAtLeast(0) / 219f
                    uNorm = (u8 - 128) / 224f
                    vNorm = (v8 - 128) / 224f
                }
            }

            var r: Float
            var g: Float
            var b: Float
            when {
                isBt2020 -> {
                    r = yNorm + 1.4746f * vNorm
                    g = yNorm - 0.164553f * uNorm - 0.571353f * vNorm
                    b = yNorm + 1.8814f * uNorm
                }
                useBt709 -> {
                    r = yNorm + 1.5748f * vNorm
                    g = yNorm - 0.187324f * uNorm - 0.468124f * vNorm
                    b = yNorm + 1.8556f * uNorm
                }
                else -> {
                    r = yNorm + 1.402f * vNorm
                    g = yNorm - 0.344136f * uNorm - 0.714136f * vNorm
                    b = yNorm + 1.772f * uNorm
                }
            }

            if (isPq || isHlg) {
                val eotf = if (isPq) HdrToneMapLut.pqEotf else HdrToneMapLut.hlgEotf
                var lr = eotf[(r.coerceIn(0f, 1f) * 1023f).toInt()]
                var lg = eotf[(g.coerceIn(0f, 1f) * 1023f).toInt()]
                var lb = eotf[(b.coerceIn(0f, 1f) * 1023f).toInt()]
                if (isBt2020) {
                    val nr = 1.6605f * lr - 0.5876f * lg - 0.0728f * lb
                    val ng = -0.1246f * lr + 1.1329f * lg - 0.0083f * lb
                    val nb = -0.0182f * lr - 0.1006f * lg + 1.1187f * lb
                    lr = nr.coerceAtLeast(0f)
                    lg = ng.coerceAtLeast(0f)
                    lb = nb.coerceAtLeast(0f)
                }
                r = HdrToneMapLut.linearToSrgb(HdrToneMapLut.hableToneMap(lr))
                g = HdrToneMapLut.linearToSrgb(HdrToneMapLut.hableToneMap(lg))
                b = HdrToneMapLut.linearToSrgb(HdrToneMapLut.hableToneMap(lb))
            }

            val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt()
            val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt()
            val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt()
            pixels[outIdx++] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
    }

    return when (normalizedRotation) {
        90 -> {
            val out = IntArray(dstW * dstH)
            for (y in 0 until dstH) {
                val srcRow = y * dstW
                val dstCol = dstH - 1 - y
                for (x in 0 until dstW) {
                    out[x * dstH + dstCol] = pixels[srcRow + x]
                }
            }
            ArgbFrame(dstH, dstW, out)
        }
        180 -> {
            val out = IntArray(dstW * dstH)
            for (y in 0 until dstH) {
                val srcRow = y * dstW
                val dstRow = (dstH - 1 - y) * dstW
                for (x in 0 until dstW) {
                    out[dstRow + (dstW - 1 - x)] = pixels[srcRow + x]
                }
            }
            ArgbFrame(dstW, dstH, out)
        }
        270 -> {
            val out = IntArray(dstW * dstH)
            for (y in 0 until dstH) {
                val srcRow = y * dstW
                for (x in 0 until dstW) {
                    out[(dstW - 1 - x) * dstH + y] = pixels[srcRow + x]
                }
            }
            ArgbFrame(dstH, dstW, out)
        }
        else -> ArgbFrame(dstW, dstH, pixels)
    }
}

internal fun convertYuvPlanesToBitmap(
    yPlane: YuvPlaneBuffer,
    uPlane: YuvPlaneBuffer,
    vPlane: YuvPlaneBuffer,
    isP010: Boolean,
    cropLeft: Int,
    cropTop: Int,
    cropWidth: Int,
    cropHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
    rotationDegrees: Int = 0,
    colorStandard: Int = 0,
    colorRange: Int = 0,
    colorTransfer: Int = 0,
    sarWidth: Int = 1,
    sarHeight: Int = 1
): Bitmap {
    val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
    val rightAngle = normalizedRotation == 0 || normalizedRotation == 90 ||
        normalizedRotation == 180 || normalizedRotation == 270
    val frame = convertYuvPlanesToArgb(
        yPlane, uPlane, vPlane, isP010,
        cropLeft, cropTop, cropWidth, cropHeight, maxWidth, maxHeight,
        rotationDegrees = if (rightAngle) normalizedRotation else 0,
        colorStandard = colorStandard, colorRange = colorRange, colorTransfer = colorTransfer,
        sarWidth = sarWidth, sarHeight = sarHeight
    )
    val bmp = Bitmap.createBitmap(frame.pixels, frame.width, frame.height, Bitmap.Config.ARGB_8888)
    if (rightAngle) return bmp

    val matrix = Matrix().apply { postRotate(normalizedRotation.toFloat()) }
    return runCatching {
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (rotated !== bmp) bmp.recycle()
        rotated
    }.getOrDefault(bmp)
}

internal fun fitDisplaySize(displayAspect: Float, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
    val safeW = maxWidth.coerceAtLeast(1)
    val safeH = maxHeight.coerceAtLeast(1)
    val safeAspect = if (displayAspect.isFinite() && displayAspect > 0f) displayAspect else 16f / 9f
    val boundAspect = safeW.toFloat() / safeH.toFloat()
    return if (safeAspect >= boundAspect) {
        safeW to (safeW / safeAspect).roundToInt().coerceIn(1, safeH)
    } else {
        (safeH * safeAspect).roundToInt().coerceIn(1, safeW) to safeH
    }
}
