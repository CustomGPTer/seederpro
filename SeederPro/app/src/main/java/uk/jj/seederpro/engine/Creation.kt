// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.app.NotificationManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import uk.jj.seederpro.R
import uk.jj.seederpro.data.CleanMode
import uk.jj.seederpro.data.Excludes
import uk.jj.seederpro.data.MakeOptions
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.data.WatchFolder
import uk.jj.seederpro.publish.Publisher
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.service.SeedService
import uk.jj.seederpro.ui.MainActivity
import java.io.File
import java.util.concurrent.TimeUnit

object Creation {
    fun trackers(): List<String> = Store.state.value.settings.customTrackers ?: Trackers.DEFAULT

    /** What Create starts from: the choices in Settings. */
    fun defaults(): MakeOptions = Store.state.value.settings.let { MakeOptions(seedHere = it.defaultSeedHere, format = it.formatDefault, dhtOnly = it.dhtOnly, superSeed = it.superSeedDefault) }

    /** Hashes the files, puts the .torrent in the library and records it. Runs off the main thread. */
    fun create(
        ctx: Context, content: File, mode: StorageMode, o: MakeOptions, exclude: List<String>, watchFolderId: String? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> }, isCancelled: () -> Boolean = { false }, onProof: (Float) -> Unit = {},
    ): TorrentRecord {
        val stamp = Store.state.value.settings.stamp
        val res = TorrentCreator.create(
            content, TorrentCreator.Options(trackers = o.trackers ?: trackers(), dhtOnly = o.dhtOnly, format = o.format, comment = o.comment, pieceSize = o.pieceSize,
                webSeeds = o.webSeeds, privateTorrent = o.privateTorrent, source = o.source, stamp = stamp, exclude = exclude),
            onProgress, isCancelled
        )
        var signed = false
        if (o.proof) {
            onProof(0f)
            if (Store.state.value.releaseKey.isEmpty()) { val k = Proof.newSeed(); Store.update { if (it.releaseKey.isEmpty()) it.copy(releaseKey = k) else it } }
            val sums = Proof.sums(content, exclude, onProof, isCancelled)
            val by = Store.state.value.settings.publisher.trim()
            val note = listOf("${res.name}", "torrent ${res.id}", if (by.isEmpty()) "" else "by $by").filter { it.isNotEmpty() }.joinToString(", ")
            Store.putProof(res.id, Proof.pack(sums, Proof.sign(sums, Store.state.value.releaseKey, note))); signed = true
        }
        Store.putTorrent(res.id, res.bytes)
        val old = Store.torrent(res.id)
        val rec = TorrentRecord(
            id = res.id, name = res.name, createdAt = old?.createdAt ?: System.currentTimeMillis(),
            contentPath = content.absolutePath, savePath = content.absoluteFile.parentFile!!.absolutePath,
            storageMode = mode, totalSize = res.totalSize, fileCount = res.fileCount,
            pieceLength = res.pieceLength, numPieces = res.numPieces, magnet = res.magnet, trackers = res.trackers, dhtOnly = o.dhtOnly && !o.privateTorrent,
            seedHere = o.seedHere, state = if (o.seedHere) SeedState.SEEDING else SeedState.ELSEWHERE,
            uploadedBase = old?.uploadedBase ?: 0, superSeed = o.superSeed, comment = o.comment,
            fingerprint = PathResolver.fingerprint(content, exclude), watchFolderId = watchFolderId,
            format = o.format, privateTorrent = o.privateTorrent, source = o.source, webSeeds = res.webSeeds, excluded = exclude,
            stopRatio = o.stopRatio, stopAfterHours = o.stopAfterHours, stopWhenSafe = o.stopWhenSafe, uploadKb = o.uploadKb, maxPeers = o.maxPeers, priority = o.priority,
            licence = o.licence, licenceText = o.licenceText, tags = o.tags, proof = signed,
        )
        // the same files made again from a private copy: the earlier copy is no longer needed
        if (old != null && old.storageMode == StorageMode.COPY && old.contentPath != rec.contentPath) { TorrentEngine.remove(old.id); Copies.delete(ctx, old) }
        Store.upsertTorrent(rec); Store.flushNow()
        if (o.seedHere) startSeeding(ctx, rec) else Copies.sealIdle(ctx)
        return rec
    }

    /** Adds a .torrent made elsewhere (or downloaded back from a site) and seeds it from files on this phone. */
    fun reseed(ctx: Context, torrentBytes: ByteArray, dataParent: File): TorrentRecord {
        val made = TorrentCreator.inspect(torrentBytes)
        val ti = org.libtorrent4j.TorrentInfo.bdecode(torrentBytes)
        val content = File(dataParent, made.name)
        if (!content.exists()) {
            require(PathResolver.hasAllFiles()) { "Seeder Pro needs All files access to seed files where they are. Allow it, then try again." }
            throw IllegalArgumentException("Could not find \"${made.name}\" in ${dataParent.absolutePath}. Pick the folder that contains it.")
        }
        val old = Store.torrent(made.id)
        val trackers = TrackerDoctor.trackersIn(torrentBytes)
        val rec = (old ?: TorrentRecord(
            id = made.id, name = made.name, createdAt = System.currentTimeMillis(), contentPath = "", savePath = "", storageMode = StorageMode.ORIGINAL,
            totalSize = 0, fileCount = 0, pieceLength = 0, numPieces = 0, magnet = "",
        )).copy(
            contentPath = content.absolutePath, savePath = dataParent.absolutePath, storageMode = StorageMode.ORIGINAL, sealed = false,
            totalSize = TorrentCreator.realSize(ti), fileCount = TorrentCreator.realFiles(ti), pieceLength = ti.pieceLength(), numPieces = ti.numPieces(),
            magnet = TorrentCreator.magnet(made.v1, made.v2, made.name, trackers), trackers = trackers, dhtOnly = trackers.isEmpty(),
            fingerprint = PathResolver.fingerprint(content), needsCheck = true, excluded = emptyList(), format = made.format, privateTorrent = made.privateTorrent,
        )
        if (old != null) { TorrentEngine.remove(old.id); if (old.storageMode == StorageMode.COPY) Copies.delete(ctx, old) }
        Store.putTorrent(made.id, torrentBytes)
        Store.upsertTorrent(rec)
        startSeeding(ctx, rec)
        return rec
    }

    /** Seeds from the same files in a new place. Every piece is checked first. */
    fun relink(ctx: Context, id: String, content: File) {
        TorrentEngine.remove(id); TorrentEngine.clearProblem(id)
        val ex = Store.torrent(id)?.excluded ?: emptyList()
        Store.editTorrent(id) { it.copy(contentPath = content.absolutePath, savePath = content.absoluteFile.parentFile!!.absolutePath, fingerprint = PathResolver.fingerprint(content, ex), needsCheck = true) }
        Store.logEvent("${Store.torrent(id)?.name}: files found in ${content.parent}. Checking every piece.", 0)
        resume(ctx, id)
    }

    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    /** Starts the service if needed. From the background Android may refuse; the torrent then starts next time Seeder opens. */
    private fun ensureService(ctx: Context): Boolean =
        if (SeedService.running) true else runCatching { SeedService.start(ctx) }.isSuccess

    fun startSeeding(ctx: Context, rec: TorrentRecord) {
        Store.editTorrent(rec.id) { it.copy(state = SeedState.SEEDING, seedHere = true, stopNote = "", seedingSince = if (it.state != SeedState.SEEDING || it.seedingSince == 0L) System.currentTimeMillis() else it.seedingSince) }
        begin(ctx, rec.id)
    }

    /** Decrypts the private copy first if it was put away encrypted, then seeds. */
    private fun begin(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val wasRunning = SeedService.running
        if (!ensureService(app) || (!wasRunning && Store.torrent(id)?.sealed != true)) return // the service adds every seeding torrent when it starts
        io.launch {
            if (Store.torrent(id)?.sealed == true) Copies.open(app, id)?.let { TorrentEngine.problem(id, it); return@launch }
            Store.torrent(id)?.takeIf { it.state == SeedState.SEEDING }?.let { TorrentEngine.seed(it) }
        }
    }

    fun stopSeeding(ctx: Context, id: String, state: SeedState = SeedState.STOPPED, note: String = "") {
        TorrentEngine.remove(id)
        Store.editTorrent(id) { it.copy(state = state, stopNote = note) }
        Copies.sealIdle(ctx)
    }

    fun pause(id: String) { TorrentEngine.pause(id); Store.editTorrent(id) { it.copy(state = SeedState.PAUSED) } }

    fun resume(ctx: Context, id: String) {
        val r0 = Store.torrent(id) ?: return
        // A torrent Seeder stopped on its own starts a fresh seeding period, and a ratio it has already
        // reached is cleared, otherwise it would stop again within seconds of pressing Resume.
        val ratioMet = r0.stopRatio > 0f && r0.totalSize > 0 && r0.uploadedBase.toFloat() / r0.totalSize >= r0.stopRatio
        Store.editTorrent(id) {
            it.copy(state = SeedState.SEEDING, seedHere = true, stopNote = "",
                seedingSince = if (r0.state != SeedState.SEEDING) System.currentTimeMillis() else it.seedingSince,
                stopRatio = if (ratioMet) 0f else it.stopRatio,
                stopWhenSafe = it.stopWhenSafe && r0.safeSince == 0L, safeSince = 0)
        }
        if (TorrentEngine.handle(id) != null) TorrentEngine.resume(id) else begin(ctx, id)
    }

    /** Removes the torrent; deletes private copies only when asked. Original files are never deleted. */
    fun delete(ctx: Context, id: String, deleteCopy: Boolean) {
        val app = ctx.applicationContext
        val r = Store.torrent(id) ?: return
        Store.update { s -> s.copy(torrents = s.torrents.filterNot { it.id == id }, listings = s.listings.filterNot { it.torrentId == id }) }
        Store.removeFiles(id)
        TorrentEngine.clearProblem(id)
        io.launch { // stopping the engine and deleting a large copy can take a while
            uk.jj.seederpro.security.Busy.run(app) {
                TorrentEngine.remove(id)
                if (deleteCopy && r.storageMode == StorageMode.COPY) Copies.delete(app, r)
            }
        }
    }
}

