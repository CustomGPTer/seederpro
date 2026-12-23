// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.R
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Job
import uk.jj.seederpro.engine.Maker
import uk.jj.seederpro.engine.Step
import uk.jj.seederpro.ui.MainActivity

/** Keeps the phone working while torrents are being made, and shows how far it has got. Ends by itself. */
class MakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var lastStart = 0
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SeedService.ensureChannels(this)
        if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(ID, build(Maker.jobs.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, build(Maker.jobs.value))
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SeederPro:making").apply { setReferenceCounted(false); acquire(12 * 3_600_000L) }
        scope.launch {
            delay(300)
            do {
                while (Maker.working) { getSystemService(NotificationManager::class.java).notify(ID, build(Maker.jobs.value)); delay(700) }
                finished()
            } while (!stopSelfResult(lastStart)) // false when something else was added at the last moment
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == CANCEL) Maker.cancelAll()
        return START_NOT_STICKY
    }

    private fun open(code: Int) = PendingIntent.getActivity(this, code, Intent(this, MainActivity::class.java).putExtra("open", "making").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun build(jobs: List<Job>): Notification {
        val now = jobs.firstOrNull { !it.over && it.step != Step.WAITING } ?: jobs.firstOrNull { !it.over }
        val n = jobs.count { it.over } + 1
        val names = !Store.state.value.settings.hideDetails && !(AppLock.password.value && AppLock.locked.value)
        val b = NotificationCompat.Builder(this, SeedService.CHANNEL_MAKE).setSmallIcon(R.drawable.ic_stat_seed).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setColor(0xFFF6CB52.toInt())
            .setContentTitle(if (jobs.size > 1) "Making torrent ${minOf(n, jobs.size)} of ${jobs.size}" else "Making a torrent")
            .setContentText(now?.let { (if (names) it.name + " · " else "") + it.step.label })
            .setCategory(NotificationCompat.CATEGORY_PROGRESS).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setContentIntent(open(21))
            .setProgress(100, ((now?.progress ?: 0f) * 100).toInt(), now == null || now.step == Step.WAITING)
        return b.addAction(0, "Cancel", PendingIntent.getService(this, 22, Intent(this, MakeService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)).build()
    }

    private fun finished() {
        val j = Maker.jobs.value; val ok = j.count { it.step == Step.DONE }; val bad = j.count { it.step == Step.FAILED }
        if (MainActivity.visible || (ok == 0 && bad == 0)) return
        val text = listOfNotNull(if (ok > 0) "$ok torrent${if (ok == 1) " is" else "s are"} ready." else null, if (bad > 0) "$bad didn't work. Tap to see why." else null).joinToString(" ")
        Alerts.post(this, 78, if (bad == 0) "Finished making torrents" else "Torrents need a look", text, open(23))
    }

    override fun onDestroy() { scope.cancel(); runCatching { wake?.release() }; super.onDestroy() }

    companion object {
        private const val ID = 43
        private const val CANCEL = "uk.jj.seederpro.CANCEL_MAKING"
        fun start(ctx: Context) { runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MakeService::class.java)) } }
    }
}
