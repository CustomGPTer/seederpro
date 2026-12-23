// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.data

import android.content.Context
import android.util.AtomicFile
import uk.jj.seederpro.security.LibraryKey
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Seeding while the app is locked. The library is closed and its key wiped, so only what seeding needs is left in
 * memory: the torrents being seeded, their totals, the seeding settings, and the login of a computer that is taking
 * one over right now. What changes meanwhile (amounts shared, activity, a torrent that stopped by itself) is written
 * to a holding file, encrypted with a one-off key that was put inside the library just before it closed. So nobody
 * can read that file either until the library is unlocked, when it's merged in and deleted.
 */
object Held {
    fun file(c: Context) = File(c.filesDir, "library-held")
    /** The .torrent files the engine may need again, encrypted with a key that only exists in memory. */
    fun cache(c: Context) = File(c.noBackupFilesDir, "held")

    /** Removes everything the holding store ever wrote. False if something couldn't be deleted. */
    fun wipe(c: Context): Boolean {
        AtomicFile(file(c)).delete()
        return cache(c).deleteRecursively() && !file(c).exists()
    }

    /** What stays in memory while locked. */
    fun trim(s: AppState): AppState {
        val keep = s.torrents.filter { (it.seedHere && it.state == SeedState.SEEDING && !it.sealed) || it.handover?.done == false }
        val busy = keep.mapNotNull { t -> t.handover?.takeIf { !it.done }?.remoteId }.toSet()
        return AppState(
            settings = s.settings.copy(publisher = "", neverInclude = emptyList(), feedTitle = "", feedUrl = ""),
            torrents = keep, templates = emptyList(), stats = s.stats, remotes = s.remotes.filter { it.id in busy },
        )
    }

    /** Puts what changed while locked ([held]) into the library as it was when it locked ([full]). */
    fun merge(full: AppState, held: AppState): AppState {
        val now = held.torrents.associateBy { it.id }
        return full.copy(
            settings = held.settings.copy(publisher = full.settings.publisher, neverInclude = full.settings.neverInclude, feedTitle = full.settings.feedTitle, feedUrl = full.settings.feedUrl),
            torrents = full.torrents.map { now[it.id] ?: it },
            events = (held.events + full.events).take(150),
            stats = held.stats,
        )
    }

    private const val STEP = 16 * 1024
    private val aad = "seederpro-held-v1".toByteArray()
    private val random = SecureRandom()
    fun newKey() = ByteArray(32).also { random.nextBytes(it) }

    fun seal(key: ByteArray, plain: ByteArray): ByteArray {
        // padded, so the size says little about what's inside
        val padded = ByteArray((4 + plain.size + STEP - 1) / STEP * STEP); val iv = ByteArray(12).also { random.nextBytes(it) }
        try {
            ByteBuffer.wrap(padded).putInt(plain.size).put(plain)
            return iv + Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); updateAAD(aad); doFinal(padded) }
        } finally { padded.fill(0) }
    }

    fun open(key: ByteArray, sealed: ByteArray): ByteArray {
        require(sealed.size > 12 + 16 + 4)
        val padded = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed.copyOfRange(0, 12))); updateAAD(aad); doFinal(sealed, 12, sealed.size - 12) }
        val n = ByteBuffer.wrap(padded).int; require(n in 0..padded.size - 4)
        return padded.copyOfRange(4, 4 + n).also { padded.fill(0) }
    }

    /** Reads what an earlier run left behind. Null if there's nothing, or if it has been altered (then it isn't used). */
    fun read(c: Context, key: ByteArray): AppState? {
        val f = file(c); if (!f.exists()) return null
        return runCatching { val b = open(key, AtomicFile(f).readFully()); try { AppJson.decodeFromString(AppState.serializer(), b.decodeToString()) } finally { b.fill(0) } }.getOrNull()
    }
}

/** Stands in for the library while the app is locked and seeding. It can add to the holding file, and has no way to open the library. */
class HoldLibrary(private val file: File, private val dir: File, private val key: ByteArray, torrents: Sequence<Pair<String, ByteArray>>) : Library {
    companion object { const val EVERY_MS = 20_000L }
    private val memoryKey = Held.newKey()
    private var latest: AppState? = null
    private var wroteAt = 0L

    init {
        dir.deleteRecursively(); check(dir.mkdirs()) { "No room for the holding store." }
        torrents.forEach { (id, bytes) -> spot(id).writeBytes(Held.seal(memoryKey, bytes)) }
    }

    private fun spot(id: String) = File(dir, MessageDigest.getInstance("SHA-256").digest(memoryKey + id.toByteArray()).take(16).joinToString("") { "%02x".format(it) })

    override fun load(): AppState = throw LibraryKey.Locked()
    @Synchronized override fun save(old: AppState?, new: AppState) { latest = new; if (System.nanoTime() / 1_000_000 - wroteAt >= EVERY_MS || wroteAt == 0L) sync() }

    /** Writes the newest totals now. */
    @Synchronized override fun sync() {
        val s = latest ?: return
        val plain = AppJson.encodeToString(AppState.serializer(), s).toByteArray()
        val a = AtomicFile(file); val o = a.startWrite()
        try { o.write(Held.seal(key, plain)); a.finishWrite(o) } catch (e: Throwable) { a.failWrite(o); throw e } finally { plain.fill(0) }
        latest = null; wroteAt = System.nanoTime() / 1_000_000
    }

    override fun get(kind: Blob, id: String): ByteArray? = if (kind != Blob.TORRENT) null else spot(id).takeIf { it.isFile }?.let { Held.open(memoryKey, it.readBytes()) }
    override fun put(kind: Blob, id: String, owner: String, data: ByteArray) = throw LibraryKey.Locked()
    override fun remove(kind: Blob, id: String) {}
    override fun removeOwned(kind: Blob, owner: String) {}
    override fun size() = 0L
    override fun check(): String? = null
    override fun close() { runCatching { sync() }; key.fill(0); memoryKey.fill(0); dir.deleteRecursively() }
}
