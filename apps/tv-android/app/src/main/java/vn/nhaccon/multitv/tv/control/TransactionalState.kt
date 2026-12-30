package vn.nhaccon.multitv.tv.control

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import vn.nhaccon.multitv.tv.AppRules
import vn.nhaccon.multitv.tv.GuardLogic
import vn.nhaccon.multitv.tv.Schedule
import java.util.Calendar

/**
 * One persistent state for existing local TV controls and future remote commands.
 *
 * The existing Store uses SharedPreferences-style typed accessors: retain those semantics while
 * moving values to SQLite. State writes and receipts share a database transaction. Only a
 * successfully committed transaction replaces the in-memory snapshot. In-process writers share
 * this instance; no exported provider, network API or additional Android permission.
 *
 * Main-thread write latency and migration MUST be measured on actual TV before enabling release.
 */
internal class TransactionalState private constructor(
    context: Context,
    private val prefsName: String
) {
    private val app = context.applicationContext
    private val helper = Db(app, databaseName(prefsName))
    private val lock = Any()
    private var cached: Map<String, Any>? = null

    companion object {
        private const val REV = "_multitv.policyRevision"
        private const val MIGRATION = "legacy_prefs_imported_v1"
        private const val MAX_REV = 9_007_199_254_740_991L
        private val instances = mutableMapOf<String, TransactionalState>()
        private val policyKeys = setOf(
            "warning", "popup", "corner", "clockSize", "opacity", "lastTen", "expiry",
            "sleepSeconds", "message", "grace", "maxFailures", "holidayMode", "holidayDate",
            "sessionMinutes", "restMinutes", "countdown", "mode", "offset"
        )

        internal fun databaseName(name: String): String = "multitv-state-$name.db"

        @Synchronized fun open(context: Context, prefsName: String): TransactionalState =
            instances.getOrPut(context.packageName + ":" + prefsName) {
                TransactionalState(context, prefsName)
            }

        /** Tests use a unique database name; never close the singleton used by the running TV. */
        internal fun isolated(context: Context, prefsName: String) = TransactionalState(context, prefsName)

        private fun isPolicyKey(key: String): Boolean =
            key in policyKeys || key in AppRules.defaults || key.startsWith("schedule.") ||
                key.startsWith("app.") || listOf("BED.", "NOON.", "STUDY.").any(key::startsWith)
    }

    private class Db(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE state (k TEXT PRIMARY KEY NOT NULL, typ TEXT NOT NULL, v TEXT NOT NULL)")
            db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY NOT NULL, v TEXT NOT NULL)")
            db.execSQL("CREATE TABLE controller (actor_id TEXT PRIMARY KEY NOT NULL)")
            db.execSQL("""
                CREATE TABLE receipt (
                    command_id TEXT PRIMARY KEY NOT NULL,
                    actor_id TEXT NOT NULL, fingerprint TEXT NOT NULL,
                    device_id TEXT NOT NULL, outcome TEXT NOT NULL, reason TEXT NOT NULL,
                    policy_revision INTEGER NOT NULL, finished_at INTEGER NOT NULL
                )
            """.trimIndent())
        }
        // Fail closed on a future schema mismatch; never destructively replace a family's state.
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            throw IllegalStateException("No migration from schema $oldVersion to $newVersion")
        }
    }

    private fun encode(key: String, value: Any): ContentValues {
        val (type, text) = when (value) {
            is Int -> "int" to value.toString()
            is Long -> "long" to value.toString()
            is Boolean -> "bool" to if (value) "true" else "false"
            is Float -> "float" to value.toString()
            is String -> "string" to value
            is Set<*> -> {
                val values = value.map { require(it is String); it }.sorted()
                "set" to JSONArray(values).toString()
            }
            else -> throw IllegalArgumentException("Unsupported persisted value type")
        }
        return ContentValues().apply { put("k", key); put("typ", type); put("v", text) }
    }

    private fun decode(type: String, text: String): Any = when (type) {
        "int" -> text.toInt()
        "long" -> text.toLong()
        "bool" -> when (text) {
            "true" -> true
            "false" -> false
            else -> throw IllegalStateException("Malformed boolean state")
        }
        "float" -> text.toFloat()
        "string" -> text
        "set" -> {
            val array = JSONArray(text)
            (0 until array.length()).map { array.getString(it) }.toSet()
        }
        else -> throw IllegalStateException("Unsupported persisted type")
    }

    private fun put(db: SQLiteDatabase, key: String, value: Any) {
        val id = db.insertWithOnConflict("state", null, encode(key, value), SQLiteDatabase.CONFLICT_REPLACE)
        check(id != -1L) { "Failed to persist TV state" }
    }

    /**
     * Import once, atomically. The old preferences are intentionally retained for diagnostics,
     * never written again after successful migration; don't fall back silently to stale data.
     */
    private fun initialize(db: SQLiteDatabase): Map<String, Any> {
        db.beginTransaction()
        try {
            val imported = db.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(MIGRATION)).use {
                it.moveToFirst()
            }
            if (!imported) {
                val source = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all
                // Marker must not overwrite an existing unmarked DB (unexpected partial/corrupt data).
                val existing = db.rawQuery("SELECT count(*) FROM state", null).use { it.moveToFirst(); it.getLong(0) }
                check(existing == 0L) { "Unmarked TV state is not empty" }
                for ((key, value) in source) {
                    require(key != REV && value != null)
                    put(db, key, value)
                }
                put(db, REV, 0L)
                db.insertOrThrow("meta", null, ContentValues().apply {
                    put("k", MIGRATION); put("v", "1")
                })
            }
            val data = mutableMapOf<String, Any>()
            db.rawQuery("SELECT k, typ, v FROM state", null).use {
                while (it.moveToNext()) data[it.getString(0)] = decode(it.getString(1), it.getString(2))
            }
            require(data[REV] is Long)
            db.setTransactionSuccessful()
            return data.toMap()
        } finally {
            db.endTransaction()
        }
    }

    private fun values(): Map<String, Any> {
        cached?.let { return it }
        return initialize(helper.writableDatabase).also { cached = it }
    }

    val all: Map<String, Any> get() = synchronized(lock) { values().mapValues { (_, v) ->
        if (v is Set<*>) v.toSet() else v
    } }
    fun getInt(key: String, default: Int): Int = synchronized(lock) { values()[key]?.let { it as Int } ?: default }
    fun getLong(key: String, default: Long): Long = synchronized(lock) { values()[key]?.let { it as Long } ?: default }
    fun getBoolean(key: String, default: Boolean): Boolean = synchronized(lock) { values()[key]?.let { it as Boolean } ?: default }
    fun getString(key: String, default: String?): String? = synchronized(lock) { values()[key]?.let { it as String } ?: default }
    @Suppress("UNCHECKED_CAST")
    fun getStringSet(key: String, default: Set<String>?): Set<String>? = synchronized(lock) {
        (values()[key]?.let { it as Set<String> } ?: default)?.toSet()
    }
    fun policyRevision(): Long = getLong(REV, 0L)

    inner class Editor internal constructor() {
        private val changes = linkedMapOf<String, Any?>()
        fun putInt(key: String, value: Int) = apply { changes[key] = value }
        fun putLong(key: String, value: Long) = apply { changes[key] = value }
        fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        fun putString(key: String, value: String?) = apply { changes[key] = value }
        fun putStringSet(key: String, value: Set<String>?) = apply { changes[key] = value?.toSet() }
        fun remove(key: String) = apply { changes[key] = null }
        /** Synchronous, durable edit: returns only after SQLite committed. */
        fun apply() = transact { tx -> changes.forEach { (key, value) -> tx.write(key, value) } }
    }
    fun edit() = Editor()

    private inner class StateTx(val db: SQLiteDatabase, val data: MutableMap<String, Any>) {
        private var policyChanged = false
        private val startRevision = data[REV] as Long
        fun revision(): Long = if (policyChanged) {
            check(startRevision < MAX_REV) { "Policy revision exhausted" }; startRevision + 1
        } else startRevision

        fun write(key: String, value: Any?) {
            require(key != REV)
            if (data[key] == value) return
            if (isPolicyKey(key)) policyChanged = true
            if (value == null) {
                db.delete("state", "k=?", arrayOf(key)); data.remove(key)
            } else {
                put(db, key, value); data[key] = value
            }
        }

        fun finish() {
            if (policyChanged) {
                val next = revision()
                put(db, REV, next); data[REV] = next
            }
        }

        fun day(now: Calendar): DailyState {
            val date = GuardLogic.date(now)
            val savedMode = data["holidayMode"]?.let { it as Int } ?: 0
            val holidayDate = data["holidayDate"]?.let { it as String }
            val holiday = Schedule.holiday(savedMode, holidayDate, date)
            if (!holiday && savedMode != 0) {
                write("holidayMode", 0); write("holidayDate", null)
            }
            val limit = Schedule.effective(now.get(Calendar.DAY_OF_WEEK), if (holiday) savedMode else 0,
                holidayDate, date) { data[it]?.let { v -> v as Int } ?: 90 }
            return DailyState(date, limit, data["bonus.$date"]?.let { it as Int } ?: 0, data["used.$date"]?.let { it as Long } ?: 0L,
                data["free.$date"]?.let { it as Boolean } ?: false, data["manualDate"] == date,
                data["sessionUsed"]?.let { it as Long } ?: 0L, data["lastViewed"]?.let { it as Long } ?: 0L,
                data["restUntil"]?.let { it as Long } ?: 0L)
        }

        fun saveDay(before: DailyState, state: DailyState) {
            val date = state.localDate
            check(before.localDate == date && before.limitMinutes == state.limitMinutes)
            // Write only changed fields. For example a grant must not erase an older manualDate.
            if (before.bonusMinutes != state.bonusMinutes) write("bonus.$date", state.bonusMinutes)
            if (before.usedMs != state.usedMs) write("used.$date", state.usedMs)
            if (before.freeToday != state.freeToday) write("free.$date", state.freeToday)
            if (before.manualLock != state.manualLock) write("manualDate", if (state.manualLock) date else null)
            if (before.sessionUsedMs != state.sessionUsedMs) write("sessionUsed", state.sessionUsedMs)
            if (before.lastViewedMs != state.lastViewedMs) write("lastViewed", state.lastViewedMs)
            if (before.restUntilMs != state.restUntilMs) write("restUntil", state.restUntilMs)
        }
    }

    private fun <T> transact(work: (StateTx) -> T): T = synchronized(lock) {
        val initial = values()
        val db = helper.writableDatabase
        val tx = StateTx(db, initial.toMutableMap())
        db.beginTransaction()
        try {
            val result = work(tx)
            tx.finish()
            db.setTransactionSuccessful()
            // If endTransaction throws, the in-memory snapshot must not be trusted.
            db.endTransaction()
            cached = tx.data.toMap()
            result
        } catch (t: Throwable) {
            try { if (db.inTransaction()) db.endTransaction() } finally { cached = null }
            throw t
        }
    }

    /**
     * This registry is intentionally not exposed to remote endpoints. Pairing must approve the
     * controller locally on TV before registering. No controller is seeded by default.
     */
    internal fun registerApprovedController(actor: String) = transact { tx ->
        require(actor.isNotBlank() && actor.length <= 128)
        val exists = tx.db.rawQuery("SELECT 1 FROM controller WHERE actor_id=?", arrayOf(actor)).use { it.moveToFirst() }
        if (!exists) tx.db.insertOrThrow("controller", null, ContentValues().apply { put("actor_id", actor) })
        Unit
    }
    internal fun revokeController(actor: String) = transact { tx ->
        tx.db.delete("controller", "actor_id=?", arrayOf(actor)); Unit
    }

    /**
     * Adapter for the five typed daily commands. Transport authentication and UI pairing are not
     * provided here. Runtime callers must serialize with existing Store operations on the TV's
     * main thread; do not invoke this from a socket worker.
     */
    internal fun dailyCommandStore(now: Calendar): DailyCommandProcessor.Store {
        val clock = now.clone() as Calendar
        return object : DailyCommandProcessor.Store {
            override fun <T : Any?> transaction(work: DailyCommandProcessor.Work<T>): T = transact { tx ->
                var loaded: DailyState? = null
                work.execute(object : DailyCommandProcessor.Transaction {
                    override fun authorized(authenticatedActor: String): Boolean =
                        tx.db.rawQuery("SELECT 1 FROM controller WHERE actor_id=?", arrayOf(authenticatedActor))
                            .use { it.moveToFirst() }
                    override fun policyRevision(): Long = tx.revision()
                    override fun findReceipt(commandId: String): DailyCommandProcessor.StoredReceipt? =
                        tx.db.rawQuery("""SELECT actor_id, fingerprint, device_id, outcome, reason,
                            policy_revision, finished_at FROM receipt WHERE command_id=?""",
                            arrayOf(commandId)).use { cursor ->
                            if (!cursor.moveToFirst()) null else DailyCommandProcessor.StoredReceipt(
                                cursor.getString(0), cursor.getString(1),
                                DailyCommandProcessor.Receipt.restore(cursor.getString(2), commandId,
                                    DailyCommandProcessor.Outcome.valueOf(cursor.getString(3)),
                                    DailyCommandProcessor.Reason.valueOf(cursor.getString(4)),
                                    cursor.getLong(5), cursor.getLong(6))
                            )
                        }
                    override fun loadDay(localDate: String): DailyState {
                        check(GuardLogic.date(clock) == localDate)
                        return tx.day(clock).also { loaded = it }
                    }
                    override fun saveDay(state: DailyState) = tx.saveDay(checkNotNull(loaded), state)
                    override fun insertReceipt(commandId: String, receipt: DailyCommandProcessor.StoredReceipt) {
                        val r = receipt.receipt
                        check(commandId == r.commandId)
                        tx.db.insertOrThrow("receipt", null, ContentValues().apply {
                            put("command_id", commandId); put("actor_id", receipt.actorId)
                            put("fingerprint", receipt.fingerprint); put("device_id", r.deviceId)
                            put("outcome", r.outcome.name); put("reason", r.reason.name)
                            put("policy_revision", r.policyRevision); put("finished_at", r.finishedAt)
                        })
                    }
                })
            }
        }
    }

    internal fun closeIsolated() = synchronized(lock) { cached = null; helper.close() }
}
