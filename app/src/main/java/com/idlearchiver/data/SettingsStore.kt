package com.idlearchiver.data

import android.content.Context
import android.provider.Settings
import com.idlearchiver.ArchiveAction
import com.idlearchiver.ArchiveLog
import com.idlearchiver.ArchiveMode
import com.idlearchiver.Rules
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("idle_archiver", Context.MODE_PRIVATE)

    init {
        ensureDefaultWhitelist()
    }

    fun rules(): Rules = Rules(
        thresholdDays = prefs.getInt(KEY_THRESHOLD, 30).let { if (it == 90) 90 else 30 },
        includeSystem = prefs.getBoolean(KEY_INCLUDE_SYSTEM, false),
        autoArchive = prefs.getBoolean(KEY_AUTO_ARCHIVE, false),
        mode = runCatching {
            ArchiveMode.valueOf(prefs.getString(KEY_MODE, ArchiveMode.SHIZUKU.name)!!)
        }.getOrDefault(ArchiveMode.SHIZUKU),
        notifications = prefs.getBoolean(KEY_NOTIFICATIONS, true)
    )

    fun setThresholdDays(value: Int) = prefs.edit().putInt(KEY_THRESHOLD, if (value == 90) 90 else 30).apply()
    fun setIncludeSystem(value: Boolean) = prefs.edit().putBoolean(KEY_INCLUDE_SYSTEM, value).apply()
    fun setAutoArchive(value: Boolean) = prefs.edit().putBoolean(KEY_AUTO_ARCHIVE, value).apply()
    fun setMode(value: ArchiveMode) = prefs.edit().putString(KEY_MODE, value.name).apply()
    fun setNotifications(value: Boolean) = prefs.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()

    fun isWhitelisted(packageName: String): Boolean {
        if (packageName == context.packageName) return true
        return prefs.getStringSet(KEY_WHITELIST, emptySet())?.contains(packageName) == true
    }

    fun setWhitelisted(packageName: String, whitelisted: Boolean) {
        if (packageName == context.packageName) return
        val updated = (prefs.getStringSet(KEY_WHITELIST, emptySet()) ?: emptySet()).toMutableSet()
        if (whitelisted) updated += packageName else updated -= packageName
        prefs.edit().putStringSet(KEY_WHITELIST, updated).apply()
    }

    /**
     * 移除白名单中不可归档应用的残留条目：这类应用本来就不会被自动归档，
     * 无需白名单保护。仅在内容确有变化时写盘。
     */
    fun pruneWhitelist(archivablePackages: Set<String>) {
        val current = prefs.getStringSet(KEY_WHITELIST, emptySet()) ?: emptySet()
        val keep = current.filterTo(mutableSetOf()) {
            it == context.packageName || it in archivablePackages
        }
        if (keep.size != current.size) {
            prefs.edit().putStringSet(KEY_WHITELIST, keep).apply()
        }
    }

    @Synchronized
    fun addLog(log: ArchiveLog) {
        val logs = readLogsMutable()
        logs.add(0, log)
        val array = JSONArray()
        logs.take(MAX_LOGS).forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_LOGS, array.toString()).apply()
    }

    fun logs(): List<ArchiveLog> = readLogsMutable()

    private fun readLogsMutable(): MutableList<ArchiveLog> {
        val result = mutableListOf<ArchiveLog>()
        val raw = prefs.getString(KEY_LOGS, "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                result += ArchiveLog(
                    packageName = item.getString("packageName"),
                    label = item.optString("label", item.getString("packageName")),
                    action = ArchiveAction.valueOf(item.getString("action")),
                    time = item.getLong("time"),
                    success = item.getBoolean("success"),
                    message = item.optString("message")
                )
            }
        }
        return result
    }

    private fun ArchiveLog.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("label", label)
        put("action", action.name)
        put("time", time)
        put("success", success)
        put("message", message)
    }

    fun recordScan(candidateCount: Int) {
        prefs.edit()
            .putLong(KEY_LAST_SCAN, System.currentTimeMillis())
            .putInt(KEY_LAST_COUNT, candidateCount)
            .apply()
    }

    fun lastScan(): Pair<Long, Int> = prefs.getLong(KEY_LAST_SCAN, 0L) to prefs.getInt(KEY_LAST_COUNT, 0)

    private fun ensureDefaultWhitelist() {
        if (prefs.getBoolean(KEY_DEFAULTS_READY, false)) return
        val defaults = mutableSetOf(
            context.packageName,
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.samsung.android.incallui",
            "com.android.mms",
            "com.samsung.android.messaging",
            "com.sec.android.app.launcher",
            "com.android.vending",
            "com.sec.android.app.samsungapps",
            "moe.shizuku.privileged.api"
        )
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
            ?.takeIf { it.isNotBlank() }
            ?.let(defaults::add)
        val existing = prefs.getStringSet(KEY_WHITELIST, emptySet()) ?: emptySet()
        prefs.edit()
            .putStringSet(KEY_WHITELIST, existing + defaults)
            .putBoolean(KEY_DEFAULTS_READY, true)
            .apply()
    }

    companion object {
        private const val KEY_THRESHOLD = "threshold_days"
        private const val KEY_INCLUDE_SYSTEM = "include_system"
        private const val KEY_AUTO_ARCHIVE = "auto_archive"
        private const val KEY_MODE = "archive_mode"
        private const val KEY_NOTIFICATIONS = "notifications"
        private const val KEY_WHITELIST = "whitelist"
        private const val KEY_DEFAULTS_READY = "defaults_ready"
        private const val KEY_LOGS = "archive_logs"
        private const val KEY_LAST_SCAN = "last_scan"
        private const val KEY_LAST_COUNT = "last_count"
        private const val MAX_LOGS = 200
    }
}
