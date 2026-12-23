// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com. Based on DHT Crawler Pro.
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.security

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Seals small secrets with a key that cannot leave the phone (Android Keystore, in the security chip where there is one). */
interface DeviceSeal {
    fun seal(data: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
    fun forget()
}

class AndroidSeal(private val alias: String) : DeviceSeal {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "The device key for this library is not available." }
        fun spec(strongBox: Boolean) = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
            .setRandomizedEncryptionRequired(true).setIsStrongBoxBacked(strongBox).build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        return try { generator.init(spec(true)); generator.generateKey() } catch (_: StrongBoxUnavailableException) { generator.init(spec(false)); generator.generateKey() }
    }

    override fun seal(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(true)) }
        val iv = c.iv; require(iv.size == 12)
        return iv + c.doFinal(data)
    }

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > 28) { "Sealed key is damaged" }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, sealed.copyOfRange(0, 12))) }
        return c.doFinal(sealed.copyOfRange(12, sealed.size))
    }

    override fun forget() { val ks = store(); if (ks.containsAlias(alias)) ks.deleteEntry(alias); check(!ks.containsAlias(alias)) }
}

/**
 * Limits on wrong PINs and passwords, the same rules as DHT Crawler Pro and the Torus File Manager vault.
 * Waits grow with each wrong password and are timed with the phone's monotonic clock, which the user
 * cannot change. A restart does not shorten a wait: after a new boot the wait starts again in full.
 */
class PasswordGuard(private val file: File, private val elapsed: () -> Long, private val bootId: () -> Long) {
    class LockedOut(val remainingMs: Long) : IllegalStateException("Too many wrong tries. Wait ${describe(remainingMs)}.")
    class Erased : IllegalStateException("Too many wrong tries. The library has been erased, as set in Settings.")

    companion object {
        const val ERASE_AFTER = 10
        fun waitFor(failures: Int): Long = when {
            failures <= 3 -> 0L
            failures == 4 -> 30_000L
            failures == 5 -> 60_000L
            failures == 6 -> 5 * 60_000L
            failures == 7 -> 15 * 60_000L
            failures == 8 -> 30 * 60_000L
            failures == 9 -> 60 * 60_000L
            else -> 3 * 60 * 60_000L
        }

        fun describe(ms: Long): String {
            val s = ((ms + 999) / 1000).coerceAtLeast(1)
            return when {
                s < 60 -> if (s == 1L) "1 second" else "$s seconds"
                s < 3600 -> { val m = (s + 59) / 60; if (m == 1L) "1 minute" else "$m minutes" }
                else -> { val h = s / 3600; val m = (s % 3600 + 59) / 60; (if (h == 1L) "1 hour" else "$h hours") + if (m > 0) " $m minutes" else "" }
            }
        }
    }

    private data class State(val failures: Int, val waitMs: Long, val start: Long, val boot: Long, val erase: Boolean)

    private fun read(): State = runCatching {
        val m = file.readLines(Charsets.UTF_8).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        require(m["v"] == "1")
        State(m.getValue("failures").toInt(), m.getValue("waitMs").toLong(), m.getValue("start").toLong(), m.getValue("boot").toLong(), m.getValue("erase").toBoolean())
    }.getOrElse {
        // A damaged record must never relax the limits: treat it as the longest wait.
        if (file.exists()) State(ERASE_AFTER - 1, waitFor(ERASE_AFTER), elapsed(), bootId(), false).also { runCatching { write(it) } } else State(0, 0, 0, -1, false)
    }

