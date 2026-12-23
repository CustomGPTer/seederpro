// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uk.jj.seederpro.engine.plain
import uk.jj.seederpro.data.*
import uk.jj.seederpro.engine.*
import uk.jj.seederpro.publish.Exporter
import uk.jj.seederpro.publish.Style
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.security.*
import uk.jj.seederpro.service.Rules
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.zip.ZipInputStream
import kotlin.random.Random

private fun rec(id: String = "a".repeat(40), name: String = "My Album", f: (TorrentRecord) -> TorrentRecord = { it }) = f(TorrentRecord(
    id = id, name = name, createdAt = 1_760_000_000_000, contentPath = "/x/$name", savePath = "/x", storageMode = StorageMode.ORIGINAL, totalSize = 5_000_000, fileCount = 3, pieceLength = 1 shl 18, numPieces = 20, magnet = "magnet:?xt=urn:btih:$id"))

private fun content(): File {
    val folder = File(Files.createTempDirectory("sp").toFile(), "My Album").apply { mkdirs() }
    File(folder, "01 track.flac").writeBytes(Random(1).nextBytes(3_000_000)); File(folder, "cover.bin").writeBytes(Random(2).nextBytes(250_000))
    File(folder, "sub").mkdirs(); File(folder, "sub/notes.txt").writeText("Hello\n".repeat(200)); File(folder, "Thumbs.db").writeText("junk")
    return folder
}

/** A stand-in for the phone's key store: seals with a key kept in memory. */
private class FakeSeal : DeviceSeal {
    var key: ByteArray? = ByteArray(32) { 7 }
    override fun seal(data: ByteArray): ByteArray { val o = ByteArrayOutputStream(); SealStream.Out(o, key ?: error("gone")).use { it.write(data) }; return o.toByteArray() }
    override fun open(sealed: ByteArray): ByteArray = SealStream.In(ByteArrayInputStream(sealed), key ?: error("gone")).readBytes()
    override fun forget() { key = null }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SecurityTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private var clock = 1_000_000L
    private var boot = 1L

    @Before fun fresh() {
        LibraryKey.close(); c.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        LibraryKey.seal = FakeSeal(); LibraryKey.kdfChoices = listOf(Argon2.Params(8192, 1, 1))
        LibraryKey.guardFactory = { x -> PasswordGuard(File(x.filesDir, "library-guard"), { clock }, { boot }) }
    }

    @Test fun argon2MatchesTheOfficialVector() {
        // RFC 9106, section 5.3
        val h = Argon2.hash(ByteArray(32) { 1 }, ByteArray(16) { 2 }, Argon2.Params(32, 3, 4), 32, ByteArray(8) { 3 }, ByteArray(12) { 4 })
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", h.joinToString("") { "%02x".format(it) })
    }

    @Test fun pinAndPasswordRoundTrip() {
        LibraryKey.ensure(c)
        fun key() = String(LibraryKey.sqlKey())
        val sql = key(); assertTrue(Regex("x'[0-9a-f]{64}'").matches(sql)); assertFalse(LibraryKey.passwordOn(c))
        LibraryKey.setPassword(c, "4921".toCharArray(), true)
        assertTrue(LibraryKey.passwordOn(c)); assertTrue(LibraryKey.usesPin(c)); LibraryKey.close()
        assertThrows(LibraryKey.Locked::class.java) { LibraryKey.ensure(c) }
        assertThrows(LibraryKey.Locked::class.java) { LibraryKey.sqlKey() }
        assertThrows(LibraryKey.WrongPassword::class.java) { LibraryKey.unlock(c, "1111".toCharArray()) {} }
        LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(sql, key())
        LibraryKey.changePassword(c, "4921".toCharArray(), "correct horse".toCharArray(), false) {}
        assertFalse(LibraryKey.usesPin(c)); LibraryKey.close()
        LibraryKey.unlock(c, "correct horse".toCharArray()) {}; assertEquals(sql, key())
        LibraryKey.removePassword(c, "correct horse".toCharArray()) {}; LibraryKey.close(); LibraryKey.ensure(c); assertEquals(sql, key())
    }

    @Test fun newSecretsAreChecked() {
        assertNotNull(LibraryKey.problem("123".toCharArray(), true)); assertNotNull(LibraryKey.problem("12a4".toCharArray(), true)); assertNull(LibraryKey.problem("1234".toCharArray(), true)); assertNotNull(LibraryKey.problem("1".repeat(13).toCharArray(), true))
        assertNotNull(LibraryKey.problem("short".toCharArray(), false)); assertNull(LibraryKey.problem("longenough".toCharArray(), false)); assertNotNull(LibraryKey.problem("        ".toCharArray(), false))
    }

    @Test fun waitsGrowAndSurviveRestartsAndClockTricks() {
        LibraryKey.ensure(c); LibraryKey.setPassword(c, "4921".toCharArray(), true); LibraryKey.close()
        fun wrong() = runCatching { LibraryKey.unlock(c, "0000".toCharArray()) {} }.exceptionOrNull()
        repeat(3) { assertTrue(wrong() is LibraryKey.WrongPassword) }
        assertEquals(30_000L, (wrong() as LibraryKey.WrongPassword).waitMs)
        assertTrue(wrong() is PasswordGuard.LockedOut)
        assertTrue("even the right PIN has to wait", runCatching { LibraryKey.unlock(c, "4921".toCharArray()) {} }.exceptionOrNull() is PasswordGuard.LockedOut)
        clock += 20_000; boot++; clock = 5_000 // a restart starts the wait again in full
        assertEquals(30_000L, LibraryKey.guard(c).remaining())
        clock += 30_001; LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(0, LibraryKey.guard(c).failures)
    }

    @Test fun erasesAfterTenWhenAsked() {
        LibraryKey.ensure(c); LibraryKey.setPassword(c, "4921".toCharArray(), true); LibraryKey.guard(c).setErase(true); LibraryKey.close()
        var erased = false
        repeat(9) { runCatching { LibraryKey.unlock(c, "0000".toCharArray()) { erased = true } }; clock += 4 * 3_600_000L; assertFalse(erased) }
        val e = runCatching { LibraryKey.unlock(c, "0000".toCharArray()) { erased = true; LibraryKey.erase(c) { true } } }.exceptionOrNull()
        assertTrue(e is PasswordGuard.Erased); assertTrue(erased); assertFalse(File(c.filesDir, "library.key").exists())
    }

