// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.data

import android.content.Context
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import uk.jj.seederpro.security.LibraryKey
import java.util.concurrent.ConcurrentHashMap

/** Files kept inside the encrypted library. */
enum class Blob { TORRENT, IMAGE, PROOF }

/** Where the library is kept. The app uses [CipherLibrary]; tests use [MemoryLibrary]. */
interface Library {
    fun load(): AppState
    /** Writes only what changed between [old] (what is on disk) and [new]. */
    fun save(old: AppState?, new: AppState)
    fun put(kind: Blob, id: String, owner: String, data: ByteArray)
    fun get(kind: Blob, id: String): ByteArray?
    fun remove(kind: Blob, id: String)
    fun removeOwned(kind: Blob, owner: String)
    fun size(): Long
    /** Null when healthy, otherwise what SQLite reported. */
    fun check(): String?
    /** A small note kept beside the library's contents. */
    fun note(name: String): String? = null
    fun note(name: String, value: String?) {}
    /** Makes sure everything saved so far is on disk. */
    fun sync() {}
    fun close()
}

/** The parts of the library that are lists, each row stored on its own so a change to one torrent never rewrites the rest. */
private class Part<T>(val kind: Int, val ser: KSerializer<T>, val id: (T) -> String, val read: (AppState) -> List<T>, val write: (AppState, List<T>) -> AppState)

private val PARTS: List<Part<*>> = listOf(
    Part(1, TorrentRecord.serializer(), { it.id }, { it.torrents }, { s, l -> s.copy(torrents = l) }),
    Part(2, Listing.serializer(), { it.torrentId }, { it.listings }, { s, l -> s.copy(listings = l) }),
    Part(3, Template.serializer(), { it.id }, { it.templates }, { s, l -> s.copy(templates = l) }),
    Part(4, Submission.serializer(), { it.id }, { it.submissions }, { s, l -> s.copy(submissions = l) }),
    Part(5, SiteAccount.serializer(), { it.siteId }, { it.accounts }, { s, l -> s.copy(accounts = l) }),
    Part(6, WatchFolder.serializer(), { it.id }, { it.watchFolders }, { s, l -> s.copy(watchFolders = l) }),
    Part(7, Preset.serializer(), { it.id }, { it.presets }, { s, l -> s.copy(presets = l) }),
    Part(8, StatDay.serializer(), { it.day.toString() }, { it.stats }, { s, l -> s.copy(stats = l) }),
    Part(9, Remote.serializer(), { it.id }, { it.remotes }, { s, l -> s.copy(remotes = l) }),
    Part(10, OwnSite.serializer(), { it.id }, { it.ownSites }, { s, l -> s.copy(ownSites = l) }),
    Part(11, SavedFilter.serializer(), { it.id }, { it.filters }, { s, l -> s.copy(filters = l) }),
)

