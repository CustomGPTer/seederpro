// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.publish

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.security.Busy
import uk.jj.seederpro.service.Alerts
import uk.jj.seederpro.service.Rules
import java.util.concurrent.TimeUnit

/** Once a day, looks at the user's published pages and says if one has gone. */
class ListingWatch(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Store.settle()
        val s = Store.state.value.settings
        if (!Store.ready || !s.watchListings) return@withContext Result.success()
        val c = Rules.read(applicationContext)
        // "Seed only when a VPN is on" covers these checks too
        if (s.vpnOnly && !c.vpn) return@withContext Result.success()
        val lost = Busy.run(applicationContext) { Publisher.watch(c.vpn) }
        if (lost.isNotEmpty()) {
            lost.forEach { l -> Store.logEvent("${Store.torrent(l.torrentId)?.name ?: "A torrent"}: its page on ${Sites.byId(l.siteId)?.name ?: "a site"} has gone.", 1) }
            Alerts.post(applicationContext, 82, if (lost.size == 1) "A listing has disappeared" else "${lost.size} listings have disappeared", "Open Publish to see which. You can publish again if you want to.", Alerts.open(applicationContext, 33, "publish"))
        }
        Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val wm = WorkManager.getInstance(ctx); val st = Store.state.value
            if (st.settings.watchListings && st.submissions.any { it.status == SubStatus.PUBLISHED })
                wm.enqueueUniquePeriodicWork("listing-watch", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ListingWatch>(24, TimeUnit.HOURS).setInitialDelay(6, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build()).build())
            else wm.cancelUniqueWork("listing-watch")
        }
    }
}