    @Test fun lostOrDamagedKeysAreNeverReplaced() {
        LibraryKey.ensure(c); LibraryKey.close(); val f = File(c.filesDir, "library.key"); val good = f.readBytes()
        f.writeBytes(good.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        assertThrows(LibraryKey.KeyLost::class.java) { LibraryKey.ensure(c) }
        f.delete(); LibraryKey.databaseFiles(c)[0].apply { parentFile!!.mkdirs(); writeText("x") }
        assertThrows(LibraryKey.KeyLost::class.java) { LibraryKey.ensure(c) }; assertFalse(f.exists())
        LibraryKey.databaseFiles(c)[0].delete()
    }

    @Test fun sealedStreamsNoticeEveryKindOfDamage() {
        val key = ByteArray(32) { 9 }
        for (n in listOf(0, 1, SealStream.CHUNK - 1, SealStream.CHUNK, SealStream.CHUNK + 1, 2 * SealStream.CHUNK, 3_000_000)) {
            val b = Random(n).nextBytes(n); val o = ByteArrayOutputStream(); SealStream.Out(o, key).use { it.write(b) }; val s = o.toByteArray()
            assertEquals("size of $n", SealStream.sealedSize(n.toLong()), s.size.toLong())
            assertArrayEquals(b, SealStream.In(ByteArrayInputStream(s), key).readBytes())
            fun bad(x: ByteArray, k: ByteArray = key) = runCatching { SealStream.In(ByteArrayInputStream(x), k).readBytes() }.isFailure
            assertTrue("flipped", bad(s.copyOf().also { it[s.size - 5] = (it[s.size - 5] + 1).toByte() })); assertTrue("cut", bad(s.copyOf(s.size - 17))); assertTrue("wrong key", bad(s, ByteArray(32)))
            if (n > SealStream.CHUNK) {
                val c1 = 24; val w = SealStream.CHUNK + 16
                assertTrue("last chunk dropped", bad(s.copyOf(c1 + w)))
                if (n >= 2 * SealStream.CHUNK + 1) assertTrue("swapped", bad(s.copyOf().also { System.arraycopy(s, c1, it, c1 + w, w); System.arraycopy(s, c1 + w, it, c1, w) }))
            }
        }
    }

    @Test fun privateCopiesSealAndComeBackExactly() {
        val folder = content(); File(folder, "01 track.flac").setLastModified(1_700_000_000_000); val before = folder.walkTopDown().filter { it.isFile }.associate { it.relativeTo(folder).path to it.readBytes().toList() }
        val print = PathResolver.fingerprint(folder); val dir = File(folder.parentFile, "sealed"); val key = ByteArray(32) { 3 }
        CopySealer.seal(folder, dir, key)
        assertTrue(dir.listFiles()!!.none { "track" in it.name }); assertTrue(dir.walkTopDown().filter { it.isFile }.none { String(it.readBytes(), Charsets.ISO_8859_1).contains("Hello\nHello") })
        folder.deleteRecursively(); CopySealer.unseal(dir, folder, key)
        assertEquals(before, folder.walkTopDown().filter { it.isFile }.associate { it.relativeTo(folder).path to it.readBytes().toList() }); assertEquals("dates come back, so the torrent still matches", print, PathResolver.fingerprint(folder))
        assertTrue(runCatching { CopySealer.unseal(dir, File(folder.parentFile, "other"), ByteArray(32)) }.isFailure)
        File(dir, "0").delete(); assertTrue(runCatching { CopySealer.unseal(dir, File(folder.parentFile, "x"), key) }.isFailure); assertFalse(File(folder.parentFile, "x").exists())
    }

    // ---- seeding while the app is locked ----

    private val disk = MemoryLibrary()
    private fun libraryOnDisk(): Triple<TorrentRecord, TorrentRecord, ByteArray> {
        Store.close(Phase.OPENING); Held.wipe(c); Store.openLibrary = { if (!LibraryKey.isOpen) throw LibraryKey.Locked(); disk }
        LibraryKey.ensure(c); LibraryKey.setPassword(c, "4921".toCharArray(), true); assertEquals(Phase.READY, Store.open(c))
        val a = rec("a".repeat(40), "Holiday Secret Album"); val b = rec("b".repeat(40), "Stopped One") { it.copy(state = SeedState.STOPPED) }; val bytes = Random(5).nextBytes(90_000)
        Store.update { AppState(settings = Settings(onboarded = true, publisher = "Jo Bloggs", neverInclude = listOf("private*")), torrents = listOf(a, b), listings = listOf(Listing(a.id, "Title", "Words")), accounts = listOf(SiteAccount("tpb", "me", true, "hunter2")),
            remotes = listOf(Remote("r", "PC", RemoteKind.QBITTORRENT, "https://x", "u", "pw")), releaseKey = "KEY", searches = listOf("secret"), stats = listOf(StatDay(5, up = 10)), events = listOf(SeedEvent(1, "before"))) }
        Store.putTorrent(a.id, bytes); Store.flushNow()
        return Triple(a, b, bytes)
    }
    private fun seedAWhile(a: TorrentRecord) {
        Store.editTorrent(a.id) { it.copy(uploadedBase = 777) }; Store.settings { it.copy(totalUploaded = 777) }
        uk.jj.seederpro.engine.Stats.sent(a.id, 777, false, day = 6); Store.logEvent("Holiday Secret Album: while locked")
    }
    private fun check(a: TorrentRecord, b: TorrentRecord, counted: Boolean) {
        val s = Store.state.value
        assertEquals(listOf(a.id, b.id), s.torrents.map { it.id }); assertEquals(if (counted) 777L else 0L, s.torrents[0].uploadedBase); assertEquals("hunter2", s.accounts[0].password); assertEquals("pw", s.remotes[0].password)
        assertEquals("KEY", s.releaseKey); assertEquals("Jo Bloggs", s.settings.publisher); assertEquals(listOf("private*"), s.settings.neverInclude); assertEquals(1, s.listings.size); assertEquals(listOf("secret"), s.searches)
        assertEquals(if (counted) 777L else 0L, s.settings.totalUploaded); assertEquals(if (counted) listOf("Holiday Secret Album: while locked", "before") else listOf("before"), s.events.map { it.text }); assertEquals(if (counted) 787L else 10L, s.stats.sumOf { it.up })
        assertFalse("the holding file is gone", Held.file(c).exists()); assertFalse(Held.cache(c).exists()); assertNull(disk.note("held"))
        assertTrue("and it's all on disk", disk.load().torrents[0].uploadedBase == s.torrents[0].uploadedBase)
    }

    @Test fun lockedSeedingKeepsNoKeyAndLosesNothing() {
        val (a, b, bytes) = libraryOnDisk()
        assertTrue(Store.hold(c)); LibraryKey.close()
        assertEquals(Phase.HELD, Store.phase.value); assertFalse(Store.ready); assertTrue(Store.canSeed); assertFalse(LibraryKey.isOpen)
        // only what seeding needs is left in memory
        val s = Store.state.value
        assertEquals(listOf(a.id), s.torrents.map { it.id }); assertTrue(s.listings.isEmpty() && s.accounts.isEmpty() && s.remotes.isEmpty() && s.templates.isEmpty() && s.searches.isEmpty() && s.events.isEmpty()); assertEquals("", s.releaseKey); assertEquals("", s.settings.publisher)
        // the engine can still start the torrent again, and nothing new can be added
        assertArrayEquals(bytes, Store.torrentBytes(a.id)); assertNull(Store.torrentBytes(b.id)); assertThrows(LibraryKey.Locked::class.java) { Store.putTorrent(a.id, bytes) }
        assertEquals("a second open without the key changes nothing", Phase.HELD, Store.open(c))
        seedAWhile(a); Store.flushNow()
        val onDisk = Held.file(c).readBytes() + Held.cache(c).listFiles()!!.flatMap { it.readBytes().toList() }.toByteArray(); val text = String(onDisk, Charsets.ISO_8859_1)
        assertFalse("Holiday" in text || a.id in text || "torrents" in text); assertEquals("padded", 12 + 16, Held.file(c).length().toInt() % 16384); assertTrue(Held.cache(c).list()!!.none { a.id in it })
        LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(Phase.READY, Store.open(c)); check(a, b, true)
        Store.close(); Store.openLibrary = { CipherLibrary.open(it) }
    }

    @Test fun lockedSeedingSurvivesBeingClosedByAndroid() {
        val (a, b) = libraryOnDisk()
        assertTrue(Store.hold(c)); LibraryKey.close(); seedAWhile(a)
        Store.close(Phase.LOCKED); assertTrue(Store.state.value.torrents.isEmpty()); assertTrue(Held.file(c).exists()) // everything in memory is gone
        assertEquals("still locked", Phase.LOCKED, Store.open(c))
        LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(Phase.READY, Store.open(c)); check(a, b, true)
        Store.close(); Store.openLibrary = { CipherLibrary.open(it) }
    }

    @Test fun alteredHoldingFilesAreNeverUsed() {
        val (a, b) = libraryOnDisk()
        assertTrue(Store.hold(c)); LibraryKey.close(); seedAWhile(a); Store.close(Phase.LOCKED)
        Held.file(c).apply { writeBytes(readBytes().also { it[200] = (it[200] + 1).toByte() }) }
        LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(Phase.READY, Store.open(c)); check(a, b, false)
        // one from an earlier lock can't be put back either: each lock has its own key
        assertTrue(Store.hold(c)); LibraryKey.close(); seedAWhile(a); Store.close(Phase.LOCKED); val old = Held.file(c).readBytes()
        LibraryKey.unlock(c, "4921".toCharArray()) {}; Store.open(c); Store.editTorrent(a.id) { it.copy(uploadedBase = 0) }; Store.update { it.copy(stats = listOf(StatDay(5, up = 10)), events = listOf(SeedEvent(1, "before")), settings = it.settings.copy(totalUploaded = 0)) }
        assertTrue(Store.hold(c)); LibraryKey.close(); Store.close(Phase.LOCKED); Held.file(c).writeBytes(old)
        LibraryKey.unlock(c, "4921".toCharArray()) {}; assertEquals(Phase.READY, Store.open(c)); check(a, b, false)
        Store.close(); Store.openLibrary = { CipherLibrary.open(it) }
    }

    @Test fun computersTakingOverKeepOnlyTheirOwnLogin() {
        val s = AppState(torrents = listOf(rec { it.copy(handover = Handover("r1", 1)) }), remotes = listOf(Remote("r1", "PC", RemoteKind.QBITTORRENT, "https://x", "u", "one"), Remote("r2", "Mac", RemoteKind.TRANSMISSION, "https://y", "u", "two")))
        assertEquals(listOf("r1"), Held.trim(s).remotes.map { it.id }); assertTrue(Held.trim(s.copy(torrents = s.torrents.map { it.copy(handover = it.handover!!.copy(done = true)) })).remotes.isEmpty())
    }

    @Test fun backupsRoundTripWithoutPasswords() {
        val t = TorrentCreator.create(content(), TorrentCreator.Options(emptyList(), dhtOnly = true, exclude = Excludes.DEFAULT))
        val s = AppState(settings = Settings(publisher = "Me", vpnOnly = true), torrents = listOf(rec(t.id) { it.copy(proof = true) }), listings = listOf(Listing(t.id, "T", "D", images = listOf("img"))),
            accounts = listOf(SiteAccount("tpb", "me", true, "hunter2", "AK", "SK")), remotes = listOf(Remote("r", "PC", RemoteKind.QBITTORRENT, "https://x", "u", "pw")), searches = listOf("secret"), releaseKey = "abc")
        val o = ByteArrayOutputStream(); Backup.write(o, "passphrase".toCharArray(), s, { t.bytes }, { byteArrayOf(1, 2) }, { byteArrayOf(3) })
        val raw = String(o.toByteArray(), Charsets.ISO_8859_1); assertFalse("hunter2" in raw)
        assertThrows(Backup.NotABackup::class.java) { Backup.read(ByteArrayInputStream(o.toByteArray()), "wrongpass".toCharArray()) }
        assertTrue(runCatching { Backup.read(ByteArrayInputStream(o.toByteArray().copyOf(o.size() - 40)), "passphrase".toCharArray()) }.isFailure)
        assertTrue(runCatching { Backup.read(ByteArrayInputStream("SEEDBK1".toByteArray() + ByteArray(80)), "passphrase".toCharArray()) }.exceptionOrNull()!!.message!!.contains("free Seeder"))
        val b = Backup.read(ByteArrayInputStream(o.toByteArray()), "passphrase".toCharArray())
        assertEquals("", b.state.accounts[0].password); assertEquals("", b.state.accounts[0].apiSecret); assertEquals("", b.state.remotes[0].password); assertTrue(b.state.searches.isEmpty())
        Store.testing(AppState(settings = Settings(onboarded = true)))
        assertEquals(1, Backup.merge(b, true)); assertArrayEquals(t.bytes, Store.torrentBytes(t.id)); assertEquals("Me", Store.state.value.settings.publisher); assertTrue(Store.state.value.torrents[0].needsCheck); assertArrayEquals(byteArrayOf(3), Store.proof(t.id)); assertArrayEquals(byteArrayOf(1, 2), Store.image("img"))
        assertEquals("nothing is added twice", 0, Backup.merge(b, false))
    }
}

class CreateTest {
    @Before fun store() = Store.testing()

