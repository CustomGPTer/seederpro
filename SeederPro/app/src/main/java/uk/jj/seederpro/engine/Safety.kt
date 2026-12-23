// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import uk.jj.seederpro.data.TorrentRecord

/** Works out when a torrent can be stopped without it disappearing: when enough other people have a full copy. */
object Safety {
    enum class Change { SAFE, LAST_COPY }
    enum class Level { UNKNOWN, ONLY_YOU, FEW, SAFE }

    /** People come and go, so a torrent has to stay safe for this long before Seeder Pro stops it by itself. */
    const val SETTLE_MS = 10 * 60_000L

    fun level(t: TorrentRecord, need: Int): Level = when {
        t.otherCopies < 0 -> Level.UNKNOWN
        t.otherCopies == 0 -> Level.ONLY_YOU
        t.otherCopies < need -> Level.FEW
        else -> Level.SAFE
    }

    fun settled(t: TorrentRecord, now: Long) = t.safeSince > 0 && now - t.safeSince >= SETTLE_MS

    fun update(t: TorrentRecord, others: Int, need: Int, now: Long): Pair<TorrentRecord, Change?> {
        val safe = others >= need.coerceAtLeast(1)
        val change = when {
            safe && t.safeSince == 0L -> Change.SAFE
            others == 0 && t.hadOthers && t.otherCopies > 0 -> Change.LAST_COPY
            else -> null
        }
        // a dip only clears "safe" when it drops well below, so one person leaving doesn't cause a string of alerts
        val since = if (safe) (if (t.safeSince == 0L) now else t.safeSince) else if (others <= need / 2) 0L else t.safeSince
        return t.copy(otherCopies = others, otherCopiesAt = if (others != t.otherCopies || now - t.otherCopiesAt > 300_000) now else t.otherCopiesAt, safeSince = since, hadOthers = t.hadOthers || others > 0) to change
    }
}
