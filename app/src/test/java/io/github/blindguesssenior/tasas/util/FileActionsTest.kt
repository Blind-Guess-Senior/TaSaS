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
    fun openFolderExternallyUsesDocumentsUriWithoutGrantFlagAndAddsPathExtras() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetFolder = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/Sub Folder")
        assertTrue(targetFolder.mkdirs() || targetFolder.isDirectory)

        val pkg = "org.example.filemanager"
        val component = ComponentName(pkg, "$pkg.FolderActivity")
        val shadowPm = shadowOf(app.packageManager)
        shadowPm.addActivityIfNotPresent(component)
        shadowPm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("content")
                addDataType(DocumentsContract.Document.MIME_TYPE_DIR)
            }
        )

        try {
            assertTrue(FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false))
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
}
