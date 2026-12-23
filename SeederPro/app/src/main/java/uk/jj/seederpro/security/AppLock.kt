// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com. Based on DHT Crawler Pro.
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.security

import uk.jj.seederpro.engine.plain
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.jj.seederpro.data.Phase
import uk.jj.seederpro.data.Settings
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.service.SeedService
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Work that needs the library open even if the app locks meanwhile (making a torrent, sealing a copy, a backup). */
object Busy {
    private val n = AtomicInteger()
    val now get() = n.get() > 0
    fun <T> run(ctx: Context, block: () -> T): T { n.incrementAndGet(); try { return block() } finally { if (n.decrementAndGet() == 0) AppLock.settle(ctx) } }
}

/** The few settings needed before the library is open. They say nothing about what is in it. */
object Flags {
    private fun p(c: Context) = c.getSharedPreferences("flags", Context.MODE_PRIVATE)
    fun theme(c: Context) = p(c).getInt("theme", 0)
    fun reduceMotion(c: Context) = p(c).getBoolean("motion", false)
    fun startOnBoot(c: Context) = p(c).getBoolean("boot", false)
    /** Seeding was on, and nobody pressed Stop. An update or Android closing the app doesn't change this. */
    fun seedingOn(c: Context) = p(c).getBoolean("on", false)
    fun seedingOn(c: Context, on: Boolean) = p(c).edit().putBoolean("on", on).apply()
    fun mirror(c: Context, s: Settings) = p(c).edit().putInt("theme", s.theme).putBoolean("motion", s.reduceMotion).putBoolean("boot", s.startOnBoot).apply()
    fun clear(c: Context) { c.deleteSharedPreferences("flags") }
}

/**
 * The lock in front of the app. The PIN or password opens the library itself (see [LibraryKey]): when the app locks,
 * the library is closed and its key is wiped from memory. Seeding can carry on without them (see
 * [uk.jj.seederpro.data.Held]). Only work the user started, such as making a torrent, keeps it open until it's done.
 */
object AppLock {
    val TIMES = linkedMapOf("Immediately" to 0L, "30 seconds" to 30_000L, "1 minute" to 60_000L, "5 minutes" to 300_000L)
    /** While the phone's own file picker or settings page is open the app isn't being left, so it gets longer. */
    private const val PICKER_MS = 180_000L

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private val _password = MutableStateFlow(false)
    /** Whether the lock is on. */
    val password: StateFlow<Boolean> = _password.asStateFlow()
    /** Whether the lock is a PIN rather than a password. */
    @Volatile var pin = false
        private set
    /** "PIN" or "password", for messages. */
    val word get() = if (pin) "PIN" else "password"
    private var leftAt = 0L
    private var picking = false
    private var pending: Runnable? = null

    private fun prefs(c: Context) = c.getSharedPreferences("app_security", Context.MODE_PRIVATE)
    fun timeout(c: Context) = prefs(c).getLong("timeout", 30_000L).coerceIn(0, 300_000L)
    fun setTimeout(c: Context, v: Long) { prefs(c).edit().putLong("timeout", v.coerceIn(0, 300_000L)).apply() }
    fun timeoutLabel(c: Context) = TIMES.entries.firstOrNull { it.value == timeout(c) }?.key ?: "30 seconds"

    fun init(c: Context) { refresh(c); _locked.value = _password.value }
    fun refresh(c: Context) { pin = LibraryKey.usesPin(c); _password.value = LibraryKey.passwordOn(c) }

    /** The app is opening one of the phone's own screens and will be back. */
    fun picking() { picking = true }

    fun left(c: Context) {
        Store.flushNow()
        if (!_password.value || _locked.value) return
        leftAt = SystemClock.elapsedRealtime()
        val app = c.applicationContext
        val r = Runnable { if (leftAt != 0L) lock(app) }
        pending?.let { main.removeCallbacks(it) }; pending = r
        main.postDelayed(r, wait(c))
    }

    fun returned(c: Context) {
        pending?.let { main.removeCallbacks(it) }; pending = null
        val away = if (leftAt == 0L) 0 else SystemClock.elapsedRealtime() - leftAt
        val limit = wait(c)
        val was = leftAt; leftAt = 0L; picking = false
        if (was != 0L && _password.value && away >= limit) lock(c)
    }

