// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uk.jj.seederpro.R
import uk.jj.seederpro.data.BatterySaver
import uk.jj.seederpro.data.Phase
import uk.jj.seederpro.data.Power
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.Settings
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Copies
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Handovers
import uk.jj.seederpro.engine.Stats
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.security.Busy
import uk.jj.seederpro.security.Flags
import uk.jj.seederpro.ui.MainActivity
import java.util.Calendar

/** Decides, in plain English, whether seeding should wait right now. */
object Rules {
    data class Conditions(
        val online: Boolean, val wifi: Boolean, val cellular: Boolean, val vpn: Boolean,
        val battery: Int, val charging: Boolean, val saver: Boolean, val now: Calendar,
        val vpnNetwork: Network? = null, val heat: Heat = Heat.COOL,
    )

    /**
     * [reason] is null when seeding can go ahead. [rule] names the rule (for the activity log).
     * [grace] rules only pause once they have lasted [GRACE_MS], so a brief drop-out never stops seeding.
     * [keepRunning] rules are shown but never pause the engine (it waits for the connection by itself).
     * [overridable] rules can be skipped for an hour with "Seed anyway".
     */
    data class Verdict(
        val reason: String?, val uploadKb: Int, val rule: String? = null,
        val grace: Boolean = false, val keepRunning: Boolean = false, val overridable: Boolean = false,
        val power: Power = Power.NORMAL,
    )

    /** How warm the phone is, from Android's own reading and the battery's temperature. */
    enum class Heat { COOL, WARM, HOT }

    @Volatile private var lastHeat = Heat.COOL

    /** Going back down needs a few degrees of cooling, so seeding doesn't flick on and off. */
    fun heat(status: Int, batteryC: Float, was: Heat): Heat = when {
        status >= PowerManager.THERMAL_STATUS_SEVERE || batteryC >= 45f -> Heat.HOT
        was == Heat.HOT && (status >= PowerManager.THERMAL_STATUS_MODERATE || batteryC >= 41f) -> Heat.HOT
        status >= PowerManager.THERMAL_STATUS_MODERATE || batteryC >= 41f -> Heat.WARM
        was != Heat.COOL && batteryC >= 38.5f -> Heat.WARM
        else -> Heat.COOL
    }

    /** The speed actually used: Ultra needs Wi-Fi and a charger unless that's switched off, and a warm phone goes gently. */
    fun power(s: Settings, c: Conditions): Power = when {
        s.heatGuard && c.heat != Heat.COOL -> Power.GENTLE
        s.power == Power.ULTRA && s.ultraGuard && !(c.wifi && c.charging) -> Power.EXTRA
        else -> s.power
    }

    const val GRACE_MS = 15_000L

