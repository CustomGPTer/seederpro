// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.libtorrent4j.TorrentFlags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.seederpro.data.*
import uk.jj.seederpro.engine.*
import uk.jj.seederpro.publish.Exporter
import uk.jj.seederpro.publish.Templates
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipInputStream
import kotlin.random.Random

/** Which trackers hear about a torrent, what their counts mean, and what a shared link gives away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LinksTest {
    private val key = "0123456789abcdef0123456789abcdef"

    /** A small tracker, or a web server that should never be asked. */
    private class Server(val full: Int) : AutoCloseable {
        private val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val asked = CopyOnWriteArrayList<String>()
        val url get() = "http://127.0.0.1:${s.localPort}"
        init { Thread { while (!s.isClosed) runCatching { s.accept().use { c ->
            val r = c.getInputStream().bufferedReader(); asked += r.readLine().orEmpty(); while (!r.readLine().isNullOrEmpty()) { }
            val b = "d8:completei${full}e10:incompletei0e8:intervali1800e5:peers0:e"
            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${b.length}\r\nConnection: close\r\n\r\n$b".toByteArray())
        } } }.apply { isDaemon = true }.start() }
        override fun close() = s.close()
    }

    private fun file(): File = File(Files.createTempDirectory("links").toFile(), "song.bin").apply { writeBytes(Random(3).nextBytes(700_000)) }
    private fun record(r: TorrentCreator.Result, f: File, private: Boolean = false) = TorrentRecord(id = r.id, name = r.name, createdAt = 1, contentPath = f.path, savePath = f.parent!!, storageMode = StorageMode.ORIGINAL,
        totalSize = r.totalSize, fileCount = r.fileCount, pieceLength = r.pieceLength, numPieces = r.numPieces, magnet = r.magnet, trackers = r.trackers, privateTorrent = private, fingerprint = PathResolver.fingerprint(f, emptyList()))
    private fun until(ms: Long = 20_000, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(150) }; return ok() }
    private val settings = Settings(portMapping = false, listenPort = 47311)

    @Before fun store() = Store.testing()
    @After fun stop() = TorrentEngine.stop()

    /** Private or not, in every format, each tracker is told, again after a restart, and web links are left to downloaders. */
    @Test fun everyTrackerIsTold() {
        for (fmt in Format.entries) for (private in listOf(true, false)) Server(5).use { a -> Server(2).use { b -> Server(0).use { web ->
            val f = file(); val name = "$fmt private=$private"
            val r = TorrentCreator.create(f, TorrentCreator.Options(listOf("${a.url}/announce", "${b.url}/announce"), format = fmt, privateTorrent = private, webSeeds = listOf("${web.url}/song.bin")))
            Store.testing(AppState(torrents = listOf(record(r, f, private)))); Store.putTorrent(r.id, r.bytes)
            repeat(2) { round ->
                a.asked.clear(); b.asked.clear()
                TorrentEngine.start(settings); assertNull(TorrentEngine.seed(Store.torrent(r.id)!!))
                assertTrue("$name round $round: first tracker", until { a.asked.any { "info_hash=" in it && "left=0" in it } })
                assertTrue("$name round $round: second tracker", until { b.asked.any { "info_hash=" in it } })
                val h = TorrentEngine.handle(r.id)!!
                assertEquals(2, h.trackers().size)
                TorrentEngine.stop()
            }
            assertTrue("$name: web links aren't used", web.asked.isEmpty())
        } } }
    }

    /** The best tracker sees five full copies. This phone is at least one of them, however many addresses it has. */
    @Test fun thisPhoneIsNeverCountedAsSomeoneElse() {
        for ((full, most) in listOf(5 to 4, 1 to 0)) Server(full).use { a ->
            val f = file(); val r = TorrentCreator.create(f, TorrentCreator.Options(listOf("${a.url}/announce"), privateTorrent = true))
            Store.testing(AppState(torrents = listOf(record(r, f, true)))); Store.putTorrent(r.id, r.bytes)
            TorrentEngine.start(settings); TorrentEngine.seed(Store.torrent(r.id)!!)
            var n = -1; assertTrue(until { n = TorrentEngine.handle(r.id)?.let { TorrentLinks.othersSeen(it) } ?: -1; n >= 0 })
            assertTrue("$full copies seen as $n others", n in 0..most)
            assertTrue("the app shows the same", until(40_000) { (TorrentEngine.live.value[r.id]?.others ?: -1) in 0..most })
            TorrentEngine.stop()
        }
    }

    /** A torrent made elsewhere, with files that don't match it: it says so, no tracker hears of it, and it carries on once the right files are back. */
    @Test fun theWrongFilesAreNeverAnnounced() = Server(0).use { a ->
        val f = file(); val right = f.readBytes(); val m = TorrentCreator.create(f, TorrentCreator.Options(listOf("${a.url}/announce"), privateTorrent = true)); val r = record(m, f, true).copy(fingerprint = "", needsCheck = true); f.writeBytes(Random(9).nextBytes(700_000))
        Store.testing(AppState(torrents = listOf(r))); Store.putTorrent(r.id, m.bytes)
        fun refused() = until { "match" in TorrentEngine.problems.value[r.id].orEmpty() && TorrentEngine.handle(r.id)?.status()?.flags()?.and_(TorrentFlags.PAUSED)?.non_zero() == true }
        TorrentEngine.start(settings); TorrentEngine.seed(r); assertTrue("first check", refused())
        repeat(2) { TorrentEngine.clearProblem(r.id); TorrentEngine.resume(r.id); assertTrue("check again $it", refused()) }
        Thread.sleep(1500); assertTrue("asked=${a.asked}", a.asked.isEmpty()); assertTrue("still to be checked", Store.torrent(r.id)!!.needsCheck)
        f.writeBytes(right); TorrentEngine.clearProblem(r.id); TorrentEngine.resume(r.id)
        assertTrue("told once it matches", until { a.asked.any { "left=0" in it } }); assertTrue("problems ${TorrentEngine.problems.value}", TorrentEngine.problems.value.isEmpty()); assertFalse("checked", Store.torrent(r.id)!!.needsCheck); assertTrue("state ${TorrentEngine.handle(r.id)!!.status().state()}", TorrentEngine.handle(r.id)!!.status().isSeeding)
    }

    @Test fun torrentsWithoutTrackersStillStart() {
        val f = file(); val r = TorrentCreator.create(f, TorrentCreator.Options(emptyList(), dhtOnly = true))
        Store.testing(AppState(torrents = listOf(record(r, f)))); Store.putTorrent(r.id, r.bytes)
        TorrentEngine.start(settings); assertNull(TorrentEngine.seed(Store.torrent(r.id)!!))
        assertTrue(until { TorrentEngine.handle(r.id)?.status()?.isSeeding == true }); assertTrue(TorrentEngine.handle(r.id)!!.trackers().isEmpty()); assertTrue(TorrentEngine.problems.value.isEmpty())
    }

    private fun magnet(vararg t: String) = TorrentCreator.magnet("a".repeat(40), null, "My Album", t.toList(), listOf("https://files.example/a/"))

    @Test fun sharedLinksCarryNoKeys() {
        val plain = "udp://tracker.opentrackr.org:1337/announce"
        val keyed = listOf("https://t.example/$key/announce", "https://t.example/announce.php?passkey=$key", "http://bt.example/ann?pk=$key", "https://me:$key@t.example/announce", "https://$key.t.example/announce", "https://t.example/announce/$key")
        for (private in listOf(true, false)) for (k in keyed) {
            val s = TorrentLinks.shared(magnet(k, plain), private)
            assertFalse("$k private=$private", key in s.link); assertTrue(s.trimmed); assertTrue("opentrackr" in s.link); assertTrue("xt=urn:btih:" + "a".repeat(40) in s.link); assertTrue("dn=My%20Album" in s.link)
        }
        // a short key in the path of a private torrent goes too
        assertFalse("a1b2c3" in TorrentLinks.shared(magnet("https://t.example/a1b2c3/announce"), true).link)
        // ordinary links, and private torrents on a tracker without keys, stay exactly as they were
        for (private in listOf(true, false)) { val m = magnet(plain, "https://tracker.example.org/announce"); val s = TorrentLinks.shared(m, private); assertEquals(m, s.link); assertFalse(s.trimmed) }
        Trackers.DEFAULT.forEach { assertTrue(it, TorrentLinks.safe(it) && TorrentLinks.safe(it, true)) }
    }

    @Test fun nothingPassedOnHoldsAKey() {
        val f = file(); val t = "https://t.example/$key/announce"; val r = TorrentCreator.create(f, TorrentCreator.Options(listOf(t, "udp://open.example:80/announce")))
        val rec = record(r, f); Store.testing(AppState(torrents = listOf(rec))); Store.putTorrent(r.id, r.bytes); assertTrue(key in rec.magnet)
        for (k in Exporter.Kind.entries) { val o = ByteArrayOutputStream(); Exporter.write(k, o, listOf(rec)); assertFalse("$k", key in o.toString("UTF-8")); assertTrue("$k", "open.example" in o.toString("UTF-8")) }
        assertFalse(key in Templates.render("{magnet}", rec)); assertTrue("magnet:?xt=" in Templates.render("{magnet}", rec))
        val z = ByteArrayOutputStream(); Exporter.releasePage(z, "R", "Me", "https://x.example/r", listOf(Exporter.Release(rec, null, r.bytes, null)), "")
        ZipInputStream(ByteArrayInputStream(z.toByteArray())).use { i -> while (true) { val e = i.nextEntry ?: break; val b = i.readBytes(); assertFalse(e.name, key in b.toString(Charsets.ISO_8859_1)); if (e.name.endsWith(".torrent")) { assertEquals(r.id, TorrentCreator.inspect(b).id); assertEquals(listOf("udp://open.example:80/announce"), TrackerDoctor.trackersIn(b)) } } }
        // the user's own copy still has it, because the tracker needs it
        assertTrue(t in TrackerDoctor.trackersIn(Store.torrentBytes(r.id)!!)); assertTrue(t in TorrentLinks.params(r.bytes).trackers)
    }

    @Test fun listingSitesNeverGetAKey() {
        for (private in listOf(false, true)) {
            val f = file(); val open = "udp://open.example:80/announce"; val k = if (private) "a1b2c3" else key; val t = "https://t.example/$k/announce"
            val r = TorrentCreator.create(f, TorrentCreator.Options(listOf(t, open), privateTorrent = private)); val rec = record(r, f, private); Store.testing(AppState(torrents = listOf(rec))); Store.putTorrent(r.id, r.bytes); assertTrue(k in rec.magnet)
            // a description saved by an earlier version already has the key in it
            val old = Listing(rec.id, "T", "Get it here: ${rec.magnet}\nThanks", overrides = mapOf("nyaa" to SiteOverride(description = "Link ${rec.magnet}")))
            for (s in listOf("archive", "nyaa")) { val d = Templates.effective(old, s).second; assertFalse(k in d); assertTrue("open.example" in d) }
            val c = org.robolectric.RuntimeEnvironment.getApplication(); fun sent(public: Boolean) = c.contentResolver.openInputStream(uk.jj.seederpro.ui.screens.torrentUri(c, rec, public))!!.use { it.readBytes() }
            assertFalse(k in String(sent(true), Charsets.ISO_8859_1)); assertEquals(r.id, TorrentCreator.inspect(sent(true)).id); assertEquals(listOf(open), TrackerDoctor.trackersIn(sent(true)))
            assertArrayEquals("the user's own copy is untouched", r.bytes, sent(false))
        }
    }
}