    @Test fun torrentsAreAnonymousUnlessStamped() {
        val f = content()
        val r = TorrentCreator.create(f, TorrentCreator.Options(Trackers.DEFAULT, exclude = Excludes.DEFAULT))
        val txt = String(r.bytes, Charsets.ISO_8859_1); assertFalse("created by" in txt); assertFalse("creation date" in txt); assertFalse("Thumbs.db" in txt); assertEquals(3, r.fileCount)
        val s = TorrentCreator.create(f, TorrentCreator.Options(Trackers.DEFAULT, stamp = true, exclude = Excludes.DEFAULT)); assertTrue("10:created by10:Seeder Pro" in String(s.bytes, Charsets.ISO_8859_1)); assertEquals("the stamp doesn't change the hash", r.id, s.id)
    }

    @Test fun everyOptionGoesIn() {
        val f = content()
        for (fmt in Format.entries) {
            val r = TorrentCreator.create(f, TorrentCreator.Options(listOf("udp://t.example:1/announce"), format = fmt, privateTorrent = true, source = "ABC", webSeeds = listOf("https://x.example/files/"), comment = "hi", pieceSize = 1 shl 18, exclude = Excludes.DEFAULT))
            val ti = TorrentInfo.bdecode(r.bytes); assertTrue(ti.isPrivate); assertEquals(1 shl 18, r.pieceLength); assertEquals(3, r.fileCount); assertEquals(3_251_200L, r.totalSize)
            val txt = String(r.bytes, Charsets.ISO_8859_1); assertTrue("6:source3:ABC" in txt); assertTrue("https://x.example/files/" in txt); assertTrue("ws=https" in r.magnet)
            val i = TorrentCreator.inspect(r.bytes); assertEquals(fmt, i.format); assertEquals(r.id, i.id); assertEquals(40, r.id.length); assertEquals(fmt != Format.V2, i.v1 != null); assertEquals(fmt != Format.V1, i.v2 != null)
            assertNotEquals("a source tag gives it its own hash", r.id, TorrentCreator.create(f, TorrentCreator.Options(listOf("udp://t.example:1/announce"), format = fmt, privateTorrent = true, pieceSize = 1 shl 18, exclude = Excludes.DEFAULT)).id)
        }
        assertTrue(runCatching { TorrentCreator.create(f, TorrentCreator.Options(emptyList(), privateTorrent = true)) }.isFailure)
    }