    fun read(ctx: Context): Conditions {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") val all = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
        val nets = all.map { it.second }
        val active = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val wifi = nets.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) }
        val cell = !wifi && nets.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
        val vpnNet = all.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }?.first
        val online = active?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).let { if (it in 0..100) it else 100 }
        val plugged = bm.isCharging || runCatching {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            (ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        }.getOrDefault(false)
        val pm = ctx.getSystemService(PowerManager::class.java)
        val temp = runCatching { @Suppress("UnspecifiedRegisterReceiverFlag") (ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f }.getOrDefault(0f)
        val heat = heat(runCatching { pm.currentThermalStatus }.getOrDefault(0), temp, lastHeat).also { lastHeat = it }
        return Conditions(online, wifi, cell, vpnNet != null, level, plugged, pm.isPowerSaveMode, Calendar.getInstance(), vpnNet, heat)
    }

    fun inSchedule(s: Settings, c: Calendar) = inTimes(s.scheduleStart, s.scheduleEnd, s.scheduleDays, c)

    fun inTimes(start: Int, end: Int, days: Int, c: Calendar): Boolean {
        val day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
        // the same start and end time means all day on the chosen days
        if (start == end) return (days shr day) and 1 == 1
        val mins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val inWindow = if (start < end) mins in start until end
        else mins >= start || mins < end
        // a window that crosses midnight belongs to the day it started
        val startDay = if (start > end && mins < end) (day + 6) % 7 else day
        return inWindow && (days shr startDay) and 1 == 1
    }

    /** [vpnGuarded] is true when Seeder is locked to the VPN, so a VPN drop-out cannot send anything outside it. */
    fun decide(s: Settings, c: Conditions, override: Boolean = false, vpnGuarded: Boolean = false): Verdict {
        var kb = s.uploadLimitKb
        if (c.cellular && s.mobileUploadLimitKb > 0) kb = if (kb > 0) minOf(kb, s.mobileUploadLimitKb) else s.mobileUploadLimitKb
        if (c.saver && s.batterySaver == BatterySaver.SLOW) kb = if (kb > 0) minOf(kb, 50) else 50
        if (s.heatGuard && c.heat == Heat.WARM) kb = if (kb > 0) minOf(kb, 512) else 512
        val pw = power(s, c)
        fun v(reason: String, rule: String, grace: Boolean = true, keep: Boolean = false, over: Boolean = true) =
            Verdict(reason, kb, rule, grace, keep, over, pw)
        return when {
            !s.seedingEnabled -> Verdict("Paused by you", kb, "user", power = pw)
            s.vpnOnly && !c.vpn -> v("Waiting for your VPN", "vpn", grace = vpnGuarded, over = false)
            !c.online -> v("Waiting for an internet connection", "online", keep = true, over = false)
            s.heatGuard && c.heat == Heat.HOT -> v("Letting the phone cool down", "heat", over = false)
            override -> Verdict(null, kb, power = pw)
            s.wifiOnly && !c.wifi -> v("Waiting for Wi-Fi", "wifi")
            s.chargingOnly && !c.charging -> v("Waiting for the charger", "charging")
            s.minBattery > 0 && !c.charging && c.battery < s.minBattery -> v("Waiting: battery below ${s.minBattery}%", "battery")
            c.saver && s.batterySaver == BatterySaver.PAUSE -> v("Waiting: Battery Saver is on", "saver")
            s.scheduleEnabled && !inSchedule(s, c.now) -> v("Outside your seeding times (${Fmt.hm(s.scheduleStart)} to ${Fmt.hm(s.scheduleEnd)})", "schedule", grace = false)
            c.cellular && s.mobileCapMb > 0 && s.mobileUsedBytes >= s.mobileCapMb * 1024L * 1024L -> v("Mobile data allowance used up (${s.mobileCapMb} MB this month)", "cap", grace = false)
            c.cellular && s.mobileDayCapMb > 0 && s.mobileDayBytes >= s.mobileDayCapMb * 1024L * 1024L -> v("Today's mobile data limit reached (${s.mobileDayCapMb} MB)", "daycap", grace = false)
            else -> Verdict(null, kb, power = pw)
        }
    }

    /** What the setting behind each rule is called, for the status card. */
    fun why(rule: String?): String? = when (rule) {
        "vpn" -> "\"Seed only when a VPN is on\" is switched on in Settings."
        "online" -> "Seeder Pro keeps everything ready and carries on by itself as soon as the connection is back."
        "wifi" -> "\"Wi-Fi only\" is switched on in Settings."
        "charging" -> "\"Only while charging\" is switched on in Settings."
        "battery" -> "\"Minimum battery\" is set in Settings."
        "saver" -> "Settings say to pause while Battery Saver is on."
        "schedule" -> "\"Seeding times\" are set in Settings."
        "cap" -> "Your monthly mobile data allowance in Settings has been reached."
        "daycap" -> "Your daily mobile data limit in Settings has been reached. It starts again at midnight."
        "heat" -> "The heat guard in Settings protects the battery. Taking the phone out of its case or off the charger helps."
        else -> null
    }
}

/** One status, shared by the app, the notification, the widget and the quick-settings tile, so they always agree. */
enum class Mode { OFF, SEEDING, READY, PAUSED, WAITING, LOCKED }

