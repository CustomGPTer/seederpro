// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import uk.jj.seederpro.data.Excludes
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.security.MessageDigest

/** One file or folder about to be shared, whether Seeder Pro can read it directly or only through Android's picker. */
sealed class Node {
    abstract val name: String
    abstract val folder: Boolean
    abstract val size: Long
    abstract fun children(): List<Node>
    abstract fun <T> channel(use: (FileChannel) -> T): T?

    class Direct(val file: File) : Node() {
        override val name get() = file.name
        override val folder get() = file.isDirectory
        override val size get() = file.length()
        override fun children() = file.listFiles()?.map { Direct(it) } ?: emptyList()
        override fun <T> channel(use: (FileChannel) -> T): T? = runCatching { RandomAccessFile(file, "r").use { use(it.channel) } }.getOrNull()
    }

    class Picked(private val ctx: Context, val doc: DocumentFile) : Node() {
        override val name by lazy { doc.name ?: "item" }
        override val folder by lazy { doc.isDirectory }
        override val size by lazy { doc.length() }
        override fun children() = doc.listFiles().map { Picked(ctx, it) }
        override fun <T> channel(use: (FileChannel) -> T): T? = runCatching {
            ctx.contentResolver.openFileDescriptor(doc.uri, "r")?.let { pfd -> ParcelFileDescriptor.AutoCloseInputStream(pfd).use { use((it as FileInputStream).channel) } }
        }.getOrNull()
    }
}

/** Looks through files before they're shared: personal details, things to leave out and names that cause trouble elsewhere. */
object Scan {
    enum class Level { BLOCK, WARN, INFO }
    data class Issue(val level: Level, val title: String, val detail: String = "", val names: List<String> = emptyList())
    data class Result(val files: Int, val size: Long, val findings: List<Cleaner.Finding>, val leftOut: List<String>, val issues: List<Issue>, val unread: Int = 0) {
        val personal get() = findings.isNotEmpty()
    }

    private const val MAX_INSPECT = 5000
    private val RESERVED = Regex("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?")
    private val BAD = Regex("[<>:\"|?*\\\\]|[ .]$")

    fun run(roots: List<Node>, exclude: List<String>, cancelled: () -> Boolean = { false }, onCount: (Int) -> Unit = {}): Result {
        val findings = ArrayList<Cleaner.Finding>(); val left = ArrayList<String>(); val empty = ArrayList<String>(); val awkward = ArrayList<String>(); val long = ArrayList<String>()
        val bySize = HashMap<Long, MutableList<Pair<String, Node>>>()
        var files = 0; var size = 0L; var unread = 0
        fun visit(n: Node, path: String, top: Boolean) {
            if (cancelled()) throw InterruptedException("Cancelled")
            if (!top && Excludes.matches(n.name, exclude)) { left += path; return }
            if (BAD.containsMatchIn(n.name) || RESERVED.matches(n.name)) awkward += path
            if (path.length > 200) long += path
            if (n.folder) { n.children().sortedBy { it.name }.forEach { visit(it, "$path/${it.name}", false) }; return }
            files++; val s = n.size; size += s
            if (files % 20 == 0) onCount(files)
            if (s == 0L) empty += path else bySize.getOrPut(s) { ArrayList() } += path to n
            if (Cleaner.handles(n.name)) {
                if (files > MAX_INSPECT) unread++ else {
                    val k = n.channel { Cleaner.inspect(n.name, it) }
                    if (k == null) unread++ else if (k.isNotEmpty()) findings += Cleaner.Finding(path, k)
                }
            }
        }
        roots.forEach { visit(it, it.name, true) }
        val issues = ArrayList<Issue>()
        if (files == 0 || size == 0L) issues += Issue(Level.BLOCK, "There's nothing to share here", if (left.isNotEmpty()) "Everything in it is on your \"never include\" list." else "It holds no files with anything in them.")
        if (awkward.isNotEmpty()) issues += Issue(Level.WARN, "${awkward.size} name${s(awkward)} won't work on Windows", "Windows can't save names with < > : \" | ? * \\ in them, or ending in a dot or space. Rename them if you want everyone to be able to download.", awkward)
        if (long.isNotEmpty()) issues += Issue(Level.WARN, "${long.size} very long path${s(long)}", "Some computers can't save paths this long. Shorter folder and file names help.", long)
        if (empty.isNotEmpty() && files > empty.size) issues += Issue(Level.INFO, "${empty.size} empty file${s(empty)}", "They're included, but there's nothing in them.", empty)
        val twins = twins(bySize, cancelled)
        if (twins.isNotEmpty()) issues += Issue(Level.INFO, "${twins.size} file${s(twins)} look${if (twins.size == 1) "s" else ""} like a copy of another", "Removing copies makes the download smaller.", twins)
        if (files > 10_000) issues += Issue(Level.WARN, "$files files is a lot for one torrent", "The .torrent will be big and slow to open. Zipping small files together helps.")
        return Result(files, size, findings, left, issues, unread)
    }

    private fun s(l: List<*>) = if (l.size == 1) "" else "s"

    /** Files over 64 KB with the same size, start and end. */
    private fun twins(bySize: Map<Long, List<Pair<String, Node>>>, cancelled: () -> Boolean): List<String> {
        val out = ArrayList<String>(); var looked = 0
        bySize.filter { it.key > 65_536 && it.value.size > 1 }.forEach { (_, l) ->
            val seen = HashSet<String>()
            l.forEach { (p, n) ->
                if (cancelled() || looked++ > 2000) return out
                val h = n.channel { ch -> val s = Cleaner.Src(ch); MessageDigest.getInstance("SHA-256").run { update(s.bytes(0, 65_536)); update(s.bytes(s.size - 65_536, 65_536)); digest() }.joinToString("") { "%02x".format(it) } }
                if (h != null && !seen.add(h)) out += p
            }
        }
        return out
    }
}