    private fun session(port: Int) = SettingsPack().run {
        listenInterfaces("127.0.0.1:$port"); setEnableDht(false); setEnableLsd(false)
        for (b in listOf(settings_pack.bool_types.enable_upnp, settings_pack.bool_types.enable_natpmp)) setBoolean(b.swigValue(), false)
        setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
        SessionManager(false).also { it.start(SessionParams(this)) }
    }

    /** Hybrid and v2-only torrents really reach another app, and the engine can find them by Seeder Pro's own id. */
    @Test fun everyFormatSeedsToAnotherApp() {
        val f = content(); var port = 47100
        for (fmt in Format.entries) {
            val r = TorrentCreator.create(f, TorrentCreator.Options(emptyList(), dhtOnly = true, format = fmt, exclude = Excludes.DEFAULT))
            val a = session(++port); val pa = port; val b = session(++port); val dest = Files.createTempDirectory("dl").toFile()
            try {
                a.download(TorrentInfo.bdecode(r.bytes), f.parentFile, null, null, null, TorrentFlags.SEED_MODE); b.download(TorrentInfo.bdecode(r.bytes), dest, null, null, null, TorrentFlags.AUTO_MANAGED)
                Thread.sleep(1200)
                val h = a.find(org.libtorrent4j.Sha1Hash.parseHex(r.id)); assertNotNull("$fmt found by its id", h); assertTrue(h!!.isValid)
                val l = b.find(org.libtorrent4j.Sha1Hash.parseHex(r.id))!!; l.swig().connect_peer(TcpEndpoint("127.0.0.1", pa).swig())
                val end = System.currentTimeMillis() + 60_000; while (!l.status().isSeeding && System.currentTimeMillis() < end) Thread.sleep(300)
                assertTrue("$fmt arrives", l.status().isSeeding)
                PathResolver.files(f, Excludes.DEFAULT).forEach { x -> assertArrayEquals(x.readBytes(), File(dest, "My Album/" + x.relativeTo(f).path).readBytes()) }
            } finally { a.stop(); b.stop() }
        }
    }

