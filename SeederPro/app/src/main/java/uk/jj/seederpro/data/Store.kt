// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.data

import uk.jj.seederpro.engine.plain
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import uk.jj.seederpro.security.LibraryKey
import java.util.UUID

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

/** Whether the encrypted library can be used right now. HELD: the app is locked and only seeding carries on, without the library (see [Held]). */
enum class Phase { OPENING, LOCKED, HELD, READY, FAILED }

/**
 * Everything Seeder Pro knows, held in memory while the library is open and written to the encrypted
 * library as it changes. While the library is locked there is nothing here, and changes are ignored.
 */
@OptIn(FlowPreview::class)
object Store {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Any()
    private var library: Library? = null
    private var saved: AppState? = null
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()
    private val _phase = MutableStateFlow(Phase.OPENING)
    val phase: StateFlow<Phase> = _phase.asStateFlow()
    val ready get() = _phase.value == Phase.READY
    /** There's enough in memory to seed: the whole library, or while the app is locked just what seeding needs. */
    val canSeed get() = _phase.value.let { it == Phase.READY || it == Phase.HELD }
    internal var openLibrary: (Context) -> Library = { CipherLibrary.open(it) }
    @Volatile var failure: String? = null
        private set
    private var started = false

    @Synchronized
    fun init(ctx: Context) {
        if (started) return
        started = true
        // a save that fails once must not stop every later save
        _state.drop(1).debounce(400).onEach { runCatching { flush() } }.launchIn(scope)
        // opening uses the phone's security chip, which can take a moment, so never on the main thread
        scope.launch { open(ctx.applicationContext) }
    }

    /** Opens the library if its key is available. With the password on and not yet given, it stays locked. */
    fun open(ctx: Context): Phase {
        synchronized(gate) {
            if (library != null && _phase.value != Phase.HELD) return _phase.value
            // still locked: seeding carries on with what it has
            if (_phase.value == Phase.HELD && !LibraryKey.isOpen) return Phase.HELD
            try {
                if (!LibraryKey.isOpen) {
                    if (LibraryKey.passwordOn(ctx)) {
                        val broken = LibraryKey.recoveryNeeded(ctx)
                        failure = if (broken) "The library's key can't be read. Restart the phone and try again. If it still can't be read, the library can't be recovered and has to be started again." else null
                        return (if (broken) Phase.FAILED else Phase.LOCKED).also { _phase.value = it }
                    }
                    LibraryKey.ensure(ctx)
                }
                val lib = openLibrary(ctx)
                val s = try { lib.load() } catch (e: Throwable) { lib.close(); throw e }
                val key = lib.note(HELD)
                val inMemory = if (_phase.value == Phase.HELD) _state.value else null
                val held = inMemory ?: key?.let { Held.read(ctx, java.util.Base64.getDecoder().decode(it)) }
                val before = library
                attach(lib, s)
                if (held != null) { _state.value = Held.merge(s, held); flush() }
                // only once the changes are safely in the library
                before?.let { runCatching { it.close() } }
                Held.wipe(ctx); if (key != null) lib.note(HELD, null)
            } catch (e: Throwable) {
                failure = e.plain("The library couldn't be opened.")
                _phase.value = Phase.FAILED
            }
            return _phase.value
        }
    }

    /** Waits (not for long) until it's known whether the library is open or locked. For work Android starts by itself. */
    suspend fun settle() { kotlinx.coroutines.withTimeoutOrNull(20_000) { phase.first { it != Phase.OPENING } } }

    private fun attach(lib: Library, s: AppState) {
        library = lib; saved = s; _state.value = s; failure = null; _phase.value = Phase.READY
    }

    private const val HELD = "held"

    /**
     * The app has locked while torrents are seeding: closes the library, keeps only what seeding needs, and lets the
     * key be wiped. False if it couldn't, and then the library should be closed altogether.
     */
    fun hold(ctx: Context): Boolean = synchronized(gate) {
        val lib = library ?: return false
        if (_phase.value == Phase.HELD) return true
        if (_phase.value != Phase.READY) return false
        val key = Held.newKey()
        try {
            flush()
            val small = Held.trim(_state.value)
            lib.note(HELD, java.util.Base64.getEncoder().encodeToString(key))
            Held.wipe(ctx)
            val held = HoldLibrary(Held.file(ctx), Held.cache(ctx), key, small.torrents.asSequence().mapNotNull { t -> lib.get(Blob.TORRENT, t.id)?.let { t.id to it } })
            library = held; saved = small; _phase.value = Phase.HELD; _state.value = small
            runCatching { lib.close() }
            return true
        } catch (_: Throwable) { key.fill(0); Held.wipe(ctx); return false }
    }