    private fun wait(c: Context) = if (picking) maxOf(PICKER_MS, timeout(c)) else timeout(c)

    fun lock(c: Context) {
        if (!_password.value) return
        _locked.value = true; leftAt = 0L; picking = false
        clearShared(c)
        if (Store.state.value.settings.forgetSites) forgetSites()
        settle(c)
    }

    // closing and unlocking take turns, so a key that has just been unlocked is never wiped by a close that began earlier
    private val turn = Any()
    @Volatile private var opening = false
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "lock").apply { isDaemon = true } }

    /** Closes the library if the app is locked and nothing the user started still needs it. */
    fun settle(c: Context) { val app = c.applicationContext; worker.execute { settleNow(app) } }

    fun settleNow(c: Context) = synchronized(turn) {
        if (!_locked.value || !_password.value || Busy.now || opening) return
        when {
            // the seeding service lets go by itself when it isn't meant to seed while locked
            SeedService.usingLibrary && !Store.state.value.settings.seedLocked -> return
            SeedService.usingLibrary && Store.canSeed -> if (!Store.hold(c)) Store.close(Phase.LOCKED)
            Store.canSeed -> Store.close(Phase.LOCKED)
        }
        LibraryKey.close()
    }

    /** Runs [use] with the library key that a fingerprint or face check has just decrypted. */
    internal fun withFingerprint(use: () -> Unit) { opening = true; try { synchronized(turn) { use() } } catch (e: Throwable) { opening = false; throw e } }

    /** Checks the password. Returns null once unlocked, otherwise what to tell the user. Slow on purpose: call it off the main thread. */
    fun unlock(c: Context, password: CharArray): String? = try {
        synchronized(turn) { LibraryKey.unlock(c, password) { erase(c) }; opened(c) }
    } catch (_: PasswordGuard.Erased) { PasswordGuard.Erased().message } catch (e: Exception) { e.plain("Couldn't unlock. Try again.") }

    fun unlockWithBiometrics(a: Activity, done: (String?) -> Unit) = Biometrics.unlock(a) { ok, why ->
        if (!ok) done(why) else Thread { val e = try { synchronized(turn) { opened(a.applicationContext) } } finally { opening = false }; main.post { done(e) } }.start()
    }

    private fun opened(c: Context): String? {
        val p = Store.open(c)
        if (p != Phase.READY) return Store.failure ?: "The library couldn't be opened."
        _locked.value = false; leftAt = 0L
        return null
    }

    // The library may be open because seeding carried on: turning the password on or off must not lock the user out.
    fun turnOn(c: Context, secret: CharArray, pin: Boolean) { LibraryKey.setPassword(c, secret, pin); refresh(c); _locked.value = false }
    fun change(c: Context, old: CharArray, new: CharArray, pin: Boolean) { LibraryKey.changePassword(c, old, new, pin) { erase(c) }; refresh(c) }
    fun turnOff(c: Context, current: CharArray) { LibraryKey.removePassword(c, current) { erase(c) }; refresh(c); _locked.value = false }

    /** Deletes the library, its key, private copies and site sessions, then starts a new, empty library. Original files are never touched. */
    fun erase(c: Context) {
        val app = c.applicationContext
        LibraryKey.erase(app) {
            SeedService.halt(app)
            runCatching { TorrentEngine.detach()?.stop() }
            Store.close(Phase.OPENING)
            val copies = PathResolver.wipeCopies(app) && uk.jj.seederpro.data.Held.wipe(app)
            clearShared(app); forgetSites(); Flags.clear(app)
            runCatching { app.getSystemService(android.app.NotificationManager::class.java).cancelAll() }
            copies
        }
        refresh(app); _locked.value = false
        Store.open(app)
    }

    /** Removes anything decrypted for sharing or uploading. */
    fun clearShared(c: Context) { runCatching { File(c.cacheDir, "share").deleteRecursively() } }

    fun forgetSites() {
        val done = CountDownLatch(1)
        val work = Runnable { runCatching { CookieManager.getInstance().apply { removeAllCookies(null); flush() }; WebStorage.getInstance().deleteAllData() }; done.countDown() }
        if (Looper.myLooper() == Looper.getMainLooper()) work.run() else { main.post(work); runCatching { done.await(3, TimeUnit.SECONDS) } }
    }
}
