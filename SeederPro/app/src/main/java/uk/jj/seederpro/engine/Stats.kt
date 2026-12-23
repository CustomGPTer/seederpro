// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import uk.jj.seederpro.data.AppState
import uk.jj.seederpro.data.StatDay
import uk.jj.seederpro.data.Store
import java.time.LocalDate

/** Daily totals of what was shared. Kept only on the phone, and never with anyone's address. */
object Stats {
    private const val DETAIL_DAYS = 90
    private const val KEEP_DAYS = 800
    fun today() = LocalDate.now().toEpochDay().toInt()

    fun sent(id: String, bytes: Long, mobile: Boolean, day: Int = today()) = edit(day) { it.copy(up = it.up + bytes, mobile = it.mobile + if (mobile) bytes else 0, torrents = it.torrents + (id to (it.torrents[id] ?: 0) + bytes)) }
    fun seeded(seconds: Long, day: Int = today()) = edit(day) { it.copy(seconds = it.seconds + seconds) }

    private fun edit(day: Int, f: (StatDay) -> StatDay) = Store.update { s ->
        val old = s.stats.firstOrNull { it.day == day }
        if (old != null) s.copy(stats = s.stats.map { if (it.day == day) f(it) else it })
        else s.copy(stats = (s.stats.filter { it.day > day - KEEP_DAYS }.map { if (it.day <= day - DETAIL_DAYS && it.torrents.isNotEmpty()) it.copy(torrents = emptyMap()) else it } + f(StatDay(day))).sortedBy { it.day })
    }

    /** One value for each of the last [days] days, oldest first. */
    fun series(s: AppState, days: Int, today: Int = today()): List<Long> { val m = s.stats.associate { it.day to it.up }; return (today - days + 1..today).map { m[it] ?: 0L } }
    fun sum(s: AppState, days: Int, today: Int = today()) = s.stats.filter { it.day > today - days }.sumOf { it.up }
    fun time(s: AppState, days: Int, today: Int = today()) = s.stats.filter { it.day > today - days }.sumOf { it.seconds }
    fun mobile(s: AppState, days: Int, today: Int = today()) = s.stats.filter { it.day > today - days }.sumOf { it.mobile }
    /** Torrent id and bytes, most shared first. */
    fun top(s: AppState, days: Int, today: Int = today()): List<Pair<String, Long>> {
        val m = HashMap<String, Long>(); s.stats.filter { it.day > today - days }.forEach { d -> d.torrents.forEach { (k, v) -> m[k] = (m[k] ?: 0) + v } }
        return m.toList().sortedByDescending { it.second }
    }
}
