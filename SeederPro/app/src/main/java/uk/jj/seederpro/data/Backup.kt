// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.data

import uk.jj.seederpro.security.Argon2
import uk.jj.seederpro.security.KeyWrap
import uk.jj.seederpro.security.LibraryKey
import uk.jj.seederpro.security.SealStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backups that move to another phone: a zip of the library and its .torrent files, encrypted with a key
 * derived from the passphrase by Argon2id. Saved site passwords and API keys are never included.
 *
 * Layout: "SPROBAK1", Argon2id salt and settings (28 bytes), then a [SealStream].
 */
object Backup {
    private val MAGIC = "SPROBAK1".toByteArray(Charsets.US_ASCII)
    const val MIN = 8
    private const val MAX_FILE = 64L * 1024 * 1024

    class NotABackup(m: String) : IOException(m)

    /** The library as it goes into a backup: no passwords, no API keys, nothing about files' location in this phone's private storage. */
    fun clean(s: AppState) = s.copy(accounts = s.accounts.map { it.copy(password = "", apiAccess = "", apiSecret = "", savePassword = false) }, remotes = s.remotes.map { it.copy(password = "") }, searches = emptyList())

    fun write(out: OutputStream, pass: CharArray, s: AppState, torrent: (String) -> ByteArray?, image: (String) -> ByteArray?, proof: (String) -> ByteArray? = { null }, choices: List<Argon2.Params> = LibraryKey.kdfChoices): Int {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        var key: ByteArray? = null; var header = ByteArray(0)
        for (p in choices) { header = KeyWrap.header(salt, p); key = try { KeyWrap.argon(pass, salt, p) } catch (_: LibraryKey.NotEnoughMemory) { System.gc(); null }; if (key != null) break }
        pass.fill('\u0000')
        val k = key ?: throw LibraryKey.NotEnoughMemory()
        try {
            out.write(MAGIC); out.write(header)
            val sealed = SealStream.Out(out, k)
            val zip = ZipOutputStream(sealed)
            zip.putNextEntry(ZipEntry("library.json")); zip.write(AppJson.encodeToString(AppState.serializer(), clean(s)).encodeToByteArray()); zip.closeEntry()
            s.torrents.forEach { t -> torrent(t.id)?.let { zip.putNextEntry(ZipEntry("torrents/${t.id}.torrent")); zip.write(it); zip.closeEntry() } }
            s.torrents.filter { it.proof }.forEach { t -> proof(t.id)?.let { zip.putNextEntry(ZipEntry("proofs/${t.id}")); zip.write(it); zip.closeEntry() } }
            s.listings.forEach { l -> l.images.forEach { id -> image(id)?.let { b -> zip.putNextEntry(ZipEntry("images/${l.torrentId}/$id")); zip.write(b); zip.closeEntry() } } }
            zip.finish(); sealed.finish()
        } finally { k.fill(0) }
        return s.torrents.size
    }

    data class Content(val state: AppState, val torrents: Map<String, ByteArray>, val images: Map<Pair<String, String>, ByteArray>, val proofs: Map<String, ByteArray> = emptyMap())

