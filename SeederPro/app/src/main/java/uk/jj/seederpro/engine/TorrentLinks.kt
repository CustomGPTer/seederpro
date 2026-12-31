// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.Vectors
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.announce_infohash
import org.libtorrent4j.swig.error_code
import uk.jj.seederpro.data.TorrentRecord
import java.lang.ref.Reference.reachabilityFence
import java.net.URLDecoder

/** The addresses that go with a torrent: the trackers it is seeded with, and the link other people are given. */
object TorrentLinks {
    private const val MAX_TRACKERS = 200

    /**
     * Everything a .torrent file says, ready to seed. libtorrent keeps the trackers beside the file list, so the whole
     * file is loaded. Web links are for people downloading, and Seeder Pro only sends, so they are left out here.
     */
    fun params(torrent: ByteArray): AddTorrentParams {
        val ec = error_code()
        val p = AddTorrentParams(add_torrent_params.load_torrent_buffer(Vectors.bytes2byte_vector(torrent), ec))
        check(ec.value() == 0) { ec.message() }
        p.infoHashes = checkNotNull(p.torrentInfo).infoHashes()
        p.urlSeeds = emptyList()
        p.setDhtNodes(ArrayList())
        val all = p.trackers.toList(); val tiers = p.trackerTiers.toList()
        val keep = all.indices.filter { usable(all[it]) }.distinctBy { all[it] }.take(MAX_TRACKERS)
        p.trackers = keep.map { all[it] }
        p.trackerTiers = keep.map { tiers.getOrElse(it) { tiers.lastOrNull() ?: 0 } }
        return p
    }

    private fun usable(url: String) = url.length <= 2048 && listOf("udp://", "http://", "https://").any { url.startsWith(it, true) }

    /**
     * How many other people have a full copy, as the trackers see it, or -1 if none has said. A tracker counts this
     * phone once for each address it announces from (Wi-Fi often gives it several), so all of those are taken off.
     */
    fun othersSeen(h: TorrentHandle): Int {
        var best = -1
        val list = h.swig().trackers()
        for (t in list) {
            val at = t.endpoints
            fun count(of: (org.libtorrent4j.swig.announce_endpoint) -> announce_infohash) {
                val mine = at.map(of)
                val full = mine.maxOfOrNull { it.scrape_complete } ?: -1
                if (full >= 0) best = maxOf(best, (full - mine.count { it.start_sent }).coerceAtLeast(0))
            }
            count { it.get_infohash_v1() }; count { it.get_infohash_v2() }
            reachabilityFence(at)
        }
        reachabilityFence(list); reachabilityFence(h)
        return best
    }

    // ---- links for other people ----

    const val KEY_NOTE = "Your private tracker key is left out. Other people need to get this torrent from the tracker's own site."

    /** A link to give to other people. [trimmed] is true when something in it was only meant for this user. */
    data class Shared(val link: String, val trimmed: Boolean)

    fun shared(t: TorrentRecord): Shared = shared(t.magnet, t.privateTorrent)

    /** [text] with this torrent's own link, wherever it was put in before, swapped for the one that's safe to share. */
    fun clean(text: String, t: TorrentRecord): String = if (t.magnet.isEmpty() || t.magnet !in text) text else text.replace(t.magnet, shared(t).link)

    /**
     * Private trackers put a member's own key in their address, and anyone holding it can act as that member. A link
     * keeps only trackers with no room for one. For a [private] torrent that means a bare address and nothing more.
     */
    fun shared(magnet: String, private: Boolean): Shared {
        var trimmed = false
        val kept = magnet.substringAfter('?', "").split('&').filter { part ->
            val value = runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            when (part.substringBefore('=').lowercase()) {
                "tr" -> safe(value, private).also { if (!it) trimmed = true }
                "ws" -> (!value.contains('?') && !value.substringAfter("://").substringBefore('/').contains('@')).also { if (!it) trimmed = true }
                else -> true
            }
        }
        return Shared("magnet:?" + kept.joinToString("&"), trimmed)
    }

    /** True when a tracker's address has nowhere to hide a personal key. */
    fun safe(tracker: String, private: Boolean = false): Boolean {
        val rest = tracker.substringAfter("://", "").substringBefore('#'); val host = rest.substringBefore('/'); val path = rest.substringAfter('/', "")
        if (host.isEmpty() || host.contains('@') || rest.contains('?')) return false
        if (host.substringBefore(':').split('.').any { it.length > 20 }) return false
        return if (private) path.lowercase() in setOf("", "announce", "announce.php") else path.split('/').none { it.length > 15 }
    }

    /** A .torrent for a public page: the same torrent, without any tracker address that holds a personal key. */
    fun publicCopy(torrent: ByteArray): ByteArray {
        val private = runCatching { TorrentCreator.inspect(torrent).privateTorrent }.getOrDefault(true)
        val all = TrackerDoctor.trackersIn(torrent); val ok = all.filter { safe(it, private) }
        return if (ok.size == all.size) torrent else TrackerDoctor.withTrackers(torrent, ok)
    }
}
