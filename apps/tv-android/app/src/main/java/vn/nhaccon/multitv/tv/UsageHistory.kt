package vn.nhaccon.multitv.tv

import java.util.Calendar

/**
 * Pilot viewing report: measured, counted viewing of managed apps only.
 * No title, URL, content, foreground history outside the managed app list, or
 * raw event stream. Daily aggregates expire after seven TV-local calendar days.
 * Resetting a quota does not erase the separate viewing report.
 */
internal object UsageHistory {
    const val PREFIX = "report.v1."
    const val SINCE = PREFIX + "since"
    const val OTHER = "~other"
    const val MAX_APP_IDS = 40
    const val TOP = 10
    private const val MS = PREFIX + "ms."
    private const val APPS = PREFIX + "apps."
    private val packagePattern = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")

    data class Day(val date: String, val ms: Long?)
    data class App(val id: String, val ms: Long)
    data class Breakdown(val totalMs: Long, val apps: List<App>, val otherMs: Long)
    data class Summary(val since: String?, val days: List<Day>, val today: Breakdown, val week: Breakdown)

    fun days(now: Calendar): List<String> = (6 downTo 0).map { ago ->
        GuardLogic.date((now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -ago) })
    }

    fun appKey(day: String, pkg: String) = "$MS$day.$pkg"
    fun appsKey(day: String) = "$APPS$day"

    fun bucket(known: Set<String>, pkg: String): String {
        if (pkg.length > 160 || !packagePattern.matches(pkg)) return OTHER
        return if (pkg in known || known.size < MAX_APP_IDS) pkg else OTHER
    }

    // Only report keys are affected; never prune the original daily quota data.
    fun expiredKeys(snapshot: Map<String, *>, now: Calendar): List<String> {
        val allowed = days(now).toSet()
        return snapshot.keys.filter { key ->
            when {
                key.startsWith(MS) -> key.removePrefix(MS).take(10) !in allowed
                key.startsWith(APPS) -> key.removePrefix(APPS) !in allowed
                else -> false
            }
        }
    }

    private fun breakdown(counts: Map<String, Long>): Breakdown {
        val ranked = counts.filterKeys { it != OTHER }.map { App(it.key, it.value) }
            .sortedWith(compareByDescending<App> { it.ms }.thenBy { it.id })
        val top = ranked.take(TOP)
        val total = counts.values.sum()
        return Breakdown(total, top, total - top.sumOf { it.ms })
    }

    fun summarize(snapshot: Map<String, *>, now: Calendar): Summary {
        val dates = days(now)
        val since = (snapshot[SINCE] as? String)?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
        val perDay = dates.associateWith { mutableMapOf<String, Long>() }
        for ((key, raw) in snapshot) {
            if (!key.startsWith(MS) || raw !is Long || raw <= 0) continue
            val suffix = key.removePrefix(MS)
            if (suffix.length < 12 || suffix[10] != '.') continue
            val day = suffix.take(10)
            val pkg = suffix.substring(11)
            if (pkg != OTHER && (pkg.length > 160 || !packagePattern.matches(pkg))) continue
            perDay[day]?.set(pkg, raw)
        }
        val week = mutableMapOf<String, Long>()
        for (counts in perDay.values) for ((id, ms) in counts) week[id] = (week[id] ?: 0L) + ms
        return Summary(since, dates.map { date ->
            val n = perDay.getValue(date).values.sum()
            Day(date, if (n > 0 || since != null && date >= since) n else null)
        }, breakdown(perDay.getValue(dates.last())), breakdown(week))
    }
}
