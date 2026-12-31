// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.libtorrent4j.AlertListener
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.ExternalIpAlert
import org.libtorrent4j.alerts.BlockUploadedAlert
import org.libtorrent4j.alerts.FileErrorAlert
import org.libtorrent4j.alerts.IncomingConnectionAlert
import org.libtorrent4j.alerts.ListenFailedAlert
import org.libtorrent4j.alerts.ListenSucceededAlert
import org.libtorrent4j.alerts.PeerDisconnectedAlert
import org.libtorrent4j.alerts.PortmapAlert
import org.libtorrent4j.alerts.PortmapErrorAlert
import org.libtorrent4j.alerts.StateUpdateAlert
import org.libtorrent4j.alerts.TorrentCheckedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.swig.settings_pack
import uk.jj.seederpro.data.Power
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.Settings
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class Live(
    val id: String,
    val uploadRate: Long = 0,
    val peers: Int = 0,
    val seeds: Int = 0,
    val swarmLeechers: Int = -1,
    val swarmSeeds: Int = -1,
    val uploadedSession: Long = 0,   // file data sent since Seeder added it this time (never reset by pausing)
    val unsaved: Long = 0,           // part of uploadedSession not yet added to the record's saved total
    val checking: Boolean = false,
    val checkProgress: Float = 0f,
    val history: List<Float> = emptyList(),
    val servedPieces: Map<Int, Long> = emptyMap(),
    val others: Int = -1,            // other people with a full copy, as far as can be seen; -1 = nobody has said yet
    val met: Int = 0,                // those of them this phone has seen for itself
    val paused: Boolean = false,
)

data class SessionLive(
    val running: Boolean = false,
    val paused: Boolean = false,
    val pauseReason: String? = null,
    val uploadRate: Long = 0,
    val dhtNodes: Long = 0,
    val incomingSeen: Int = 0,
    val listenPort: Int = 0,
    val listenOk: Boolean = true,
    val portMapped: Boolean = false,
    val portMapFailed: Boolean = false,
    val externalIp: String? = null,
    val history: List<Float> = emptyList(),
    val peersTotal: Int = 0,
    val unsavedTotal: Long = 0,
)

/** Thin, careful wrapper around the libtorrent engine. One instance for the whole app. */
object TorrentEngine {
    private const val TAG = "SeederPro"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: SessionManager? = null
    private var ticker: Job? = null

    private val _live = MutableStateFlow<Map<String, Live>>(emptyMap())
    val live: StateFlow<Map<String, Live>> = _live.asStateFlow()
    private val _session = MutableStateFlow(SessionLive())
    val sessionLive: StateFlow<SessionLive> = _session.asStateFlow()
    /** Torrent id -> plain-English problem (file moved, changed, unreadable …). */
    private val _problems = MutableStateFlow<Map<String, String>>(emptyMap())
    val problems: StateFlow<Map<String, String>> = _problems.asStateFlow()

    private val histories = ConcurrentHashMap<String, ArrayDeque<Float>>()
    private val served = ConcurrentHashMap<String, ConcurrentHashMap<Int, Long>>()
    private val persistedUpload = ConcurrentHashMap<String, Long>()
    private val sessionHistory = ArrayDeque<Float>()
    @Volatile var onCellular: Boolean = false
    @Volatile private var lastAppliedKey = ""

    val isRunning get() = session?.isRunning == true

    /** Starts the engine. [startPaused] keeps every connection closed until resumeAll(), so nothing is sent before the rules allow it. */
    @Synchronized
    fun start(settings: Settings, startPaused: Boolean = false, power: Power = settings.power) {
        if (session?.isRunning == true) return
        lastAppliedKey = ""
        listenSuccesses = 0
        val sm = SessionManager(false)
        sm.addListener(listener)
        val sp = buildSettings(settings, settings.uploadLimitKb, power)
        com.torusapps.engine.TrustedRoots.start()
        val params = SessionParams(sp)
        queued.clear(); resting.clear(); turns.clear(); addedAt.clear(); told.clear()
        sm.start(params)
        if (startPaused) sm.pause()
        session = sm
        _session.update { SessionLive(running = true, paused = startPaused) }
        // torrents are added as takeTurns() gives them a place, so a library of thousands doesn't all load at once
        ticker?.cancel()
        ticker = scope.launch { tick() }
    }

