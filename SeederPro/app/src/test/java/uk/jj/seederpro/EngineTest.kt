// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack
import uk.jj.seederpro.data.BatterySaver
import uk.jj.seederpro.data.Category
import uk.jj.seederpro.data.Listing
import uk.jj.seederpro.data.SiteAccount
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.TorrentCreator
import uk.jj.seederpro.engine.Trackers
import uk.jj.seederpro.publish.Preflight
import uk.jj.seederpro.publish.Sites
import uk.jj.seederpro.publish.Support
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.service.Rules
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Calendar
import kotlin.random.Random

class EngineTest {
    @org.junit.Before fun store() = uk.jj.seederpro.data.Store.testing()

    private fun tempContent(): File {
        val root = Files.createTempDirectory("seeder-test").toFile()
        val folder = File(root, "My Album").apply { mkdirs() }
        File(folder, "01 track.flac").writeBytes(Random(1).nextBytes(3_000_000))
        File(folder, "cover.jpg").writeBytes(Random(2).nextBytes(250_000))
        File(folder, "sub").mkdirs(); File(folder, "sub/notes.txt").writeText("Hello from Seeder\n".repeat(200))
        return folder
    }

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun createsValidV1TorrentAndMagnet() {
        val folder = tempContent()
        var lastProgress = 0
        val r = TorrentCreator.create(folder, TorrentCreator.Options(Trackers.DEFAULT, comment = "test"), { d, _ -> lastProgress = d })
        val ti = TorrentInfo.bdecode(r.bytes)
        assertEquals("My Album", r.name)
        assertEquals(3, r.fileCount)
        assertEquals(3_000_000L + 250_000L + "Hello from Seeder\n".length * 200L, r.totalSize)
        assertEquals(40, r.infoHashV1!!.length)
        assertEquals(ti.infoHashes().v1.toHex(), r.infoHashV1)
        assertNull(r.infoHashV2)
        assertEquals(r.numPieces, lastProgress)
        assertTrue(r.magnet.startsWith("magnet:?xt=urn:btih:${r.infoHashV1}&dn=My%20Album&tr="))
        // creating again from the same files gives the same info hash (deterministic, so re-creation never makes a duplicate)
        val again = TorrentCreator.create(folder, TorrentCreator.Options(Trackers.DEFAULT, comment = "test"))
        assertEquals(r.infoHashV1, again.infoHashV1)
    }

    @Test fun createsHybridAndDhtOnly() {
        val folder = tempContent()
        val r = TorrentCreator.create(folder, TorrentCreator.Options(Trackers.DEFAULT, dhtOnly = true, format = uk.jj.seederpro.data.Format.HYBRID))
        assertNotNull(r.infoHashV2)
        assertEquals(64, r.infoHashV2!!.length)
        assertTrue(r.trackers.isEmpty())
        assertFalse(r.magnet.contains("&tr="))
        assertTrue(r.magnet.contains("urn:btmh:1220${r.infoHashV2}"))
    }

    @Test fun singleFileTorrent() {
        val folder = tempContent()
        val f = File(folder, "01 track.flac")
        val r = TorrentCreator.create(f, TorrentCreator.Options(emptyList()))
        assertEquals("01 track.flac", r.name); assertEquals(1, r.fileCount); assertEquals(3_000_000L, r.totalSize)
    }

    private fun session(port: Int): SessionManager {
        val sp = SettingsPack()
        sp.listenInterfaces("127.0.0.1:$port")
        sp.setEnableDht(false); sp.setEnableLsd(false)
        sp.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
        sp.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        sp.setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
        return SessionManager(false).also { it.start(SessionParams(sp)) }
    }