    private fun write(s: State) {
        file.parentFile?.mkdirs()
        val part = File(file.parentFile, "${file.name}-${UUID.randomUUID()}.partial")
        try {
            FileOutputStream(part).use { it.write("v=1\nfailures=${s.failures}\nwaitMs=${s.waitMs}\nstart=${s.start}\nboot=${s.boot}\nerase=${s.erase}\n".toByteArray(Charsets.UTF_8)); it.fd.sync() }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { part.delete() }
    }

    @get:Synchronized val failures: Int get() = read().failures
    @get:Synchronized val eraseEnabled: Boolean get() = read().erase
    @Synchronized fun setErase(on: Boolean) { write(read().copy(erase = on)) }

    @Synchronized fun remaining(): Long {
        val s = read(); if (s.waitMs <= 0) return 0
        val now = elapsed(); val boot = bootId()
        if (boot != s.boot || now < s.start) { write(s.copy(start = now, boot = boot)); return s.waitMs }
        return (s.waitMs - (now - s.start)).coerceAtLeast(0)
    }

    @Synchronized fun check() { val r = remaining(); if (r > 0) throw LockedOut(r) }

    /** Records a wrong password. Returns true when the library must now be erased. */
    @Synchronized fun failed(): Boolean {
        val s = read(); val n = s.failures + 1
        write(State(n, waitFor(n), elapsed(), bootId(), s.erase))
        return s.erase && n >= ERASE_AFTER
    }

    @Synchronized fun succeeded() { val s = read(); if (s.failures != 0 || s.waitMs != 0L) write(State(0, 0, 0, -1, s.erase)) }
    @Synchronized fun resetAfterErase() { write(State(0, 0, 0, -1, read().erase)) }
}

/**
 * The library's encryption key.
 *
 * The library (torrents, listings, logins, settings) is always encrypted with SQLCipher (AES-256) under a
 * random 256-bit key. That key is stored in library.key, sealed with Android Keystore, so the library
 * cannot be read on any other device. With the optional PIN or password on, the key is first wrapped with a
 * key derived from it by Argon2id (64 MB, 3 passes), so the library cannot be opened until the
 * PIN or password (or enrolled fingerprint or face) is given.
 *
 * File layout: "SPROKEY1", mode byte (0 = phone only, 1 = password, 2 = PIN), then a sealed blob.
 */
object LibraryKey {
    class Locked : IllegalStateException("The library is locked.")
    class KeyLost(cause: Throwable?) : IllegalStateException("The library's key can't be read right now. Restart the phone and try again before thinking about a reset.", cause)
    class EraseFailed : IllegalStateException("The erase could not be confirmed. The library stays locked. Try again.")
    class WrongPassword(pin: Boolean, val waitMs: Long) : IllegalArgumentException("That ${if (pin) "PIN" else "password"} isn't right." + if (waitMs > 0) " Too many wrong tries: wait ${PasswordGuard.describe(waitMs)}." else "")
    class NotEnoughMemory : IOException("Not enough free memory to check the password. Close other apps and try again.")

    const val MIN_PASSWORD = 8
    const val MAX_PASSWORD = 64
    val PIN_LENGTH = 4..12
    private val MAGIC = "SPROKEY1".toByteArray(Charsets.US_ASCII)
    private const val DEVICE: Byte = 0
    private const val PASSWORD: Byte = 1
    private const val PIN: Byte = 2

    /** Argon2id: 64 MB and 3 passes, or 32 MB and 4 passes on a phone short of memory. */
    var kdfChoices = listOf(Argon2.Params(65536, 3, 1), Argon2.Params(32768, 4, 1))
    /** Replaced in tests. */
    var seal: DeviceSeal = AndroidSeal("seederpro-library-v1")
    var guardFactory: (Context) -> PasswordGuard = { c ->
        PasswordGuard(File(c.filesDir, "library-guard"), { SystemClock.elapsedRealtime() }, {
            runCatching { android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1).toLong() }.getOrDefault(-1L)
        })
    }

    private val random = SecureRandom()
    @Volatile private var dek: ByteArray? = null
    @Volatile private var erasing = false
    private val credentials = Any()

    val isOpen get() = dek != null
    fun guard(c: Context) = guardFactory(c)

    private fun file(c: Context) = File(c.filesDir, "library.key")
    private fun eraseMarker(c: Context) = File(c.filesDir, "library-erasing")
    fun databaseFiles(c: Context): List<File> { val db = c.getDatabasePath(DB_NAME); return listOf("", "-wal", "-shm", "-journal").map { File(db.path + it) } }
    const val DB_NAME = "library.db"

