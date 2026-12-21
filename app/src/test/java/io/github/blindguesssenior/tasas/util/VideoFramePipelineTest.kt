package io.github.blindguesssenior.tasas.util

import android.media.MediaFormat
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekCommand
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekCoordinator
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekMode
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs

class VideoFramePipelineTest {

    @Test fun convertYuv8BitPlanarNv12AndRotationsHonorPaddingCropRangeAndOrientation() {
        val yStride = 12; val uvStride = 6
        val yPlanar = ByteArray(yStride * 8) { 16 }
        val uPlanar = ByteArray(uvStride * 4) { 128.toByte() }
        val vPlanar = ByteArray(uvStride * 4) { 128.toByte() }
        for (sy in 2 until 6) for (sx in 2 until 6) yPlanar[sy * yStride + sx] = 235.toByte()
        fun planar(range: Int) = convertYuvPlanesToArgb(
            buf(yPlanar, yStride, 1), buf(uPlanar, uvStride, 1), buf(vPlanar, uvStride, 1),
            isP010 = false, cropLeft = 2, cropTop = 2, cropWidth = 4, cropHeight = 4,
            maxWidth = 4, maxHeight = 4, colorStandard = MediaFormat.COLOR_STANDARD_BT709, colorRange = range
        )
        val lim = planar(MediaFormat.COLOR_RANGE_LIMITED)
        val wPx = lim.pixels[10]
        assertTrue(lim.width == 4 && lim.height == 4 && red(wPx) >= 250 && green(wPx) >= 250 && blue(wPx) >= 250)
        assertTrue(red(planar(MediaFormat.COLOR_RANGE_FULL).pixels[10]) in 230..240)

        val yNv12 = ByteArray(16) { 81.toByte() }
        val uvNv12 = ByteArray(8) { if (it % 2 == 0) 90.toByte() else 240.toByte() }
        val nv12 = convertYuvPlanesToArgb(
            buf(yNv12, 4, 1), buf(uvNv12, 4, 2), YuvPlaneBuffer(ByteBuffer.wrap(uvNv12, 1, 7).slice(), 4, 2),
            isP010 = false, cropLeft = 0, cropTop = 0, cropWidth = 4, cropHeight = 4,
            maxWidth = 4, maxHeight = 4, colorStandard = MediaFormat.COLOR_STANDARD_BT601_NTSC, colorRange = MediaFormat.COLOR_RANGE_LIMITED
        ).pixels[5]
        assertTrue(red(nv12) > 200 && green(nv12) < 40 && blue(nv12) < 40)

        // Asymmetric top-left 2x2 marker verified across 90, 180, 270 clockwise rotations
        val yRot = ByteArray(32) { 16 }.apply { for (y in 0..1) for (x in 0..1) this[y * 8 + x] = 235.toByte() }
        val uvRot = ByteArray(8) { 128.toByte() }
        fun rot(deg: Int) = convertYuvPlanesToArgb(
            buf(yRot, 8, 1), buf(uvRot, 4, 1), buf(uvRot, 4, 1),
            isP010 = false, cropLeft = 0, cropTop = 0, cropWidth = 8, cropHeight = 4,
            maxWidth = 8, maxHeight = 8, rotationDegrees = deg,
            colorStandard = MediaFormat.COLOR_STANDARD_BT709, colorRange = MediaFormat.COLOR_RANGE_LIMITED
        )
        val r90 = rot(90); assertEquals(4 to 8, r90.width to r90.height); assertTrue(red(r90.pixels[3]) >= 250 && red(r90.pixels[0]) < 10)
        val r180 = rot(180); assertEquals(8 to 4, r180.width to r180.height); assertTrue(red(r180.pixels[31]) >= 250 && red(r180.pixels[0]) < 10)
        val r270 = rot(270); assertEquals(4 to 8, r270.width to r270.height); assertTrue(red(r270.pixels[28]) >= 250 && red(r270.pixels[0]) < 10)
    }

    @Test fun convertYuvP010AndBt2020HdrToneMappingProducesNeutralContrastedSdr() {
        fun decode(y10: Int, standard: Int, transfer: Int): Int {
            val y = ByteArray(32); val uv = ByteArray(16)
            val yMsb = y10 shl 6; val cMsb = 512 shl 6
            for (i in 0 until 16) { y[i * 2] = yMsb.toByte(); y[i * 2 + 1] = (yMsb ushr 8).toByte() }
            for (i in 0 until 4) {
                uv[i * 4] = cMsb.toByte(); uv[i * 4 + 1] = (cMsb ushr 8).toByte()
                uv[i * 4 + 2] = cMsb.toByte(); uv[i * 4 + 3] = (cMsb ushr 8).toByte()
            }
            return convertYuvPlanesToArgb(
                buf(y, 8, 2), buf(uv, 8, 4), YuvPlaneBuffer(ByteBuffer.wrap(uv, 2, 14).slice(), 8, 4),
                isP010 = true, cropLeft = 0, cropTop = 0, cropWidth = 4, cropHeight = 4,
                maxWidth = 4, maxHeight = 4, colorStandard = standard,
                colorRange = MediaFormat.COLOR_RANGE_LIMITED, colorTransfer = transfer
            ).pixels[5]
        }
        val white = decode(940, MediaFormat.COLOR_STANDARD_BT709, 0)
        assertTrue(red(white) >= 250 && green(white) >= 250 && blue(white) >= 250)
        val pq = decode(512, MediaFormat.COLOR_STANDARD_BT2020, MediaFormat.COLOR_TRANSFER_ST2084)
        val hlg = decode(512, MediaFormat.COLOR_STANDARD_BT2020, MediaFormat.COLOR_TRANSFER_HLG)
        assertTrue("PQ=${red(pq)}", red(pq) in 120..220 && abs(red(pq) - green(pq)) <= 1 && abs(green(pq) - blue(pq)) <= 1)
        assertTrue("HLG=${red(hlg)}", red(hlg) in 95..220 && abs(red(hlg) - green(hlg)) <= 1 && abs(green(hlg) - blue(hlg)) <= 1)
    }

