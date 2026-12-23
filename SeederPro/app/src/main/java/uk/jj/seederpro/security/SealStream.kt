// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.security

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts a stream of any length in 1 MB chunks with AES-256-GCM, so big files never have to fit in memory.
 * Every file gets its own key (HMAC-SHA256 of the main key and a random salt). Each chunk's number, and
 * whether it is the last one, is part of its nonce, so chunks can't be reordered, dropped or cut short
 * without being noticed.
 *
 * Layout: "SPSEAL01", salt (16), then chunks of up to 1 MB + a 16-byte tag. The last chunk may be empty.
 */
object SealStream {
    val MAGIC = "SPSEAL01".toByteArray(Charsets.US_ASCII)
    const val CHUNK = 1 shl 20
    private const val TAG = 16

    class Damaged : IOException("This encrypted file is damaged or the key is wrong.")

    private fun fileKey(key: ByteArray, salt: ByteArray) = SecretKeySpec(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); update(MAGIC); doFinal(salt) }, "AES")
    private fun iv(n: Long, last: Boolean): ByteArray = ByteBuffer.allocate(12).putInt(if (last) 1 else 0).putLong(n).array()

    /** Size on disk of [plain] bytes once sealed. */
    fun sealedSize(plain: Long): Long = MAGIC.size + 16L + plain + TAG * ((plain - 1).coerceAtLeast(0) / CHUNK + 1)

    class Out(private val out: OutputStream, key: ByteArray, random: SecureRandom = SecureRandom()) : OutputStream() {
        private val buf = ByteArray(CHUNK); private var len = 0; private var n = 0L; private var closed = false
        private val k: SecretKeySpec
        init { val salt = ByteArray(16).also { random.nextBytes(it) }; k = fileKey(key, salt); out.write(MAGIC); out.write(salt) }

        private fun emit(last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv(n, last)))
            out.write(c.doFinal(buf, 0, len)); n++; len = 0
        }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, l: Int) {
            check(!closed)
            var o = off; var left = l
            while (left > 0) {
                if (len == CHUNK) emit(false)
                val t = minOf(left, CHUNK - len); System.arraycopy(b, o, buf, len, t); len += t; o += t; left -= t
            }
        }
        /** Writes the last chunk. Does not close the stream underneath. */
        fun finish() { if (closed) return; emit(true); closed = true; buf.fill(0); out.flush() }
        override fun flush() {}
        override fun close() { finish(); out.close() }
    }

    class In(private val src: InputStream, key: ByteArray) : InputStream() {
        private val k: SecretKeySpec
        private val raw = ByteArray(CHUNK + TAG + 1); private var have = 0
        private var plain = ByteArray(0); private var pos = 0; private var n = 0L; private var done = false
        init {
            val head = ByteArray(MAGIC.size + 16)
            var o = 0; while (o < head.size) { val r = src.read(head, o, head.size - o); if (r < 0) throw EOFException(); o += r }
            if (!head.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw Damaged()
            k = fileKey(key, head.copyOfRange(MAGIC.size, head.size))
        }

        /** Reads one more byte than a chunk so the last chunk can be told apart. */
        private fun next(): Boolean {
            if (done) return false
            while (have < raw.size) { val r = src.read(raw, have, raw.size - have); if (r < 0) break; have += r }
            val last = have < raw.size
            val size = if (last) have else CHUNK + TAG
            if (size < TAG) throw Damaged()
            plain = try {
                Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, iv(n, last))); doFinal(raw, 0, size) }
            } catch (_: AEADBadTagException) { throw Damaged() }
            n++; pos = 0; done = last
            if (!last) { raw[0] = raw[raw.size - 1]; have = 1 }
            return true
        }
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= plain.size) if (!next()) return -1
            val t = minOf(len, plain.size - pos); System.arraycopy(plain, pos, b, off, t); pos += t; return t
        }
        override fun close() { plain.fill(0); src.close() }
    }
}