    /** End to end: seed a freshly made torrent from one engine and download it with another over localhost. */
    @Test fun seedsToAnotherClient() {
        val folder = tempContent()
        val r = TorrentCreator.create(folder, TorrentCreator.Options(emptyList(), dhtOnly = true))
        val ti = TorrentInfo.bdecode(r.bytes)
        val seeder = session(47011)
        val leecher = session(47012)
        val dest = Files.createTempDirectory("seeder-dl").toFile()
        try {
            seeder.download(ti, folder.parentFile, null, null, null, TorrentFlags.SEED_MODE)
            leecher.download(TorrentInfo.bdecode(r.bytes), dest, null, null, null, TorrentFlags.AUTO_MANAGED)
            Thread.sleep(1500)
            val lh = leecher.find(ti.infoHashes().v1)!!
            lh.swig().connect_peer(TcpEndpoint("127.0.0.1", 47011).swig())
            val deadline = System.currentTimeMillis() + 90_000
            while (!lh.status().isSeeding && System.currentTimeMillis() < deadline) Thread.sleep(500)
            assertTrue("download should complete", lh.status().isSeeding)
            val sh = seeder.find(ti.infoHashes().v1)!!
            assertTrue("seeder should have uploaded the whole torrent", sh.status().totalUpload() >= r.totalSize)
            folder.walkTopDown().filter { it.isFile }.forEach { src ->
                val copy = File(dest, "My Album/" + src.relativeTo(folder).path)
                assertEquals("byte-identical ${src.name}", sha(src), sha(copy))
            }
        } finally { seeder.stop(); leecher.stop() }
    }

    /** Re-seeding a torrent made elsewhere: full check in upload-only mode; altered files never reach 100% and nothing is downloaded. */
    @Test fun reseedChecksFilesAndNeverDownloads() {
        val folder = tempContent()
        val r = TorrentCreator.create(folder, TorrentCreator.Options(emptyList(), dhtOnly = true))
        val good = session(47021)
        try {
            good.download(TorrentInfo.bdecode(r.bytes), folder.parentFile, null, null, null, TorrentFlags.UPLOAD_MODE)
            val h = good.find(TorrentInfo.bdecode(r.bytes).infoHashes().v1)!!
            val end = System.currentTimeMillis() + 30_000
            while (!h.status().isSeeding && System.currentTimeMillis() < end) Thread.sleep(200)
            assertTrue("matching files check to 100%", h.status().progress() >= 0.9999f)
        } finally { good.stop() }

        // damage one file in a copy and check again
        val copyRoot = Files.createTempDirectory("seeder-bad").toFile()
        folder.copyRecursively(File(copyRoot, folder.name))
        File(copyRoot, "My Album/01 track.flac").writeBytes(Random(9).nextBytes(3_000_000))
        val bad = session(47022)
        try {
            bad.download(TorrentInfo.bdecode(r.bytes), copyRoot, null, null, null, TorrentFlags.UPLOAD_MODE)
            val h = bad.find(TorrentInfo.bdecode(r.bytes).infoHashes().v1)!!
            val end = System.currentTimeMillis() + 30_000
            while (h.status().state().name.contains("CHECKING") || System.currentTimeMillis() < end - 27_000) Thread.sleep(200)
            Thread.sleep(1500)
            assertTrue("damaged files must not pass", h.status().progress() < 0.5f)
            assertEquals("upload-only mode downloads nothing", 0L, h.status().totalDownload())
        } finally { bad.stop() }
    }

    /** Cancel while hashing: a normal Java exception, nothing written, and the engine still works afterwards. */
    @Test fun cancellingHashingStopsCleanly() {
        val folder = tempContent()
        var calls = 0
        val e = runCatching {
            TorrentCreator.create(folder, TorrentCreator.Options(emptyList(), pieceSize = 16 * 1024), { _, _ -> calls++ }, isCancelled = { calls >= 3 })
        }.exceptionOrNull()
        assertNotNull("cancel must surface as an exception", e)
        assertTrue("hashing stopped early ($calls pieces)", calls < 50)
        val r = TorrentCreator.create(folder, TorrentCreator.Options(emptyList()))
        assertEquals(40, r.infoHashV1!!.length)
    }