data class SeedStatus(
    val mode: Mode = Mode.OFF,
    val title: String = "Off",
    val detail: String? = null,
    val rule: String? = null,
    val since: Long = 0,
    val engineHeld: Boolean = false,   // connections are actually paused right now
    val canSeedAnyway: Boolean = false,
    val anywayUntil: Long = 0,
    val power: Power = Power.NORMAL,   // the speed in use right now
) {
    /** Seeder is on and will seed (or is waiting to): the button shows Pause. */
    val active get() = mode == Mode.SEEDING || mode == Mode.READY || mode == Mode.WAITING
}

/** Every Pause, Resume, Start and Stop goes through here, from the app, notification, widget or tile. */
object SeedControl {
    private val _status = MutableStateFlow(SeedStatus())
    val status: StateFlow<SeedStatus> = _status.asStateFlow()
    internal fun publish(s: SeedStatus) { _status.value = s }

    @Volatile var anywayUntil = 0L
        private set
    private var lastTap = 0L
    internal val kick = Channel<Unit>(Channel.CONFLATED)

    /** Ignores a second tap within 0.7 s, so a double tap can't undo itself. */
    @Synchronized
    private fun tapOk(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTap < 700) return false
        lastTap = now; return true
    }

    /** Resume or Start was pressed while the library was locked. Acted on once it's opened. */
    @Volatile internal var wanted = false

    fun toggle(ctx: Context) {
        if (!tapOk()) return
        when {
            !Store.canSeed -> start(ctx)
            !SeedService.running -> start(ctx)
            Store.state.value.settings.seedingEnabled -> pause()
            else -> resume(ctx)
        }
    }

    fun start(ctx: Context) {
        if (!Store.canSeed) { wanted = true; if (!SeedService.running) runCatching { SeedService.start(ctx) }; kick.trySend(Unit); return }
        Store.settings { it.copy(seedingEnabled = true) }
        if (!SeedService.running) { Store.logEvent("Started by you", 2); runCatching { SeedService.start(ctx) } }
        kick.trySend(Unit)
    }

    fun pause() {
        if (!Store.state.value.settings.seedingEnabled) return
        Store.settings { it.copy(seedingEnabled = false) }
        Store.logEvent("Paused by you", 3)
        kick.trySend(Unit)
    }

    fun resume(ctx: Context) {
        if (!Store.canSeed) return start(ctx)
        val was = Store.state.value.settings.seedingEnabled
        Store.settings { it.copy(seedingEnabled = true) }
        if (!was) Store.logEvent("Resumed by you", 2)
        if (!SeedService.running) runCatching { SeedService.start(ctx) }
        kick.trySend(Unit)
    }

    /** Seeds for an hour even though a rule (Wi-Fi only, charging, battery, times, data allowance) says wait. Never skips the VPN rule. */
    fun seedAnyway(ctx: Context) {
        anywayUntil = System.currentTimeMillis() + 3_600_000L
        Store.logEvent("Seeding anyway for 1 hour (chosen by you)", 2)
        resume(ctx)
    }

    fun cancelAnyway() { anywayUntil = 0; kick.trySend(Unit) }

    fun stop(ctx: Context) = SeedService.stop(ctx)
}