    /** Reads and checks the whole backup before anything is changed. */
    fun read(src: InputStream, pass: CharArray): Content {
        try {
            val head = ByteArray(MAGIC.size + 28)
            var o = 0; while (o < head.size) { val r = src.read(head, o, head.size - o); if (r < 0) break; o += r }
            if (o < head.size || !head.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
                if (o >= 7 && String(head, 0, 7, Charsets.US_ASCII) == "SEEDBK1") throw NotABackup("That's a backup from the free Seeder. Seeder Pro keeps its own library and can't read it.")
                throw NotABackup("That isn't a Seeder Pro backup.")
            }
            val h = head.copyOfRange(MAGIC.size, head.size)
            val k = KeyWrap.argon(pass, h.copyOfRange(0, 16), KeyWrap.params(h))
            try {
                val sealed = SealStream.In(src, k)
                var state: AppState? = null
                val torrents = HashMap<String, ByteArray>(); val images = HashMap<Pair<String, String>, ByteArray>(); val proofs = HashMap<String, ByteArray>()
                val zip = ZipInputStream(sealed)
                while (true) {
                    val e = zip.nextEntry ?: break
                    val b = readLimited(zip)
                    when {
                        e.name == "library.json" -> state = AppJson.decodeFromString(AppState.serializer(), b.decodeToString())
                        e.name.startsWith("torrents/") -> torrents[e.name.removePrefix("torrents/").removeSuffix(".torrent")] = b
                        e.name.startsWith("proofs/") -> proofs[e.name.removePrefix("proofs/")] = b
                        e.name.startsWith("images/") -> e.name.split('/').let { if (it.size == 3) images[it[1] to it[2]] = b }
                    }
                }
                // read to the very end, so a backup that has been cut short is noticed
                val rest = ByteArray(8192); while (sealed.read(rest) >= 0) { /* checked as it is read */ }
                return Content(state ?: throw NotABackup("The backup has no library in it."), torrents, images, proofs)
            } catch (_: SealStream.Damaged) { throw NotABackup("Wrong passphrase, or the backup is damaged.") } finally { k.fill(0) }
        } finally { pass.fill('\u0000') }
    }

    private fun readLimited(i: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(64 * 1024)
        while (true) { val r = i.read(b); if (r < 0) break; out.write(b, 0, r); if (out.size() > MAX_FILE) throw NotABackup("The backup holds a file that's too big.") }
        return out.toByteArray()
    }

    /** Adds what's in a backup to the library. What is already here is kept. [settings] also restores the settings. */
    fun merge(c: Content, settings: Boolean): Int {
        val have = Store.state.value.torrents.map { it.id }.toSet()
        val new = c.state.torrents.filter { it.id !in have && it.id in c.torrents }
        new.forEach { Store.putTorrent(it.id, c.torrents.getValue(it.id)) }
        new.forEach { t -> c.proofs[t.id]?.let { Store.putProof(t.id, it) } }
        val haveListings = Store.state.value.listings.map { it.torrentId }.toSet()
        c.images.forEach { (k, b) -> if (k.first !in haveListings) Store.putImage(k.second, k.first, b) }
        Store.update { cur ->
            cur.copy(
                // private copies stay on the phone they were made on, so those torrents come back as "seeded elsewhere"
                torrents = (cur.torrents + new.map { t -> if (t.storageMode == StorageMode.COPY) t.copy(state = SeedState.ELSEWHERE, seedHere = false, sealed = false, storageMode = StorageMode.ORIGINAL, contentPath = "", savePath = "") else t.copy(needsCheck = true) }).sortedByDescending { it.createdAt },
                listings = (cur.listings + c.state.listings).distinctBy { it.torrentId },
                submissions = (cur.submissions + c.state.submissions).distinctBy { it.id },
                templates = (cur.templates + c.state.templates).distinctBy { it.id },
                watchFolders = (cur.watchFolders + c.state.watchFolders).distinctBy { it.id },
                accounts = (cur.accounts + c.state.accounts).distinctBy { it.siteId },
                presets = (cur.presets + c.state.presets).distinctBy { it.id },
                remotes = (cur.remotes + c.state.remotes).distinctBy { it.id },
                ownSites = (cur.ownSites + c.state.ownSites).distinctBy { it.id },
                filters = (cur.filters + c.state.filters).distinctBy { it.id },
                stats = (cur.stats + c.state.stats).groupBy { it.day }.map { (_, l) -> l.maxBy { it.up } }.sortedBy { it.day },
                releaseKey = cur.releaseKey.ifEmpty { c.state.releaseKey },
                settings = if (settings) c.state.settings.copy(onboarded = true, tourDone = cur.settings.tourDone, totalUploaded = maxOf(cur.settings.totalUploaded, c.state.settings.totalUploaded)) else cur.settings,
            )
        }
        Store.flushNow()
        return new.size
    }
}
