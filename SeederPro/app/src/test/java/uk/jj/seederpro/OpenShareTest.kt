// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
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
import uk.jj.seederpro.data.AppState
import uk.jj.seederpro.data.Settings
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.ui.MainActivity
import uk.jj.seederpro.ui.Pending

/** Files shared while the app is already open, on any page and with the lock on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = android.app.Application::class)
class OpenShareTest {
    @get:Rule val rule = createEmptyComposeRule()
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Another app, which names its files and gives their size. */
    private class Other : ContentProvider() {
        override fun onCreate() = true
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            val known = mapOf(OpenableColumns.DISPLAY_NAME to u.lastPathSegment, OpenableColumns.SIZE to 40_000L); val cols = (p ?: known.keys.toTypedArray()).filter { it in known }
            return MatrixCursor(cols.toTypedArray()).apply { addRow(cols.map { known[it] }) }
        }
        override fun getType(u: Uri) = "audio/mpeg"
        override fun insert(u: Uri, v: ContentValues?) = null
        override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private fun intent(vararg names: String): Intent {
        val uris = names.map { n -> Uri.parse("content://other.files/$n") }
        val i = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).setType("*/*")
        return if (uris.size == 1) i.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else i.setAction(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(what: String, text: String) { try { rule.waitUntil(20_000) { shows(text) } } catch (e: Throwable) { throw AssertionError("$what: \"$text\" never appeared") } }
    private fun share(vararg names: String) = scenario!!.onActivity { a -> MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(a, intent(*names)) }
    private fun open(i: Intent) { scenario = ActivityScenario.launch(i) }
    private fun lock(on: Boolean) = with(scenario!!) { onActivity { flow("_password").value = true; flow("_locked").value = on } }
    @Suppress("UNCHECKED_CAST") private fun flow(n: String) = AppLock::class.java.getDeclaredField(n).apply { isAccessible = true }.get(AppLock) as MutableStateFlow<Boolean>

    @Before fun clean() { Pending.shared = emptyList(); Pending.torrent = null; Pending.open = null; ShadowContentResolver.registerProviderInternal("other.files", Other().apply { attachInfo(RuntimeEnvironment.getApplication(), ProviderInfo().apply { authority = "other.files" }) })
        Store.testing(AppState(settings = Settings(onboarded = true, tourDone = true))) }
    @After fun close() { flow("_password").value = false; flow("_locked").value = false; scenario?.close() }

    @Test fun oneFileThenAnother() {
        open(intent("first song.mp3")); waitFor("first", "first song.mp3"); waitFor("first", "Where to keep the files")
        share("second song.mp3"); waitFor("second", "second song.mp3"); assertTrue(shows("Where to keep the files")); assertTrue("only the newest is shown", !shows("first song.mp3"))
        share("a.txt", "b.txt", "c.txt"); waitFor("several", "3 files"); assertTrue(shows("Where to keep the files"))
        assertTrue(Pending.shared.isEmpty())
    }

    @Test fun fromAnotherPage() {
        open(Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)); waitFor("home", "Torrents")
        share("later.mp3"); waitFor("shared", "later.mp3"); assertTrue(shows("Where to keep the files"))
    }

    /** The lock comes up in front of what was open. The file waits behind it, and nothing says what it is until then. */
    @Test fun whileLocked() {
        for (createOpen in listOf(false, true)) {
            open(if (createOpen) intent("first song.mp3") else Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java)); waitFor("opening", if (createOpen) "first song.mp3" else "Torrents")
            lock(true); share("secret.mp3"); waitFor("lock", "locked"); rule.mainClock.advanceTimeBy(3_000); rule.waitForIdle()
            assertTrue(!shows("secret.mp3"))
            lock(false); waitFor("after unlocking (Create open: $createOpen)", "secret.mp3"); assertTrue(shows("Where to keep the files"))
            scenario!!.close(); clean()
        }
    }
}
