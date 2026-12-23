// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uk.jj.seederpro.data.Excludes
import uk.jj.seederpro.data.MakeOptions
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.security.Busy
import uk.jj.seederpro.service.MakeService
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** What the user picked: a folder, or one or more files. */
class Source(val docs: List<DocumentFile>, val folder: Boolean) {
    val single get() = docs.size == 1
    val label: String by lazy { if (single) docs[0].name ?: "Item" else "${docs.size} files" }

    /** The item's real place on the phone, when Android gives one away and Seeder Pro may read it. */
    fun direct(ctx: Context): File? = if (!single || !PathResolver.hasAllFiles()) null
        else (if (folder && docs[0].uri.path?.contains("/document/") != true) PathResolver.treeToPath(ctx, docs[0].uri) else PathResolver.docToPath(ctx, docs[0].uri))?.let(::File)?.takeIf { it.canRead() }

    fun nodes(ctx: Context): List<Node> = direct(ctx)?.let { listOf(Node.Direct(it)) } ?: docs.map { Node.Picked(ctx, it) }

    /** Each item in a folder as a source of its own, for making many torrents at once. */
    fun split(exclude: List<String>): List<Source> = docs.flatMap { d -> if (d.isDirectory) d.listFiles().toList() else listOf(d) }
        .filter { !Excludes.matches(it.name.orEmpty(), exclude) && !it.name.orEmpty().startsWith(".") }.sortedBy { it.name.orEmpty().lowercase() }.map { Source(listOf(it), it.isDirectory) }

    companion object {
        fun files(ctx: Context, uris: List<Uri>) = Source(uris.mapNotNull { DocumentFile.fromSingleUri(ctx, it) }, false)
        fun folder(ctx: Context, uri: Uri) = DocumentFile.fromTreeUri(ctx, uri)?.let { Source(listOf(it), true) }
    }
}

enum class Step(val label: String) { WAITING("Waiting"), COPYING("Copying"), CLEANING("Removing personal details"), HASHING("Checking every piece"), PROOF("Signing the file list"), DONE("Done"), FAILED("Didn't work"), CANCELLED("Cancelled") }

data class Job(
    val id: String, val source: Source, val name: String, val mode: StorageMode, val clean: Boolean, val options: MakeOptions, val listing: Boolean,
    val step: Step = Step.WAITING, val progress: Float = 0f, val error: String? = null, val result: String? = null, val note: String? = null,
) { val over get() = step == Step.DONE || step == Step.FAILED || step == Step.CANCELLED }

/**
 * Makes torrents one after another in the background, with a notification, so a big one (or a whole folder of
 * them) carries on when Seeder Pro isn't on screen.
 */
