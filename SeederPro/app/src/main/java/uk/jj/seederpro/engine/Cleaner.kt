// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Finds and removes personal details hidden inside photos, videos and documents: where a photo was taken,
 * people's names, and camera serial numbers. Only ever changes Seeder Pro's own copies, never originals.
 * Pictures, sound and text are untouched: only the hidden details go.
 */
object Cleaner {
    enum class Kind(val label: String, val many: String) { PLACE("where it was taken", "where they were taken"), PERSON("a person's name", "people's names"), SERIAL("a camera's serial number", "camera serial numbers") }
    data class Finding(val name: String, val kinds: Set<Kind>)

    private val JPEG = setOf("jpg", "jpeg", "jpe", "jfif")
    private val HEIF = setOf("heic", "heif", "avif")
    private val MOVIE = setOf("mp4", "mov", "m4v", "3gp", "3g2")
    private val OFFICE = setOf("docx", "docm", "dotx", "xlsx", "xlsm", "pptx", "pptm", "ppsx")
    private val ODF = setOf("odt", "ods", "odp", "odg", "ott")
    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    /** Whether this kind of file can hold details that Seeder Pro knows how to find. */
    fun handles(name: String) = ext(name).let { it in JPEG || it in HEIF || it in MOVIE || it in OFFICE || it in ODF || it == "png" || it == "webp" || it == "pdf" || it == "tif" || it == "tiff" || it == "dng" }

    /** Random access to a file, or to something Android lent us. */
    class Src(private val ch: FileChannel) {
        val size: Long = ch.size()
        fun bytes(pos: Long, len: Int): ByteArray {
            val n = minOf(len.toLong(), (size - pos).coerceAtLeast(0)).toInt(); val b = ByteBuffer.allocate(n)
            var p = pos; while (b.hasRemaining()) { val r = ch.read(b, p); if (r <= 0) break; p += r }
            return if (b.hasRemaining()) b.array().copyOf(b.position()) else b.array()
        }
        val channel get() = ch
    }

    /** What [name] gives away, or an empty set. Never throws: a file that can't be understood is treated as having nothing found. */
    fun inspect(name: String, ch: FileChannel): Set<Kind> = runCatching {
        val s = Src(ch); val e = ext(name)
        when {
            e in JPEG -> jpeg(s)
            e == "png" -> png(s)
            e == "webp" -> webp(s)
            e in HEIF -> heif(s).flatMap { it.kinds }.toSet()
            e == "tif" || e == "tiff" || e == "dng" -> Tiff.kinds(s.bytes(0, 4 shl 20))
            e in MOVIE -> movie(s).flatMap { it.kinds }.toSet()
            e == "pdf" -> if (pdf(s).isEmpty()) emptySet() else setOf(Kind.PERSON)
            e in OFFICE || e in ODF -> office(java.nio.channels.Channels.newInputStream(ch.position(0)))
            else -> emptySet()
        }
    }.getOrDefault(emptySet())

    fun inspect(f: File): Set<Kind> = if (!handles(f.name)) emptySet() else runCatching { RandomAccessFile(f, "r").use { inspect(f.name, it.channel) } }.getOrDefault(emptySet())

    /** Removes what was found from [f], keeping its modification date. Returns false if something is still there afterwards. */
    fun clean(f: File): Boolean {
        if (inspect(f).isEmpty()) return true
        val date = f.lastModified(); val e = ext(f.name)
        runCatching {
            when {
                e in JPEG -> rewrite(f) { cleanJpeg(it) }
                e == "png" -> rewrite(f) { cleanPng(it) }
                e == "webp" -> rewrite(f) { cleanWebp(it) }
                e in HEIF -> inPlace(f) { s, w -> heif(s).forEach { r -> w(r.at, r.with) } }
                e == "tif" || e == "tiff" || e == "dng" -> inPlace(f) { s, w -> val b = s.bytes(0, 4 shl 20); Tiff.blank(b); w(0, b) }
                e in MOVIE -> inPlace(f) { s, w -> movie(s).forEach { r -> w(r.at, r.with) } }
                e == "pdf" -> inPlace(f) { s, w -> pdf(s).forEach { r -> w(r.at, r.with) } }
                e in OFFICE || e in ODF -> cleanOffice(f)
            }
        }
        f.setLastModified(date)
        return inspect(f).isEmpty()
    }