    @Test fun aspectRatioSarScalingBoundClampingFitDisplaySizeAndCoverSampleSize() {
        fun dims(w: Int, h: Int, maxW: Int, maxH: Int, sarW: Int, sarH: Int): Pair<Int, Int> {
            val uvW = (w + 1) / 2; val uv = ByteArray(uvW * ((h + 1) / 2)) { 128.toByte() }
            val f = convertYuvPlanesToArgb(
                buf(ByteArray(w * h) { 180.toByte() }, w, 1), buf(uv, uvW, 1), buf(uv, uvW, 1),
                isP010 = false, cropLeft = 0, cropTop = 0, cropWidth = w, cropHeight = h,
                maxWidth = maxW, maxHeight = maxH, sarWidth = sarW, sarHeight = sarH
            )
            return f.width to f.height
        }
        assertEquals(192 to 108, dims(144, 108, 192, 192, 4, 3))
        val clamped = dims(1001, 563, 360, 203, 4, 3)
        assertTrue(clamped.first <= 360 && clamped.second <= 203)
        assertEquals(200 to 100, fitDisplaySize(2f, 200, 200))
        assertEquals(100 to 200, fitDisplaySize(0.5f, 200, 200))
        assertEquals(320 to 180, fitDisplaySize(Float.NaN, 320, 320))
        assertTrue(computeCoverSampleSize(16, 16, maxW = 0, maxH = -5) >= 1)
        assertEquals(4, computeCoverSampleSize(1000, 1000, maxW = 200, maxH = 200))
    }

    @Test fun lumaDetectorsRepresentativeTimestampsAndExactSeekBudget() {
        fun solid(rgb: Int) = sampleArgbLuma(IntArray(256) { rgb }, 16, 16)
        assertTrue(isPureBlackLuma(solid(0xFF000000.toInt())) && isNearBlackLuma(solid(0xFF000000.toInt())))
        assertTrue(!isPureBlackLuma(solid(0xFF050505.toInt())) && isNearBlackLuma(solid(0xFF050505.toInt())))
        val hl = sampleArgbLuma(IntArray(256) { 0xFF040404.toInt() }.also { it[0] = 0xFFB4B4B4.toInt() }, 16, 16)
        assertFalse(isPureBlackLuma(hl) || isNearBlackLuma(hl))
        assertFalse(isPureBlackLuma(solid(0xFF787878.toInt())) || isNearBlackLuma(solid(0xFF787878.toInt())))

        assertEquals(listOf(1_000L, 0L), defaultRepresentativeTimestampsMs(0L))
        assertEquals(listOf(400L, 600L, 0L), defaultRepresentativeTimestampsMs(1_200L))
        assertEquals(listOf(15_000L, 50_000L, 35_000L, 1_000L), defaultRepresentativeTimestampsMs(100_000L))

        assertFalse(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 500_000L, fastSync = true))
        assertTrue(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 1_800_000L, fastSync = false))
        assertFalse(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 2_500_000L, fastSync = false))
        assertTrue(shouldDecodeExactFromPrevSync(3840, 2160, 4_000_000L, 4_400_000L, fastSync = false))
        assertFalse(shouldDecodeExactFromPrevSync(3840, 2160, 4_000_000L, 5_000_000L, fastSync = false))
    }

    @Test fun playerSeekCoordinatorCoalescesRejectsStaleGenerationsAndRecovers() {
        val c = PlayerSeekCoordinator(staleInFlightMs = 1_500L)
        assertEquals(PlayerSeekCommand(10_000L, PlayerSeekMode.SYNC, 1L), c.request(10_000L, PlayerSeekMode.SYNC, 100L))
        assertNull(c.request(15_000L, PlayerSeekMode.SYNC, 120L))
        assertNull(c.request(22_350L, PlayerSeekMode.EXACT, 160L))
        assertTrue(c.inFlight && c.isExactActive())
        assertNull(c.onSeekComplete(nowMs = 170L, generation = 0L))
        assertEquals(PlayerSeekCommand(22_350L, PlayerSeekMode.EXACT, 2L), c.onSeekComplete(nowMs = 180L, generation = 1L))
        assertNull(c.onSeekComplete(nowMs = 450L, generation = 2L))
        assertTrue(c.isIdle() && c.lastCompleted == PlayerSeekCommand(22_350L, PlayerSeekMode.EXACT, 2L))
        c.reset(); assertNull(c.lastCompleted)

        assertEquals(PlayerSeekCommand(5_000L, PlayerSeekMode.SYNC, 3L), c.request(5_000L, PlayerSeekMode.SYNC, 1_000L))
        assertNull(c.request(9_000L, PlayerSeekMode.EXACT, 1_100L))
        assertNull(c.flushIfStale(nowMs = 2_000L))
        assertEquals(PlayerSeekCommand(9_000L, PlayerSeekMode.EXACT, 4L), c.flushIfStale(nowMs = 2_600L))
        assertNull(c.onSeekComplete(nowMs = 2_650L, generation = 3L))
        assertTrue(c.inFlight && c.isExactActive())
    }

    private fun buf(bytes: ByteArray, rowStride: Int, pixelStride: Int) = YuvPlaneBuffer(ByteBuffer.wrap(bytes), rowStride, pixelStride)
    private fun red(px: Int) = (px shr 16) and 0xFF
    private fun green(px: Int) = (px shr 8) and 0xFF
    private fun blue(px: Int) = px and 0xFF
}
