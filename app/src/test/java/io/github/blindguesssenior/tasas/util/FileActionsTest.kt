package io.github.blindguesssenior.tasas.util

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Environment
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FileActionsTest {

    @Test
    fun openFolderExternallyLaunchesSingleHandlerWithDocumentsUriAndNoGrantFlag() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetFolder = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/Sub Folder")
        assertTrue(targetFolder.mkdirs() || targetFolder.isDirectory)

        val pkg = "org.example.filemanager"
        registerFolderActivity(app, pkg, "$pkg.FolderActivity", DocumentsContract.Document.MIME_TYPE_DIR, listOf("content"))

        try {
            val result = FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false)
            assertEquals(FileActions.FolderOpenResult.Opened, result)

            val launched = shadowOf(app).nextStartedActivity
            assertNotNull(launched)
            assertEquals(Intent.ACTION_VIEW, launched.action)
            assertEquals(DocumentsContract.Document.MIME_TYPE_DIR, launched.type)
            assertEquals("com.android.externalstorage.documents", launched.data?.authority)
            assertEquals("primary:TaSaS_Test/Sub Folder", DocumentsContract.getDocumentId(launched.data))
            assertFalse(launched.data.toString().contains("fileprovider"))
            assertEquals(0, launched.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            assertEquals(targetFolder.canonicalPath, launched.getStringExtra("org.openintents.extra.ABSOLUTE_PATH"))
            assertEquals(targetFolder.canonicalFile.toURI().toString(), launched.getStringExtra("$pkg.extra.PATH_URI"))
        } finally {
            targetFolder.delete()
            targetFolder.parentFile?.delete()
        }
    }

    @Test
    fun openFolderExternallyExcludesWildcardStubsAndUsesFileUriForResourceFolderApps() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetFolder = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/MultiApp")
        assertTrue(targetFolder.mkdirs() || targetFolder.isDirectory)

        val systemPkg = "com.android.documentsui"
        val esPkg = "com.estrongs.android.pop"
        val fossifyPkg = "org.fossify.filemanager"
        val musicPkg = "com.netease.cloudmusic"
        registerFolderActivity(app, systemPkg, "$systemPkg.FilesActivity", DocumentsContract.Document.MIME_TYPE_DIR, listOf("content"))
        // Wildcard */* stubs that must NOT hijack folder opening
        registerFolderActivity(app, esPkg, "$esPkg.TransferJumpStub", "*/*", listOf("content", "file"))
        registerFolderActivity(app, musicPkg, "$musicPkg.RedirectActivity", "*/*", listOf("content", "file"))
        // Real third-party folder browsers
        registerFolderActivity(app, esPkg, "$esPkg.view.FileExplorerActivity", "resource/folder", listOf("content", "file"))
        registerFolderActivity(app, fossifyPkg, "$fossifyPkg.activities.MainActivity", "resource/folder", listOf("content", "file"))

        try {
            val result = FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false)
            assertTrue(result is FileActions.FolderOpenResult.ChooseApp)
            val targets = (result as FileActions.FolderOpenResult.ChooseApp).targets
            assertEquals(listOf(systemPkg, esPkg, fossifyPkg), targets.map { it.packageName })

            // ES must resolve to its real FileExplorerActivity (not the */* TransferJumpStub)
            val esTarget = targets.first { it.packageName == esPkg }
            assertEquals("$esPkg.view.FileExplorerActivity", esTarget.component.className)
            assertEquals("file", esTarget.intent.data?.scheme)
            assertEquals(targetFolder.canonicalPath, esTarget.intent.data?.path)
            assertEquals("resource/folder", esTarget.intent.type)

            // Fossify must receive file:// URI so File(data.path).isDirectory is true
            val fossifyTarget = targets.first { it.packageName == fossifyPkg }
            assertEquals("file", fossifyTarget.intent.data?.scheme)
            assertEquals(targetFolder.canonicalPath, fossifyTarget.intent.data?.path)
            assertTrue(FileActions.launchFolderOpenTarget(app, fossifyTarget, rememberAsDefault = true))
            assertEquals(fossifyPkg, shadowOf(app).nextStartedActivity?.component?.packageName)

            // Subsequent open uses remembered third-party app directly when alwaysAsk = false
            assertEquals(
                FileActions.FolderOpenResult.Opened,
                FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false)
            )
            assertEquals(fossifyPkg, shadowOf(app).nextStartedActivity?.component?.packageName)
        } finally {
            targetFolder.delete()
            targetFolder.parentFile?.delete()
        }
    }

    private fun registerFolderActivity(
        app: Application,
        pkg: String,
        activityName: String,
        mimeType: String,
        schemes: List<String>
    ) {
        val component = ComponentName(pkg, activityName)
        val shadowPm = shadowOf(app.packageManager)
        shadowPm.addActivityIfNotPresent(component)
        shadowPm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                schemes.forEach { addDataScheme(it) }
                addDataType(mimeType)
            }
        )
    }
}
