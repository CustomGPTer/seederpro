// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import uk.jj.seederpro.data.TorrentRecord
import java.io.File

/** Looks for files that were moved after a torrent was made. */
object Finder {
    data class Match(val file: File, val exact: Boolean)

    fun roots(ctx: Context): List<File> {
        val main = Environment.getExternalStorageDirectory()
        val more = if (android.os.Build.VERSION.SDK_INT >= 30) ctx.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { it.directory } else emptyList()
        return (listOf(main) + more).distinctBy { it.absolutePath }.filter { it.canRead() }
    }

    /** Files or folders with the torrent's own name. [Match.exact] ones also have the right size. */
    fun find(roots: List<File>, t: TorrentRecord, seen: (Int) -> Unit = {}, cancelled: () -> Boolean = { false }): List<Match> {
        val out = ArrayList<Match>(); var n = 0
        val skip = setOf("Android")
        roots.forEach { r ->
            r.walkTopDown().onEnter { d -> !cancelled() && !(d.parentFile == r && d.name in skip) }.forEach { f ->
                if (cancelled()) return out
                if (++n % 500 == 0) seen(n)
                if (f.name == t.name && f != r) { val size = PathResolver.sizeOf(f, t.excluded); if (size == t.totalSize) out += Match(f, true) else if (f.isDirectory && size > 0) out += Match(f, false) }
            }
        }
        return out.sortedByDescending { it.exact }.take(12)
    }
}