    /**
     * Takes the running engine out of use straight away and returns it, so it can be closed on a background thread.
     * A new start() can begin at once without the old engine being closed on top of it.
     */
    @Synchronized
    fun detach(): SessionManager? {
        persistUploads()
        ticker?.cancel(); ticker = null
        val sm = session ?: return null
        session = null
        runCatching { sm.removeListener(listener) }
        _held.value = emptyMap(); wantRunning.clear()
        _live.value = emptyMap()
        _session.value = SessionLive()
        persistedUpload.clear()
        return sm
    }

    fun stop() { detach()?.let { runCatching { it.stop() } } }

    /** The port Seeder listens on. Chosen at random once (common ports like 6881 are often slowed or blocked) unless set in Settings. */
    fun port(s: Settings): Int = if (s.listenPort in 1024..65535) s.listenPort else 6881

    private fun buildSettings(s: Settings, uploadKb: Int, power: Power): SettingsPack {
        val sp = SettingsPack()
        val p = port(s)
        sp.listenInterfaces("0.0.0.0:$p,[::]:$p")
        sp.setInteger(settings_pack.int_types.max_retry_port_bind.swigValue(), 20)
        sp.setEnableDht(true)
        sp.setEnableLsd(true)
        sp.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), s.portMapping)
        sp.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), s.portMapping)
        sp.uploadRateLimit(if (uploadKb > 0) uploadKb * 1024 else 0)
        // Seeder Pro decides itself which torrents run (see SeedQueue), so libtorrent's own limits are kept out of the way
        sp.activeSeeds(100_000)
        sp.setInteger(settings_pack.int_types.active_limit.swigValue(), 100_000)
        sp.setInteger(settings_pack.int_types.connections_limit.swigValue(), power.connections)
        sp.setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), power.slots)
        sp.setInteger(settings_pack.int_types.num_optimistic_unchoke_slots.swigValue(), (power.slots / 5).coerceAtLeast(1))
        sp.setInteger(settings_pack.int_types.send_buffer_watermark.swigValue(), if (power >= Power.EXTRA) 3 shl 20 else if (power >= Power.FAST) 1 shl 20 else 500 shl 10)
        sp.seedingOutgoingConnections(true)
        // each tracker in a torrent stands on its own, so every one is told, not just the first that answers
        sp.setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        val pol = if (s.encryptionPreferred) settings_pack.enc_policy.pe_enabled.swigValue() else settings_pack.enc_policy.pe_disabled.swigValue()
        sp.setInteger(settings_pack.int_types.out_enc_policy.swigValue(), pol)
        sp.setInteger(settings_pack.int_types.in_enc_policy.swigValue(), pol)
        sp.setInteger(settings_pack.int_types.allowed_enc_level.swigValue(), settings_pack.enc_level.pe_both.swigValue())
        sp.setBoolean(settings_pack.bool_types.prefer_rc4.swigValue(), s.encryptionPreferred)
        // Seeder shows as a standard libtorrent client (libtorrent's own name and ID), like many other apps,
        // so peers can't single it out. The old "-SD" ID belongs to another client that many peers block.
        return sp
    }

    /** Re-applies limits; cheap if nothing changed. */
    fun applyLimits(s: Settings, uploadKb: Int, power: Power) {
        val key = "${s.portMapping}:${s.encryptionPreferred}:$uploadKb:${port(s)}:$power"
        if (key == lastAppliedKey) return
        lastAppliedKey = key
        session?.applySettings(buildSettings(s, uploadKb, power))
    }

    fun pauseAll(reason: String) {
        session?.pause()
        _session.update { it.copy(paused = true, pauseReason = reason) }
    }

    fun resumeAll() {
        session?.resume()
        _session.update { it.copy(paused = false, pauseReason = null) }
    }

    /** Tells trackers and the DHT again that this phone has every torrent (used after the connection changes). */
    fun reannounceAll() = Store.state.value.torrents.forEach { t -> runCatching { handle(t.id)?.forceReannounce() } }

    fun handle(id: String): TorrentHandle? = runCatching { session?.find(Sha1Hash.parseHex(id)) }.getOrNull()?.takeIf { it.isValid }

    /** A handle's id as Seeder Pro knows it. Hybrid torrents have two hashes, so libtorrent's "best" one can't be used. */
    private fun idOf(h: TorrentHandle): String = TorrentCreator.idOf(org.libtorrent4j.InfoHash(h.swig().info_hashes())).also { java.lang.ref.Reference.reachabilityFence(h) }

    /** Starts seeding a record. Checks the files are still exactly as they were first. */
    fun seed(rec: TorrentRecord): String? {
        trouble(rec)?.let { m -> _problems.update { it + (rec.id to m) }; return m }
        _problems.update { it - rec.id }
        addInternal(rec)
        return null
    }

    const val MISSING = "The files were moved or deleted"

    /** Why a torrent can't be seeded from its files right now, or null if they are exactly as they were. */
    private fun trouble(rec: TorrentRecord): String? {
        if (rec.contentPath.isEmpty()) return "This torrent came from a backup, without its files. To seed it here, use Create > Re-seed a .torrent."
        val now = PathResolver.fingerprint(File(rec.contentPath), rec.excluded)
        return when {
            now == "missing" -> "$MISSING from ${File(rec.contentPath).parent}. Put them back, or let Seeder Pro look for them."
            rec.fingerprint.isNotEmpty() && now != rec.fingerprint && !rec.needsCheck -> "The files have changed since the torrent was made. Seeding would send damaged data, so it has been stopped."
            else -> null
        }
    }

    fun problem(id: String, text: String) = _problems.update { it + (id to text) }

    /** Carries on. Files that didn't match the last time are checked again first. */
    private fun goOn(h: TorrentHandle, id: String, stopped: Boolean, run: Boolean) {
        if (stopped && Store.torrent(id)?.needsCheck == true && runCatching { !h.status().state().name.contains("CHECKING") }.getOrDefault(false)) {
            h.forceRecheck(); h.setFlags(TorrentFlags.STOP_WHEN_READY) // in this order, or it would stop before the check
        }
        if (run) h.resume()
    }

    private fun addInternal(rec: TorrentRecord) {
        val sm = session ?: return
        if (rec.sealed) return // decrypted first, then added
        if (handle(rec.id) != null) { resume(rec.id); return }
        val bytes = Store.torrentBytes(rec.id)
        if (bytes == null) { problem(rec.id, "The saved .torrent is missing."); return }
        trouble(rec)?.let { problem(rec.id, it); return }
        runCatching {
            val p = TorrentLinks.params(bytes)
            // Torrents made here skip the slow full check (pieces are verified as they are sent).
            // Torrents made elsewhere are fully checked first, in upload-only mode so nothing is ever downloaded.
            // Those stop as soon as the check is done, so no tracker hears about files that turn out not to match.
            var flags = if (rec.needsCheck) TorrentFlags.UPLOAD_MODE.or_(TorrentFlags.STOP_WHEN_READY) else TorrentFlags.SEED_MODE
            if (rec.superSeed) flags = flags.or_(TorrentFlags.SUPER_SEEDING)
            addedAt[rec.id] = System.currentTimeMillis()
            p.savePath = File(rec.savePath).absolutePath
            p.flags = p.flags.or_(flags)
            sm.swig().async_add_torrent(p.swig())
            java.lang.ref.Reference.reachabilityFence(p)
            persistedUpload[rec.id] = 0L
            wantRunning[rec.id] = true
            limits(rec)
            if (rec.seedingSince == 0L) Store.editTorrent(rec.id) { it.copy(seedingSince = System.currentTimeMillis()) }
        }.onFailure { e ->
            Log.w(TAG, "add failed", e)
            _problems.update { it + (rec.id to "Couldn't start seeding. ${e.plain("Pause it, then resume it to try again.")}") }
        }
    }

    /** Torrents Seeder wants sending. Everything is added "manually managed", so libtorrent never restarts a paused one by itself. */
    private val wantRunning = ConcurrentHashMap<String, Boolean>()

    fun pause(id: String) { wantRunning[id] = false; handle(id)?.pause(); turns.remove(id) }
    fun resume(id: String) { val stopped = wantRunning.put(id, true) == false; handle(id)?.let { goOn(it, id, stopped, id !in queued && id !in resting) } }

    // ---- turns and seeding times ----

    /** Waiting for a place, because the chosen speed only runs so many torrents at once. */
    private val queued: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Outside the times set for that torrent. */
    private val resting: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val turns = ConcurrentHashMap<String, Long>()
    private val addedAt = ConcurrentHashMap<String, Long>()
    private val lastRan = ConcurrentHashMap<String, Long>()
    private val _held = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Torrent id -> why it's not running at the moment, although it is set to seed. */
    val held: StateFlow<Map<String, String>> = _held.asStateFlow()

    /** Decides which torrents run now. Called every few seconds. */
    fun takeTurns(places: Int, inTimes: (TorrentRecord) -> Boolean) {
        if (session == null) return
        val now = System.currentTimeMillis()
        val all = Store.state.value.torrents.filter { it.seedHere && it.state == SeedState.SEEDING && !it.sealed && !_problems.value.containsKey(it.id) && wantRunning[it.id] != false }
        val (open, rest) = all.partition { !it.ownTimes || inTimes(it) }
        val run = SeedQueue.pick(open.map { SeedQueue.Item(it.id, it.priority, it.otherCopies, turns[it.id] ?: 0, lastRan[it.id] ?: 0) }, places, now)
        val why = HashMap<String, String>()
        rest.forEach { t -> why[t.id] = "Outside its times"; hold(t.id, resting, now) }
        open.forEach { t ->
            if (t.id in run) { val was = queued.remove(t.id) or resting.remove(t.id); turns.putIfAbsent(t.id, now); if (was) handle(t.id)?.resume() else if (handle(t.id) == null && now - (addedAt[t.id] ?: 0) > 10_000) addInternal(t) }
            else { why[t.id] = "Waiting its turn"; resting.remove(t.id); hold(t.id, queued, now) }
        }
        if (why != _held.value) _held.value = why
    }

    private fun hold(id: String, set: MutableSet<String>, now: Long) {
        if (turns.remove(id) != null) lastRan[id] = now
        if (set.add(id)) handle(id)?.pause()
    }

    /** Applies a torrent's own speed and connection limits. */
    fun limits(rec: TorrentRecord) {
        val h = handle(rec.id) ?: return
        runCatching { h.setUploadLimit(if (rec.uploadKb > 0) rec.uploadKb * 1024 else 0); h.swig().set_max_connections(if (rec.maxPeers > 0) rec.maxPeers.coerceAtLeast(2) else -1) }
    }

    fun setTrackers(id: String, trackers: List<String>) { runCatching { handle(id)?.apply { replaceTrackers(trackers.map { org.libtorrent4j.AnnounceEntry(it) }); forceReannounce() } } }

    /** Asks the trackers how many people have it, without waiting for the next announcement. */
    fun askSeeds(id: String) { runCatching { handle(id)?.scrapeTracker() } }

    fun remove(id: String) {
        finished.remove(id); downloads.remove(id); told.remove(id)
        wantRunning.remove(id); queued.remove(id); resting.remove(id); turns.remove(id); addedAt.remove(id)
        val h = handle(id) ?: return
        persistUpload(id, runCatching { h.status().allTimeUpload() }.getOrDefault(0L))
        session?.remove(h)
        _live.update { it - id }
        served.remove(id); histories.remove(id); persistedUpload.remove(id)
    }

    fun setSuperSeed(id: String, on: Boolean) {
        val h = handle(id) ?: return
        if (on) h.setFlags(TorrentFlags.SUPER_SEEDING) else h.unsetFlags(TorrentFlags.SUPER_SEEDING)
    }

    fun reannounce(id: String) { handle(id)?.forceReannounce() }

    data class PeerRow(val ip: String, val client: String, val upSpeed: Int, val uploaded: Long, val progress: Float, val incoming: Boolean)

    fun peers(id: String): List<PeerRow> = runCatching {
        handle(id)?.peerInfo()?.map {
            // source bit 0x20 = they connected to us; flag 0x20 = we made the connection
            PeerRow(it.ip(), it.client().ifBlank { "Unknown app" }, it.upSpeed(), it.totalUpload(), it.progress(), (it.source().toInt() and 0x20) != 0 || (it.flags() and 0x20) == 0)
        } ?: emptyList()
    }.getOrDefault(emptyList())

    private val listener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.STATE_UPDATE.swig(), AlertType.BLOCK_UPLOADED.swig(), AlertType.INCOMING_CONNECTION.swig(),
            AlertType.LISTEN_SUCCEEDED.swig(), AlertType.LISTEN_FAILED.swig(), AlertType.PORTMAP.swig(),
            AlertType.FILE_ERROR.swig(), AlertType.TORRENT_ERROR.swig(), AlertType.TORRENT_CHECKED.swig(),
            AlertType.ADD_TORRENT.swig(), AlertType.PORTMAP_ERROR.swig(), AlertType.EXTERNAL_IP.swig(), AlertType.PEER_DISCONNECTED.swig(),
        )

        override fun alert(alert: Alert<*>) {
            when (alert) {
                is StateUpdateAlert -> onStates(alert)
                is BlockUploadedAlert -> {
                    val id = idOf(alert.handle())
                    served.getOrPut(id) { ConcurrentHashMap<Int, Long>() }[alert.pieceIndex()] = System.currentTimeMillis()
                    downloads.getOrPut(id) { ConcurrentHashMap() }.getOrPut(key(alert.endpoint().toString())) { Progress() }.blocks++
                }
                is IncomingConnectionAlert -> _session.update { it.copy(incomingSeen = it.incomingSeen + 1) }
                is ListenSucceededAlert -> { listenSuccesses++; _session.update { it.copy(listenPort = alert.port(), listenOk = true) } }
                is ListenFailedAlert -> {
                    // Many networks and VPNs have no IPv6. Only a failure to listen at all is a real problem.
                    val v6 = runCatching { alert.address().isV6 }.getOrDefault(false)
                    if (!v6 && listenSuccesses == 0) _session.update { it.copy(listenOk = false) }
                }
                is PortmapAlert -> _session.update { it.copy(portMapped = true, portMapFailed = false) }
                is PortmapErrorAlert -> _session.update { it.copy(portMapFailed = !it.portMapped) }
                is ExternalIpAlert -> runCatching { alert.externalAddress().toString() }.getOrNull()?.let { ip -> _session.update { it.copy(externalIp = ip) } }
                is AddTorrentAlert -> onAdded(alert)
                is PeerDisconnectedAlert -> onLeft(alert)
                is FileErrorAlert -> {
                    val id = idOf(alert.handle())
                    _problems.update { it + (id to "A file could not be read: ${File(alert.filename()).name}. It may have been moved, renamed or deleted.") }
                    wantRunning[id] = false
                    alert.handle().pause()
                }
                is TorrentCheckedAlert -> onChecked(alert.handle())
                is TorrentErrorAlert -> {
                    val id = idOf(alert.handle())
                    _problems.update { it + (id to "Seeding stopped. ${fileTrouble(alert.error().message.orEmpty())}") }
                }
                else -> {}
            }
        }
    }

    @Volatile private var listenSuccesses = 0

    /**
     * Who was seen with a full copy lately, and how far those downloading have got. Kept as scrambled numbers that
     * only mean something until the app closes, and never saved. It lets "safe to stop" work without a tracker.
     */
    private val finished = ConcurrentHashMap<String, ConcurrentHashMap<Int, Long>>()
    private class Progress { @Volatile var part = 0f; @Volatile var blocks = 0 }
    private val downloads = ConcurrentHashMap<String, ConcurrentHashMap<Int, Progress>>()
    private val salt = java.util.UUID.randomUUID().toString()
    private fun key(s: String) = (s + salt).hashCode()
    private val FULL_COPY = org.libtorrent4j.swig.libtorrent_errors.upload_upload_connection.swigValue()

    /** Two people with a full copy have nothing to give each other, so torrent apps let go as soon as a download finishes. */
    private fun onLeft(a: PeerDisconnectedAlert) {
        val id = idOf(a.handle()); val at = a.endpoint()
        val p = downloads[id]?.remove(key(at.toString()))
        val whole = p != null && (Store.torrent(id)?.totalSize ?: 0L).let { it > 0 && p.part + p.blocks * 16384.0 / it >= 0.995 }
        if (whole || a.error().value == FULL_COPY || a.reason() == org.libtorrent4j.alerts.CloseReason.UPLOAD_TO_UPLOAD) finished.getOrPut(id) { ConcurrentHashMap() }[key(at.address().toString())] = System.currentTimeMillis()
    }

    private fun lookAtDownloads() = _live.value.values.filter { it.peers > 0 }.take(100).forEach { l ->
        runCatching { handle(l.id)?.peerInfo()?.forEach { i -> downloads.getOrPut(l.id) { ConcurrentHashMap() }.getOrPut(key(i.ip())) { Progress() }.apply { part = i.progress(); blocks = 0 } } }
    }

    /** Other full copies as the trackers count them, looked up now and then because it means asking the engine. */
    private val told = ConcurrentHashMap<String, Int>()
    private fun askTrackers() = _live.value.values.filter { it.swarmSeeds >= 0 && !it.paused }.forEach { l ->
        val n = runCatching { handle(l.id)?.let { TorrentLinks.othersSeen(it) } }.getOrNull() ?: -1
        if (n < 0) told.remove(l.id) else told[l.id] = n
        // a quiet torrent sends no news of its own, so the figure is put in here
        _live.update { m -> m[l.id]?.let { m + (l.id to it.copy(others = othersOf(n, it.met))) } ?: m }
    }
    private fun othersOf(told: Int, met: Int) = maxOf(told, met).let { if (told < 0 && it == 0) -1 else it }

    private const val SEEN_FOR = 60 * 60_000L
    private fun seenFull(id: String, now: Long): Int = finished[id]?.let { m -> m.entries.removeIf { now - it.value > SEEN_FOR }; m.size } ?: 0

    /** Every torrent is taken off libtorrent's automatic queue, so a pause stays a pause until Seeder resumes it. */
    private fun onAdded(a: AddTorrentAlert) {
        if (runCatching { a.error().isError }.getOrDefault(false)) return
        val h = runCatching { a.handle() }.getOrNull()?.takeIf { it.isValid } ?: return
        runCatching {
            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
            val id = idOf(h)
            val rec = Store.torrent(id)
            val run = wantRunning[id] != false && id !in queued && id !in resting && rec != null && rec.state == SeedState.SEEDING && !_problems.value.containsKey(id)
            if (run) h.resume() else h.pause()
        }
    }

    private fun onStates(a: StateUpdateAlert) {
        val now = System.currentTimeMillis()
        val map = _live.value.toMutableMap()
        a.status().forEach { st ->
            val id = runCatching { TorrentCreator.idOf(st.infoHashes) }.getOrNull() ?: return@forEach
            val hist = histories.getOrPut(id) { ArrayDeque() }
            hist.addLast(st.uploadPayloadRate().toFloat()); while (hist.size > 90) hist.removeFirst()
            val sv = served[id]?.let { m -> m.entries.removeIf { now - it.value > 8000 }; HashMap(m) } ?: emptyMap()
            val stateName = st.state().name
            // all_time_upload counts file data only and, unlike total_upload, is not reset when the torrent is paused
            val sent = st.allTimeUpload()
            val running = !st.flags().and_(TorrentFlags.PAUSED).non_zero()
            val met = maxOf(st.numSeeds(), st.listSeeds(), seenFull(id, now))
            map[id] = Live(
                others = othersOf(if (running) told[id] ?: -1 else -1, met),
                met = met,
                id = id,
                uploadRate = st.uploadPayloadRate().toLong(),
                peers = st.numPeers(),
                seeds = st.numSeeds(),
                swarmLeechers = st.numIncomplete(),
                swarmSeeds = st.numComplete(),
                uploadedSession = sent,
                unsaved = (sent - (persistedUpload[id] ?: 0L)).coerceAtLeast(0L),
                checking = stateName.contains("CHECKING"),
                checkProgress = st.progress(),
                history = hist.toList(),
                servedPieces = sv,
                paused = st.flags().and_(TorrentFlags.PAUSED).non_zero(),
            )
        }
        _live.value = map
    }

    /** The full check of a re-seeded torrent has finished: keep it only if every piece matched. */
    private fun onChecked(h: TorrentHandle) {
        val id = runCatching { idOf(h) }.getOrNull() ?: return
        val r = Store.torrent(id) ?: return
        if (!r.needsCheck) return
        val p = runCatching { h.status().progress() }.getOrDefault(0f)
        if (p >= 0.9999f) {
            Store.editTorrent(id) { it.copy(needsCheck = false) }
            _problems.update { it - id }
            if (wantRunning[id] != false && id !in queued && id !in resting) h.resume()
        } else {
            _problems.update { it + (id to "Only ${(p * 100).toInt()}% of the files match this torrent. Pick the folder with the exact files, or remove it.") }
            wantRunning[id] = false
            h.pause()
        }
    }

    private suspend fun tick() {
        var n = 0
        while (scope.isActive) {
            val sm = session ?: break
            runCatching { sm.postTorrentUpdates() }
            val lv = _live.value
            val rate = lv.values.sumOf { it.uploadRate }
            sessionHistory.addLast(rate.toFloat()); while (sessionHistory.size > 90) sessionHistory.removeFirst()
            _session.update {
                it.copy(uploadRate = rate, dhtNodes = runCatching { sm.dhtNodes() }.getOrDefault(0),
                    history = sessionHistory.toList(), peersTotal = lv.values.sumOf { l -> l.peers },
                    unsavedTotal = lv.values.sumOf { l -> l.unsaved })
            }
            if (++n % 15 == 0) { persistUploads(); lookAtDownloads(); askTrackers(); countCopies(); enforceStopRules() }
            delay(1000)
        }
    }

    private fun persistUploads() {
        _live.value.values.forEach { persistUpload(it.id, it.uploadedSession) }
    }

    @Synchronized
    private fun persistUpload(id: String, sessionTotal: Long) {
        val prev = persistedUpload[id] ?: 0L
        val delta = sessionTotal - prev
        if (delta <= 0) return
        persistedUpload[id] = sessionTotal
        Store.editTorrent(id) { it.copy(uploadedBase = it.uploadedBase + delta) }
        val cell = onCellular
        Store.settings { s -> s.copy(totalUploaded = s.totalUploaded + delta, mobileUsedBytes = if (cell) s.mobileUsedBytes + delta else s.mobileUsedBytes, mobileDayBytes = if (cell) s.mobileDayBytes + delta else s.mobileDayBytes) }
        Stats.sent(id, delta, cell)
    }

    /** Set by the service, to tell the user when a torrent becomes safe to stop or when theirs is the last copy. */
    @Volatile var onCopies: (TorrentRecord, Safety.Change) -> Unit = { _, _ -> }

    /** Keeps track of how many other people have each torrent in full. */
    private fun countCopies() {
        val now = System.currentTimeMillis(); val need = Store.state.value.settings.safeCopies
        _live.value.values.filter { !it.paused && !it.checking && it.others >= 0 }.forEach { l ->
            val r = Store.torrent(l.id) ?: return@forEach
            val (new, change) = Safety.update(r, l.others, need, now)
            if (new != r) Store.editTorrent(l.id) { new.copy(uploadedBase = it.uploadedBase, state = it.state) }
            if (change != null) onCopies(new, change)
        }
    }

    private fun enforceStopRules() {
        val now = System.currentTimeMillis()
        Store.state.value.torrents.filter { it.state == SeedState.SEEDING && it.seedHere }.forEach { r ->
            val ratioHit = r.stopRatio > 0f && r.totalSize > 0 && r.uploadedBase.toFloat() / r.totalSize >= r.stopRatio
            val timeHit = r.stopAfterHours > 0 && r.seedingSince > 0 && now - r.seedingSince >= r.stopAfterHours * 3_600_000L
            val safeHit = r.stopWhenSafe && Safety.settled(r, now)
            if (ratioHit || timeHit || safeHit) {
                val note = if (ratioHit) "Stopped on its own: it reached your ratio of ${r.stopRatio}." else if (timeHit) "Stopped on its own: it had seeded for your ${r.stopAfterHours} hours."
                    else "Stopped on its own: ${r.otherCopies} other people have a full copy."
                remove(r.id)
                Store.editTorrent(r.id) { it.copy(state = SeedState.STOPPED, stopNote = note) }
                Store.logEvent("${r.name}: ${note.lowercase().replaceFirstChar { it.uppercase() }}", 0)
                uk.jj.seederpro.SeederApp.ctx?.let { Copies.sealIdle(it) }
            }
        }
    }

    fun clearProblem(id: String) = _problems.update { it - id }

    /** Shows given figures in the UI without a running engine (used to render the store screenshots). */
    fun showPreview(live: Map<String, Live>, ses: SessionLive) { _live.value = live; _session.value = ses }
}
