// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.security

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

/**
 * Encrypts one of Seeder Pro's private copies when its torrent isn't being seeded, and puts it back for seeding.
 * File and folder names are encrypted too: on disk there is only a numbered list of files and an index.
 * The plain copy is only removed after everything has been read back and checked.
 */
object CopySealer {
    private const val INDEX = "index"

    data class Item(val path: String, val size: Long, val modified: Long)

    private fun walk(root: File): List<File> = if (root.isFile) listOf(root) else root.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(root).path }.toList()

    /** Room needed to seal [content]. */
    fun need(content: File): Long = walk(content).sumOf { SealStream.sealedSize(it.length()) } + (1 shl 16)

    /** Seals [content] (a file or a folder) into [dir]. [progress] gets 0..1. The plain copy is left in place. */
    fun seal(content: File, dir: File, key: ByteArray, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): List<Item> {
        val part = File(dir.parentFile, dir.name + ".part").apply { deleteRecursively(); mkdirs() }
        try {
            val files = walk(content); val total = files.sumOf { it.length() }.coerceAtLeast(1) * 2; var done = 0L
            val buf = ByteArray(256 * 1024)
            fun pump(i: InputStream, use: (ByteArray, Int) -> Unit) { while (true) { if (cancelled()) throw CancellationException("Cancelled"); val r = i.read(buf); if (r < 0) break; use(buf, r); done += r; progress(done.toFloat() / total) } }
            val items = files.mapIndexed { n, f ->
                FileOutputStream(File(part, "$n")).use { fo -> val out = SealStream.Out(fo, key); f.inputStream().use { pump(it) { b, r -> out.write(b, 0, r) } }; out.finish(); fo.fd.sync() }
                Item(if (content.isFile) "" else f.relativeTo(content).path, f.length(), f.lastModified())
            }
            FileOutputStream(File(part, INDEX)).use { fo ->
                val o = SealStream.Out(fo, key); val d = DataOutputStream(o)
                d.writeInt(items.size); items.forEach { d.writeUTF(it.path); d.writeLong(it.size); d.writeLong(it.modified) }; d.flush(); o.finish(); fo.fd.sync()
            }
            // read everything back and compare it with the original before anything is removed
            items.forEachIndexed { n, it ->
                val a = ByteArray(256 * 1024)
                files[n].inputStream().buffered(1 shl 18).use { orig ->
                    var size = 0L
                    SealStream.In(File(part, "$n").inputStream(), key).use { s -> pump(s) { b, r -> var o = 0; while (o < r) { val g = orig.read(a, o, r - o); if (g < 0) throw IOException("The file changed while it was being encrypted."); o += g }; for (x in 0 until r) if (a[x] != b[x]) throw IOException("The file changed while it was being encrypted."); size += r } }
                    if (size != it.size) throw IOException("The file changed while it was being encrypted.")
                }
            }
            dir.deleteRecursively()
            if (!part.renameTo(dir)) throw IOException("Couldn't finish encrypting.")
            return items
        } catch (e: Throwable) { part.deleteRecursively(); throw e }
    }

    fun index(dir: File, key: ByteArray): List<Item> = DataInputStream(SealStream.In(File(dir, INDEX).inputStream(), key)).use { d ->
        List(d.readInt().also { if (it !in 0..5_000_000) throw SealStream.Damaged() }) { Item(d.readUTF(), d.readLong(), d.readLong()) }
    }

    fun openItem(dir: File, n: Int, key: ByteArray): InputStream = SealStream.In(File(dir, "$n").inputStream(), key)

    /** Decrypts [dir] back to [content], restoring dates so the torrent's own check still matches. [dir] is left in place. */
    fun unseal(dir: File, content: File, key: ByteArray, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val items = index(dir, key); val total = items.sumOf { it.size }.coerceAtLeast(1); var done = 0L
        val part = File(content.parentFile, content.name + ".part").apply { deleteRecursively(); parentFile?.mkdirs() }
        try {
            val root = part.canonicalPath
            items.forEachIndexed { n, it ->
                val f = if (it.path.isEmpty()) part else File(part, it.path)
                if (it.path.isNotEmpty() && !f.canonicalPath.startsWith(root + File.separator)) throw SealStream.Damaged()
                f.parentFile?.mkdirs()
                var size = 0L
                FileOutputStream(f).use { o -> openItem(dir, n, key).use { s -> val b = ByteArray(256 * 1024); while (true) { if (cancelled()) throw CancellationException("Cancelled"); val r = s.read(b); if (r < 0) break; o.write(b, 0, r); size += r; done += r; progress(done.toFloat() / total) } }; o.fd.sync() }
                if (size != it.size) throw SealStream.Damaged()
                f.setLastModified(it.modified)
            }
            content.deleteRecursively()
            if (!part.renameTo(content)) throw IOException("Couldn't put the files back.")
        } catch (e: Throwable) { part.deleteRecursively(); throw e }
    }
}