    /** A same-length replacement for part of a file. */
    class Patch(val at: Long, val with: ByteArray, val kinds: Set<Kind>)

    private fun inPlace(f: File, work: (Src, (Long, ByteArray) -> Unit) -> Unit) = RandomAccessFile(f, "rw").use { r ->
        val todo = ArrayList<Pair<Long, ByteArray>>(); work(Src(r.channel)) { a, b -> todo += a to b }
        todo.forEach { (a, b) -> r.seek(a); r.write(b) }
    }
    private fun rewrite(f: File, work: (ByteArray) -> ByteArray) {
        require(f.length() < 256L shl 20) { "Too big" }
        val t = File(f.parentFile, f.name + ".part"); try { t.writeBytes(work(f.readBytes())); check(t.renameTo(f)) } finally { t.delete() }
    }

    // ---- photos ----

    private const val EXIF = "Exif\u0000\u0000"
    private const val XMP = "http://ns.adobe.com/xap/1.0/\u0000"
    private fun ByteArray.has(s: String, at: Int = 0) = at >= 0 && at + s.length <= size && s.indices.all { this[at + it] == s[it].code.toByte() }
    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i + 1].toInt() and 255)
    private fun u32(b: ByteArray, i: Int) = (u16(b, i).toLong() shl 16) or u16(b, i + 2).toLong()

    private fun xmpKinds(x: String): Set<Kind> = buildSet {
        if (Regex("GPSL(at|ong)itude").containsMatchIn(x) || Regex("photoshop:City|Iptc4xmpCore:Location").containsMatchIn(x)) add(Kind.PLACE)
        if (Regex("<dc:creator>.*?<rdf:li[^>]*>\\s*[^<\\s]", RegexOption.DOT_MATCHES_ALL).containsMatchIn(x) || Regex("(photoshop:AuthorsPosition|aux:OwnerName|xmpRights:Owner)=?\"?[^\"<>]").containsMatchIn(x)) add(Kind.PERSON)
        if (Regex("aux:SerialNumber|BodySerialNumber").containsMatchIn(x)) add(Kind.SERIAL)
    }

    private fun jpeg(s: Src): Set<Kind> {
        val out = HashSet<Kind>(); var p = 2L
        if (s.bytes(0, 2).let { it.size < 2 || u16(it, 0) != 0xFFD8 }) return out
        while (p + 4 <= s.size) {
            val h = s.bytes(p, 4); if (h.size < 4 || h[0] != 0xFF.toByte()) break
            val m = h[1].toInt() and 255; if (m == 0xDA || m == 0xD9) break
            if (m == 0xFF) { p++; continue }
            val len = u16(h, 2)
            if (m == 0xE1 || m == 0xED) {
                val b = s.bytes(p + 4, len - 2)
                if (b.has(EXIF)) out += Tiff.kinds(b.copyOfRange(6, b.size))
                else if (b.has(XMP)) out += xmpKinds(String(b, Charsets.UTF_8))
                else if (m == 0xED) out += iptc(b)
            }
            p += 2 + len
        }
        return out
    }

    /** Old-style newspaper tags: record 2, field 80 is the author, 90 and 92 the place. */
    private fun iptc(b: ByteArray): Set<Kind> = buildSet {
        for (i in 0 until b.size - 5) if (b[i] == 0x1C.toByte() && b[i + 1] == 2.toByte() && u16(b, i + 3) in 1..256) when (b[i + 2].toInt()) { 80 -> add(Kind.PERSON); 90, 92 -> add(Kind.PLACE) }
    }

    private fun cleanJpeg(b: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(b.size); o.write(b, 0, 2); var p = 2; var turned = 1
        while (p + 4 <= b.size && b[p] == 0xFF.toByte()) {
            val m = b[p + 1].toInt() and 255
            if (m == 0xFF) { p++; continue }
            if (m == 0xDA || m == 0xD9) break
            val end = p + 2 + u16(b, p + 2)
            val drop = when {
                m == 0xE1 && b.has(EXIF, p + 4) -> { turned = Tiff.orientation(b.copyOfRange(p + 10, end)); if (turned in 2..8) { val t = Tiff.only(turned); o.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte())); (t.size + 8).let { o.write(it shr 8); o.write(it) }; o.write(EXIF.toByteArray(Charsets.ISO_8859_1)); o.write(t) }; true }
                m == 0xE1 || m == 0xED || m == 0xFE -> true
                else -> false
            }
            if (!drop) o.write(b, p, end - p)
            p = end
        }
        // the picture itself, up to its end marker; a hidden "motion photo" video after it is left out
        var q = p
        while (q + 1 < b.size) {
            if (b[q] != 0xFF.toByte()) { q++; continue }
            val m = b[q + 1].toInt() and 255
            if (m == 0xD9) { q += 2; break }
            q += if (m == 0 || m in 0xD0..0xD7) 2 else if (m == 0xFF) 1 else if (q + 3 < b.size) 2 + u16(b, q + 2) else 2
        }
        val rest = b.copyOfRange(minOf(q, b.size), b.size)
        o.write(b, p, minOf(q, b.size) - p)
        if (rest.isNotEmpty() && String(rest, 0, minOf(rest.size, 4096), Charsets.ISO_8859_1).let { "ftyp" !in it && "Motion" !in it }) o.write(rest)
        return o.toByteArray()
    }

    private fun png(s: Src): Set<Kind> {
        val out = HashSet<Kind>(); var p = 8L
        while (p + 12 <= s.size) {
            val h = s.bytes(p, 8); val len = u32(h, 0); val t = String(h, 4, 4, Charsets.ISO_8859_1)
            if (t == "eXIf") out += Tiff.kinds(s.bytes(p + 8, len.toInt()))
            if ((t == "tEXt" || t == "iTXt") && len < 8 shl 20) { val b = String(s.bytes(p + 8, len.toInt()), Charsets.UTF_8); val k = b.substringBefore('\u0000'); if (k.equals("Author", true) || k.equals("Artist", true)) out += Kind.PERSON; if ("xmp" in k.lowercase()) out += xmpKinds(b) }
            if (t == "IEND") break
            p += 12 + len
        }
        return out
    }

    private fun cleanPng(b: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(b.size); o.write(b, 0, 8); var p = 8
        while (p + 12 <= b.size) {
            val len = u32(b, p).toInt(); val t = String(b, p + 4, 4, Charsets.ISO_8859_1); val end = p + 12 + len
            if (t == "eXIf") { val turned = Tiff.orientation(b.copyOfRange(p + 8, p + 8 + len)); if (turned in 2..8) { val d = "eXIf".toByteArray() + Tiff.only(turned); o.write(ByteBuffer.allocate(4).putInt(d.size - 4).array()); o.write(d); o.write(ByteBuffer.allocate(4).putInt(CRC32().apply { update(d) }.value.toInt()).array()) } }
            else if (t !in setOf("tEXt", "iTXt", "zTXt", "tIME")) o.write(b, p, end - p)
            p = end; if (t == "IEND") break
        }
        return o.toByteArray()
    }

    private fun le32(b: ByteArray, i: Int) = ByteBuffer.wrap(b, i, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

    private fun webp(s: Src): Set<Kind> {
        val out = HashSet<Kind>(); var p = 12L
        while (p + 8 <= s.size) {
            val h = s.bytes(p, 8); val len = le32(h, 4); val t = String(h, 0, 4, Charsets.ISO_8859_1)
            if (t == "EXIF") { val b = s.bytes(p + 8, len.toInt()); out += Tiff.kinds(if (b.has(EXIF)) b.copyOfRange(6, b.size) else b) }
            if (t == "XMP ") out += xmpKinds(String(s.bytes(p + 8, len.toInt()), Charsets.UTF_8))
            p += 8 + len + (len and 1)
        }
        return out
    }

    private fun cleanWebp(b: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(b.size); o.write(b, 0, 12); var p = 12; var turned = 1
        run { var q = 12; while (q + 8 <= b.size) { val len = le32(b, q + 4).toInt(); if (len < 0 || q + 8L + len > b.size) break; if (String(b, q, 4, Charsets.ISO_8859_1) == "EXIF") { val x = b.copyOfRange(q + 8, q + 8 + len); turned = Tiff.orientation(if (x.has(EXIF)) x.copyOfRange(6, x.size) else x) }; q += 8 + len + (len and 1) } }
        while (p + 8 <= b.size) {
            val len = le32(b, p + 4).toInt(); val t = String(b, p, 4, Charsets.ISO_8859_1); val end = minOf(b.size, p + 8 + len + (len and 1))
            if (t == "VP8X") { val c = b.copyOfRange(p, end); c[8] = (c[8].toInt() and (if (turned in 2..8) 0b11111011 else 0b11110011)).toByte(); o.write(c) }
            else if (t == "EXIF" && turned in 2..8) { val d = Tiff.only(turned); o.write("EXIF".toByteArray()); o.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(d.size).array()); o.write(d) }
            else if (t != "EXIF" && t != "XMP ") o.write(b, p, end - p)
            p = end
        }
        val r = o.toByteArray(); ByteBuffer.wrap(r, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(r.size - 8); return r
    }

    // ---- boxes (HEIC, MP4, MOV) ----

    private class Box(val type: String, val at: Long, val body: Long, val end: Long)

    private fun boxes(s: Src, from: Long, to: Long): List<Box> {
        val out = ArrayList<Box>(); var p = from
        while (p + 8 <= to && out.size < 10_000) {
            val h = s.bytes(p, 16); if (h.size < 8) break
            var len = u32(h, 0); val t = String(h, 4, 4, Charsets.ISO_8859_1); var head = 8
            if (len == 1L && h.size == 16) { len = (u32(h, 8) shl 32) or u32(h, 12); head = 16 } else if (len == 0L) len = to - p
            if (len < head || p + len > to) break
            out += Box(t, p, p + head, p + len); p += len
        }
        return out
    }
    private fun Src.kids(b: Box, skip: Int = 0) = boxes(this, b.body + skip, b.end)

    private fun heif(s: Src): List<Patch> {
        val meta = boxes(s, 0, s.size).firstOrNull { it.type == "meta" } ?: return emptyList()
        val kids = s.kids(meta, 4)
        val iinf = kids.firstOrNull { it.type == "iinf" } ?: return emptyList()
        val iloc = kids.firstOrNull { it.type == "iloc" } ?: return emptyList()
        val wanted = HashMap<Long, String>()
        val v = s.bytes(iinf.body, 1)[0].toInt()
        s.kids(iinf, if (v == 0) 6 else 8).filter { it.type == "infe" }.forEach { e ->
            val b = s.bytes(e.body, minOf(64, (e.end - e.body).toInt())); val ver = b[0].toInt()
            if (ver >= 2) { val wide = ver == 3; val id = if (wide) u32(b, 4) else u16(b, 4).toLong(); val t = String(b, if (wide) 10 else 8, 4, Charsets.ISO_8859_1); if (t == "Exif" || t == "mime") wanted[id] = t }
        }
        if (wanted.isEmpty()) return emptyList()
        val b = s.bytes(iloc.body, (iloc.end - iloc.body).toInt()); val ver = b[0].toInt(); var p = 4
        val offS = (b[p].toInt() shr 4) and 15; val lenS = b[p].toInt() and 15; val baseS = (b[p + 1].toInt() shr 4) and 15; val idxS = if (ver > 0) b[p + 1].toInt() and 15 else 0; p += 2
        fun num(n: Int): Long { var r = 0L; repeat(n) { r = (r shl 8) or (b[p++].toLong() and 255) }; return r }
        val out = ArrayList<Patch>()
        repeat(num(if (ver < 2) 2 else 4).toInt()) {
            val id = num(if (ver < 2) 2 else 4); val method = if (ver > 0) (num(2) and 15).toInt() else 0; num(2); val base = num(baseS)
            repeat(num(2).toInt()) {
                if (idxS > 0) num(idxS); val at = base + num(offS); val len = num(lenS).toInt()
                val t = wanted[id]
                if (t != null && method == 0 && len in 8..(16 shl 20)) {
                    val d = s.bytes(at, len)
                    if (t == "Exif") {
                        val start = 4 + u32(d, 0).toInt().coerceIn(0, d.size - 4); val tiff = d.copyOfRange(start, d.size); val k = Tiff.kinds(tiff)
                        if (k.isNotEmpty()) { Tiff.blank(tiff); out += Patch(at + start, tiff, k) }
                    } else { val k = xmpKinds(String(d, Charsets.UTF_8)); if (k.isNotEmpty()) out += Patch(at, ByteArray(len) { ' '.code.toByte() }, k) }
                }
            }
        }
        return out
    }

    private val PLACE_TAGS = setOf("\u00A9xyz", "loci")
    private val PERSON_TAGS = setOf("\u00A9aut", "auth", "\u00A9dir")
    private val XMP_UUID = byteArrayOf(0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(), 0x97.toByte(), 0xA9.toByte(), 0x42, 0xE8.toByte(), 0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(), 0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte())
    private val FREE = "free".toByteArray()

    /** A box is emptied and renamed "free", which every player skips. Nothing moves, so the video itself can't be harmed. */
    private fun movie(s: Src): List<Patch> {
        val out = ArrayList<Patch>()
        val top = boxes(s, 0, s.size)
        fun hide(b: Box, k: Set<Kind>) { out += Patch(b.at + 4, FREE, k); out += Patch(b.body, ByteArray((b.end - b.body).coerceAtMost(16L shl 20).toInt()), k) }
        fun tags(udta: Box) = s.kids(udta).forEach { t ->
            if (t.type in PLACE_TAGS) hide(t, setOf(Kind.PLACE))
            if (t.type in PERSON_TAGS) hide(t, setOf(Kind.PERSON))
            if (t.type == "meta") keys(s, t, out)
        }
        top.filter { it.type == "moov" }.forEach { moov ->
            s.kids(moov).forEach { k -> when (k.type) { "udta" -> tags(k); "meta" -> keys(s, k, out); "trak" -> s.kids(k).forEach { if (it.type == "udta") tags(it) else if (it.type == "meta") keys(s, it, out) } } }
        }
        top.filter { it.type == "uuid" && it.end - it.body in 17..(16L shl 20) }.forEach { u ->
            val b = s.bytes(u.body, (u.end - u.body).toInt())
            if (b.copyOf(16).contentEquals(XMP_UUID)) xmpKinds(String(b, 16, b.size - 16, Charsets.UTF_8)).let { if (it.isNotEmpty()) hide(u, it) }
        }
        return out
    }

    /** Apple-style details: a list of names ("keys") and a matching list of values ("ilst"). */
    private fun keys(s: Src, meta: Box, out: MutableList<Patch>) {
        val full = s.bytes(meta.body, 8).let { it.size == 8 && !it.has("hdlr", 4) } // some files have a version field here, some don't
        val kids = s.kids(meta, if (full) 4 else 0)
        val keys = kids.firstOrNull { it.type == "keys" } ?: return
        val ilst = kids.firstOrNull { it.type == "ilst" } ?: return
        val names = ArrayList<String>(); s.kids(keys, 8).forEach { names += String(s.bytes(it.body, minOf(256, (it.end - it.body).toInt())), Charsets.UTF_8).lowercase() }
        s.kids(ilst).forEach { item ->
            val n = names.getOrNull(u32(s.bytes(item.at + 4, 4), 0).toInt() - 1) ?: return@forEach
            val k = when { "location" in n -> Kind.PLACE; Regex("\\.(author|artist|director|publisher|copyright)$").containsMatchIn(n) -> Kind.PERSON; "serial" in n -> Kind.SERIAL; else -> return@forEach }
            s.kids(item).filter { it.type == "data" && it.end - it.body > 8 }.forEach { d ->
                val len = (d.end - d.body - 8).toInt(); if (len > 1 shl 20) return@forEach
                if (s.bytes(d.body + 8, len).any { it != ' '.code.toByte() }) out += Patch(d.body + 8, ByteArray(len) { ' '.code.toByte() }, setOf(k))
            }
        }
    }

    // ---- documents ----

    /** Names stored in plain form in a PDF. Blanked with spaces of the same length, so nothing in the file moves. */
    private fun pdf(s: Src): List<Patch> {
        val out = ArrayList<Patch>(); val step = 4 shl 20; val overlap = 64 shl 10; var p = 0L; val seen = HashSet<Long>()
        val author = Regex("/Author\\s*(\\((?:\\\\.|[^\\\\()]|\\([^()]*\\))*\\)|<[0-9A-Fa-f\\s]*>)")
        val xmp = Regex("(<dc:creator>.*?</dc:creator>|<pdf:Author>.*?</pdf:Author>)", RegexOption.DOT_MATCHES_ALL)
        while (p < s.size) {
            val b = s.bytes(p, step + overlap); val t = String(b, Charsets.ISO_8859_1)
            if (p == 0L && "/Encrypt" in t) return emptyList()
            author.findAll(t).forEach { m ->
                val g = m.groups[1]!!; val at = p + g.range.first + 1; val inner = g.value.substring(1, g.value.length - 1)
                if (seen.add(at) && inner.isNotBlank() && !(g.value[0] == '<' && Regex("(00|20|\\s|FEFF|feff)*").matches(inner)))
                    out += Patch(at, (if (g.value[0] == '<') inner.indices.map { if (inner[it].isWhitespace()) ' ' else if (it % 2 == 0) '2' else '0' }.joinToString("") else " ".repeat(inner.length)).toByteArray(Charsets.ISO_8859_1), setOf(Kind.PERSON))
            }
            xmp.findAll(t).forEach { m ->
                val at = p + m.range.first
                if (seen.add(at)) { val blank = Regex(">[^<]+<").replace(m.value) { ">" + " ".repeat(it.value.length - 2) + "<" }; if (blank != m.value && Regex(">\\s*[^<\\s]").containsMatchIn(m.value)) out += Patch(at, blank.toByteArray(Charsets.ISO_8859_1), setOf(Kind.PERSON)) }
            }
            p += step
        }
        return out
    }

    private val CORE = Regex("(<(dc:creator|cp:lastModifiedBy|meta:initial-creator|Company|Manager|meta:printed-by)(?:\\s[^>]*)?>)([^<]+)(</\\2>)")
    private val BY = Regex("\\b(w:author|w:initials|w15:author|w15:userId)=\"([^\"]+)\"")
    private fun props(n: String) = n == "docProps/core.xml" || n == "docProps/app.xml" || n == "meta.xml"
    private fun marked(n: String) = n.startsWith("word/") && n.endsWith(".xml") && !n.contains("/theme") && !n.contains("styles")

    private fun office(i: InputStream): Set<Kind> {
        val zip = ZipInputStream(i.buffered(1 shl 16))
        while (true) {
            val e = zip.nextEntry ?: return emptySet()
            if (props(e.name) && CORE.findAll(zip.readBytes().decodeToString()).any { it.groupValues[3].isNotBlank() }) return setOf(Kind.PERSON)
            if (marked(e.name) && BY.findAll(zip.readBytes().decodeToString()).any { it.groupValues[2].isNotBlank() && it.groupValues[2] != "Author" }) return setOf(Kind.PERSON)
        }
    }

    private fun cleanOffice(f: File) {
        val t = File(f.parentFile, f.name + ".part")
        try {
            ZipOutputStream(t.outputStream().buffered(1 shl 16)).use { out ->
                ZipInputStream(f.inputStream().buffered(1 shl 16)).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val stored = e.method == ZipEntry.STORED
                        val n = ZipEntry(e.name).apply { time = 315532800000L + 86_400_000 }
                        when {
                            props(e.name) || marked(e.name) || stored -> {
                                var b = zip.readBytes()
                                if (props(e.name)) b = CORE.replace(b.decodeToString()) { it.groupValues[1] + it.groupValues[4] }.encodeToByteArray()
                                if (marked(e.name)) b = BY.replace(b.decodeToString()) { "${it.groupValues[1]}=\"Author\"" }.encodeToByteArray()
                                if (stored) { n.method = ZipEntry.STORED; n.size = b.size.toLong(); n.compressedSize = n.size; n.crc = CRC32().apply { update(b) }.value }
                                out.putNextEntry(n); ByteArrayInputStream(b).copyTo(out)
                            }
                            else -> { out.putNextEntry(n); zip.copyTo(out) }
                        }
                        out.closeEntry()
                    }
                }
            }
            check(t.renameTo(f))
        } finally { t.delete() }
    }
}

