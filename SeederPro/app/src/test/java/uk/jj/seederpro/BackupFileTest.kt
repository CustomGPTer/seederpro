// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A place to save to that can be full: the write fails, as on a full phone or a broken cloud folder. */
class FullPlace : ContentProvider() {
    companion object { var full = true; val deleted = mutableListOf<String>(); lateinit var file: File }
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file, if (full) ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_WRITE_ONLY)
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle { if (method == "android:deleteDocument") { deleted += "yes"; file.delete() }; return Bundle() }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri) = "application/octet-stream"
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h2400dp")
class BackupFileTest {
    @get:Rule val rule = createComposeRule()
    private fun save(full: Boolean) {
        FullPlace.full = full; FullPlace.deleted.clear()
        FullPlace.file = File(RuntimeEnvironment.getApplication().cacheDir, "Backup.bin").apply { writeBytes(ByteArray(0)) }
        Robolectric.buildContentProvider(FullPlace::class.java).create(ProviderInfo().apply { authority = "test.place"; exported = true; grantUriPermissions = true })
        val uri = android.provider.DocumentsContract.buildDocumentUri("test.place", "1")
        val reg = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(code: Int, c: ActivityResultContract<I, O>, input: I, o: ActivityOptionsCompat?) { @Suppress("UNCHECKED_CAST") dispatchResult(code, uri as O) }
        }
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner { override val activityResultRegistry = reg }) {
                uk.jj.seederpro.ui.screens.BackupScreen(rememberNavController())
            }
        }
        rule.waitForIdle()
        val boxes = rule.onAllNodes(hasSetTextAction())
        boxes[0].performTextInput("correct horse battery"); boxes[1].performTextInput("correct horse battery")
        rule.waitForIdle()
        rule.onAllNodes(hasClickAction() and hasText("Save", substring = true, ignoreCase = true)).onFirst().performClick()
        repeat(40) { rule.waitForIdle(); Thread.sleep(100) }
    }
    @Test fun aFailedBackupLeavesNoBrokenFile() { save(true); assertEquals("the broken file is still there", false, FullPlace.file.exists()) }
    @Test fun aGoodBackupIsKept() { save(false); assertTrue(FullPlace.deleted.isEmpty()); assertTrue(FullPlace.file.length() > 0) }
}