    /** Uses an in-memory library, for tests. */
    fun testing(s: AppState = AppState()) = synchronized(gate) { attach(MemoryLibrary(), s) }

    /** Saves, then closes the library and forgets everything in memory. */
    fun close(next: Phase = Phase.LOCKED) = synchronized(gate) {
        runCatching { flush() }
        runCatching { library?.close() }
        library = null; saved = null
        _phase.value = next
        _state.value = AppState()
    }

    private fun flush() = synchronized(gate) {
        val lib = library ?: return@synchronized
        val now = _state.value
        if (now === saved) return@synchronized
        lib.save(saved, now); saved = now
    }

    fun flushNow() { runCatching { flush(); synchronized(gate) { library?.sync() } } }

    fun update(block: (AppState) -> AppState) = synchronized(gate) { if (library != null) _state.value = block(_state.value) }

    fun settings(block: (Settings) -> Settings) = update { it.copy(settings = block(it.settings)) }

    fun upsertTorrent(t: TorrentRecord) = update { s ->
        s.copy(torrents = (s.torrents.filterNot { it.id == t.id } + t).sortedByDescending { it.createdAt })
    }

    fun torrent(id: String) = _state.value.torrents.firstOrNull { it.id == id }

    fun editTorrent(id: String, block: (TorrentRecord) -> TorrentRecord) = update { s ->
        s.copy(torrents = s.torrents.map { if (it.id == id) block(it) else it })
    }

    fun upsertListing(l: Listing) = update { s -> s.copy(listings = s.listings.filterNot { it.torrentId == l.torrentId } + l) }

    fun upsertSubmission(sub: Submission) = update { s -> s.copy(submissions = s.submissions.filterNot { it.id == sub.id } + sub) }

    fun editSubmission(id: String, block: (Submission) -> Submission) = update { s ->
        s.copy(submissions = s.submissions.map { if (it.id == id) block(it).copy(updatedAt = System.currentTimeMillis()) else it })
    }

    /** Adds a line to the seeding activity log (newest first, last 150 kept). */
    fun logEvent(text: String, kind: Int = 0) = update { s -> s.copy(events = (listOf(SeedEvent(System.currentTimeMillis(), text, kind)) + s.events).take(150)) }

    fun account(siteId: String): SiteAccount = _state.value.accounts.firstOrNull { it.siteId == siteId } ?: SiteAccount(siteId)

    fun upsertAccount(a: SiteAccount) = update { s -> s.copy(accounts = s.accounts.filterNot { it.siteId == a.siteId } + a) }

    // ---- files kept inside the library ----

    private fun <T> lib(use: (Library) -> T): T? = synchronized(gate) { library?.let(use) }

    fun torrentBytes(id: String): ByteArray? = lib { it.get(Blob.TORRENT, id) }
    fun putTorrent(id: String, bytes: ByteArray) { lib { it.put(Blob.TORRENT, id, id, bytes) } ?: throw LibraryKey.Locked() }
    fun image(id: String): ByteArray? = lib { it.get(Blob.IMAGE, id) }
    fun addImage(torrentId: String, bytes: ByteArray): String { val id = UUID.randomUUID().toString(); lib { it.put(Blob.IMAGE, id, torrentId, bytes) } ?: throw LibraryKey.Locked(); return id }
    fun putImage(id: String, torrentId: String, bytes: ByteArray) { lib { it.put(Blob.IMAGE, id, torrentId, bytes) } }
    fun removeImage(id: String) { lib { it.remove(Blob.IMAGE, id) } }
    fun proof(id: String): ByteArray? = lib { it.get(Blob.PROOF, id) }
    fun putProof(id: String, bytes: ByteArray) { lib { it.put(Blob.PROOF, id, id, bytes) } }
    fun removeFiles(torrentId: String) { lib { it.remove(Blob.TORRENT, torrentId); it.remove(Blob.PROOF, torrentId); it.removeOwned(Blob.IMAGE, torrentId) } }
    fun librarySize(): Long = lib { it.size() } ?: 0
    fun checkLibrary(): String? { flushNow(); return lib { it.check() } }
}
