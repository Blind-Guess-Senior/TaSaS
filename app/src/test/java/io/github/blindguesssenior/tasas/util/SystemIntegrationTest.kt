package io.github.blindguesssenior.tasas.util

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import io.github.blindguesssenior.tasas.data.repository.ThumbnailCachePolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SystemIntegrationTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var cacheDir: File

    @Before fun setUp() {
        cacheDir = tempFolder.newFolder("tasas_thumbs")
        ThumbnailDiskCache.policy = ThumbnailCachePolicy.ALWAYS
        ThumbnailDiskCache.initForDir(cacheDir)
        ThumbnailDiskCache.encodeBitmap = { bmp, out -> out.write(ByteBuffer.allocate(8).putInt(bmp.width).putInt(bmp.height).array()); true }
        ThumbnailDiskCache.decodeBitmap = { path -> ByteBuffer.wrap(File(path).readBytes()).let { Bitmap.createBitmap(it.int, it.int, Bitmap.Config.ARGB_8888) } }
    }

    @After fun tearDown() {
        ThumbnailDiskCache.resetBitmapCodecs()
        ThumbnailDiskCache.clearDisk()
        ThumbnailDiskCache.policy = ThumbnailCachePolicy.ALWAYS
    }

    @Test fun fileActionsFolderOpenUsesSafExcludesWildcardsRemembersDefaultAndRejectsMissingFiles() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertFalse(FileActions.openWithDefaultApp(app, File(tempFolder.root, "missing.mp4").absolutePath, "video/mp4"))
        val single = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/Sub Folder").apply { mkdirs() }
        val multi = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/MultiApp").apply { mkdirs() }
        val mgr = "org.example.filemanager"; val sys = "com.android.documentsui"
        val es = "com.estrongs.android.pop"; val fossify = "org.fossify.filemanager"; val music = "com.netease.cloudmusic"
        try {
            register(app, mgr, "$mgr.FolderActivity", DocumentsContract.Document.MIME_TYPE_DIR, "content")
            assertEquals(FileActions.FolderOpenResult.Opened, FileActions.openFolderExternally(app, single.absolutePath, false))
            val launched = shadowOf(app).nextStartedActivity!!
            assertEquals("com.android.externalstorage.documents", launched.data?.authority)
            assertEquals("primary:TaSaS_Test/Sub Folder", DocumentsContract.getDocumentId(launched.data))
            assertTrue(!launched.data.toString().contains("fileprovider") && (launched.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0)
            assertEquals(single.canonicalPath, launched.getStringExtra("org.openintents.extra.ABSOLUTE_PATH"))
            assertEquals(single.canonicalFile.toURI().toString(), launched.getStringExtra("$mgr.extra.PATH_URI"))

            register(app, sys, "$sys.FilesActivity", DocumentsContract.Document.MIME_TYPE_DIR, "content")
            register(app, es, "$es.TransferJumpStub", "*/*", "content", "file")
            register(app, music, "$music.RedirectActivity", "*/*", "content", "file")
            register(app, es, "$es.view.FileExplorerActivity", "resource/folder", "content", "file")
            register(app, fossify, "$fossify.activities.MainActivity", "resource/folder", "content", "file")

            val choice = FileActions.openFolderExternally(app, multi.absolutePath, false) as FileActions.FolderOpenResult.ChooseApp
            assertEquals(listOf(sys, mgr, es, fossify), choice.targets.map { it.packageName })
            val esTarget = choice.targets.first { it.packageName == es }
            assertTrue(esTarget.component.className == "$es.view.FileExplorerActivity" && esTarget.intent.data?.scheme == "file" && esTarget.intent.type == "resource/folder")
            assertTrue(FileActions.launchFolderOpenTarget(app, choice.targets.first { it.packageName == fossify }, rememberAsDefault = true))
            assertEquals(fossify, shadowOf(app).nextStartedActivity?.component?.packageName)
            assertEquals(FileActions.FolderOpenResult.Opened, FileActions.openFolderExternally(app, multi.absolutePath, false))
            assertEquals(fossify, shadowOf(app).nextStartedActivity?.component?.packageName)
            assertTrue(FileActions.openFolderExternally(app, multi.absolutePath, true) is FileActions.FolderOpenResult.ChooseApp)
        } finally { single.delete(); multi.delete(); single.parentFile?.delete() }
    }

    @Test fun thumbnailDiskCacheHonorsPoliciesExpiryStaleTempAndClearGenerationRace() = runTest {
        val cache = ThumbnailDecodeCache(maxSizeKiB = 64)
        cache.getOrDecode("thumbnail") { dummyBitmap() }
        assertTrue(ThumbnailDiskCache.usageBytes() > 0)
        cache.clear()
        val hit = checkNotNull(cache.getOrDecode("thumbnail") { error("Expected disk hit") })
        assertTrue(hit.width == 8 && hit.height == 4 && hit === cache.get("thumbnail"))

        ThumbnailDiskCache.policy = ThumbnailCachePolicy.DAYS_7
        val entry = cacheDir.listFiles().orEmpty().single()
        assertNull(ThumbnailDiskCache.read("thumbnail", entry.lastModified() + 7L * 86_400_000L + 1))
        assertEquals(0L, ThumbnailDiskCache.usageBytes())

        ThumbnailDiskCache.policy = ThumbnailCachePolicy.ALWAYS
        ThumbnailDiskCache.write("keep", dummyBitmap())
        val nowMs = System.currentTimeMillis()
        val freshTmp = File(cacheDir, "thumb-fresh.tmp").apply { writeBytes(byteArrayOf(1)); setLastModified(nowMs - 10_000L) }
        val staleTmp = File(cacheDir, "thumb-stale.tmp").apply { writeBytes(byteArrayOf(2)); setLastModified(nowMs - ThumbnailDiskCache.STALE_TEMP_AGE_MS - 1_000L) }
        ThumbnailDiskCache.prune(nowMs)
        assertTrue(freshTmp.isFile && !staleTmp.isFile && ThumbnailDiskCache.read("keep", nowMs) != null)

        ThumbnailDiskCache.encodeBitmap = { bmp, out ->
            ThumbnailDiskCache.clearDisk()
            out.write(ByteBuffer.allocate(8).putInt(bmp.width).putInt(bmp.height).array()); true
        }
        ThumbnailDiskCache.write("raced", dummyBitmap())
        assertNull(ThumbnailDiskCache.read("raced"))

        ThumbnailDiskCache.policy = ThumbnailCachePolicy.DISABLED
        assertNull(ThumbnailDiskCache.read("keep"))
        ThumbnailDiskCache.prune(); ThumbnailDiskCache.write("ignored", dummyBitmap())
        assertEquals(0L, ThumbnailDiskCache.usageBytes())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun thumbnailDecodeCacheCancelsAbandonedWaitersRetriesAfterFailureTtlAndHonorsClear() = runTest {
        var now = 0L; val calls = AtomicInteger(0)
        val cache = ThumbnailDecodeCache(maxSizeKiB = 64, decodeConcurrency = 1, failureTtlMs = 1_000L, nowMs = { now })
        val started = CompletableDeferred<Unit>(); val blocker = CompletableDeferred<Unit>(); val bInvoked = AtomicBoolean(false)
        val jobA = launch { cache.getOrDecode("a") { started.complete(Unit); blocker.await(); dummyBitmap() } }
        started.await()
        val jobB = launch { cache.getOrDecode("b") { bInvoked.set(true); dummyBitmap() } }
        runCurrent(); jobB.cancelAndJoin(); cache.clear(); ThumbnailDiskCache.clearDisk(); blocker.complete(Unit); jobA.join()
        assertTrue(!bInvoked.get() && cache.get("a") == null && ThumbnailDiskCache.read("a") == null)
        assertNull(cache.getOrDecode("flaky") { calls.incrementAndGet(); null })
        assertNull(cache.getOrDecode("flaky") { calls.incrementAndGet(); dummyBitmap() })
        assertEquals(1, calls.get())
        now = 1_500L
        assertNotNull(cache.getOrDecode("flaky") { calls.incrementAndGet(); dummyBitmap() })
        assertEquals(2, calls.get())
    }

    private fun dummyBitmap() = Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888)
    private fun register(app: Application, pkg: String, name: String, mime: String, vararg schemes: String) {
        val component = ComponentName(pkg, name)
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT); schemes.forEach { addDataScheme(it) }; addDataType(mime)
            })
        }
    }
}
