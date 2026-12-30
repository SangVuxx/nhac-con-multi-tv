package vn.nhaccon.multitv.tv.control

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhaccon.multitv.tv.BuildConfig
import vn.nhaccon.multitv.tv.GuardLogic
import vn.nhaccon.multitv.tv.LockReason
import vn.nhaccon.multitv.tv.Schedule
import vn.nhaccon.multitv.tv.Store
import vn.nhaccon.multitv.tv.BlockWindow
import vn.nhaccon.multitv.tv.WindowType
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class StoreIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun <T> main(block: () -> T): T {
        val task = FutureTask(Callable { block() })
        instrumentation.runOnMainSync(task)
        return task.get()
    }
    private fun unique() = "store-parity-" + UUID.randomUUID()
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun seed(name: String) {
        assertTrue(prefs(name).edit().putInt("limit", 90).putInt("warning", 3).commit())
    }
    private fun clear(name: String) {
        prefs(name).edit().clear().commit()
        context.deleteDatabase(TransactionalState.databaseName(name))
    }

    @Test fun legacyAndTransactionalStoreHaveMatchingDailyAndPolicyBehavior() {
        val legacyName = unique()
        val sqliteName = unique()
        seed(legacyName); seed(sqliteName)
        val state = TransactionalState.isolated(context, sqliteName)
        try {
            main {
                val old = Store(StorePreferences.legacy(prefs(legacyName)))
                val next = Store(StorePreferences.transactional(state))
                val now = Calendar.getInstance()
                for (s in listOf(old, next)) {
                    assertEquals(3, s.warningMinutes)
                    s.warningMinutes = 10
                    s.setLimit(Schedule.dayKey(now.get(Calendar.DAY_OF_WEEK)), 120)
                    s.saveWindow(BlockWindow(WindowType.BED, true, 21 * 60, 7 * 60, false))
                    s.sessionMinutes = 15
                    s.restMinutes = 5
                    s.setEnabled("com.google.android.youtube.tv", false)
                    s.addUsage(60_000, now)
                    s.grant(30)
                    s.manual = true
                }
                assertEquals(old.today(now), next.today(now))
                assertEquals(old.window(WindowType.BED), next.window(WindowType.BED))
                assertEquals(old.enabled("com.google.android.youtube.tv"), next.enabled("com.google.android.youtube.tv"))
                assertEquals(old.warningMinutes, next.warningMinutes)
                assertEquals(LockReason.MANUAL_LOCK, next.reason(now, next.today(now))?.reason)
                assertEquals(old.reason(now, old.today(now)), next.reason(now, next.today(now)))
                assertTrue(old.resetToday(GuardLogic.date(now)))
                assertTrue(next.resetToday(GuardLogic.date(now)))
                assertEquals(old.today(now), next.today(now))
                assertEquals(30, next.today(now).bonusMinutes)
            }
        } finally {
            state.closeIsolated()
            clear(legacyName); clear(sqliteName)
        }
    }

    @Test fun localStoreAndDurableCommandProcessorShareOneStateAndReceipt() {
        val name = unique()
        seed(name)
        val state = TransactionalState.isolated(context, name)
        try {
            main {
                val store = Store(StorePreferences.transactional(state))
                val other = Store(StorePreferences.transactional(state))
                val now = Calendar.getInstance()
                val day = GuardLogic.date(now)
                val seconds = now.timeInMillis / 1000
                val device = UUID.randomUUID().toString()
                val actor = "approved-test-controller"
                val cmd = DailyCommand(device, UUID.randomUUID().toString(), seconds, seconds + 60,
                    day, DailyCommand.Type.GRANT_MINUTES, 30, null)
                val processor = DailyCommandProcessor(device, store.dailyCommandStore(now))
                try {
                    processor.execute(cmd, actor, seconds, day)
                    fail("Unpaired controller must fail")
                } catch (_: DailyCommandProcessor.NotAuthorized) { }
                state.registerApprovedController(actor) // fixture local approval only
                other.grant(15)
                assertEquals(DailyCommandProcessor.Outcome.APPLIED, processor.execute(cmd, actor, seconds, day).outcome)
                assertEquals(45, other.today(now).bonusMinutes)
                store.addUsage(1000, now)
                processor.execute(cmd, actor, seconds + 1, day)
                assertEquals(45, store.today(now).bonusMinutes)
                assertEquals(1000L, other.today(now).usedMs)
                val lock = DailyCommand(device, UUID.randomUUID().toString(), seconds, seconds + 60,
                    day, DailyCommand.Type.SET_MANUAL_LOCK, null, true)
                assertEquals(DailyCommandProcessor.Outcome.APPLIED, processor.execute(lock, actor, seconds, day).outcome)
                assertTrue(other.manual)
                assertEquals(LockReason.MANUAL_LOCK, store.reason(now, store.today(now))?.reason)
                val reset = DailyCommand(device, UUID.randomUUID().toString(), seconds, seconds + 60,
                    day, DailyCommand.Type.RESET_TODAY, null, null)
                processor.execute(reset, actor, seconds, day)
                assertEquals(0L, other.today(now).usedMs)
                assertEquals(45, other.today(now).bonusMinutes)
                assertTrue(other.manual)
                state.revokeController(actor)
                try {
                    processor.execute(cmd, actor, seconds, day)
                    fail("Revoked controller cannot replay")
                } catch (_: DailyCommandProcessor.NotAuthorized) { }
            }
        } finally {
            state.closeIsolated()
            clear(name)
        }
    }

    @Test fun optInVariantRoutesStoreToSqliteWithoutChangingLegacyPrefs() {
        // Normal debug's build config stays false; the instrumentation workflow
        // explicitly builds the separate package with transactionalStoreTests.
        if (!BuildConfig.TRANSACTIONAL_STORE) return
        assertEquals(if (BuildConfig.LAN_PILOT) "vn.nhaccon.multitv.tv.pilot" else "vn.nhaccon.multitv.tv.transaction", context.packageName)
        val name = unique()
        seed(name)
        val state = TransactionalState.open(context, name)
        try {
            main {
                val store = Store(StorePreferences.open(context, name))
                store.warningMinutes = 10
                assertEquals(10, state.getInt("warning", 0))
                assertEquals(3, prefs(name).getInt("warning", 0))
            }
        } finally {
            // Unique fixture namespace, never the running TV's Store singleton.
            state.closeIsolated()
            clear(name)
        }
    }
}
