// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.Pending
import uk.jj.seederpro.ui.screens.CreateScreen
import uk.jj.seederpro.ui.theme.SeederTheme
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/** Files other apps share. Android's own way of sharing a file gives its name and size, but never its type. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = android.app.Application::class)
class ShareTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c: Context get() = RuntimeEnvironment.getApplication()
    private val bytes = Random(7).nextBytes(300_000)

    /** Another app. [type] is what it says the file is, or nothing. */
    private class Other(val file: File, val type: String?, val tellsSize: Boolean = true) : ContentProvider() {
        override fun onCreate() = true
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            val known = listOfNotNull(OpenableColumns.DISPLAY_NAME to file.name, if (tellsSize) OpenableColumns.SIZE to file.length() else null, type?.let { DocumentsContract.Document.COLUMN_MIME_TYPE to it }).toMap()
            val cols = (p ?: known.keys.toTypedArray()).filter { it in known }
            return MatrixCursor(cols.toTypedArray()).apply { addRow(cols.map { known[it] }) }
        }
        override fun openFile(u: Uri, m: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(u: Uri) = type
        override fun insert(u: Uri, v: ContentValues?) = null
        override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }
    private fun shared(type: String?, name: String = "holiday video.mp4", tellsSize: Boolean = true): Uri {
        val f = File(Files.createTempDirectory("other").toFile(), name).apply { writeBytes(bytes) }
        val who = "other.app" + System.nanoTime()
        ShadowContentResolver.registerProviderInternal(who, Other(f, type, tellsSize).apply { attachInfo(c, ProviderInfo().apply { authority = who }) })
        return Uri.parse("content://$who/1")
    }
    private fun doc(u: Uri) = DocumentFile.fromSingleUri(c, u)!!
    private fun into() = File(Files.createTempDirectory("mine").toFile(), "copies")

    @Before fun clean() { Store.testing(); Pending.shared = emptyList(); Pending.torrent = null }

    @Test fun aFileWithNoTypeIsAFile() {
        val d = doc(shared(null))
        assertNull(d.type); assertFalse("this is what used to be taken for a folder", d.isFile)
        assertEquals(bytes.size.toLong(), PathResolver.docSize(c, d))
        val copy = PathResolver.copyIn(c, d, into()) {}
        assertEquals("holiday video.mp4", copy.name); assertArrayEquals(bytes, copy.readBytes())
    }

    /** The same again with the part of Android that most apps share with. */
    @Test fun aFileFromAndroidsFileProviderIsAFile() {
        val f = File(c.cacheDir, "share/photo.jpg").apply { parentFile!!.mkdirs(); writeBytes(bytes) }
        val d = doc(FileProvider.getUriForFile(c, c.packageName + ".files", f))
        assertFalse(d.isFile)
        assertEquals(bytes.size.toLong(), PathResolver.docSize(c, d))
        assertArrayEquals(bytes, PathResolver.copyIn(c, d, into()) {}.readBytes())
    }

    @Test fun aFileWithATypeStillWorks() {
        val d = doc(shared("video/mp4"))
        assertTrue(d.isFile); assertEquals(bytes.size.toLong(), PathResolver.docSize(c, d))
        assertArrayEquals(bytes, PathResolver.copyIn(c, d, into()) {}.readBytes())
    }

    @Test fun aFileWithNoTypeOrSizeIsStillCopiedInFull() {
        val d = doc(shared(null, tellsSize = false))
        assertEquals(0L, PathResolver.docSize(c, d))
        assertArrayEquals(bytes, PathResolver.copyIn(c, d, into()) {}.readBytes())
    }

    /** Android won't list a folder that was shared rather than picked, so the person is told what to do instead. */
    @Test fun aSharedFolderIsExplained() {
        val d = doc(shared(DocumentsContract.Document.MIME_TYPE_DIR, "Album"))
        assertEquals(0L, PathResolver.docSize(c, d))
        val e = assertThrows(IllegalStateException::class.java) { PathResolver.copyIn(c, d, into()) {} }
        assertTrue(e.message!!, e.message!!.contains("A folder"))
    }

    private fun opens(vararg u: Uri) {
        Pending.shared = u.toList()
        rule.setContent { SeederTheme(0) { CompositionLocalProvider(LocalSnack provides SnackbarHostState()) { CreateScreen(rememberNavController()) } } }
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Where to keep the files").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(20_000) { rule.onAllNodesWithText("KB", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Pending.shared.isEmpty())
    }
    @Test fun theCreateScreenOpensWithAFileOfNoType() = opens(shared(null))
    @Test fun theCreateScreenOpensWithSeveral() = opens(shared(null, "a.bin"), shared("audio/flac", "b.flac"), shared(null, "c"))
}