    @Test fun trackerSwapKeepsTheHash() {
        val f = content(); val old = listOf("udp://dead.example:1/announce", "udp://good.example:2/announce", "http://dead2.example/announce")
        for (fmt in Format.entries) {
            val r = TorrentCreator.create(f, TorrentCreator.Options(old, format = fmt, exclude = Excludes.DEFAULT)); assertEquals(old.toSet(), TrackerDoctor.trackersIn(r.bytes).toSet())
            val fixed = TrackerDoctor.repaired(old, setOf(old[0], old[2]), listOf("udp://new.example:3/announce", old[0], "udp://good.example:2/announce", "udp://new2.example:4/announce")); assertEquals(listOf(old[1], "udp://new.example:3/announce", "udp://new2.example:4/announce"), fixed)
            Store.testing(AppState(torrents = listOf(rec(r.id) { it.copy(trackers = old, magnet = r.magnet) }))); Store.putTorrent(r.id, r.bytes); assertTrue(TrackerDoctor.apply(r.id, fixed))
            val n = Store.torrentBytes(r.id)!!; assertEquals(r.id, TorrentCreator.inspect(n).id); assertEquals(fixed.toSet(), TrackerDoctor.trackersIn(n).toSet()); assertTrue("new.example" in Store.torrent(r.id)!!.magnet); assertFalse("dead" in Store.torrent(r.id)!!.magnet)
        }
    }

    @Test fun trackerTestTellsLiveFromDead() {
        java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1")).use { s ->
            val th = Thread { runCatching { val p = java.net.DatagramPacket(ByteArray(64), 64); s.receive(p); val id = java.nio.ByteBuffer.wrap(p.data).getInt(12); val o = java.nio.ByteBuffer.allocate(16).putInt(0).putInt(id).putLong(5).array(); s.send(java.net.DatagramPacket(o, 16, p.socketAddress)) } }.apply { start() }
            assertEquals(TrackerDoctor.State.WORKING, TrackerDoctor.test("udp://127.0.0.1:${s.localPort}/announce", 2000).state); th.join()
            assertEquals(TrackerDoctor.State.SILENT, TrackerDoctor.test("udp://127.0.0.1:${s.localPort}/announce", 600).state)
        }
        assertEquals(TrackerDoctor.State.UNKNOWN, TrackerDoctor.test("wss://x.example").state); assertEquals(TrackerDoctor.State.SILENT, TrackerDoctor.test("http://127.0.0.1:9/announce", 800).state)
    }

    @Test fun scanFindsProblemsBeforeSharing() {
        val f = content(); File(f, "bad:name?.txt").writeText("x"); File(f, "empty.txt").writeText(""); File(f, "copy.bin").writeBytes(File(f, "cover.bin").readBytes()); File(f, "clean").mkdirs()
        javaClass.getResourceAsStream("/clean/photo.jpg")!!.use { File(f, "clean/photo.jpg").writeBytes(it.readBytes()) }
        val r = Scan.run(listOf(Node.Direct(f)), Excludes.DEFAULT)
        assertEquals(listOf("My Album/Thumbs.db"), r.leftOut); assertEquals(1, r.findings.size); assertEquals(setOf(Cleaner.Kind.PLACE, Cleaner.Kind.PERSON, Cleaner.Kind.SERIAL), r.findings[0].kinds)
        assertTrue(r.issues.any { "Windows" in it.title }); assertTrue(r.issues.any { "empty" in it.title }); assertTrue(r.issues.any { "copy of another" in it.title }); assertTrue(r.issues.none { it.level == Scan.Level.BLOCK })
        val e = Files.createTempDirectory("e").toFile(); File(e, "Thumbs.db").writeText("x"); assertEquals(Scan.Level.BLOCK, Scan.run(listOf(Node.Direct(e)), Excludes.DEFAULT).issues[0].level)
    }

    /** Files made by real programs. Cleaned copies are left in build/cleaned for checking with other tools. */
    @Test fun cleanerTakesOutPersonalDetails() {
        val out = File("build/cleaned").apply { deleteRecursively(); mkdirs() }
        val expect = mapOf("photo.jpg" to 3, "photo.webp" to 3, "photo.png" to 3, "photo.heic" to 3, "clip.mp4" to 1, "clip.mov" to 2, "letter.docx" to 1, "sheet.xlsx" to 1, "paper.pdf" to 1)
        for ((n, k) in expect) {
            val f = File(out, n).apply { writeBytes(javaClass.getResourceAsStream("/clean/$n") ?.readBytes() ?: CreateTest::class.java.getResourceAsStream("/clean/$n")!!.readBytes()); setLastModified(1_700_000_000_000) }
            assertEquals("found in $n: ${Cleaner.inspect(f)}", k, Cleaner.inspect(f).size)
            assertTrue("cleaned $n", Cleaner.clean(f)); assertEquals("date kept", 1_700_000_000_000, f.lastModified())
            val raw = String(f.readBytes(), Charsets.ISO_8859_1); assertFalse("no place left in $n", "53.49" in raw || "\u00A9xyz" in raw || "loci" in raw)
            if (n != "clip.mp4") assertFalse("no name left in $n", "Jane" in raw) // the MP4's name is an ordinary artist credit, which stays
        }
        val plain = File(out, "plain.jpg").apply { writeBytes(CreateTest::class.java.getResourceAsStream("/clean/plain.jpg")!!.readBytes()) }; val b = plain.readBytes(); assertTrue(Cleaner.inspect(plain).isEmpty()); assertTrue(Cleaner.clean(plain)); assertArrayEquals("nothing to do, nothing changed", b, plain.readBytes())
        val junk = File(out, "junk.jpg").apply { writeBytes(Random(5).nextBytes(5000)) }; assertTrue(Cleaner.inspect(junk).isEmpty()); for (e in listOf("png", "webp", "heic", "mp4", "pdf", "docx", "tif")) { val j = File(out, "junk.$e").apply { writeBytes(Random(6).nextBytes(9000)) }; Cleaner.inspect(j); Cleaner.clean(j); j.delete() }; junk.delete()
    }