    private fun readFile(c: Context): ByteArray? {
        try {
            if (erasing || eraseMarker(c).exists()) throw KeyLost(null)
            val f = file(c)
            if (!f.isFile) {
                // A missing key is never permission to destroy data or make a replacement key.
                if (f.exists() || databaseFiles(c).any { it.exists() }) throw KeyLost(null)
                return null
            }
            if (f.length() !in 38L..4096L) throw KeyLost(null)
            val b = f.readBytes()
            if (b.size < MAGIC.size + 1 + 29 || !b.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) || mode(b) !in DEVICE..PIN) throw KeyLost(null)
            return b
        } catch (e: KeyLost) { throw e } catch (e: Exception) { throw KeyLost(e) }
    }

    private fun mode(b: ByteArray) = b[MAGIC.size]
    private fun body(b: ByteArray) = b.copyOfRange(MAGIC.size + 1, b.size)

    private fun write(c: Context, mode: Byte, sealed: ByteArray) {
        val f = file(c); val part = File(c.filesDir, "library.key-${UUID.randomUUID()}.partial")
        try {
            FileOutputStream(part).use { it.write(MAGIC + byteArrayOf(mode) + sealed); it.fd.sync() }
            Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { part.delete() }
    }

    /** Fails closed: if the key file can't be read the app behaves as locked. */
    fun passwordOn(c: Context): Boolean = try { readFile(c)?.let { mode(it) != DEVICE } ?: false } catch (_: Exception) { true }
    /** True when the lock is a PIN rather than a password. */
    fun usesPin(c: Context): Boolean = try { readFile(c)?.let { mode(it) == PIN } ?: false } catch (_: Exception) { false }
    /** What's wrong with a new PIN or password, or null if it can be used. */
    fun problem(secret: CharArray, pin: Boolean): String? = when {
        pin && secret.any { it !in '0'..'9' } -> "A PIN is numbers only."
        pin && secret.size !in PIN_LENGTH -> "Use ${PIN_LENGTH.first} to ${PIN_LENGTH.last} numbers."
        !pin && secret.size !in MIN_PASSWORD..MAX_PASSWORD -> "Use $MIN_PASSWORD to $MAX_PASSWORD characters."
        !pin && secret.all { it.isWhitespace() } -> "Use letters, numbers or symbols, not only spaces."
        else -> null
    }
    /** True when the key file is damaged or an erase was interrupted, so only a reset can help. */
    fun recoveryNeeded(c: Context): Boolean = try { readFile(c); false } catch (_: Exception) { true }

    @Synchronized private fun openWith(k: ByteArray) { require(k.size == 32); dek?.fill(0); dek = k.clone(); k.fill(0) }

    /** Opens the key when no password is set, making one for an empty, new installation. Never replaces an existing key. */
    @Synchronized fun ensure(c: Context) {
        if (erasing) throw Locked()
        if (dek != null) return
        val b = readFile(c)
        if (b == null) {
            val k = ByteArray(32).also { random.nextBytes(it) }
            try { write(c, DEVICE, seal.seal(k)); openWith(k.clone()) } catch (e: Exception) { throw KeyLost(e) } finally { k.fill(0) }
        } else {
            if (mode(b) != DEVICE) throw Locked()
            val k = try { seal.open(body(b)) } catch (e: Exception) { throw KeyLost(e) }
            if (k.size != 32) { k.fill(0); throw KeyLost(null) }
            openWith(k)
        }
    }

    /** The database key in SQLCipher's raw-key form, so no slow passphrase step is needed. */
    fun sqlKey(): ByteArray {
        val k = copy(); val hex = "0123456789abcdef".toByteArray(); val o = ByteArray(67); o[0] = 'x'.code.toByte(); o[1] = '\''.code.toByte(); o[66] = o[1]
        try { k.forEachIndexed { i, b -> val v = b.toInt() and 255; o[2 + 2 * i] = hex[v ushr 4]; o[3 + 2 * i] = hex[v and 15] }; return o } finally { k.fill(0) }
    }

    /** A separate key for one purpose (for example encrypted copies), derived from the library key. */
    fun subKey(label: String): ByteArray {
        val k = copy()
        try { return Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal("seederpro:$label:v1".toByteArray(Charsets.UTF_8)) } } finally { k.fill(0) }
    }

    @Synchronized internal fun copy(): ByteArray = if (erasing) throw Locked() else dek?.clone() ?: throw Locked()

    private fun portable(c: Context): ByteArray {
        val b = readFile(c) ?: throw KeyLost(null)
        require(mode(b) != DEVICE) { "No PIN or password is set" }
        return try { seal.open(body(b)) } catch (e: Exception) { throw KeyLost(e) }
    }

    /** Checks a password against the stored key, applying the wrong-password limits. Returns the key. */
    private fun checkPassword(c: Context, password: CharArray, onErase: () -> Unit): ByteArray {
        val guard = guard(c)
        try {
            guard.check()
            val pin = usesPin(c)
            // too short to be right: said straight away, without using up a try
            if (password.size < if (pin) PIN_LENGTH.first else MIN_PASSWORD) throw IllegalArgumentException(if (pin) "PINs have at least ${PIN_LENGTH.first} numbers." else "Passwords have at least $MIN_PASSWORD characters.")
            val portable = portable(c)
            val k = try { KeyWrap.unwrap(portable, password) } catch (e: NotEnoughMemory) { throw e } catch (_: BadPaddingException) {
                if (guard.failed()) { onErase(); throw PasswordGuard.Erased() }
                throw WrongPassword(pin, guard.remaining())
            } catch (e: Exception) { throw KeyLost(e) } finally { portable.fill(0) }
            try { guard.succeeded(); return k } catch (e: Exception) { k.fill(0); throw e }
        } finally { password.fill('\u0000') }
    }

    /** Unlocks with the password. [onErase] is called if this was the tenth wrong password and erasing is switched on. */
    fun unlock(c: Context, password: CharArray, onErase: () -> Unit) = synchronized(credentials) { openWith(checkPassword(c, password, onErase)) }

    /** Unlocks with a key supplied by a successful fingerprint or face check. */
    fun unlockWith(c: Context, k: ByteArray) = synchronized(credentials) {
        try {
            require(k.size == 32)
            portable(c).let { probe -> try { require(probe.size == KeyWrap.SIZE) } finally { probe.fill(0) } }
            guard(c).succeeded()
            openWith(k.clone())
        } finally { k.fill(0) }
    }

    fun setPassword(c: Context, new: CharArray, pin: Boolean) = synchronized(credentials) {
        try {
            problem(new, pin)?.let { throw IllegalArgumentException(it) }
            check(!passwordOn(c)) { "A lock is already on." }
            store(c, new, pin)
        } finally { new.fill('\u0000') }
    }

    /** Can also switch between a PIN and a password. */
    fun changePassword(c: Context, old: CharArray, new: CharArray, pin: Boolean, onErase: () -> Unit) = synchronized(credentials) {
        try {
            problem(new, pin)?.let { throw IllegalArgumentException(it) }
            checkPassword(c, old, onErase).fill(0)
            store(c, new, pin)
        } finally { old.fill('\u0000'); new.fill('\u0000') }
    }

    private fun store(c: Context, new: CharArray, pin: Boolean) {
        val k = copy()
        try { write(c, if (pin) PIN else PASSWORD, seal.seal(KeyWrap.wrap(k, new, kdfChoices, random))) } finally { k.fill(0) }
        guard(c).succeeded()
    }

    fun removePassword(c: Context, current: CharArray, onErase: () -> Unit) = synchronized(credentials) {
        val k = checkPassword(c, current, onErase)
        try { write(c, DEVICE, seal.seal(k)); Biometrics.forget(c) } finally { k.fill(0) }
    }

    /** Wipes the key from memory. */
    @Synchronized fun close() { dek?.fill(0); dek = null }

    /**
     * Destroys the key and everything it protects. [wipe] deletes the data and says whether it all went.
     * A marker file stops a half-erased library from opening again if the phone dies part-way.
     */
    fun erase(c: Context, wipe: () -> Boolean) = synchronized(credentials) {
        val marker = eraseMarker(c)
        synchronized(this) {
            if (erasing) throw Locked()
            try { FileOutputStream(marker).use { it.write(1); it.fd.sync() } } catch (_: Exception) { throw EraseFailed() }
            erasing = true
        }
        try {
            var ok = true
            fun step(action: () -> Boolean) { try { if (!action()) ok = false } catch (_: Exception) { ok = false } }
            close()
            step(wipe)
            step { databaseFiles(c).map { gone(it) }.all { it } }
            step { gone(file(c)) }
            step { seal.forget(); true }
            step { Biometrics.forget(c) }
            step { (c.filesDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".partial") }.map { gone(it) }.all { it } }
            step { guard(c).resetAfterErase(); true }
            if (!ok || !gone(marker)) throw EraseFailed()
        } finally { synchronized(this) { erasing = false } }
    }

    private fun gone(f: File) = !f.exists() || (f.delete() && !f.exists())
}

