// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.R
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Safety
import uk.jj.seederpro.ui.MainActivity

/** Notifications that need the user. Names are left out unless the user wants them shown. */
object Alerts {
    fun open(ctx: Context, code: Int, screen: String): PendingIntent =
        PendingIntent.getActivity(ctx, code, Intent(ctx, MainActivity::class.java).putExtra("open", screen).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun post(ctx: Context, id: Int, title: String, text: String, tap: PendingIntent) {
        val n = NotificationCompat.Builder(ctx, SeedService.CHANNEL_ALERTS).setSmallIcon(R.drawable.ic_stat_seed).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setColor(0xFFF6CB52.toInt()).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(tap).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    fun copies(ctx: Context, t: TorrentRecord, change: Safety.Change) {
        val s = Store.state.value.settings
        val name = if (s.hideDetails || (AppLock.password.value && AppLock.locked.value)) "A torrent" else t.name
        when (change) {
            Safety.Change.SAFE -> {
                Store.logEvent("${t.name}: ${t.otherCopies} other people have a full copy, so it's safe to stop.", 0)
                if (s.safeAlerts && !t.stopWhenSafe) post(ctx, 80, "$name is safe to stop", "${t.otherCopies} other people have a full copy. It will stay available without you.", open(ctx, 31, "torrents"))
            }
            Safety.Change.LAST_COPY -> {
                Store.logEvent("${t.name}: you have the only full copy again.", 1)
                if (s.safeAlerts) post(ctx, 81, "$name needs you", "You have the only full copy again. If you stop, nobody new can finish it.", open(ctx, 32, "torrents"))
            }
        }
    }
}
