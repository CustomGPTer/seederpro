// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import uk.jj.seederpro.data.Priority

/**
 * Shares out places when there are more torrents than the chosen speed runs at once. High priority always goes
 * first. Everything else takes turns, and torrents with the fewest other seeds go first and stay longest.
 */
object SeedQueue {
    data class Item(val id: String, val priority: Priority, val others: Int, val runningSince: Long, val lastRan: Long)

    /** How long a turn lasts: an hour when hardly anyone else has it, 20 minutes when plenty do. */
    fun turn(others: Int) = when { others < 0 -> 40; others <= 1 -> 60; others <= 5 -> 40; else -> 20 } * 60_000L

    fun pick(items: List<Item>, places: Int, now: Long): Set<String> {
        if (items.size <= places) return items.map { it.id }.toSet()
        val out = LinkedHashSet<String>()
        fun fill(l: List<Item>) { for (i in l) { if (out.size >= places) return; out += i.id } }
        val need = compareBy<Item> { it.others.let { o -> if (o < 0) 1 else o } }.thenBy { it.lastRan }
        for (p in listOf(Priority.HIGH, Priority.NORMAL, Priority.LOW)) {
            val l = items.filter { it.priority == p }
            // those part-way through a turn keep their place, then whoever has waited longest, then the rest
            fill(l.filter { it.runningSince > 0 && now - it.runningSince < turn(it.others) }.sortedWith(need))
            fill(l.filter { it.runningSince == 0L }.sortedWith(compareBy<Item> { it.lastRan }.then(need)))
            fill(l.sortedWith(need))
        }
        return out
    }
}