    @Test fun proofsAreStandardAndCatchChanges() {
        val f = content(); val seed = Proof.newSeed(); val pub = Proof.publicKey(seed); val sums = Proof.sums(f, Excludes.DEFAULT); val sig = Proof.sign(sums, seed, "My Album, made by Me")
        assertEquals(3, sums.trim().lines().size); assertFalse("Thumbs" in sums); assertTrue(Proof.verify(sums, sig, pub) is Proof.Check.Good); assertEquals("My Album, made by Me", (Proof.verify(sums, sig, pub) as Proof.Check.Good).note)
        assertTrue(Proof.verify(sums + " ", sig, pub) is Proof.Check.Bad); assertTrue(Proof.verify(sums, sig, Proof.publicKey(Proof.newSeed())) is Proof.Check.Bad); assertTrue(Proof.verify(sums, sig.replace("made by Me", "made by Al"), pub) is Proof.Check.Bad); assertTrue(Proof.verify(sums, "rubbish", pub) is Proof.Check.Bad)
        assertEquals(sums to sig, Proof.unpack(Proof.pack(sums, sig)))
        assertEquals(Proof.FileCheck(3, emptyList(), emptyList()), Proof.compare(sums, f.parentFile)); assertEquals(3, Proof.compare(sums, f).ok)
        File(f, "cover.bin").appendText("x"); File(f, "sub/notes.txt").delete(); val c = Proof.compare(sums, f); assertEquals(listOf("My Album/cover.bin"), c.changed); assertEquals(listOf("My Album/sub/notes.txt"), c.missing)
        assertEquals("paths can't climb out", 1, Proof.compare("a".repeat(64) + "  ../../../../etc/hostname\n", f).missing.size)
        File("build/proof").apply { deleteRecursively(); mkdirs() }.let { File(it, "SHA256SUMS").writeText(sums); File(it, "SHA256SUMS.minisig").writeText(sig); File(it, "key.pub").writeText("untrusted comment: key\n$pub\n") }
    }
}

class SeedingTest {
    @Before fun store() = Store.testing()

    @Test fun turnsAreFair() {
        val now = 100 * 3_600_000L
        fun i(id: String, p: Priority = Priority.NORMAL, others: Int = 2, run: Long = 0, last: Long = 0) = SeedQueue.Item(id, p, others, run, last)
        assertEquals(setOf("a", "b"), SeedQueue.pick(listOf(i("a"), i("b")), 5, now))
        assertEquals(setOf("hi"), SeedQueue.pick(listOf(i("a", others = 0), i("hi", Priority.HIGH, 50)), 1, now)); assertEquals(setOf("a"), SeedQueue.pick(listOf(i("lo", Priority.LOW, 0), i("a", others = 9)), 1, now))
        assertEquals("the rarest goes first", setOf("rare"), SeedQueue.pick(listOf(i("x", others = 8), i("rare", others = 0), i("y", others = 3)), 1, now))
        // run it for a day: everything gets a go, and rarer ones get at least as long
        val ids = List(7) { "t$it" }; val run = HashMap<String, Long>(); val last = HashMap<String, Long>(); val time = HashMap<String, Int>()
        for (m in 1..1440) { val t = now + m * 60_000L; val on = SeedQueue.pick(ids.mapIndexed { n, id -> i(id, others = n, run = run[id] ?: 0, last = last[id] ?: 0) }, 2, t); assertEquals(2, on.size); ids.forEach { id -> if (id in on) { run.putIfAbsent(id, t); time.merge(id, 1, Int::plus) } else if (run.remove(id) != null) last[id] = t } }
        assertEquals(ids.toSet(), time.keys); assertTrue("$time", time.values.min() > 60); assertTrue("$time", time["t0"]!! >= time["t6"]!!)
    }

    @Test fun safeToStopNeedsEnoughForLongEnough() {
        var t = rec(); assertEquals(Safety.Level.UNKNOWN, Safety.level(t, 3)); val now = 1_000_000L
        t = Safety.update(t, 0, 3, now).also { assertNull(it.second) }.first; assertEquals(Safety.Level.ONLY_YOU, Safety.level(t, 3))
        t = Safety.update(t, 2, 3, now).also { assertNull(it.second) }.first; assertEquals(Safety.Level.FEW, Safety.level(t, 3))
        t = Safety.update(t, 3, 3, now).also { assertEquals(Safety.Change.SAFE, it.second) }.first; assertFalse(Safety.settled(t, now + 60_000)); assertTrue(Safety.settled(t, now + Safety.SETTLE_MS))
        t = Safety.update(t, 2, 3, now + 1).also { assertNull(it.second) }.first; t = Safety.update(t, 4, 3, now + 2).also { assertNull("a dip doesn't alert twice", it.second) }.first
        t = Safety.update(t, 0, 3, now + 3).also { assertEquals(Safety.Change.LAST_COPY, it.second) }.first; assertEquals(0L, t.safeSince)
    }