    /** The check-finished alert reports the final match: 100% for the right files, under 100% for damaged ones. */
    @Test fun checkedAlertGivesFinalProgress() {
        val folder = tempContent()
        val r = TorrentCreator.create(folder, TorrentCreator.Options(emptyList(), dhtOnly = true))
        fun checkedProgress(parent: File, port: Int): Float {
            val sm = session(port)
            val got = java.util.concurrent.CompletableFuture<Float>()
            sm.addListener(object : org.libtorrent4j.AlertListener {
                override fun types() = intArrayOf(org.libtorrent4j.alerts.AlertType.TORRENT_CHECKED.swig())
                override fun alert(a: org.libtorrent4j.alerts.Alert<*>) {
                    if (a is org.libtorrent4j.alerts.TorrentCheckedAlert) got.complete(a.handle().status().progress())
                }
            })
            try {
                sm.download(TorrentInfo.bdecode(r.bytes), parent, null, null, null, TorrentFlags.UPLOAD_MODE)
                return got.get(30, java.util.concurrent.TimeUnit.SECONDS)
            } finally { sm.stop() }
        }
        assertTrue("right files match fully", checkedProgress(folder.parentFile, 47031) >= 0.9999f)
        val copyRoot = Files.createTempDirectory("seeder-bad2").toFile()
        folder.copyRecursively(File(copyRoot, folder.name))
        File(copyRoot, "My Album/01 track.flac").writeBytes(Random(7).nextBytes(3_000_000))
        assertTrue("damaged files are caught", checkedProgress(copyRoot, 47032) < 0.5f)
    }

