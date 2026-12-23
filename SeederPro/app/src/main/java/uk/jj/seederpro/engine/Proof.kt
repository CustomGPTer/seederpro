// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import org.libtorrent4j.Ed25519
import uk.jj.seederpro.security.Argon2
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64

/**
 * Release proof: a list of every file's SHA-256 checksum, signed with a key that belongs to the user. Anyone can
 * check that files really came from them and weren't changed. It uses two standard formats, so no special app is
 * needed: the list works with "sha256sum -c", and the signature with minisign (jedisct1.github.io/minisign).
 */
object Proof {
    class Pair2(val public: ByteArray, val secret: ByteArray)

    fun newSeed(): String = b64(Ed25519.createSeed())
    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun keys(seed: String): Pair2 = Ed25519.createKeypair(Base64.getDecoder().decode(seed)).let { Pair2(it.first, it.second) }
    private fun blake(b: ByteArray, n: Int = 64) = Argon2.Blake2b(n).apply { update(b) }.finish()
    private fun keyId(public: ByteArray) = blake(public, 8)

    /** The public key in minisign's form. This is what downloaders use to check. */
    fun publicKey(seed: String): String = keys(seed).public.let { b64("Ed".toByteArray() + keyId(it) + it) }
    /** A short form for people to compare by eye. */
    fun shortId(publicKey: String): String = Base64.getDecoder().decode(publicKey).copyOfRange(2, 10).joinToString("") { "%02X".format(it) }.chunked(4).joinToString(" ")

    fun sha256(i: InputStream, onBytes: (Int) -> Unit = {}, cancelled: () -> Boolean = { false }): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(256 * 1024)
        while (true) { if (cancelled()) throw InterruptedException("Cancelled"); val r = i.read(b); if (r < 0) break; d.update(b, 0, r); onBytes(r) }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /** One "checksum  path" line per file, with paths as they are inside the torrent. */
    fun sums(content: File, exclude: List<String>, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): String {
        val files = PathResolver.files(content, exclude); val total = files.sumOf { it.length() }.coerceAtLeast(1); var done = 0L
        return files.joinToString("") { f -> val path = if (content.isFile) f.name else content.name + "/" + f.relativeTo(content).path; f.inputStream().use { sha256(it, { n -> done += n; progress(done.toFloat() / total) }, cancelled) } + "  " + path + "\n" }
    }

    fun sign(sums: String, seed: String, note: String): String {
        val k = keys(seed); val id = keyId(k.public)
        val sig = Ed25519.sign(blake(sums.toByteArray()), k.public, k.secret)
        val trusted = note.replace('\n', ' ')
        val global = Ed25519.sign(sig + trusted.toByteArray(), k.public, k.secret)
        return "untrusted comment: signed release list, check it with minisign\n${b64("ED".toByteArray() + id + sig)}\ntrusted comment: $trusted\n${b64(global)}\n"
    }

    sealed class Check {
        data class Good(val key: String, val note: String) : Check()
        data class Bad(val why: String) : Check()
    }

    /** Checks a signature. [expected] is the publisher's public key, if the user has it. Otherwise only the list's own key id can be shown. */
    fun verify(sums: String, sig: String, publicKey: String): Check = runCatching {
        val pub = Base64.getDecoder().decode(publicKey.trim().lines().last().trim()); require(pub.size == 42 && pub[0] == 'E'.code.toByte())
        val l = sig.trim().lines(); val s = Base64.getDecoder().decode(l[1].trim()); require(s.size == 74)
        if (!s.copyOfRange(2, 10).contentEquals(pub.copyOfRange(2, 10))) return Check.Bad("It was signed with a different key.")
        val pk = pub.copyOfRange(10, 42); val body = s.copyOfRange(10, 74)
        val msg = if (s[1] == 'D'.code.toByte()) blake(sums.toByteArray()) else sums.toByteArray()
        if (!Ed25519.verify(body, msg, pk)) return Check.Bad("The list has been changed since it was signed.")
        val note = l[2].removePrefix("trusted comment: ")
        if (!Ed25519.verify(Base64.getDecoder().decode(l[3].trim()), body + note.toByteArray(), pk)) return Check.Bad("The note in the signature has been changed.")
        Check.Good(publicKey, note)
    }.getOrElse { Check.Bad("That isn't a signature Seeder Pro can read.") }

    data class FileCheck(val ok: Int, val changed: List<String>, val missing: List<String>)

    /** Compares files on the phone with a checksum list. [root] is the folder that holds them. */
    fun compare(sums: String, root: File, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): FileCheck {
        val lines = sums.lines().filter { it.length > 66 }.map { it.take(64) to it.substring(66) }
        var ok = 0; val changed = ArrayList<String>(); val missing = ArrayList<String>()
        lines.forEachIndexed { n, (h, p) ->
            val base = root.canonicalPath + File.separator
            val f = listOf(File(root, p), File(root, p.substringAfter('/', p))).firstOrNull { it.isFile && it.canonicalPath.startsWith(base) }
            if (f == null) missing += p else if (f.inputStream().use { sha256(it, {}, cancelled) } == h) ok++ else changed += p
            progress((n + 1f) / lines.size.coerceAtLeast(1))
        }
        return FileCheck(ok, changed, missing)
    }

    /** Both parts in one file inside the library: 4-byte length, the list, then the signature. */
    fun pack(sums: String, sig: String): ByteArray { val a = sums.toByteArray(); return ByteBuffer.allocate(4 + a.size).order(ByteOrder.BIG_ENDIAN).putInt(a.size).put(a).array() + sig.toByteArray() }
    fun unpack(b: ByteArray): Pair<String, String> { val n = ByteBuffer.wrap(b).int; return String(b, 4, n) to String(b, 4 + n, b.size - 4 - n) }
}
