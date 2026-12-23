// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.security.Busy
import uk.jj.seederpro.security.CopySealer
import uk.jj.seederpro.security.LibraryKey
import java.io.File

/** Looks after Seeder Pro's private copies: encrypting them while their torrent isn't being seeded, and putting them back when it is. */
object Copies {
    data class Work(val sealing: Boolean, val progress: Float)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val one = Mutex()
    private val _work = MutableStateFlow<Map<String, Work>>(emptyMap())
    /** Copies being encrypted or decrypted right now. */
    val work: StateFlow<Map<String, Work>> = _work.asStateFlow()

    fun sealedDir(ctx: Context, id: String) = File(PathResolver.sealedRoot(ctx), id)
    private fun key() = LibraryKey.subKey("copies")
    private fun idle(t: TorrentRecord) = t.storageMode == StorageMode.COPY && !t.sealed && (t.state == SeedState.STOPPED || t.state == SeedState.ELSEWHERE)

    /** Encrypts every private copy that isn't being seeded, if that's switched on. */
    fun sealIdle(ctx: Context) {
        val app = ctx.applicationContext
        if (!Store.ready || !Store.state.value.settings.sealStopped) return
        Store.state.value.torrents.filter(::idle).forEach { t -> scope.launch { one.withLock { runCatching { Busy.run(app) { seal(app, t.id) } } } } }
    }

    private fun seal(ctx: Context, id: String) {
        val t = Store.torrent(id) ?: return
        if (!idle(t) || !Store.state.value.settings.sealStopped) return
        val content = File(t.contentPath); if (!content.exists()) return
        if (PathResolver.freeBytes(PathResolver.sealedRoot(ctx)) < CopySealer.need(content) + (32L shl 20)) { Store.logEvent("${t.name}: not encrypted, as there isn't enough free space.", 1); return }
        val k = key()
        try {
            TorrentEngine.remove(id) // nothing may be reading the files
            CopySealer.seal(content, sealedDir(ctx, id), k, { p -> _work.update { it + (id to Work(true, p)) } }, { Store.torrent(id)?.let(::idle) != true })
            // the library must say "encrypted" on disk before the plain copy goes
            Store.editTorrent(id) { it.copy(sealed = true) }; Store.flushNow()
            if (Store.torrent(id)?.sealed == true) content.deleteRecursively()
        } catch (e: Throwable) { if (Store.torrent(id)?.sealed != true) sealedDir(ctx, id).deleteRecursively(); if (e is java.io.IOException) Store.logEvent("${t.name}: couldn't be encrypted. ${e.plain("")}".trim(), 1) }
        finally { k.fill(0); _work.update { it - id } }
    }

    /** Puts an encrypted copy back so it can be seeded. Returns null when ready, otherwise what went wrong. */
    fun open(ctx: Context, id: String): String? = kotlinx.coroutines.runBlocking { one.withLock { Busy.run(ctx) { openNow(ctx, id) } } }

    private fun openNow(ctx: Context, id: String): String? {
        val t = Store.torrent(id) ?: return "This torrent was removed."
        if (!t.sealed) return null
        val dir = sealedDir(ctx, id); val content = File(t.contentPath)
        if (PathResolver.freeBytes(PathResolver.appStorageRoot(ctx)) < t.totalSize + (32L shl 20)) return "Not enough free space to decrypt this copy. It needs ${Fmt.bytes(t.totalSize)}."
        val k = key()
        return try {
            _work.update { it + (id to Work(false, 0f)) }
            CopySealer.unseal(dir, content, k, { p -> _work.update { it + (id to Work(false, p)) } })
            Store.editTorrent(id) { it.copy(sealed = false) }; Store.flushNow()
            if (Store.torrent(id)?.sealed == false) dir.deleteRecursively()
            null
        } catch (e: Exception) { "This copy couldn't be decrypted. ${e.plain("Try again.")}" } finally { k.fill(0); _work.update { it - id } }
    }

    /** Hands each file of a private copy to [put], decrypting it on the way if needed. */
    fun export(ctx: Context, t: TorrentRecord, put: (path: String, open: () -> java.io.InputStream) -> Unit) = Busy.run(ctx) {
        val content = File(t.contentPath)
        if (!t.sealed) PathResolver.files(content).forEach { f -> put(if (content.isFile) f.name else content.name + "/" + f.relativeTo(content).path) { f.inputStream() } }
        else { val k = key(); try { val dir = sealedDir(ctx, t.id); CopySealer.index(dir, k).forEachIndexed { n, it -> put(if (it.path.isEmpty()) content.name else content.name + "/" + it.path) { CopySealer.openItem(dir, n, k) } } } finally { k.fill(0) } }
    }

    fun delete(ctx: Context, t: TorrentRecord) {
        sealedDir(ctx, t.id).deleteRecursively()
        val root = PathResolver.appStorageRoot(ctx); val f = File(t.contentPath)
        if (t.contentPath.isNotEmpty() && f.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
            f.deleteRecursively()
            f.parentFile?.takeIf { it.canonicalPath != root.canonicalPath && it.list().isNullOrEmpty() }?.delete()
        }
    }

    fun used(ctx: Context): Long = PathResolver.sizeOf(PathResolver.appStorageRoot(ctx)) + PathResolver.sizeOf(PathResolver.sealedRoot(ctx))

    /** Clears up after a phone that switched off part-way: half-made files, and copies whose torrent is gone. */
    fun tidy(ctx: Context) {
        if (Busy.now || !Store.ready) return
        val all = Store.state.value.torrents
        PathResolver.sealedRoot(ctx).listFiles()?.forEach { d -> if (all.none { it.id == d.name && it.sealed }) d.deleteRecursively() }
        val used = all.filter { it.storageMode == StorageMode.COPY && !it.sealed }.map { File(it.contentPath).canonicalPath }
        PathResolver.appStorageRoot(ctx).listFiles()?.forEach { h -> val p = h.canonicalPath; if (used.none { it == p || it.startsWith(p + File.separator) }) h.deleteRecursively() }
        sealIdle(ctx)
    }
}