/** Watches folders the user picked. Waits until files stop growing before making torrents. */
class FolderWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = lock.withLock { Store.settle(); scan() }

    private fun scan(): Result {
        // with the lock on, folders are only looked at while the library is open
        if (!Store.ready || !PathResolver.hasAllFiles()) return Result.success()
        return uk.jj.seederpro.security.Busy.run(applicationContext) { look() }
    }

    private fun look(): Result {
        val now = System.currentTimeMillis()
        var made = 0; var forReview = 0; var failed = 0; var personal = 0
        Store.state.value.watchFolders.forEach { wf ->
            val dir = File(wf.path)
            if (!dir.isDirectory) return@forEach
            val set = Store.state.value.settings
            val entries = dir.listFiles()?.filter { !it.name.startsWith(".") && !Excludes.matches(it.name, set.neverInclude) } ?: emptyList()
            val preset = Store.state.value.presets.firstOrNull { it.id == wf.presetId }
            val pending = wf.pending.toMutableMap(); val known = wf.known.toMutableMap()
            for (e in entries) {
                if (isStopped) break
                if (known.containsKey(e.name)) continue
                val size = PathResolver.sizeOf(e)
                val newest = if (e.isFile) e.lastModified() else e.walkTopDown().maxOfOrNull { it.lastModified() } ?: 0
                val settled = pending[e.name] == size && now - newest > 60_000 && size > 0
                if (!settled) { pending[e.name] = size; continue }
                // files that give away personal details are never shared without asking
                if (set.clean != CleanMode.MANUAL && PathResolver.files(e, set.neverInclude).any { Cleaner.inspect(it).isNotEmpty() }) {
                    personal++; known[e.name] = size; pending.remove(e.name)
                    Store.logEvent("${e.name}: not made from the watched folder, because it holds personal details. Use Create to clean and share it.", 1); continue
                }
                val ok = runCatching {
                    val o = (preset?.options ?: Creation.defaults()).copy(seedHere = wf.seedHere)
                    val rec = Creation.create(applicationContext, e, StorageMode.ORIGINAL, o, set.neverInclude, wf.id, isCancelled = { isStopped })
                    Templates.start(rec, wf.templateId)
                    if (wf.autoPublish && wf.siteIds.isNotEmpty()) Publisher.queue(rec.id, wf.siteIds, false) else forReview++
                    made++
                }.isSuccess
                if (!ok && isStopped) break // Android stopped the scan part-way: try this item again next time
                if (!ok) failed++
                known[e.name] = size; pending.remove(e.name)
            }
            Store.update { s -> s.copy(watchFolders = s.watchFolders.map { if (it.id == wf.id) it.copy(pending = pending, known = known, lastScan = now) else it }) }
        }
        if (made > 0 || failed > 0 || personal > 0) notifyMade(made, forReview, failed, personal)
        // a quick follow-up scan to catch files that were still copying
        if (Store.state.value.watchFolders.any { it.pending.isNotEmpty() }) scanSoon(applicationContext, 2)
        return Result.success()
    }

    private fun notifyMade(made: Int, review: Int, failed: Int, personal: Int) {
        val ctx = applicationContext
        val pi = PendingIntent.getActivity(ctx, 9, Intent(ctx, MainActivity::class.java).putExtra("open", "publish"), PendingIntent.FLAG_IMMUTABLE)
        val text = listOfNotNull(
            if (review > 0) "$review ready for you to review before publishing." else if (made > 0) "Listings queued for publishing." else null,
            if (personal > 0) "$personal held back because ${if (personal == 1) "it holds" else "they hold"} personal details. Use Create to clean and share ${if (personal == 1) "it" else "them"}." else null,
            if (failed > 0) "$failed item${if (failed == 1) "" else "s"} couldn't be read. Make those with Create instead." else null,
        ).joinToString(" ")
        val title = if (made > 0) "Made $made new torrent${if (made == 1) "" else "s"} from a watched folder" else "A watched folder needs a look"
        val n = NotificationCompat.Builder(ctx, SeedService.CHANNEL_ALERTS).setSmallIcon(R.drawable.ic_stat_seed)
            .setContentTitle(title)
            .setContentText(text).setAutoCancel(true).setContentIntent(pi).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(77, n) }
    }

    companion object {
        private val lock = Mutex()

        fun schedule(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            if (Store.state.value.settings.monitorEnabled && Store.state.value.watchFolders.isNotEmpty()) {
                wm.enqueueUniquePeriodicWork("watch", ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<FolderWatchWorker>(15, TimeUnit.MINUTES)
                        .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build()).build())
            } else wm.cancelUniqueWork("watch")
        }

        fun scanSoon(ctx: Context, minutes: Long = 0) {
            WorkManager.getInstance(ctx).enqueueUniqueWork("watch-now", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<FolderWatchWorker>().setInitialDelay(minutes, TimeUnit.MINUTES).build())
        }
    }
}

fun WatchFolder.label(): String = File(path).name.ifEmpty { path }