class SeedService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wake: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var boundVpn: Network? = null
    private var engineHeld = false
    private var ruleNow: String? = null
    private var ruleSince = 0L
    private var ruleHeld = false
    private var lastNotif = ""
    private var lastNotifAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        val first = build("Starting…", null, Mode.READY, false)
        if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, first)
        running = true; Flags.seedingOn(this, true)
        scope.launch {
            launch { Store.state.map { it.settings }.distinctUntilChanged().collect { SeedControl.kick.trySend(Unit) } }
            while (isActive) {
                waitForLibrary()
                begin()
                loop() // until the library is closed
            }
        }
    }

    /** With the lock on, nothing can be seeded after a restart until the app has been unlocked once. */
    private suspend fun waitForLibrary() {
        while (!Store.canSeed) {
            if (Store.phase.value != Phase.OPENING) {
                releaseLocks()
                val title = "Locked"; val text = "Open Seeder Pro and unlock it to carry on seeding."
                if (SeedControl.status.value.mode != Mode.LOCKED) {
                    SeedControl.publish(SeedStatus(Mode.LOCKED, title, text))
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(title, text, Mode.LOCKED, false))
                    updateWidgets(this, title, false); runCatching { TileService.requestListeningState(this, ComponentName(this, SeedTileService::class.java)) }
                }
            }
            withTimeoutOrNull(5000) { Store.phase.first { it == Phase.READY } }
        }
        lastNotif = ""
        if (SeedControl.wanted) { SeedControl.wanted = false; Store.settings { it.copy(seedingEnabled = true) } }
    }

    private suspend fun begin() {
        usingLibrary = true
        // the port is chosen once, at random, before the engine first listens
        if (Store.state.value.settings.listenPort == 0) Store.settings { it.copy(listenPort = (20000..59999).random()) }
        val s = Store.state.value.settings
        val c = Rules.read(this)
        bindVpn(s, c)
        val v = Rules.decide(s, c, vpnGuarded = boundVpn != null)
        // at start nothing is sent until the rules allow it (no grace period yet)
        val hold = v.reason != null && !v.keepRunning
        TorrentEngine.onCopies = { t, change -> Alerts.copies(this, t, change) }
        TorrentEngine.start(s, startPaused = hold, power = v.power)
        engineHeld = hold; ruleNow = null; ruleHeld = false
        if (hold) { ruleNow = v.rule; ruleSince = System.currentTimeMillis(); ruleHeld = true } else takeLocks()
        // copies put away encrypted are opened again for anything that should be seeding
        Store.state.value.torrents.filter { it.sealed && it.seedHere && it.state == SeedState.SEEDING }.forEach { t -> scope.launch { Copies.open(this@SeedService, t.id)?.let { TorrentEngine.problem(t.id, it) } } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopEverything(); return START_NOT_STICKY }
        }
        return START_STICKY
    }

    /** With "Seed only when a VPN is on", the whole app is locked to the VPN: if it drops, nothing can go out another way. */
    private fun bindVpn(s: Settings, c: Rules.Conditions): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        if (s.vpnOnly) {
            val n = c.vpnNetwork
            if (n != null && n != boundVpn) {
                val ok = runCatching { cm.bindProcessToNetwork(n) }.getOrDefault(false)
                if (ok) { val changed = boundVpn != null; boundVpn = n; return changed || TorrentEngine.isRunning }
            }
        } else if (boundVpn != null) {
            runCatching { cm.bindProcessToNetwork(null) }
            boundVpn = null
            return true
        }
        return false
    }

    private fun restartEngine(s: Settings, hold: Boolean, power: Power) {
        TorrentEngine.detach()?.let { old -> Thread { runCatching { old.stop() } }.start() }
        TorrentEngine.start(s, startPaused = hold, power = power)
    }

    /** Lets go of the library: the engine stops, and nothing from the library stays in memory here. */
    private fun release() {
        TorrentEngine.detach()?.let { old -> Thread { runCatching { old.stop() } }.start() }
        releaseLocks(); engineHeld = false; ruleNow = null
        usingLibrary = false
    }

    private val SEEDS_EVERY = 30 * 60_000L

    private suspend fun loop() {
        var tick = 0; var last = SystemClock.elapsedRealtime(); var asked = last - SEEDS_EVERY + 60_000
        while (scope.isActive) {
            if (!Store.canSeed) { release(); return }
            if (AppLock.locked.value && AppLock.password.value && !Busy.now) {
                val set = Store.state.value.settings
                // paused, or not meant to seed while locked: nothing needs what's in memory, so all of it goes
                if (!set.seedingEnabled || !set.seedLocked) { release(); AppLock.settleNow(this); if (!Store.canSeed) return; usingLibrary = true; begin() }
                // otherwise seeding carries on without the library or its key
                else if (Store.ready) { AppLock.settleNow(this); if (!Store.canSeed) { release(); return } }
            }
            val st = Store.state.value
            val s = resetCounters(st.settings)
            val c = Rules.read(this)
            TorrentEngine.onCellular = c.cellular
            val now = System.currentTimeMillis()
            val override = SeedControl.anywayUntil > now
            if (!override && SeedControl.anywayUntil != 0L) { SeedControl.cancelAnyway(); Store.logEvent("\"Seed anyway\" hour is over. Your rules apply again.", 0) }

            // a new VPN connection (or the setting changing) needs fresh connections locked to it
            if (bindVpn(s, c)) {
                val v0 = Rules.decide(s, c, override, boundVpn != null)
                val hold = v0.reason != null && !v0.keepRunning && !v0.grace
                restartEngine(s, hold, v0.power); engineHeld = hold
            }
            val v = Rules.decide(s, c, override, boundVpn != null)

            // track how long the current rule has applied
            if (v.rule != ruleNow) {
                endRule(ruleNow, now)
                ruleNow = v.rule; ruleSince = now; ruleHeld = false
            }
            val shouldHold = when {
                v.reason == null || v.keepRunning -> false
                !v.grace -> true
                else -> now - ruleSince >= Rules.GRACE_MS
            }
            if (shouldHold != engineHeld) {
                if (shouldHold) {
                    TorrentEngine.pauseAll(v.reason ?: "Paused"); releaseLocks()
                    if (v.rule != "user") Store.logEvent("${v.reason}. Seeding paused.", 1)
                    ruleHeld = true
                } else { TorrentEngine.resumeAll(); takeLocks() }
                engineHeld = shouldHold
            }
            TorrentEngine.applyLimits(s, v.uploadKb, v.power)
            if (tick++ % 3 == 0) TorrentEngine.takeTurns(v.power.torrents) { t -> Rules.inTimes(t.timesStart, t.timesEnd, t.timesDays, c.now) }
            // trackers say how many full copies there are when they're asked, and otherwise only now and then
            if (!engineHeld && s.seedChecks && (!c.cellular || s.seedCountOnMobile) && SystemClock.elapsedRealtime() - asked >= SEEDS_EVERY) { asked = SystemClock.elapsedRealtime(); st.torrents.filter { it.seedHere && it.state == SeedState.SEEDING && it.trackers.isNotEmpty() }.take(200).forEach { TorrentEngine.askSeeds(it.id) } }
            if (tick % 300 == 0) scope.launch { runCatching { Handovers.check(this@SeedService) } }

            val active = st.torrents.count { it.seedHere && it.state == SeedState.SEEDING }
            val ses = TorrentEngine.sessionLive.value
            val mode = when {
                v.rule == "user" -> Mode.PAUSED
                v.reason != null -> Mode.WAITING
                active == 0 -> Mode.READY
                else -> Mode.SEEDING
            }
            val title = when (mode) {
                Mode.PAUSED -> "Paused by you"
                Mode.WAITING -> v.reason!!
                Mode.READY -> "On · nothing to seed yet"
                else -> "Seeding $active torrent${if (active == 1) "" else "s"}" + if (override) " (seeding anyway)" else ""
            }
            val left = ((Rules.GRACE_MS - (now - ruleSince)) / 1000).coerceAtLeast(0)
            val detail = when (mode) {
                Mode.PAUSED -> "Nothing is being sent. Tap Resume when you're ready."
                Mode.WAITING -> when {
                    v.keepRunning -> "Seeding carries on by itself when you're back online."
                    !shouldHold -> "Still seeding. If this lasts another ${left}s, seeding pauses until it changes."
                    else -> "Seeding carries on by itself when this changes."
                }
                else -> "${ses.peersTotal} connected · ${Fmt.rate(ses.uploadRate)} up · ${Fmt.bytes(s.totalUploaded + ses.unsavedTotal)} shared"
            }
            if (mode == Mode.SEEDING) { val t = SystemClock.elapsedRealtime(); if (t - last >= 60_000) { Stats.seeded((t - last) / 1000); last = t } } else last = SystemClock.elapsedRealtime()
            val status = SeedStatus(mode, title, detail, v.rule, ruleSince, engineHeld, v.overridable && mode == Mode.WAITING, SeedControl.anywayUntil, v.power)
            SeedControl.publish(status)

            val key = "$title|$mode|${status.canSeedAnyway}"
            if (key != lastNotif || now - lastNotifAt > 3000) {
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(title, detail, mode, status.canSeedAnyway))
                if (key != lastNotif) { updateWidgets(this, title, status.active); runCatching { TileService.requestListeningState(this, ComponentName(this, SeedTileService::class.java)) } }
                lastNotif = key; lastNotifAt = now
            }
            // wake at once when a setting changes or a button is pressed, otherwise check every second
            withTimeoutOrNull(1000) { SeedControl.kick.receive() }
        }
    }

    /** Writes how a rule ended to the activity log, so it's always clear why seeding stopped or carried on. */
    private fun endRule(rule: String?, now: Long) {
        if (rule == null || rule == "user") return
        val dur = Fmt.duration(now - ruleSince)
        val what = when (rule) {
            "vpn" -> "VPN"; "online" -> "Internet connection"; "wifi" -> "Wi-Fi"; "charging" -> "Charger"
            "battery" -> "Battery"; "heat" -> "Temperature"; "saver" -> "Battery Saver"; "schedule" -> "Seeding times"; else -> "Data allowance"
        }
        when {
            ruleHeld -> { Store.logEvent("$what OK again after $dur. Seeding resumed.", 2); TorrentEngine.reannounceAll() }
            rule == "online" && now - ruleSince > 2000 -> { Store.logEvent("Connection dropped for $dur. Seeding carried on.", 0); TorrentEngine.reannounceAll() }
            rule != "online" && now - ruleSince > 2000 -> Store.logEvent("$what dropped out for $dur. Too short to pause, so seeding carried on.", 0)
        }
    }

    /** Starts the monthly and daily mobile data counts again when the month or day changes. */
    private fun resetCounters(s: Settings): Settings {
        val m = Calendar.getInstance().let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }; val d = Stats.today()
        if (s.mobileMonth == m && s.mobileDay == d) return s
        Store.settings { it.copy(mobileMonth = m, mobileUsedBytes = if (it.mobileMonth == m) it.mobileUsedBytes else 0, mobileDay = d, mobileDayBytes = if (it.mobileDay == d) it.mobileDayBytes else 0) }
        return Store.state.value.settings
    }

    @SuppressLint("WakelockTimeout")
    private fun takeLocks() {
        if (wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SeederPro:seeding").apply { setReferenceCounted(false); acquire() }
        if (wifiLock == null) {
            @Suppress("DEPRECATION")
            val mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .createWifiLock(mode, "SeederPro:wifi").apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching { wake?.release() }; wake = null
        runCatching { wifiLock?.release() }; wifiLock = null
    }

    private fun build(title: String, text: String?, mode: Mode, anyway: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        fun act(code: Int, action: String) = PendingIntent.getBroadcast(this, code, Intent(this, ActionReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, CHANNEL_SEED)
            .setSmallIcon(R.drawable.ic_stat_seed)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setColor(0xFF2EE6A6.toInt())
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .setSubText(when (mode) { Mode.PAUSED -> "Paused"; Mode.WAITING -> "Waiting"; else -> null })
        if (mode == Mode.LOCKED) { b.addAction(0, "Unlock", open); b.addAction(0, "Stop", act(2, ACTION_STOP)); return b.build() }
        if (mode == Mode.PAUSED) b.addAction(0, "Resume", act(1, ACTION_RESUME)) else b.addAction(0, "Pause", act(1, ACTION_PAUSE))
        if (anyway) b.addAction(0, "Seed anyway", act(5, ACTION_ANYWAY))
        b.addAction(0, "Stop", act(2, ACTION_STOP))
        return b.build()
    }

    private fun stopEverything() {
        TorrentEngine.detach()?.let { old -> Thread { runCatching { old.stop() } }.start() } // closing can take a few seconds
        releaseLocks()
        if (boundVpn != null) { runCatching { getSystemService(ConnectivityManager::class.java).bindProcessToNetwork(null) }; boundVpn = null }
        running = false; usingLibrary = false; Flags.seedingOn(this, false)
        SeedControl.publish(SeedStatus())
        Store.logEvent("Stopped by you", 3)
        updateWidgets(this, "Off", false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        Store.flushNow()
        if (running) { running = false; TorrentEngine.detach()?.let { old -> Thread { runCatching { old.stop() } }.start() } }
        if (boundVpn != null) { runCatching { getSystemService(ConnectivityManager::class.java).bindProcessToNetwork(null) }; boundVpn = null }
        usingLibrary = false
        SeedControl.publish(SeedStatus())
        releaseLocks()
        AppLock.settle(this)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_SEED = "seeding"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_MAKE = "making"
        const val NOTIF_ID = 42
        const val ACTION_STOP = "uk.jj.seederpro.STOP"
        const val ACTION_TOGGLE = "uk.jj.seederpro.TOGGLE"
        const val ACTION_PAUSE = "uk.jj.seederpro.PAUSE"
        const val ACTION_RESUME = "uk.jj.seederpro.RESUME"
        const val ACTION_ANYWAY = "uk.jj.seederpro.ANYWAY"
        @Volatile var running = false
        /** Seeding is running, so when the app locks it needs its part of the library kept (see [uk.jj.seederpro.data.Held]). */
        @Volatile var usingLibrary = false

        /** Ends the service without touching the library, which is about to be erased. */
        fun halt(ctx: Context) { usingLibrary = false; ctx.stopService(Intent(ctx, SeedService::class.java)) }

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SeedService::class.java))
        }

        fun stop(ctx: Context) {
            if (running) ctx.startService(Intent(ctx, SeedService::class.java).setAction(ACTION_STOP))
        }

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_SEED, "Seeding", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while Seeder Pro is sharing your files"; setShowBadge(false)
            })
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERTS, "Needs your attention", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Listings that need a login, approval or a check, new files found in watched folders, and torrents that are safe to stop"
            })
            nm.createNotificationChannel(NotificationChannel(CHANNEL_MAKE, "Making torrents", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows progress while torrents are being made"; setShowBadge(false)
            })
        }

        fun updateWidgets(ctx: Context, line: String, active: Boolean) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SeedWidget::class.java))
            if (ids.isEmpty()) return
            val rv = RemoteViews(ctx.packageName, R.layout.widget_seed)
            rv.setTextViewText(R.id.w_sub, line)
            // the button always shows what it will do: pause while on, play while paused or off
            rv.setImageViewResource(R.id.w_btn, if (active) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            rv.setContentDescription(R.id.w_btn, if (active) "Pause seeding" else "Start seeding")
            rv.setOnClickPendingIntent(R.id.w_btn, PendingIntent.getBroadcast(ctx, 3, Intent(ctx, ActionReceiver::class.java).setAction(ACTION_TOGGLE), PendingIntent.FLAG_IMMUTABLE))
            rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 4, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            mgr.updateAppWidget(ids, rv)
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            SeedService.ACTION_STOP -> SeedControl.stop(ctx)
            SeedService.ACTION_TOGGLE -> SeedControl.toggle(ctx)
            SeedService.ACTION_PAUSE -> SeedControl.pause()
            SeedService.ACTION_RESUME -> SeedControl.resume(ctx)
            SeedService.ACTION_ANYWAY -> SeedControl.seedAnyway(ctx)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // the library may still be opening, or locked, so this uses settings that are kept outside it
        val go = when (intent.action) { Intent.ACTION_BOOT_COMPLETED -> Flags.startOnBoot(ctx); Intent.ACTION_MY_PACKAGE_REPLACED -> Flags.seedingOn(ctx); else -> false }
        if (go) runCatching { SeedService.start(ctx) }
    }
}

class SeedWidget : android.appwidget.AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val st = SeedControl.status.value
        SeedService.updateWidgets(ctx, st.title, st.active)
    }
}

class SeedTileService : TileService() {
    override fun onStartListening() {
        val t = qsTile ?: return
        val st = SeedControl.status.value
        t.state = if (st.active) android.service.quicksettings.Tile.STATE_ACTIVE else android.service.quicksettings.Tile.STATE_INACTIVE
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = when (st.mode) {
            Mode.OFF -> "Off"; Mode.PAUSED -> "Paused"; Mode.WAITING -> "Waiting"; Mode.LOCKED -> "Locked"; else -> "On"
        }
        t.updateTile()
    }

    override fun onClick() {
        SeedControl.toggle(this)
        onStartListening()
    }
}