    @Test fun newRulesWork() {
        val s = Settings(); val c = Rules.Conditions(true, false, true, false, 80, false, false, Calendar.getInstance())
        assertEquals("daycap", Rules.decide(s.copy(mobileDayCapMb = 5, mobileDayBytes = 6 shl 20), c).rule); assertNull(Rules.decide(s.copy(mobileDayCapMb = 5, mobileDayBytes = 6 shl 20), c.copy(wifi = true, cellular = false)).rule)
        val hot = c.copy(heat = Rules.Heat.HOT); assertEquals("heat", Rules.decide(s, hot).rule); assertEquals("seed anyway doesn't cook the phone", "heat", Rules.decide(s, hot, override = true).rule); assertNull(Rules.decide(s.copy(heatGuard = false), hot).rule)
        assertEquals(Power.GENTLE, Rules.power(s.copy(power = Power.FAST), c.copy(heat = Rules.Heat.WARM))); assertEquals(Power.EXTRA, Rules.power(s.copy(power = Power.ULTRA), c)); assertEquals(Power.ULTRA, Rules.power(s.copy(power = Power.ULTRA), c.copy(wifi = true, charging = true))); assertEquals(Power.ULTRA, Rules.power(s.copy(power = Power.ULTRA, ultraGuard = false), c))
        assertEquals(Rules.Heat.HOT, Rules.heat(0, 45f, Rules.Heat.COOL)); assertEquals("stays hot until it has cooled", Rules.Heat.HOT, Rules.heat(0, 42f, Rules.Heat.HOT)); assertEquals(Rules.Heat.WARM, Rules.heat(0, 39f, Rules.Heat.HOT)); assertEquals(Rules.Heat.COOL, Rules.heat(0, 35f, Rules.Heat.WARM))
        val mon = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 30, 1, 0) } // Monday 01:00 belongs to Sunday night
        assertTrue(Rules.inTimes(22 * 60, 7 * 60, 1 shl 6, mon)); assertFalse(Rules.inTimes(22 * 60, 7 * 60, 1, mon))
    }

    @Test fun totalsAddUp() {
        val d = Stats.today(); Stats.sent("a", 100, false, d - 1); Stats.sent("a", 50, true, d); Stats.sent("b", 500, false, d); Stats.seeded(60, d); val s = Store.state.value
        assertEquals(650L, Stats.sum(s, 7)); assertEquals(550L, Stats.sum(s, 1)); assertEquals(50L, Stats.mobile(s, 7)); assertEquals(listOf("b" to 500L, "a" to 150L), Stats.top(s, 7)); assertEquals(listOf(0L, 100L, 550L), Stats.series(s, 3)); assertEquals(60L, Stats.time(s, 7))
        Stats.sent("c", 1, false, d + 100); assertTrue("old details are dropped", Store.state.value.stats.first { it.day == d }.torrents.isEmpty()); assertEquals(550L, Store.state.value.stats.first { it.day == d }.up)
    }

    @Test fun movedFilesAreFound() {
        val f = content(); val root = Files.createTempDirectory("find").toFile(); val there = File(root, "deep/er").apply { mkdirs() }; f.copyRecursively(File(there, f.name)); File(root, "My Album").mkdirs(); File(root, "My Album/other.txt").writeText("no")
        val t = rec { it.copy(totalSize = 3_251_200, excluded = Excludes.DEFAULT) }; val m = Finder.find(listOf(root), t); assertEquals(2, m.size); assertTrue(m[0].exact); assertEquals(File(there, "My Album"), m[0].file); assertFalse(m[1].exact)
    }
}

class PublishTest {
    @Test fun errorsAreInPlainWords() {
        val f = "It couldn't be reached."
        val inner = java.security.cert.CertPathValidatorException("Trust anchor for certification path not found.")
        val ssl = javax.net.ssl.SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.").apply { initCause(inner) }
        assertEquals("Its security certificate isn't one this phone trusts.", ssl.plain(f))
        for (e in listOf(java.io.IOException("write failed: ENOSPC (No space left on device)"), RuntimeException(java.io.IOException("No space left on device")))) assertEquals("This phone has run out of space.", e.plain(f))
        for (m in listOf("java.lang.IllegalStateException: boom", "open failed: EACCES (Permission denied)", "/data/user/0/uk.jj.seederpro/files/x", "", "SQLITE_NOTADB")) assertEquals(f, java.io.IOException(m).plain(f))
        // the app's own words are kept
        for (m in listOf("qBittorrent answered with an error (500).", "That isn't the right password. Try again.", "Android didn't give Seeder Pro a direct path to this item. Choose \"Private copy\" instead.")) assertEquals(m, IllegalStateException(m).plain(f))
    }

    @Before fun store() = Store.testing()

    @Test fun listingsSpeakEachSitesLanguage() {
        val d = "# Title\nSome **bold** & <text>\n• one\n• two\n\nhttps://example.com/x?a=1&b=2"
        assertEquals("Title\nSome bold & <text>\n• one\n• two\n\nhttps://example.com/x?a=1&b=2", Style.to(Markup.PLAIN, d))
        Style.to(Markup.BBCODE, d).let { assertTrue("[b][size=5]Title[/size][/b]" in it); assertTrue("[b]bold[/b]" in it); assertTrue("[url]https://example.com/x?a=1&b=2[/url]" in it) }
        Style.to(Markup.MARKDOWN, d).let { assertTrue(it.startsWith("### Title")); assertTrue("- one" in it); assertTrue("**bold**" in it) }
        Style.to(Markup.HTML, d).let { assertTrue("<h3>Title</h3>" in it); assertTrue("&lt;text&gt;" in it); assertTrue("<ul><li>one</li><li>two</li></ul>" in it); assertFalse("<text>" in it) }
        Markup.entries.forEach { m -> assertFalse("no script can come through ($m)", "<script" in Style.preview(m, Style.to(m, "<script>alert(1)</script>"))) }
    }

    @Test fun templatesLeaveOutWhatIsMissing() {
        val t = DefaultTemplates.all[0]; val a = Templates.listingFrom(t, rec()); assertFalse("{" in a.description); assertFalse("\n\n\n" in a.description)
        val b = Templates.listingFrom(t, rec { it.copy(licence = Licence.BY) }); assertTrue("Attribution 4.0" in b.description)
    }

    @Test fun exportsAreSafeAndComplete() {
        val l = listOf(rec(name = "=cmd|calc \"x\"") { it.copy(tags = listOf("a")) }, rec("b".repeat(40), "<b>Hi</b>"))
        fun w(k: Exporter.Kind) = ByteArrayOutputStream().also { Exporter.write(k, it, l) }.toString("UTF-8")
        assertTrue("\"'=cmd|calc \"\"x\"\"\"" in w(Exporter.Kind.SHEET)); assertFalse("<b>Hi" in w(Exporter.Kind.PAGE)); assertEquals(2, w(Exporter.Kind.MAGNETS).trim().lines().size)
        val z = ByteArrayOutputStream(); Exporter.releasePage(z, "R & D", "Me", "https://x.example/r", listOf(Exporter.Release(l[1], Listing(l[1].id, "T <i>", "# H\ntext"), byteArrayOf(1), "s" to "g")), "KEY")
        val m = HashMap<String, String>(); ZipInputStream(ByteArrayInputStream(z.toByteArray())).use { i -> while (true) { val e = i.nextEntry ?: break; m[e.name] = i.readBytes().decodeToString() } }
        assertEquals(setOf("index.html", "feed.xml", "torrents/${l[1].id}.torrent", "proof/${l[1].id}/SHA256SUMS", "proof/${l[1].id}/SHA256SUMS.minisig"), m.keys)
        val x = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(m["feed.xml"]!!.byteInputStream()); assertEquals("R & D", x.getElementsByTagName("title").item(0).textContent); assertEquals("https://x.example/r/torrents/${l[1].id}.torrent", (x.getElementsByTagName("enclosure").item(0) as org.w3c.dom.Element).getAttribute("url")); assertFalse("<i>" in m["index.html"]!!)
        assertTrue("private ones stay off the page", Exporter.publishable(AppState(torrents = listOf(rec { it.copy(privateTorrent = true) }))).isEmpty())
    }