    @Test fun rulesExplainPausesInPlainEnglish() {
        val base = uk.jj.seederpro.data.Settings()
        val c = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 30, 23, 30) } // Monday 23:30
        val online = Rules.Conditions(online = true, wifi = false, cellular = true, vpn = false, battery = 15, charging = false, saver = false, now = c)
        assertNull(Rules.decide(base, online).reason)                      // nothing mandatory by default
        Rules.decide(base.copy(wifiOnly = true), online).let { assertEquals("Waiting for Wi-Fi", it.reason); assertTrue("blips are ignored", it.grace); assertTrue(it.overridable) }
        assertEquals("Waiting: battery below 20%", Rules.decide(base.copy(minBattery = 20), online).reason)
        // VPN only: acts at once unless Seeder is already locked to the VPN, and "seed anyway" never skips it
        Rules.decide(base.copy(vpnOnly = true), online).let { assertEquals("Waiting for your VPN", it.reason); assertFalse(it.grace); assertFalse(it.overridable) }
        assertTrue(Rules.decide(base.copy(vpnOnly = true), online, vpnGuarded = true).grace)
        assertEquals("Waiting for your VPN", Rules.decide(base.copy(vpnOnly = true), online, override = true).reason)
        assertNull(Rules.decide(base.copy(vpnOnly = true), online.copy(vpn = true)).reason)
        assertEquals("Waiting for the charger", Rules.decide(base.copy(chargingOnly = true), online).reason)
        // losing the internet never pauses the engine
        Rules.decide(base, online.copy(online = false)).let { assertEquals("Waiting for an internet connection", it.reason); assertTrue(it.keepRunning) }
        // "seed anyway" sets the ordinary rules aside
        assertNull(Rules.decide(base.copy(wifiOnly = true, chargingOnly = true), online, override = true).reason)
        // overnight schedule 22:00-07:00 includes Monday 23:30
        assertNull(Rules.decide(base.copy(scheduleEnabled = true), online).reason)
        assertTrue(Rules.decide(base.copy(scheduleEnabled = true, scheduleStart = 9 * 60, scheduleEnd = 17 * 60), online).reason!!.startsWith("Outside your seeding times"))
        // the same start and end means all day (it used to mean never)
        assertNull(Rules.decide(base.copy(scheduleEnabled = true, scheduleStart = 8 * 60, scheduleEnd = 8 * 60), online).reason)
        assertTrue(Rules.decide(base.copy(scheduleEnabled = true, scheduleStart = 8 * 60, scheduleEnd = 8 * 60, scheduleDays = 0b1111110), online).reason!!.startsWith("Outside"))
        // mobile cap and limits
        assertTrue(Rules.decide(base.copy(mobileCapMb = 10, mobileUsedBytes = 11L * 1024 * 1024), online).reason!!.startsWith("Mobile data allowance used up"))
        assertEquals(64, Rules.decide(base.copy(mobileUploadLimitKb = 64), online).uploadKb)
        val saver = online.copy(saver = true)
        assertEquals(50, Rules.decide(base.copy(batterySaver = BatterySaver.SLOW), saver).uploadKb)
        assertEquals("Waiting: Battery Saver is on", Rules.decide(base.copy(batterySaver = BatterySaver.PAUSE), saver).reason)
        Rules.decide(base.copy(seedingEnabled = false), online).let { assertEquals("Paused by you", it.reason); assertEquals("user", it.rule); assertFalse(it.grace) }
    }

    @Test fun durationsReadNaturally() {
        assertEquals("8 s", uk.jj.seederpro.engine.Fmt.duration(8_400))
        assertEquals("3 min 12 s", uk.jj.seederpro.engine.Fmt.duration(192_000))
        assertEquals("2 h 5 min", uk.jj.seederpro.engine.Fmt.duration(7_500_000))
    }

    private fun rec(seedHere: Boolean = true) = TorrentRecord(
        id = "a".repeat(40), name = "Ubuntu 26.04", createdAt = 0, contentPath = "/x/Ubuntu 26.04", savePath = "/x",
        storageMode = StorageMode.ORIGINAL, totalSize = 5_000_000_000, fileCount = 1, pieceLength = 4 shl 20, numPieces = 1200,
        magnet = "magnet:?xt=urn:btih:" + "a".repeat(40), seedHere = seedHere,
    )

    @Test fun preflightCatchesProblemsBeforeSubmitting() {
        val l = Listing(rec().id, "Ubuntu 26.04", "Desktop image", Category.LINUX)
        val nyaa = Sites.byId("nyaa")!!
        assertTrue(Preflight.check(nyaa, l, rec(), SiteAccount("nyaa"), false).any { it.level == Preflight.Level.BLOCK })   // wrong content for Nyaa
        val lt = Sites.byId("linuxtracker")!!
        assertTrue(Preflight.check(lt, l, rec(), SiteAccount("linuxtracker"), false).none { it.level == Preflight.Level.BLOCK })
        assertTrue(Preflight.check(lt, l, rec(seedHere = false), SiteAccount("linuxtracker"), false).any { it.level == Preflight.Level.BLOCK }) // dead-link guard
        assertTrue(Preflight.check(lt, l, rec(seedHere = false), SiteAccount("linuxtracker"), true).none { it.level == Preflight.Level.BLOCK })
        val ia = Sites.byId("archive")!!
        assertTrue(Preflight.check(ia, l, rec(), SiteAccount("archive"), false).any { it.text.contains("API keys") })
        assertTrue(Preflight.check(lt, l.copy(title = "x".repeat(300)), rec(), SiteAccount("linuxtracker"), false).any { it.level == Preflight.Level.BLOCK })
    }

    @Test fun siteTableIsHonest() {
        val pub = Sites.publishable
        assertEquals(8, pub.count { !it.own })
        assertEquals(1, pub.count { it.support == Support.AUTOMATIC })
        assertTrue(Sites.all.filter { it.support == Support.DISCOVERY }.none { it in pub })
        assertEquals(Sites.all.size, Sites.all.map { it.id }.distinct().size)
        assertTrue(listOf("tpb", "1337x", "lime").all { Sites.byId(it)?.support == Support.ASSISTED })
    }

    @Test fun templatesFillPlaceholders() {
        val t = rec()
        assertEquals("Ubuntu 26.04 · 4.7 GB · ${"a".repeat(40)}", Templates.render("{name} · {size} · {hash}", t))
    }
}

class UpdateCheckTest {
    /** Uses the live signed catalogue on torusapps.com. */
    @org.junit.Test fun liveCatalogueSignatureVerifies() {
        fun get(u: String) = java.net.URL(u).openStream().use { it.readBytes() }
        val cat = get("https://torusapps.com/catalogue.json")
        val sig = get("https://torusapps.com/catalogue.json.sig").decodeToString()
        org.junit.Assert.assertTrue(uk.jj.seederpro.engine.UpdateCheck.verify(cat, sig))
        val tampered = cat.copyOf().also { it[10] = (it[10] + 1).toByte() }
        org.junit.Assert.assertFalse(uk.jj.seederpro.engine.UpdateCheck.verify(tampered, sig))
        org.junit.Assert.assertNotNull(uk.jj.seederpro.engine.UpdateCheck.newerVersion(cat, 1, "swarm")) // any newer version is offered
        org.junit.Assert.assertNull(uk.jj.seederpro.engine.UpdateCheck.newerVersion(cat, 99, "swarm"))
    }
}
