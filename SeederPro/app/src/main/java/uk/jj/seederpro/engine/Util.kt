// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import uk.jj.seederpro.data.Excludes
import java.io.File
import java.util.Locale

object Fmt {
    fun bytes(b: Long): String {
        if (b < 1024) return "$b B"
        val u = arrayOf("KB", "MB", "GB", "TB")
        var v = b / 1024.0; var i = 0
        while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
        return if (v >= 100) String.format(Locale.UK, "%.0f %s", v, u[i]) else String.format(Locale.UK, "%.1f %s", v, u[i])
    }
    fun rate(bps: Long) = if (bps < 100) "0 KB/s" else bytes(bps) + "/s"
    fun ratio(up: Long, size: Long) = if (size <= 0) "0.00" else String.format(Locale.UK, "%.2f", up.toDouble() / size)
    fun hm(minutes: Int) = String.format(Locale.UK, "%02d:%02d", minutes / 60, minutes % 60)
    /** "8 s", "3 min 12 s", "2 h 5 min" */
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(1)
        return when {
            s < 60 -> "$s s"
            s < 3600 -> if (s % 60 == 0L) "${s / 60} min" else "${s / 60} min ${s % 60} s"
            else -> if ((s / 60) % 60 == 0L) "${s / 3600} h" else "${s / 3600} h ${(s / 60) % 60} min"
        }
    }
}

object Trackers {
    /** Long-running public open trackers. Users can edit this list in Settings. */
    val DEFAULT = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "https://tracker.opentrackr.org:443/announce",
    )
}

