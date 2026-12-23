// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.Phase
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Copies
import uk.jj.seederpro.engine.FolderWatchWorker
import uk.jj.seederpro.publish.ListingWatch
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.security.Flags
import uk.jj.seederpro.service.SeedService

class SeederApp : Application() {
    companion object { var ctx: android.content.Context? = null; private set }
    override fun onCreate() {
        super.onCreate()
        ctx = applicationContext
        AppLock.init(this)
        AppLock.clearShared(this)
        // left by an earlier run, and unreadable now: its key was only ever in memory
        uk.jj.seederpro.data.Held.cache(this).deleteRecursively()
        SeedService.ensureChannels(this)
        Store.init(this)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            Store.phase.filter { it == Phase.READY }.collect {
                runCatching { Copies.tidy(this@SeederApp) }
                runCatching { FolderWatchWorker.schedule(this@SeederApp) }
                runCatching { ListingWatch.schedule(this@SeederApp) }
            }
        }
        scope.launch {
            Store.state.map { it.settings }.distinctUntilChanged { a, b -> a.theme == b.theme && a.reduceMotion == b.reduceMotion && a.startOnBoot == b.startOnBoot }
                .collect { if (Store.ready) Flags.mirror(this@SeederApp, it) }
        }
    }
}