/** The camera's own notes inside a photo (EXIF), which are laid out like a TIFF file. */
object Tiff {
    private class R(val b: ByteArray) {
        val o: ByteOrder? = if (b.size < 8) null else if (b[0] == 'I'.code.toByte() && b[1] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else if (b[0] == 'M'.code.toByte() && b[1] == 'M'.code.toByte()) ByteOrder.BIG_ENDIAN else null
        private val bb = ByteBuffer.wrap(b).also { x -> o?.let { x.order(it) } }
        fun s(i: Int) = bb.getShort(i).toInt() and 0xFFFF
        fun i(i: Int) = bb.getInt(i)
        fun ps(i: Int, v: Int) { bb.putShort(i, v.toShort()) }
    }
    private class Tag(val id: Int, val type: Int, val count: Int, val at: Int)
    private val SIZES = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8)

    private fun ifd(r: R, at: Int): List<Tag> {
        if (at <= 0 || at + 2 > r.b.size) return emptyList()
        val n = r.s(at); if (at + 2 + n * 12 > r.b.size) return emptyList()
        return List(n) { val p = at + 2 + it * 12; Tag(r.s(p), r.s(p + 2), r.i(p + 4), p) }
    }
    private fun data(r: R, t: Tag): IntRange? {
        val len = SIZES.getOrElse(t.type) { 0 }.toLong() * t.count; if (len <= 0 || len > r.b.size) return null
        val p = if (len <= 4) t.at + 8 else r.i(t.at + 8); return if (p < 0 || p + len > r.b.size) null else p until (p + len).toInt()
    }
    private fun full(r: R, t: Tag) = data(r, t)?.let { d -> d.any { r.b[it] != 0.toByte() && r.b[it] != ' '.code.toByte() } } == true