/** Turns what the system file picker returns into real paths the BitTorrent engine can read. */
object PathResolver {
    /** Android 11+: All files access. Android 10: the storage permission (legacy storage). */
    fun hasAllFiles(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        else uk.jj.seederpro.SeederApp.ctx?.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun treeToPath(ctx: Context, uri: Uri): String? = runCatching {
        val docId = if (DocumentsContract.isTreeUri(uri) && !DocumentsContract.isDocumentUri(ctx, uri))
            DocumentsContract.getTreeDocumentId(uri) else DocumentsContract.getDocumentId(uri)
        idToPath(ctx, docId)
    }.getOrNull()

    fun docToPath(ctx: Context, uri: Uri): String? = runCatching {
        if (uri.scheme == "file") return uri.path
        val auth = uri.authority ?: return null
        val id = DocumentsContract.getDocumentId(uri)
        when (auth) {
            "com.android.externalstorage.documents" -> idToPath(ctx, id)
            "com.android.providers.downloads.documents" ->
                if (id.startsWith("raw:")) id.removePrefix("raw:") else dataColumn(ctx, uri)
                    ?: id.substringAfter(":").toLongOrNull()?.let { mediaPath(ctx, android.provider.MediaStore.Files.getContentUri("external"), it) }
            "com.android.providers.media.documents" -> {
                val (type, num) = id.split(":", limit = 2).let { it[0] to it.getOrNull(1)?.toLongOrNull() }
                val base = when (type) {
                    "image" -> android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    "video" -> android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    "audio" -> android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> android.provider.MediaStore.Files.getContentUri("external")
                }
                num?.let { mediaPath(ctx, base, it) }
            }
            else -> dataColumn(ctx, uri)
        }?.takeIf { java.io.File(it).exists() }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun mediaPath(ctx: Context, base: Uri, id: Long): String? = runCatching {
        ctx.contentResolver.query(base, arrayOf(android.provider.MediaStore.MediaColumns.DATA), "_id=?", arrayOf(id.toString()), null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun dataColumn(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun idToPath(ctx: Context, docId: String): String? {
        val split = docId.split(":", limit = 2)
        val vol = split[0]
        val rel = split.getOrElse(1) { "" }
        val base = if (vol.equals("primary", true)) Environment.getExternalStorageDirectory().absolutePath
        else {
            val sm = ctx.getSystemService(StorageManager::class.java)
            (if (android.os.Build.VERSION.SDK_INT >= 30) sm.storageVolumes.firstOrNull { it.uuid.equals(vol, true) }?.directory?.absolutePath else null) ?: "/storage/$vol"
        }
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    fun freeBytes(dir: File): Long = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0)

    /** Every file in [f] that would go in a torrent, in a fixed order. */
    fun files(f: File, exclude: List<String> = emptyList()): List<File> =
        if (f.isFile) listOf(f) else f.walkTopDown().onEnter { it == f || !Excludes.matches(it.name, exclude) }.filter { it.isFile && !Excludes.matches(it.name, exclude) }.sortedBy { it.path }.toList()

    fun sizeOf(f: File, exclude: List<String> = emptyList()): Long = if (f.isFile) f.length() else files(f, exclude).sumOf { it.length() }

    fun countFiles(f: File): Int = if (f.isFile) 1 else f.walkTopDown().count { it.isFile }

    /** Size + newest modification time. Changes when a file is moved, edited or deleted. Left-out files don't count. */
    fun fingerprint(f: File, exclude: List<String> = emptyList()): String {
        if (!f.exists()) return "missing"
        val files = files(f, exclude)
        return "${files.size}:${files.sumOf { it.length() }}:${files.maxOfOrNull { it.lastModified() } ?: 0}"
    }

    /** What's in a folder. Null when Android won't say, which it only does for folders picked with its own picker, not ones another app shares. */
    private fun inside(dir: DocumentFile): List<DocumentFile>? = try { dir.listFiles().toList() } catch (_: UnsupportedOperationException) { null }

    /** Anything that isn't plainly a folder is a file: apps often share a file without saying what type it is. */
    fun docSize(ctx: Context, doc: DocumentFile, exclude: List<String> = emptyList()): Long =
        if (!doc.isDirectory) doc.length() else inside(doc).orEmpty().filter { !Excludes.matches(it.name.orEmpty(), exclude) }.sumOf { docSize(ctx, it, exclude) }

    /** Copies a picked file or folder into app storage. Reports progress 0..1. */
    fun copyIn(ctx: Context, doc: DocumentFile, destParent: File, exclude: List<String> = emptyList(), onProgress: (Float) -> Unit): File {
        val total = docSize(ctx, doc, exclude).coerceAtLeast(1)
        var done = 0L
        fun copy(d: DocumentFile, into: File): File {
            val name = safeName(d.name ?: "item")
            var target = File(into, name)
            // two picked files with the same name are both kept: "photo.jpg" and "photo (2).jpg"
            if (!d.isDirectory && target.exists()) {
                val base = name.substringBeforeLast('.', name); val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
                var n = 2
                while (target.exists()) target = File(into, "$base ($n)$ext").also { n++ }
            }
            if (d.isDirectory) {
                val items = inside(d) ?: error("Android won't let Seeder Pro open a folder shared from another app. Go back, choose \"A folder\" and pick it there.")
                target.mkdirs()
                items.filter { !Excludes.matches(it.name.orEmpty(), exclude) }.forEach { copy(it, target) }
            } else {
                ctx.contentResolver.openInputStream(d.uri)!!.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val r = input.read(buf); if (r < 0) break
                            out.write(buf, 0, r); done += r
                            onProgress(done.toFloat() / total)
                        }
                    }
                }
            }
            return target
        }
        destParent.mkdirs()
        return copy(doc, destParent)
    }

    fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "item" }

    /** Private copies live in the app's own storage, which USB, file managers and other apps can't open. */
    fun appStorageRoot(ctx: Context): File = File(ctx.filesDir, "copies").apply { mkdirs() }
    /** Private copies that are encrypted because they aren't being seeded. */
    fun sealedRoot(ctx: Context): File = File(ctx.filesDir, "sealed").apply { mkdirs() }

    fun wipeCopies(ctx: Context): Boolean = listOf(File(ctx.filesDir, "copies"), File(ctx.filesDir, "sealed")).map { it.deleteRecursively(); !it.exists() }.all { it }
}
