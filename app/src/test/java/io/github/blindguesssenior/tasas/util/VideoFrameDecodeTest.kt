package io.github.blindguesssenior.tasas.util

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaFormat
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekCommand
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekCoordinator
import io.github.blindguesssenior.tasas.ui.components.PlayerSeekMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoFrameDecodeTest {

    @Test
    fun convertYuv420Planar_handlesRowPaddingAndCropRect() {
        val width = 8
        val height = 8
        val yRowStride = 12 // padded beyond width
        val uvRowStride = 6 // padded beyond width / 2

        val yBytes = ByteArray(yRowStride * height) { 16 } // TV black outside crop
        val uBytes = ByteArray(uvRowStride * (height / 2)) { 128.toByte() }
        val vBytes = ByteArray(uvRowStride * (height / 2)) { 128.toByte() }

        // Fill cropped region (2..6, 2..6) with TV white (Y=235, U=128, V=128)
        for (sy in 2 until 6) {
            for (sx in 2 until 6) {
                yBytes[sy * yRowStride + sx] = 235.toByte()
            }
        }

        val bmp = convertYuvPlanesToBitmap(
            yPlane = YuvPlaneBuffer(ByteBuffer.wrap(yBytes), yRowStride, 1),
            uPlane = YuvPlaneBuffer(ByteBuffer.wrap(uBytes), uvRowStride, 1),
            vPlane = YuvPlaneBuffer(ByteBuffer.wrap(vBytes), uvRowStride, 1),
            isP010 = false,
            cropLeft = 2,
            cropTop = 2,
            cropWidth = 4,
            cropHeight = 4,
            maxWidth = 4,
            maxHeight = 4,
            colorStandard = MediaFormat.COLOR_STANDARD_BT709,
            colorRange = MediaFormat.COLOR_RANGE_LIMITED
        )

        assertEquals(4, bmp.width)
        assertEquals(4, bmp.height)
        val center = bmp.getPixel(2, 2)
        assertTrue(Color.red(center) >= 250)
        assertTrue(Color.green(center) >= 250)
        assertTrue(Color.blue(center) >= 250)
        bmp.recycle()
    }

    @Test
    fun convertYuv420SemiPlanarNv12_decodesChromaWithPixelStride2() {
        val width = 4
        val height = 4
        val yBytes = ByteArray(width * height) { 81.toByte() } // ~pure red luma in BT.601
        // Interleaved UV (NV12): U=90, V=240 -> strong red
        val uvBytes = ByteArray(width * (height / 2))
        var i = 0
        while (i < uvBytes.size) {
            uvBytes[i] = 90.toByte()
            uvBytes[i + 1] = 240.toByte()
            i += 2
        }
        val uBuf = ByteBuffer.wrap(uvBytes)
        val vBuf = ByteBuffer.wrap(uvBytes, 1, uvBytes.size - 1).slice()

        val bmp = convertYuvPlanesToBitmap(
            yPlane = YuvPlaneBuffer(ByteBuffer.wrap(yBytes), width, 1),
            uPlane = YuvPlaneBuffer(uBuf, width, 2),
            vPlane = YuvPlaneBuffer(vBuf, width, 2),
            isP010 = false,
            cropLeft = 0,
            cropTop = 0,
            cropWidth = width,
            cropHeight = height,
            maxWidth = 4,
            maxHeight = 4,
            colorStandard = MediaFormat.COLOR_STANDARD_BT601_NTSC,
            colorRange = MediaFormat.COLOR_RANGE_LIMITED
        )

        val pixel = bmp.getPixel(1, 1)
        assertTrue("Expected dominant red channel, got R=${Color.red(pixel)}", Color.red(pixel) > 200)
        assertTrue("Expected low green channel, got G=${Color.green(pixel)}", Color.green(pixel) < 40)
        assertTrue("Expected low blue channel, got B=${Color.blue(pixel)}", Color.blue(pixel) < 40)
        bmp.recycle()
    }

    @Test
    fun convertYcbcrP010_decodes10BitMsbAlignedSamples() {
        val width = 4
        val height = 4
        val yRowStride = width * 2 // 16-bit per Y sample
        val uvRowStride = width * 2 // interleaved 16-bit U + 16-bit V (pixelStride=4)
        val yBytes = ByteArray(yRowStride * height)
        val uvBytes = ByteArray(uvRowStride * (height / 2))

        // 10-bit TV white: Y10 = 940 -> MSB-aligned 16-bit = 940 << 6 = 0xEB00 (LE: 0x00, 0xEB)
        for (idx in 0 until width * height) {
            yBytes[idx * 2] = 0x00
            yBytes[idx * 2 + 1] = 0xEB.toByte()
        }
        // 10-bit neutral chroma: 512 -> 512 << 6 = 0x8000 (LE: 0x00, 0x80)
        for (idx in 0 until (width / 2) * (height / 2)) {
            val base = idx * 4
            uvBytes[base] = 0x00
            uvBytes[base + 1] = 0x80.toByte()
            uvBytes[base + 2] = 0x00
            uvBytes[base + 3] = 0x80.toByte()
        }

        val uBuf = ByteBuffer.wrap(uvBytes)
        val vBuf = ByteBuffer.wrap(uvBytes, 2, uvBytes.size - 2).slice()

        val bmp = convertYuvPlanesToBitmap(
            yPlane = YuvPlaneBuffer(ByteBuffer.wrap(yBytes), yRowStride, 2),
            uPlane = YuvPlaneBuffer(uBuf, uvRowStride, 4),
            vPlane = YuvPlaneBuffer(vBuf, uvRowStride, 4),
            isP010 = true,
            cropLeft = 0,
            cropTop = 0,
            cropWidth = width,
            cropHeight = height,
            maxWidth = 4,
            maxHeight = 4,
            colorStandard = MediaFormat.COLOR_STANDARD_BT709,
            colorRange = MediaFormat.COLOR_RANGE_LIMITED
        )

        val pixel = bmp.getPixel(1, 1)
        assertTrue(Color.red(pixel) >= 250)
        assertTrue(Color.green(pixel) >= 250)
        assertTrue(Color.blue(pixel) >= 250)
        bmp.recycle()
    }

    @Test
    fun convertYuvPlanes_applies90DegreeRotationWithinBounds() {
        val width = 16
        val height = 8
        val yBytes = ByteArray(width * height) { 180.toByte() }
        val uvBytes = ByteArray((width / 2) * (height / 2)) { 128.toByte() }

        val bmp = convertYuvPlanesToBitmap(
            yPlane = YuvPlaneBuffer(ByteBuffer.wrap(yBytes), width, 1),
            uPlane = YuvPlaneBuffer(ByteBuffer.wrap(uvBytes), width / 2, 1),
            vPlane = YuvPlaneBuffer(ByteBuffer.wrap(uvBytes), width / 2, 1),
            isP010 = false,
            cropLeft = 0,
            cropTop = 0,
            cropWidth = width,
            cropHeight = height,
            maxWidth = 8,
            maxHeight = 12,
            rotationDegrees = 90
        )

        // Pre-rotation 16x8 scaled into swapped bounds (12x8) -> 12x6, rotated 90 deg -> 6x12
        assertEquals(6, bmp.width)
        assertEquals(12, bmp.height)
        bmp.recycle()
    }

    @Test
    fun lumaDetectors_distinguishPureBlackNearBlackAndLitFrames() {
        val pureBlack = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        pureBlack.eraseColor(Color.BLACK)
        assertTrue(isPureBlackBitmap(pureBlack))
        assertTrue(isNearBlackBitmap(pureBlack))

        val darkFade = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        darkFade.eraseColor(Color.rgb(5, 5, 5))
        assertFalse(isPureBlackBitmap(darkFade))
        assertTrue(isNearBlackBitmap(darkFade))

        val darkWithHighlight = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        darkWithHighlight.eraseColor(Color.rgb(4, 4, 4))
        darkWithHighlight.setPixel(0, 0, Color.rgb(180, 180, 180))
        assertFalse(isPureBlackBitmap(darkWithHighlight))
        assertFalse(isNearBlackBitmap(darkWithHighlight))

        val bright = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bright.eraseColor(Color.rgb(120, 120, 120))
        assertFalse(isPureBlackBitmap(bright))
        assertFalse(isNearBlackBitmap(bright))

        pureBlack.recycle()
        darkFade.recycle()
        darkWithHighlight.recycle()
        bright.recycle()
    }

    @Test
    fun defaultRepresentativeTimestamps_skipsZeroAndOrdersCandidates() {
        assertEquals(listOf(1_000L, 0L), defaultRepresentativeTimestampsMs(0L))
        assertEquals(listOf(400L, 600L, 0L), defaultRepresentativeTimestampsMs(1_200L))
        assertEquals(
            listOf(15_000L, 50_000L, 35_000L, 1_000L),
            defaultRepresentativeTimestampsMs(100_000L)
        )
    }

    @Test
    fun shouldDecodeExactFromPrevSync_respectsResolutionBudgetAndFastSync() {
        assertFalse(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 500_000L, fastSync = true))
        assertTrue(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 1_800_000L, fastSync = false))
        assertFalse(shouldDecodeExactFromPrevSync(1920, 1080, 0L, 2_500_000L, fastSync = false))

        assertTrue(shouldDecodeExactFromPrevSync(3840, 2160, 4_000_000L, 4_400_000L, fastSync = false))
        assertFalse(shouldDecodeExactFromPrevSync(3840, 2160, 4_000_000L, 5_000_000L, fastSync = false))
    }

    @Test
    fun playerSeekCoordinator_coalescesDragSyncAndFlushesFinalExactSeek() {
        val coordinator = PlayerSeekCoordinator(staleInFlightMs = 1_500L)

        // First drag event starts immediately in SYNC mode.
        assertEquals(
            PlayerSeekCommand(10_000L, PlayerSeekMode.SYNC),
            coordinator.request(10_000L, PlayerSeekMode.SYNC, nowMs = 100L)
        )
        assertTrue(coordinator.inFlight)
        assertFalse(coordinator.isExactActive())

        // Rapid drag events while in-flight coalesce to the latest position without issuing seeks.
        assertNull(coordinator.request(15_000L, PlayerSeekMode.SYNC, nowMs = 120L))
        assertNull(coordinator.request(22_000L, PlayerSeekMode.SYNC, nowMs = 140L))
        // Slider release upgrades the pending target to EXACT.
        assertNull(coordinator.request(22_350L, PlayerSeekMode.EXACT, nowMs = 160L))
        assertTrue(coordinator.isExactActive())

        // Completing the in-flight SYNC seek immediately dispatches only the final EXACT seek.
        assertEquals(
            PlayerSeekCommand(22_350L, PlayerSeekMode.EXACT),
            coordinator.onSeekComplete(nowMs = 180L)
        )
        assertTrue(coordinator.inFlight)
        assertTrue(coordinator.isExactActive())

        // Final completion leaves coordinator idle and records lastCompleted.
        assertNull(coordinator.onSeekComplete(nowMs = 450L))
        assertFalse(coordinator.inFlight)
        assertFalse(coordinator.isExactActive())
        assertTrue(coordinator.isIdle())
        assertEquals(PlayerSeekCommand(22_350L, PlayerSeekMode.EXACT), coordinator.lastCompleted)

        coordinator.reset()
        assertNull(coordinator.lastCompleted)
    }

    @Test
    fun playerSeekCoordinator_recoversFromMissingSeekCompleteCallback() {
        val coordinator = PlayerSeekCoordinator(staleInFlightMs = 1_500L)

        assertEquals(
            PlayerSeekCommand(5_000L, PlayerSeekMode.SYNC),
            coordinator.request(5_000L, PlayerSeekMode.SYNC, nowMs = 1_000L)
        )
        assertNull(coordinator.request(9_000L, PlayerSeekMode.EXACT, nowMs = 1_100L))
        // Before stale threshold, flushIfStale does not double-dispatch.
        assertNull(coordinator.flushIfStale(nowMs = 2_000L))
        // Past stale threshold, pending EXACT seek is flushed automatically.
        assertEquals(
            PlayerSeekCommand(9_000L, PlayerSeekMode.EXACT),
            coordinator.flushIfStale(nowMs = 2_600L)
        )
    }
}
