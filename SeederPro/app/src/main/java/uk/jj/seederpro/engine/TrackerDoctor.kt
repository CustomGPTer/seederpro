// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import uk.jj.seederpro.data.Store
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import kotlin.random.Random

/** Finds trackers that no longer answer and swaps them, without changing the torrent itself (its hash stays the same). */
object TrackerDoctor {
    enum class State { TESTING, WORKING, SILENT, UNKNOWN }
    data class Test(val url: String, val state: State, val ms: Long = 0, val note: String = "")

    /** Every tracker in a .torrent, in order. */
    fun trackersIn(torrent: ByteArray): List<String> = runCatching {
        val top = Bencode.entries(torrent)
        val list = top["announce-list"]?.let { l -> Bencode.items(l).flatMap { Bencode.items(it) }.map { Bencode.text(it) } } ?: emptyList()
        (list + listOfNotNull(top["announce"]?.let { Bencode.text(it) })).filter { it.isNotBlank() }.distinct()
    }.getOrDefault(emptyList())

    /** The same torrent with a different tracker list. The info dictionary is copied byte for byte, so the hash can't change. */
    fun withTrackers(torrent: ByteArray, trackers: List<String>): ByteArray {
        val top = Bencode.entries(torrent)
        if (trackers.isEmpty()) { top.remove("announce"); top.remove("announce-list") }
        else {
            top["announce"] = Bencode.string(trackers.first())
            top["announce-list"] = "l".toByteArray() + trackers.map { "l".toByteArray() + Bencode.string(it) + "e".toByteArray() }.reduce { a, b -> a + b } + "e".toByteArray()
        }
        return Bencode.dict(top)
    }

    /** Asks a tracker whether it's there. Nothing about any torrent is sent. */
    fun test(url: String, timeoutMs: Int = 6000): Test {
        val t0 = System.currentTimeMillis()
        return try {
            val u = URI(url.trim())
            when (u.scheme) {
                "udp" -> udp(u, timeoutMs)
                "http" -> plain(u, timeoutMs)
                "https" -> (URL(url).openConnection() as HttpURLConnection).run { connectTimeout = timeoutMs; readTimeout = timeoutMs; instanceFollowRedirects = false; try { check(responseCode in 100..499) { "It answered with an error ($responseCode)." } } finally { disconnect() } }
                else -> return Test(url, State.UNKNOWN, note = "This kind can't be tested.")
            }
            Test(url, State.WORKING, System.currentTimeMillis() - t0)
        } catch (e: Exception) {
            Test(url, State.SILENT, System.currentTimeMillis() - t0, when (e) { is java.net.UnknownHostException -> "Its address no longer exists."; is java.net.SocketTimeoutException -> "No answer."; is java.net.ConnectException -> "It refused the connection."; else -> e.plain("No answer.") })
        }
    }

    /** The opening handshake every UDP tracker must answer (BEP 15). */
    private fun udp(u: URI, timeoutMs: Int) {
        val id = Random.nextInt(); val out = ByteBuffer.allocate(16).putLong(0x41727101980L).putInt(0).putInt(id).array()
        DatagramSocket().use { s ->
            s.soTimeout = timeoutMs / 2
            val to = InetAddress.getByName(u.host); val p = DatagramPacket(ByteArray(64), 64)
            for (n in 0..1) { s.send(DatagramPacket(out, out.size, to, if (u.port > 0) u.port else 80)); try { s.receive(p); break } catch (e: java.net.SocketTimeoutException) { if (n == 1) throw e } }
            val b = ByteBuffer.wrap(p.data, 0, p.length); check(p.length >= 16 && b.int == 0 && b.int == id) { "It answered, but not like a tracker." }
        }
    }

    private fun plain(u: URI, timeoutMs: Int) = Socket().use { s ->
        s.connect(InetSocketAddress(u.host, if (u.port > 0) u.port else 80), timeoutMs); s.soTimeout = timeoutMs
        s.getOutputStream().write("GET ${u.rawPath.ifEmpty { "/" }} HTTP/1.0\r\nHost: ${u.host}\r\n\r\n".toByteArray())
        val b = ByteArray(12); val n = s.getInputStream().read(b); check(n > 4 && String(b, 0, 4) == "HTTP") { "It answered, but not like a tracker." }
    }

    /** Every tracker in use: the Settings list and those inside torrents. */
    fun all(): List<String> = ((Store.state.value.settings.customTrackers ?: Trackers.DEFAULT) + Store.state.value.torrents.flatMap { it.trackers }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** [old] list without the [dead] ones, topped up with [spare] ones that work. */
    fun repaired(old: List<String>, dead: Set<String>, spare: List<String>): List<String> {
        val keep = old.filter { it !in dead }
        val want = maxOf(3, minOf(old.size, 8))
        return keep + spare.filter { it !in keep && it !in dead }.take((want - keep.size).coerceAtLeast(0))
    }

    /** Gives a torrent a new tracker list, in the library, its magnet link and the running engine. */
    fun apply(id: String, trackers: List<String>): Boolean {
        val t = Store.torrent(id) ?: return false
        val old = Store.torrentBytes(id) ?: return false
        val new = withTrackers(old, trackers); val a = TorrentCreator.inspect(old); val b = TorrentCreator.inspect(new)
        check(a.v1 == b.v1 && a.v2 == b.v2) { "The torrent would have changed." }
        Store.putTorrent(id, new)
        Store.editTorrent(id) { it.copy(trackers = trackers, dhtOnly = trackers.isEmpty(), magnet = TorrentCreator.magnet(b.v1, b.v2, t.name, trackers, t.webSeeds)) }
        TorrentEngine.setTrackers(id, trackers)
        return true
    }
}