    private val PERSON = setOf(0x013B, 0x9C9D, 0xA430, 0x8298)
    private val SERIAL = setOf(0xA431, 0xA435, 0xC62F)

    fun kinds(b: ByteArray): Set<Cleaner.Kind> = buildSet {
        val r = R(b); if (r.o == null) return@buildSet
        val main = ifd(r, r.i(4)); val exif = main.firstOrNull { it.id == 0x8769 }?.let { ifd(r, r.i(it.at + 8)) } ?: emptyList()
        main.firstOrNull { it.id == 0x8825 }?.let { g -> if (ifd(r, r.i(g.at + 8)).any { it.id in setOf(2, 4) && full(r, it) }) add(Cleaner.Kind.PLACE) }
        (main + exif).forEach { if (it.id in PERSON && full(r, it)) add(Cleaner.Kind.PERSON); if (it.id in SERIAL && full(r, it)) add(Cleaner.Kind.SERIAL) }
    }

    fun orientation(b: ByteArray): Int = runCatching { val r = R(b); if (r.o == null) 1 else ifd(r, r.i(4)).firstOrNull { it.id == 0x0112 }?.let { r.s(it.at + 8) } ?: 1 }.getOrDefault(1)

    /** Blanks the place, names, serial numbers and the camera maker's private notes, leaving everything the picture needs. */
    fun blank(b: ByteArray) {
        val r = R(b); if (r.o == null) return
        val main = ifd(r, r.i(4)); val exif = main.firstOrNull { it.id == 0x8769 }?.let { ifd(r, r.i(it.at + 8)) } ?: emptyList()
        main.firstOrNull { it.id == 0x8825 }?.let { g -> val at = r.i(g.at + 8); ifd(r, at).forEach { t -> data(r, t)?.forEach { b[it] = 0 }; (t.at until t.at + 12).forEach { b[it] = 0 } }; if (at > 0 && at + 2 <= b.size) r.ps(at, 0) }
        (main + exif).forEach { t -> if (t.id in PERSON || t.id in SERIAL || t.id == 0x927C || t.id == 0x02BC || t.id == 0x83BB) data(r, t)?.forEach { b[it] = if (t.type == 2) ' '.code.toByte() else 0 } }
    }

    /** The smallest EXIF block there is, holding only which way up the photo goes. */
    fun only(orientation: Int): ByteArray = ByteBuffer.allocate(26).order(ByteOrder.BIG_ENDIAN).put("MM".toByteArray()).putShort(42).putInt(8).putShort(1).putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0).putInt(0).array()
}
