package vn.nhaccon.multitv.tv

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class UsageHistoryTest {
    private val now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
        clear()
        set(2027, Calendar.JANUARY, 2, 12, 0, 0)
    }
    @Test fun sevenLocalDatesCrossYearAndUnknownDaysAreNotZero() {
        val dates = UsageHistory.days(now)
        assertEquals(listOf("2026-12-27", "2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02"), dates)
        val state = mapOf(
            UsageHistory.SINCE to "2026-12-31",
            UsageHistory.appKey("2027-01-01", "com.example.video") to 3000L,
            UsageHistory.appKey("2027-01-02", "com.example.music") to 5000L,
            "used.2027-01-02" to 0L,
            UsageHistory.appKey("2026-12-24", "com.example.video") to 9999L
        )
        val summary = UsageHistory.summarize(state, now)
        assertEquals(listOf(null, null, null, null, 0L, 3000L, 5000L), summary.days.map { it.ms })
        assertEquals(5000L, summary.today.totalMs)
        assertEquals(8000L, summary.week.totalMs)
        assertEquals("com.example.music", summary.week.apps.first().id)
        assertEquals(listOf(UsageHistory.appKey("2026-12-24", "com.example.video")), UsageHistory.expiredKeys(state, now))
    }
    @Test fun cappedBreakdownPreservesTotalsAndUnknownBucket() {
        val state = mutableMapOf<String, Any>(UsageHistory.SINCE to "2027-01-02")
        for (i in 1..12) state[UsageHistory.appKey("2027-01-02", "com.example.app$i")] = i * 1000L
        state[UsageHistory.appKey("2027-01-02", UsageHistory.OTHER)] = 200L
        val summary = UsageHistory.summarize(state, now).today
        assertEquals(78_200L, summary.totalMs)
        assertEquals(10, summary.apps.size)
        assertEquals(12_000L, summary.apps.first().ms)
        assertEquals(3200L, summary.otherMs)
        assertEquals(summary.totalMs, summary.apps.sumOf { it.ms } + summary.otherMs)
        val capped = (1..UsageHistory.MAX_APP_IDS).map { "com.example.app$it" }.toSet()
        assertEquals("com.example.app1", UsageHistory.bucket(capped, "com.example.app1"))
        assertEquals(UsageHistory.OTHER, UsageHistory.bucket(capped, "com.example.extra"))
        assertEquals(UsageHistory.OTHER, UsageHistory.bucket(emptySet(), "bad;identifier"))
    }
}