    @Test fun unknownCertificatesHaveToBeConfirmed() {
        assertTrue(runCatching { RemoteClient(Remote("r", "x", RemoteKind.QBITTORRENT, "http://127.0.0.1:1")) }.isFailure)
        // a stand-in for qBittorrent with a certificate it made itself
        val ks = File.createTempFile("key", ".p12").apply { delete() }
        ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "a", "-keyalg", "RSA", "-dname", "CN=pc", "-storetype", "PKCS12", "-keystore", ks.path, "-storepass", "testtest").inheritIO().start().waitFor()
        val store = java.security.KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "testtest".toCharArray()) } }
        val kmf = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "testtest".toCharArray()) }
        val sv = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }.serverSocketFactory.createServerSocket(0, 20, java.net.InetAddress.getByName("127.0.0.1"))
        var got: ByteArray? = null; var tm = ""
        fun serve(k: java.net.Socket): Unit = k.use {
            val i = k.getInputStream().buffered(); fun line(): String { val o = StringBuilder(); while (true) { val c = i.read(); if (c < 0 || c == 10) break; if (c != 13) o.append(c.toChar()) }; return o.toString() }
            val path = line().split(' ').getOrNull(1)?.substringBefore('?') ?: return; val h = HashMap<String, String>(); while (true) { val l = line(); if (l.isEmpty()) break; h[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
            val body = ByteArray(h["content-length"]?.toInt() ?: 0); var n = 0; while (n < body.size) n += i.read(body, n, body.size - n)
            var code = 200; var out = ""; var extra = ""
            when (path) {
                "/api/v2/auth/login" -> if ("password=right" in String(body)) { extra = "Set-Cookie: SID=abc; HttpOnly\r\n"; out = "Ok." } else out = "Fails."
                "/api/v2/app/version" -> if (h["cookie"] == "SID=abc") out = "v5.1.0" else code = 403
                "/api/v2/torrents/add" -> { got = body; out = "Ok." }
                "/api/v2/torrents/info" -> out = "[{\"progress\":0.5,\"state\":\"downloading\"}]"
                "/transmission/rpc" -> if (h["x-transmission-session-id"] != "sess") { extra = "X-Transmission-Session-Id: sess\r\n"; code = 409 } else { tm = String(body); out = if ("session-get" in tm) "{\"result\":\"success\",\"arguments\":{\"version\":\"4.0\"}}" else "{\"result\":\"success\",\"arguments\":{\"torrents\":[{\"percentDone\":1,\"leftUntilDone\":0}]}}" }
            }
            k.getOutputStream().apply { write("HTTP/1.1 $code X\r\n${extra}Content-Length: ${out.length}\r\nConnection: close\r\n\r\n$out".toByteArray()); flush() }; Unit
        }
        Thread { while (!sv.isClosed) { val k = runCatching { sv.accept() }.getOrNull() ?: break; runCatching { serve(k) } } }.apply { isDaemon = true; start() }
        try {
            val r = Remote("r", "PC", RemoteKind.QBITTORRENT, "https://127.0.0.1:${sv.localPort}/", "me", "right")
            val e = runCatching { RemoteClient(r).test() }.exceptionOrNull(); assertTrue("$e", e is RemoteClient.NewCertificate)
            val print = (e as RemoteClient.NewCertificate).fingerprint; assertEquals(RemoteClient.fingerprint(store.getCertificate("a") as java.security.cert.X509Certificate), print)
            val ok = r.copy(certificate = print); assertEquals("qBittorrent v5.1.0", RemoteClient(ok).test()); RemoteClient(ok).add("My Album", byteArrayOf(9, 8, 7)); assertTrue("application/x-bittorrent" in String(got!!, Charsets.ISO_8859_1)); assertEquals(0.5f, RemoteClient(ok).progress("a").part)
            assertTrue(runCatching { RemoteClient(ok.copy(password = "wrong")).test() }.exceptionOrNull()!!.message!!.contains("didn't accept"))
            assertTrue(runCatching { RemoteClient(ok.copy(certificate = "00:11")).test() }.exceptionOrNull()!!.message!!.contains("certificate has changed"))
            val t = ok.copy(kind = RemoteKind.TRANSMISSION); assertEquals("Transmission 4.0", RemoteClient(t).test()); assertEquals(1f, RemoteClient(t).progress("a").part)
        } finally { sv.close(); ks.delete() }
    }
}

class MemoryTest {
    /** Reads torrents over and over while memory is being cleared, which used to crash the native library. */
    @Test fun readingTorrentsSurvivesGarbageCollection() {
        val f = content(); val stop = java.util.concurrent.atomic.AtomicBoolean(); val gc = Thread { while (!stop.get()) { System.gc(); System.runFinalization() } }.apply { isDaemon = true; start() }
        try {
            for (fmt in Format.entries) { val r = TorrentCreator.create(f, TorrentCreator.Options(List(6) { "udp://t$it.example:1/announce" }, format = fmt, exclude = Excludes.DEFAULT)); repeat(300) { assertEquals(6, TrackerDoctor.trackersIn(r.bytes).size); assertEquals(r.id, TorrentCreator.inspect(r.bytes).id); val ti = TorrentInfo.bdecode(r.bytes); assertEquals(3, TorrentCreator.realFiles(ti)); assertEquals(3_251_200L, TorrentCreator.realSize(ti)) } }
        } finally { stop.set(true); gc.join() }
    }
}
