// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import org.libtorrent4j.InfoHash
import org.libtorrent4j.TorrentBuilder
import org.libtorrent4j.TorrentInfo
import uk.jj.seederpro.data.Excludes
import uk.jj.seederpro.data.Format
import java.io.File
import java.lang.ref.Reference.reachabilityFence
import java.net.URLEncoder

/** Pure engine code (no Android classes) so it can be tested on a computer as well as the phone. */
object TorrentCreator {

    data class Options(
        val trackers: List<String>,
        val dhtOnly: Boolean = false,
        val format: Format = Format.V1,
        val comment: String = "",
        val pieceSize: Int = 0,            // 0 = automatic
        val webSeeds: List<String> = emptyList(),
        val privateTorrent: Boolean = false,
        val source: String = "",
        val stamp: Boolean = false,        // put the app's name and the time in the torrent
        val exclude: List<String> = emptyList(),
    )

    data class Result(
        val bytes: ByteArray,
        val id: String,
        val infoHashV1: String?,
        val infoHashV2: String?,
        val name: String,
        val totalSize: Long,
        val fileCount: Int,
        val pieceLength: Int,
        val numPieces: Int,
        val magnet: String,
        val trackers: List<String>,
        val webSeeds: List<String>,
    )

    val PIECES = listOf(0, 256 shl 10, 512 shl 10, 1 shl 20, 2 shl 20, 4 shl 20, 8 shl 20, 16 shl 20)

    /** What Seeder Pro calls a torrent: its v1 info hash, or for a v2-only torrent the first 40 digits of the v2 one. */
    fun idOf(h: InfoHash): String = try { if (h.hasV1()) h.v1.toHex() else v2(h)!!.take(40) } finally { reachabilityFence(h) }
    // these read memory that belongs to the object they came from, so it has to stay alive until they're done
    private fun v2(h: InfoHash): String? = try { if (!h.hasV2()) null else h.swig().v2.to_hex() } finally { reachabilityFence(h) }

    fun create(content: File, opt: Options, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }, isCancelled: () -> Boolean = { false }): Result {
        require(content.exists()) { "The file or folder could not be found: ${content.name}" }
        val trackers = if (opt.dhtOnly && !opt.privateTorrent) emptyList() else opt.trackers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(!opt.privateTorrent || trackers.isNotEmpty()) { "A private torrent needs at least one tracker, because it can't be found any other way." }
        val b = TorrentBuilder()
            .path(content)
            .pieceSize(opt.pieceSize)
            .listener(object : TorrentBuilder.Listener {
                override fun accept(filename: String): Boolean = File(filename).name.let { it == content.name || (!it.startsWith(".pending-") && !Excludes.matches(it, opt.exclude)) }
                override fun progress(piece: Int, num: Int) {
                    if (isCancelled()) throw InterruptedException("Cancelled")
                    onProgress(piece + 1, num)
                }
            })
        when (opt.format) { Format.V1 -> b.flags(TorrentBuilder.V1_ONLY); Format.V2 -> b.flags(TorrentBuilder.V2_ONLY); Format.HYBRID -> {} }
        if (opt.privateTorrent) b.setPrivate(true)
        if (opt.stamp) b.creator("Seeder Pro").creationDate(System.currentTimeMillis() / 1000)
        if (opt.comment.isNotBlank()) b.comment(opt.comment.trim())
        trackers.forEachIndexed { i, t -> b.addTracker(t, i) }
        val web = opt.webSeeds.map { it.trim() }.filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()
        web.forEach { b.addUrlSeed(it) }

        val bytes = tidy(b.generate().entry().bencode(), opt)
        val ti = TorrentInfo.bdecode(bytes)
        val h = ti.infoHashes()
        val v1 = if (h.hasV1()) h.v1.toHex() else null
        val v2 = v2(h)
        val name = ti.name()
        try { return Result(
            bytes = bytes, id = idOf(h), infoHashV1 = v1, infoHashV2 = v2, name = name,
            totalSize = realSize(ti), fileCount = realFiles(ti),
            pieceLength = ti.pieceLength(), numPieces = ti.numPieces(),
            magnet = magnet(v1, v2, name, trackers, web), trackers = trackers, webSeeds = web,
        ) } finally { reachabilityFence(h); reachabilityFence(ti) }
    }

    /** Hybrid torrents hold padding files between the real ones. They aren't the user's, so they aren't counted. */
    fun realFiles(ti: TorrentInfo): Int = try { ti.files().let { f -> (0 until f.numFiles()).count { !f.padFileAt(it) } } } finally { reachabilityFence(ti) }
    fun realSize(ti: TorrentInfo): Long = try { ti.files().let { f -> (0 until f.numFiles()).sumOf { if (f.padFileAt(it)) 0L else f.fileSize(it) } } } finally { reachabilityFence(ti) }

    /**
     * libtorrent writes its own name and the time into every torrent. Unless the user asked for a stamp, both
     * are taken out. A source tag goes inside the info dictionary, where private trackers look for it.
     */
    private fun tidy(raw: ByteArray, opt: Options): ByteArray {
        val top = Bencode.entries(raw)
        if (!opt.stamp) { top.remove("created by"); top.remove("creation date") }
        if (opt.source.isNotBlank()) {
            val info = Bencode.entries(top.getValue("info"))
            info["source"] = Bencode.string(opt.source.trim())
            top["info"] = Bencode.dict(info)
        }
        return Bencode.dict(top)
    }

    fun magnet(v1: String?, v2: String?, name: String, trackers: List<String>, webSeeds: List<String> = emptyList()): String {
        val xt = listOfNotNull(v1?.let { "xt=urn:btih:$it" }, v2?.let { "xt=urn:btmh:1220$it" }).joinToString("&")
        val sb = StringBuilder("magnet:?").append(xt).append("&dn=").append(enc(name))
        trackers.take(8).forEach { sb.append("&tr=").append(enc(it)) }
        webSeeds.take(4).forEach { sb.append("&ws=").append(enc(it)) }
        return sb.toString()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    data class Made(val id: String, val name: String, val v1: String?, val v2: String?, val privateTorrent: Boolean, val format: Format)

    /** Reads a .torrent file, used for re-seeding torrents made elsewhere. */
    fun inspect(bytes: ByteArray): Made {
        val ti = TorrentInfo.bdecode(bytes)
        val h = ti.infoHashes()
        try { return Made(idOf(h), ti.name(), if (h.hasV1()) h.v1.toHex() else null, v2(h), ti.isPrivate, if (h.hasV1() && h.hasV2()) Format.HYBRID else if (h.hasV2()) Format.V2 else Format.V1) } finally { reachabilityFence(h); reachabilityFence(ti) }
    }
}