/** Password wrapping of the library key: Argon2id + AES-256-GCM. No Android code, so it is tested off the phone. */
object KeyWrap {
    private const val HEADER = 28
    const val SIZE = HEADER + 12 + 48

    fun argon(password: CharArray, salt: ByteArray, p: Argon2.Params): ByteArray {
        val bb = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(password)); val pw = ByteArray(bb.remaining()).also { bb.get(it) }
        try { return Argon2.hash(pw, salt, p, 32) } catch (_: OutOfMemoryError) { throw LibraryKey.NotEnoughMemory() } finally { pw.fill(0); if (bb.hasArray()) bb.array().fill(0) }
    }

    fun header(salt: ByteArray, p: Argon2.Params): ByteArray = salt + ByteBuffer.allocate(12).putInt(p.memoryKb).putInt(p.iterations).putInt(p.parallelism).array()

    /** Reads the Argon2 settings from a header, refusing any that are out of range. */
    fun params(header: ByteArray): Argon2.Params {
        val b = ByteBuffer.wrap(header, 16, 12); val m = b.int; val t = b.int; val l = b.int
        require(m in 8192..1_048_576 && t in 1..10 && l in 1..4) { "Unsupported key settings" }
        return Argon2.Params(m, t, l)
    }

    private fun aad(header: ByteArray) = ("seederpro-key-v1:" + header.joinToString("") { "%02x".format(it) }).toByteArray(Charsets.UTF_8)

    fun wrap(k: ByteArray, password: CharArray, choices: List<Argon2.Params>, random: SecureRandom): ByteArray {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        for (p in choices) {
            val w = try { argon(password, salt, p) } catch (_: LibraryKey.NotEnoughMemory) { System.gc(); continue }
            try {
                val header = header(salt, p)
                val c = Cipher.getInstance("AES/GCM/NoPadding"); val iv = ByteArray(12).also { random.nextBytes(it) }
                c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(w, "AES"), GCMParameterSpec(128, iv)); c.updateAAD(aad(header))
                return header + iv + c.doFinal(k)
            } finally { w.fill(0) }
        }
        throw LibraryKey.NotEnoughMemory()
    }

    /** Opens a password blob. Throws [LibraryKey.NotEnoughMemory], or a BadPaddingException for a wrong password. */
    fun unwrap(portable: ByteArray, password: CharArray): ByteArray {
        require(portable.size == SIZE) { "Key record is damaged" }
        val header = portable.copyOfRange(0, HEADER)
        val w = argon(password, header.copyOfRange(0, 16), params(header))
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(w, "AES"), GCMParameterSpec(128, portable.copyOfRange(HEADER, HEADER + 12))); c.updateAAD(aad(header))
            val k = c.doFinal(portable.copyOfRange(HEADER + 12, portable.size)); require(k.size == 32); return k
        } finally { w.fill(0) }
    }
}
