package vn.nhaccon.multitv.tv.control

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhaccon.multitv.tv.GuardLogic
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TransactionalStateTest {
    private lateinit var c: Context
    private lateinit var name: String
    private var state: TransactionalState? = null
    private val device = "f13696c1-8173-491f-bfbd-e17bc2185249"
    private val actor = "parent-test"
    private val day = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear(); set(2026, Calendar.DECEMBER, 30, 10, 0, 0)
    }
    private val date get() = GuardLogic.date(day)
    private val now get() = day.timeInMillis / 1000

    @Before fun setup() {
        c = InstrumentationRegistry.getInstrumentation().targetContext
        name = "isolated-${UUID.randomUUID()}"
    }

    private fun open(): TransactionalState = TransactionalState.isolated(c, name).also { state = it }
    private fun close() { state?.closeIsolated(); state = null }
    private fun oldPrefs() = c.getSharedPreferences(name, Context.MODE_PRIVATE)

    @After fun cleanup() {
        close()
        c.deleteDatabase(TransactionalState.databaseName(name))
        oldPrefs().edit().clear().commit()
    }

    private fun cmd(type: DailyCommand.Type, minutes: Int? = null, enabled: Boolean? = null) =
        DailyCommand(device, UUID.randomUUID().toString(), now, now + 60, date, type, minutes, enabled)

    private fun apply(s: TransactionalState, command: DailyCommand) =
        DailyCommandProcessor(device, s.dailyCommandStore(day)).execute(command, actor, now, date)

    @Test fun migrateAllLegacyTypesAndDoNotReimport() {
        assertTrue(oldPrefs().edit().putInt("warning", 3).putLong("used.$date", 15_000L)
            .putBoolean("countdown", false).putString("manualDate", date)
            .putStringSet("officerRemaining", setOf("a", "b")).putFloat("legacyFloat", 1.5f).commit())
        var s = open()
        assertEquals(3, s.getInt("warning", 0))
        assertEquals(15_000L, s.getLong("used.$date", 0))
        assertFalse(s.getBoolean("countdown", true))
        assertEquals(date, s.getString("manualDate", null))
        assertEquals(setOf("a", "b"), s.getStringSet("officerRemaining", null))
        assertEquals(1.5f, s.all["legacyFloat"] as Float, 0.0f)
        s.edit().putInt("warning", 10).apply()
        assertEquals(1L, s.policyRevision())
        close()
        assertTrue(oldPrefs().edit().putInt("warning", 5).commit()) // legacy source should not overwrite DB
        s = open()
        assertEquals(10, s.getInt("warning", 0))
        assertEquals(1L, s.policyRevision())
    }

    @Test fun policyRevisionAndUsageIndependent() {
        val s = open()
        assertEquals(0L, s.policyRevision())
        s.edit().putInt("warning", 3).putBoolean("countdown", false).apply()
        assertEquals(1L, s.policyRevision())
        s.edit().putLong("used.$date", 2_000L).putInt("bonus.$date", 15).apply()
        assertEquals(1L, s.policyRevision())
        s.edit().putInt("warning", 3).apply()
        assertEquals(1L, s.policyRevision())
        s.edit().putBoolean("com.google.android.youtube.tv", false).apply()
        assertEquals(2L, s.policyRevision())
    }

    @Test fun grantSurvivesProcessStoreCloseAndRetryOnlyOnce() {
        var s = open()
        s.registerApprovedController(actor)
        val command = cmd(DailyCommand.Type.GRANT_MINUTES, 15)
        val first = apply(s, command)
        assertEquals(DailyCommandProcessor.Outcome.APPLIED, first.outcome)
        assertEquals(15, s.getInt("bonus.$date", 0))
        close()
        s = open()
        val again = apply(s, command)
        assertEquals(first.finishedAt, again.finishedAt)
        assertEquals(first.policyRevision, again.policyRevision)
        assertEquals(15, s.getInt("bonus.$date", 0))
    }

    @Test fun rollbackIfReceiptFails() {
        val s = open()
        s.registerApprovedController(actor)
        val path = c.getDatabasePath(TransactionalState.databaseName(name))
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TRIGGER fail_receipt BEFORE INSERT ON receipt BEGIN SELECT RAISE(ABORT, 'forced test error'); END")
        }
        val command = cmd(DailyCommand.Type.GRANT_MINUTES, 60)
        try {
            apply(s, command)
            fail("expected SQLite constraint failure")
        } catch (_: android.database.sqlite.SQLiteException) {}
        assertEquals(0, s.getInt("bonus.$date", 0))
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DROP TRIGGER fail_receipt")
        }
        assertEquals(DailyCommandProcessor.Outcome.APPLIED, apply(s, command).outcome)
        assertEquals(60, s.getInt("bonus.$date", 0))
    }

    @Test fun noControllerByDefaultAndRevocationDeniesReplay() {
        val s = open()
        val command = cmd(DailyCommand.Type.FREE_TODAY)
        try { apply(s, command); fail("not authorized") }
        catch (_: DailyCommandProcessor.NotAuthorized) {}
        assertFalse(s.getBoolean("free.$date", false))
        s.registerApprovedController(actor)
        val ok = apply(s, command)
        assertEquals(DailyCommandProcessor.Outcome.APPLIED, ok.outcome)
        s.revokeController(actor)
        try { apply(s, command); fail("revoked") }
        catch (_: DailyCommandProcessor.NotAuthorized) {}
        assertTrue(s.getBoolean("free.$date", false))
    }

    @Test fun grantDoesNotChangeOlderManualDate() {
        val s = open()
        s.edit().putString("manualDate", "2026-12-29").apply()
        s.registerApprovedController(actor)
        assertEquals(DailyCommandProcessor.Outcome.APPLIED, apply(s, cmd(DailyCommand.Type.GRANT_MINUTES, 15)).outcome)
        assertEquals("2026-12-29", s.getString("manualDate", null))
    }

    @Test fun resetDoesNotEraseOtherDayBonusOrRestState() {
        val s = open()
        s.edit().putLong("used.$date", 9000L).putLong("used.2026-12-29", 12345L)
            .putInt("bonus.$date", 30).putLong("restUntil", 999L)
            .putBoolean("free.$date", true).putString("manualDate", date).apply()
        s.registerApprovedController(actor)
        assertEquals(DailyCommandProcessor.Outcome.APPLIED, apply(s, cmd(DailyCommand.Type.RESET_TODAY)).outcome)
        assertEquals(0L, s.getLong("used.$date", -1))
        assertEquals(12345L, s.getLong("used.2026-12-29", -1))
        assertEquals(30, s.getInt("bonus.$date", 0))
        assertTrue(s.getBoolean("free.$date", false))
        assertEquals(date, s.getString("manualDate", null))
        assertEquals(999L, s.getLong("restUntil", 0))
    }
}