/** The library database: always encrypted with SQLCipher (AES-256) under the key from [LibraryKey]. */
class CipherLibrary private constructor(context: Context, private val key: ByteArray) : SQLiteOpenHelper(
    context, LibraryKey.DB_NAME, key, null, 1, 0,
    net.zetetic.database.DatabaseErrorHandler { _, _ -> throw IllegalStateException("The library can't be read. It has been left as it is.") }, null, true,
), Library {
    companion object {
        private const val CHUNK = 512 * 1024 // a row must stay well inside SQLite's cursor window
        @Volatile private var native = false
        fun open(context: Context): CipherLibrary {
            if (!native) { System.loadLibrary("sqlcipher"); native = true }
            val lib = CipherLibrary(context.applicationContext, LibraryKey.sqlKey())
            try { lib.writableDatabase } catch (e: Throwable) { runCatching { lib.close() }; throw e }
            return lib
        }
    }

    private val file = context.getDatabasePath(LibraryKey.DB_NAME)

    /** Closes the database and blanks its key, which is kept as bytes because text can't be wiped from memory. */
    @Synchronized override fun close() { try { super.close() } finally { key.fill(0) } }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT NOT NULL) WITHOUT ROWID")
        db.execSQL("CREATE TABLE items(kind INTEGER NOT NULL, id TEXT NOT NULL, ord INTEGER NOT NULL, json TEXT NOT NULL, PRIMARY KEY(kind,id)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE blobs(kind INTEGER NOT NULL, id TEXT NOT NULL, part INTEGER NOT NULL, owner TEXT NOT NULL, data BLOB NOT NULL, PRIMARY KEY(kind,id,part))")
        db.execSQL("CREATE INDEX blobs_owner ON blobs(kind,owner)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    @Synchronized override fun load(): AppState {
        val db = readableDatabase
        val kv = HashMap<String, String>()
        db.rawQuery("SELECT k,v FROM kv", null).use { c -> while (c.moveToNext()) kv[c.getString(0)] = c.getString(1) }
        if (kv.isEmpty()) return AppState()
        var s = AppState(
            settings = kv["settings"]?.let { AppJson.decodeFromString(Settings.serializer(), it) } ?: Settings(),
            events = kv["events"]?.let { AppJson.decodeFromString(ListSerializer(SeedEvent.serializer()), it) } ?: emptyList(),
            releaseKey = kv["releaseKey"] ?: "",
            searches = kv["searches"]?.let { AppJson.decodeFromString(ListSerializer(String.serializer()), it) } ?: emptyList(),
        )
        PARTS.forEach { p -> s = readPart(db, p, s) }
        return s
    }

    private fun <T> readPart(db: SQLiteDatabase, p: Part<T>, s: AppState): AppState {
        val out = ArrayList<T>()
        db.rawQuery("SELECT json FROM items WHERE kind=? ORDER BY ord", arrayOf(p.kind.toString())).use { c -> while (c.moveToNext()) out += AppJson.decodeFromString(p.ser, c.getString(0)) }
        return p.write(s, out)
    }

    @Synchronized override fun save(old: AppState?, new: AppState) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            fun kv(k: String, v: String) = db.execSQL("INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", arrayOf<Any>(k, v))
            if (old?.settings != new.settings) kv("settings", AppJson.encodeToString(Settings.serializer(), new.settings))
            if (old == null || old.events !== new.events) kv("events", AppJson.encodeToString(ListSerializer(SeedEvent.serializer()), new.events))
            if (old == null || old.searches != new.searches) kv("searches", AppJson.encodeToString(ListSerializer(String.serializer()), new.searches))
            if (old == null || old.releaseKey != new.releaseKey) kv("releaseKey", new.releaseKey)
            PARTS.forEach { writePart(db, it, old, new) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun <T> writePart(db: SQLiteDatabase, p: Part<T>, old: AppState?, new: AppState) {
        val now = p.read(new); val was = old?.let { p.read(it) }
        if (was === now) return
        val before = HashMap<String, Pair<Int, T>>(); was?.forEachIndexed { i, t -> before[p.id(t)] = i to t }
        now.forEachIndexed { i, t ->
            val b = before.remove(p.id(t))
            if (b == null || b.second !== t && b.second != t) db.execSQL("INSERT OR REPLACE INTO items(kind,id,ord,json) VALUES(?,?,?,?)", arrayOf<Any>(p.kind, p.id(t), i, AppJson.encodeToString(p.ser, t)))
            else if (b.first != i) db.execSQL("UPDATE items SET ord=? WHERE kind=? AND id=?", arrayOf<Any>(i, p.kind, p.id(t)))
        }
        if (was == null) {
            val keep = now.map { p.id(it) }.toSet(); val gone = ArrayList<String>()
            db.rawQuery("SELECT id FROM items WHERE kind=?", arrayOf(p.kind.toString())).use { c -> while (c.moveToNext()) if (c.getString(0) !in keep) gone += c.getString(0) }
            gone.forEach { db.execSQL("DELETE FROM items WHERE kind=? AND id=?", arrayOf<Any>(p.kind, it)) }
        } else before.keys.forEach { db.execSQL("DELETE FROM items WHERE kind=? AND id=?", arrayOf<Any>(p.kind, it)) }
    }

    @Synchronized override fun put(kind: Blob, id: String, owner: String, data: ByteArray) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM blobs WHERE kind=? AND id=?", arrayOf<Any>(kind.ordinal, id))
            var o = 0; var n = 0
            do {
                val e = minOf(data.size, o + CHUNK)
                db.execSQL("INSERT INTO blobs(kind,id,part,owner,data) VALUES(?,?,?,?,?)", arrayOf<Any>(kind.ordinal, id, n++, owner, data.copyOfRange(o, e))); o = e
            } while (o < data.size)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized override fun get(kind: Blob, id: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream(); var any = false
        readableDatabase.rawQuery("SELECT data FROM blobs WHERE kind=? AND id=? ORDER BY part", arrayOf(kind.ordinal.toString(), id)).use { c -> while (c.moveToNext()) { any = true; out.write(c.getBlob(0)) } }
        return if (any) out.toByteArray() else null
    }

    @Synchronized override fun remove(kind: Blob, id: String) = writableDatabase.execSQL("DELETE FROM blobs WHERE kind=? AND id=?", arrayOf<Any>(kind.ordinal, id))
    @Synchronized override fun removeOwned(kind: Blob, owner: String) = writableDatabase.execSQL("DELETE FROM blobs WHERE kind=? AND owner=?", arrayOf<Any>(kind.ordinal, owner))

    @Synchronized override fun note(name: String): String? = readableDatabase.rawQuery("SELECT v FROM kv WHERE k=?", arrayOf("note:$name")).use { c -> if (c.moveToNext()) c.getString(0) else null }
    @Synchronized override fun note(name: String, value: String?) {
        if (value == null) writableDatabase.execSQL("DELETE FROM kv WHERE k=?", arrayOf<Any>("note:$name")) else writableDatabase.execSQL("INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", arrayOf<Any>("note:$name", value))
    }

    override fun size(): Long = listOf(file.path, file.path + "-wal").sumOf { java.io.File(it).length() }

    @Synchronized override fun check(): String? {
        val said = ArrayList<String>()
        // SQLCipher checks every page's authentication code, then SQLite checks the structure
        readableDatabase.rawQuery("PRAGMA cipher_integrity_check", null).use { c -> while (c.moveToNext() && said.size < 5) said += c.getString(0) }
        readableDatabase.rawQuery("PRAGMA integrity_check", null).use { c -> while (c.moveToNext() && said.size < 5) c.getString(0).let { if (it != "ok") said += it } }
        return said.joinToString("\n").ifEmpty { null }
    }
}

/** Keeps everything in memory. Used by the tests. */
class MemoryLibrary : Library {
    private var state = AppState()
    private val notes = ConcurrentHashMap<String, String>()
    override fun note(name: String) = notes[name]
    override fun note(name: String, value: String?) { if (value == null) notes.remove(name) else notes[name] = value }
    private val blobs = ConcurrentHashMap<Pair<Blob, String>, Pair<String, ByteArray>>()
    override fun load() = state
    override fun save(old: AppState?, new: AppState) { state = new }
    override fun put(kind: Blob, id: String, owner: String, data: ByteArray) { blobs[kind to id] = owner to data }
    override fun get(kind: Blob, id: String) = blobs[kind to id]?.second
    override fun remove(kind: Blob, id: String) { blobs.remove(kind to id) }
    override fun removeOwned(kind: Blob, owner: String) { blobs.entries.removeIf { it.key.first == kind && it.value.first == owner } }
    override fun size() = blobs.values.sumOf { it.second.size.toLong() }
    override fun check(): String? = null
    override fun close() {}
}
