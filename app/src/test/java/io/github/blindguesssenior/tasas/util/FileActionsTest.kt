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
        registerFolderActivity(app, pkg, "$pkg.FolderActivity", DocumentsContract.Document.MIME_TYPE_DIR)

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
    fun openFolderExternallyUnionsAllFolderMimeTypesAndRemembersChosenThirdPartyApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetFolder = File(Environment.getExternalStorageDirectory(), "TaSaS_Test/MultiApp")
        assertTrue(targetFolder.mkdirs() || targetFolder.isDirectory)

        val systemPkg = "com.android.documentsui"
        val thirdPartyResourcePkg = "com.thirdparty.resourcefm"
        val thirdPartyInodePkg = "com.thirdparty.inodefm"
        registerFolderActivity(app, systemPkg, "$systemPkg.FilesActivity", DocumentsContract.Document.MIME_TYPE_DIR)
        registerFolderActivity(app, thirdPartyResourcePkg, "$thirdPartyResourcePkg.MainActivity", "resource/folder")
        registerFolderActivity(app, thirdPartyInodePkg, "$thirdPartyInodePkg.MainActivity", MimeUtils.MIME_DIRECTORY)

        try {
            val result = FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false)
            assertTrue(result is FileActions.FolderOpenResult.ChooseApp)
            val targets = (result as FileActions.FolderOpenResult.ChooseApp).targets
            assertEquals(
                listOf(systemPkg, thirdPartyResourcePkg, thirdPartyInodePkg),
                targets.map { it.packageName }
            )

            val chosen = targets.first { it.packageName == thirdPartyResourcePkg }
            assertEquals("resource/folder", chosen.intent.type)
            assertEquals(
                targetFolder.canonicalFile.toURI().toString(),
                chosen.intent.getStringExtra("$thirdPartyResourcePkg.extra.PATH_URI")
            )
            assertTrue(FileActions.launchFolderOpenTarget(app, chosen, rememberAsDefault = true))
            assertEquals(thirdPartyResourcePkg, shadowOf(app).nextStartedActivity?.component?.packageName)

            // Subsequent open uses remembered third-party app directly when alwaysAsk = false
            assertEquals(
                FileActions.FolderOpenResult.Opened,
                FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = false)
            )
            assertEquals(thirdPartyResourcePkg, shadowOf(app).nextStartedActivity?.component?.packageName)

            // alwaysAsk = true still presents all apps
            val askResult = FileActions.openFolderExternally(app, targetFolder.absolutePath, alwaysAsk = true)
            assertTrue(askResult is FileActions.FolderOpenResult.ChooseApp)
            assertEquals(3, (askResult as FileActions.FolderOpenResult.ChooseApp).targets.size)
        } finally {
            targetFolder.delete()
            targetFolder.parentFile?.delete()
        }
    }

    private fun registerFolderActivity(
        app: Application,
        pkg: String,
        activityName: String,
        mimeType: String
    ) {
        val component = ComponentName(pkg, activityName)
        val shadowPm = shadowOf(app.packageManager)
        shadowPm.addActivityIfNotPresent(component)
        shadowPm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("content")
                addDataType(mimeType)
            }
        )
    }
}
