package vn.nhaccon.multitv.tv.control

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import vn.nhaccon.multitv.tv.BuildConfig
import java.util.Calendar

/**
 * Narrow adapter for existing Store operations. Baseline builds use exactly
 * the old SharedPreferences namespace and behavior; only the isolated
 * transactionDebug build can select SQLite (no fallback after migration).
 */
internal class StorePreferences private constructor(
    private val legacy: SharedPreferences?,
    private val sqlite: TransactionalState?,
) {
    companion object {
        fun open(context: Context, name: String): StorePreferences =
            if (BuildConfig.TRANSACTIONAL_STORE)
                transactional(TransactionalState.open(context, name))
            else legacy(context.getSharedPreferences(name, Context.MODE_PRIVATE))

        internal fun legacy(p: SharedPreferences) = StorePreferences(p, null)
        internal fun transactional(s: TransactionalState) = StorePreferences(null, s)
    }

    val all: Map<String, *> get() = if (sqlite != null) sqlite.all else checkNotNull(legacy).all
    fun getInt(key: String, default: Int) =
        if (sqlite != null) sqlite.getInt(key, default) else checkNotNull(legacy).getInt(key, default)
    fun getLong(key: String, default: Long) =
        if (sqlite != null) sqlite.getLong(key, default) else checkNotNull(legacy).getLong(key, default)
    fun getBoolean(key: String, default: Boolean) =
        if (sqlite != null) sqlite.getBoolean(key, default) else checkNotNull(legacy).getBoolean(key, default)
    fun getString(key: String, default: String?) =
        if (sqlite != null) sqlite.getString(key, default) else checkNotNull(legacy).getString(key, default)
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        if (sqlite != null) sqlite.getStringSet(key, default) else checkNotNull(legacy).getStringSet(key, default)

    fun edit(): Editor = Editor(legacy?.edit(), sqlite?.edit())

    class Editor internal constructor(
        private val prefs: SharedPreferences.Editor?,
        private val sql: TransactionalState.Editor?,
    ) {
        fun putInt(key: String, value: Int) = apply { if (sql != null) sql.putInt(key, value) else prefs!!.putInt(key, value) }
        fun putLong(key: String, value: Long) = apply { if (sql != null) sql.putLong(key, value) else prefs!!.putLong(key, value) }
        fun putBoolean(key: String, value: Boolean) = apply { if (sql != null) sql.putBoolean(key, value) else prefs!!.putBoolean(key, value) }
        fun putString(key: String, value: String?) = apply { if (sql != null) sql.putString(key, value) else prefs!!.putString(key, value) }
        fun putStringSet(key: String, value: Set<String>?) = apply {
            if (sql != null) sql.putStringSet(key, value) else prefs!!.putStringSet(key, value)
        }
        fun remove(key: String) = apply { if (sql != null) sql.remove(key) else prefs!!.remove(key) }
        fun apply() {
            if (sql != null) {
                // Local read-modify-writes in Store, UI and GuardService use the TV main thread.
                check(Looper.myLooper() == Looper.getMainLooper()) { "TV writes must run on the main thread" }
                sql.apply()
            } else prefs!!.apply()
        }
    }

    internal fun commandStore(now: Calendar): DailyCommandProcessor.Store {
        val persistent = checkNotNull(sqlite) { "Transactional Store not active" }.dailyCommandStore(now)
        return object : DailyCommandProcessor.Store {
            override fun <T : Any?> transaction(work: DailyCommandProcessor.Work<T>): T {
                check(Looper.myLooper() == Looper.getMainLooper()) { "TV commands must run on the main thread" }
                return persistent.transaction(work)
            }
        }
    }
}
