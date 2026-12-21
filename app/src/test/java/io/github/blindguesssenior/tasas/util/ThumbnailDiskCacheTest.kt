package io.github.blindguesssenior.tasas.util

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailDiskCacheTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        cacheDir = tempFolder.newFolder("tasas_thumbs")
        ThumbnailDiskCache.policy = ThumbnailCachePolicy.ALWAYS
        ThumbnailDiskCache.initForDir(cacheDir)
    }

    @After
    fun tearDown() {
        ThumbnailDiskCache.clearDisk()
        ThumbnailDiskCache.policy = ThumbnailCachePolicy.ALWAYS
    }

    @Test
    fun diskCacheHitRepopulatesRamAfterEviction() = runTest {
        val cache = ThumbnailDecodeCache(maxSizeKiB = 64)
        cache.getOrDecode("thumbnail") { solidBitmap() }
        assertTrue(ThumbnailDiskCache.usageBytes() > 0)
        cache.clear()
        assertNull(cache.get("thumbnail"))

        val cached = checkNotNull(cache.getOrDecode("thumbnail") { error("Expected a disk hit") })
        assertEquals(8, cached.width)
        assertEquals(4, cached.height)
        assertSame(cached, cache.get("thumbnail"))
    }

    @Test
    fun sevenDayPolicyDeletesExpiredEntriesOnRead() {
        ThumbnailDiskCache.policy = ThumbnailCachePolicy.DAYS_7
        ThumbnailDiskCache.write("thumbnail", solidBitmap())
        val file = cacheDir.listFiles().orEmpty().single()
        val nowMs = file.lastModified() + 7L * 86_400_000L + 1
        assertNull(ThumbnailDiskCache.read("thumbnail", nowMs))
        assertEquals(0L, ThumbnailDiskCache.usageBytes())
    }

    @Test
    fun disabledPolicyIgnoresReadsAndWritesAndPruneClearsDisk() {
        ThumbnailDiskCache.write("thumbnail", solidBitmap())
        assertTrue(ThumbnailDiskCache.usageBytes() > 0)

        ThumbnailDiskCache.policy = ThumbnailCachePolicy.DISABLED
        assertNull(ThumbnailDiskCache.read("thumbnail"))
        ThumbnailDiskCache.prune()
        ThumbnailDiskCache.write("new-thumbnail", solidBitmap())
        assertEquals(0L, ThumbnailDiskCache.usageBytes())
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun abandonedQueuedDecodeIsCancelledBeforeRunning() = runTest {
        val cache = ThumbnailDecodeCache(maxSizeKiB = 64, decodeConcurrency = 1)
        val started = CompletableDeferred<Unit>()
        val blocker = CompletableDeferred<Unit>()
        val bInvoked = AtomicBoolean(false)

        val jobA = launch {
            cache.getOrDecode("a") {
                started.complete(Unit)
                blocker.await()
                solidBitmap()
            }
        }
        started.await()

        val jobB = launch {
            cache.getOrDecode("b") {
                bInvoked.set(true)
                solidBitmap()
            }
        }
        runCurrent()
        jobB.cancelAndJoin()

        blocker.complete(Unit)
        jobA.join()

        assertNotNull(cache.getOrDecode("c") { solidBitmap() })
        assertFalse(bInvoked.get())
    }

    @Test
    fun failedDecodeIsRetriedAfterTtl() = runTest {
        var now = 0L
        val calls = AtomicInteger(0)
        val cache = ThumbnailDecodeCache(
            maxSizeKiB = 64,
            failureTtlMs = 1_000L,
            nowMs = { now }
        )

        assertNull(cache.getOrDecode("flaky") {
            calls.incrementAndGet()
            null
        })
        assertNull(cache.getOrDecode("flaky") {
            calls.incrementAndGet()
            solidBitmap()
        })
        assertEquals(1, calls.get())

        now = 1_500L
        assertNotNull(cache.getOrDecode("flaky") {
            calls.incrementAndGet()
            solidBitmap()
        })
        assertEquals(2, calls.get())
    }

    private fun solidBitmap(): Bitmap =
        Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
}