object Maker {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "torrent-maker") }
    private val _jobs = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> = _jobs.asStateFlow()
    private val stop: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val working get() = _jobs.value.any { !it.over }

    private fun edit(id: String, f: (Job) -> Job) = _jobs.update { l -> l.map { if (it.id == id) f(it) else it } }

    fun add(ctx: Context, source: Source, name: String, mode: StorageMode, clean: Boolean, options: MakeOptions, listing: Boolean = false): String {
        val app = ctx.applicationContext
        val j = Job(UUID.randomUUID().toString(), source, name, mode, clean, options, listing)
        _jobs.update { l -> l.filterNot { it.over && l.size > 60 } + j }
        MakeService.start(app)
        // the library has to stay open until this one is finished, even if the app locks meanwhile
        worker.execute { Busy.run(app) { run(app, j.id) } }
        return j.id
    }

    fun cancel(id: String) { stop += id; edit(id) { if (it.step == Step.WAITING) it.copy(step = Step.CANCELLED) else it } }
    fun cancelAll() = _jobs.value.filter { !it.over }.forEach { cancel(it.id) }
    fun clear() = _jobs.update { l -> l.filterNot { it.over } }
    fun forget(id: String) = _jobs.update { l -> l.filterNot { it.id == id && it.over } }

    private fun run(ctx: Context, id: String) {
        val j = _jobs.value.firstOrNull { it.id == id } ?: return
        if (j.over || id in stop) { edit(id) { it.copy(step = Step.CANCELLED) }; stop -= id; return }
        val off = { id in stop }
        var holder: File? = null
        fun at(s: Step, p: Float = 0f) = edit(id) { it.copy(step = s, progress = p) }
        fun going(p: Float) = edit(id) { if (p - it.progress > 0.004f || p >= 1f) it.copy(progress = p) else it }
        try {
            val set = Store.state.value.settings
            var note: String? = null
            val content = if (j.mode == StorageMode.COPY || j.clean) {
                at(Step.COPYING)
                val c = copy(ctx, j, set.neverInclude, set.copiesLimitMb, { holder = it }, ::going, off)
                if (j.clean) { at(Step.CLEANING); note = clean(c, ::going, off) }
                c
            } else j.source.direct(ctx) ?: error("Android didn't give Seeder Pro a direct path to this item. Choose \"Private copy\" instead.")
            at(Step.HASHING)
            val mode = if (holder != null) StorageMode.COPY else StorageMode.ORIGINAL
            val rec = Creation.create(ctx, content, mode, j.options, set.neverInclude, onProgress = { d, n -> going(d.toFloat() / n) }, isCancelled = off, onProof = { p -> if (p == 0f) at(Step.PROOF) else going(p) })
            if (j.listing || j.options.templateId != null) Templates.start(rec, j.options.templateId)
            edit(id) { it.copy(step = Step.DONE, progress = 1f, result = rec.id, note = note) }
        } catch (e: Throwable) {
            // a copy made for a torrent that didn't get made is removed, so it never takes up space unseen
            holder?.deleteRecursively()
            edit(id) { if (off()) it.copy(step = Step.CANCELLED) else it.copy(step = Step.FAILED, error = e.plain("Something went wrong.")) }
        } finally { stop -= id }
    }

    private fun copy(ctx: Context, j: Job, exclude: List<String>, limitMb: Int, made: (File) -> Unit, going: (Float) -> Unit, off: () -> Boolean): File {
        val root = PathResolver.appStorageRoot(ctx)
        val size = j.source.docs.sumOf { PathResolver.docSize(ctx, it, exclude) }
        val need = (size * 1.03).toLong() + (8L shl 20); val free = PathResolver.freeBytes(root)
        if (free < need) error("Not enough space. This needs ${Fmt.bytes(need)} and your phone has ${Fmt.bytes(free)} free.")
        if (limitMb > 0 && Copies.used(ctx) + size > limitMb * 1_048_576L) error("That would go over your limit of ${Fmt.bytes(limitMb * 1_048_576L)} for private copies. Change it in Settings > Files, or remove copies you don't need.")
        val h = File(root, System.currentTimeMillis().toString(36) + "-" + j.id.take(4)).also(made)
        fun check() { if (off()) throw java.util.concurrent.CancellationException("Cancelled") }
        val want = PathResolver.safeName(j.name)
        if (j.source.single) {
            val f = PathResolver.copyIn(ctx, j.source.docs[0], h, exclude) { going(it); check() }
            val r = File(h, want); return if (r.name != f.name && f.renameTo(r)) r else f
        }
        val folder = File(h, want).apply { mkdirs() }
        j.source.docs.forEachIndexed { n, d -> PathResolver.copyIn(ctx, d, folder, exclude) { check() }; going((n + 1f) / j.source.docs.size) }
        return folder
    }

    private fun clean(content: File, going: (Float) -> Unit, off: () -> Boolean): String? {
        val files = PathResolver.files(content).filter { Cleaner.handles(it.name) }; val stuck = ArrayList<String>(); var done = 0
        files.forEachIndexed { n, f ->
            if (off()) throw java.util.concurrent.CancellationException("Cancelled")
            if (Cleaner.inspect(f).isNotEmpty()) { if (Cleaner.clean(f)) done++ else stuck += f.name }
            going((n + 1f) / files.size)
        }
        if (stuck.isNotEmpty()) error("Personal details couldn't be removed from ${stuck.take(3).joinToString()}${if (stuck.size > 3) " and ${stuck.size - 3} more" else ""}. Nothing was made. Remove those files, or choose to leave the details in.")
        return if (done == 0) null else "Personal details removed from $done file${if (done == 1) "" else "s"}. Your originals weren't touched."
    }
}
