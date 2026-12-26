// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.ui.MainActivity
import uk.jj.seederpro.ui.Pending
import uk.jj.seederpro.ui.screens.SiteWeb
import uk.jj.seederpro.ui.screens.WebControl
import uk.jj.seederpro.ui.screens.shortName
import uk.jj.seederpro.ui.screens.torrentUri

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReopenAndCrashTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aCrashedWebPageIsClosedAndCanBeOpenedAgain() {
        val control = WebControl(); var said: String? by mutableStateOf(null)
        rule.setContent { SiteWeb("https://example.com/upload", control, {}, {}, { said = it }, { emptyArray() }) }
        rule.waitForIdle()
        val first = control.view!!
        val detail = object : android.webkit.RenderProcessGoneDetail() { override fun didCrash() = true; override fun rendererPriorityAtExit() = 0 }
        rule.runOnUiThread { assertTrue(shadowOf(first).webViewClient.onRenderProcessGone(first, detail)) }
        rule.waitForIdle()
        assertNull(control.view); assertNotNull(said); assertTrue(shadowOf(first).wasDestroyCalled())
        rule.runOnUiThread { said = null; control.again() }
        rule.waitForIdle()
        assertNotNull(control.view); assertNotSame(first, control.view)
        assertEquals("https://example.com/upload", shadowOf(control.view).lastLoadedUrl)
    }

    @Test fun aTorrentWithAVeryLongNameCanBeShared() {
        val ctx = RuntimeEnvironment.getApplication(); val name = "\u65e5\u672c\u8a9e".repeat(28)
        val f = java.io.File(ctx.cacheDir, "a.torrent"); f.writeText("x")
        val uri = torrentUri(ctx, TorrentRecord(id = "a".repeat(40), name = name, createdAt = 0, contentPath = "/x", savePath = "/", storageMode = StorageMode.values()[0], totalSize = 1, fileCount = 1, pieceLength = 1, numPieces = 1, magnet = "magnet:?x"))
        assertTrue(uri.lastPathSegment!!.endsWith(".torrent"))
        assertEquals("short.name", shortName("short.name", 200))
    }

    private fun open(flags: Int): List<Uri> {
        Pending.shared = emptyList(); Pending.open = null
        val i = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse("content://x/old.mp4")).addFlags(flags)
        Robolectric.buildActivity(MainActivity::class.java, i).create()
        return Pending.shared
    }
    @Test fun aSharedFileIsTaken() = assertEquals(1, open(0).size)
    @Test fun recentAppsDoesNotTakeAnOldShareAgain() = assertEquals(0, open(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).size)
}
