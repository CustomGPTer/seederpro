// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import java.io.ByteArrayOutputStream

/** Just enough bencoding to edit a .torrent's top level and info dictionary without touching any other byte. */
object Bencode {
    /** Index just past the value that starts at [i]. */
    fun skip(b: ByteArray, i: Int, depth: Int = 0): Int {
        require(i < b.size && depth < 100) { "Not a valid .torrent" }
        return when (b[i].toInt().toChar()) {
            'i' -> { var j = i + 1; while (b[j].toInt().toChar() != 'e') j++; j + 1 }
            'l', 'd' -> { var j = i + 1; while (b[j].toInt().toChar() != 'e') j = skip(b, j, depth + 1); j + 1 }
            in '0'..'9' -> { val (s, n) = text(b, i); require(n in 0..(b.size - s)) { "Not a valid .torrent" }; s + n }
            else -> throw IllegalArgumentException("Not a valid .torrent")
        }
    }

    private fun text(b: ByteArray, i: Int): Pair<Int, Int> { var j = i; var n = 0L; while (b[j].toInt().toChar() != ':') { n = n * 10 + (b[j] - '0'.code.toByte()); require(n < Int.MAX_VALUE); j++ }; return j + 1 to n.toInt() }

    /** The raw values of the dictionary that starts at [at], in order. */
    fun entries(b: ByteArray, at: Int = 0): LinkedHashMap<String, ByteArray> {
        require(b.isNotEmpty() && b[at].toInt().toChar() == 'd') { "Not a valid .torrent" }
        val out = LinkedHashMap<String, ByteArray>(); var i = at + 1
        while (b[i].toInt().toChar() != 'e') {
            val (s, n) = text(b, i); val k = String(b, s, n, Charsets.ISO_8859_1); val v = s + n; val e = skip(b, v)
            out[k] = b.copyOfRange(v, e); i = e
        }
        return out
    }

    /** The raw values in a list. */
    fun items(b: ByteArray): List<ByteArray> {
        require(b.isNotEmpty() && b[0].toInt().toChar() == 'l') { "Not a valid .torrent" }
        val out = ArrayList<ByteArray>(); var i = 1
        while (b[i].toInt().toChar() != 'e') { val e = skip(b, i); out += b.copyOfRange(i, e); i = e }
        return out
    }

    /** The text in a raw string value. */
    fun text(b: ByteArray): String { val (s, n) = text(b, 0); return String(b, s, n, Charsets.UTF_8) }

    fun dict(m: Map<String, ByteArray>): ByteArray {
        val o = ByteArrayOutputStream(); o.write('d'.code)
        m.toSortedMap().forEach { (k, v) -> o.write(string(k, Charsets.ISO_8859_1)); o.write(v) }
        o.write('e'.code); return o.toByteArray()
    }

    fun string(s: String, cs: java.nio.charset.Charset = Charsets.UTF_8): ByteArray { val b = s.toByteArray(cs); return "${b.size}:".toByteArray() + b }
}
