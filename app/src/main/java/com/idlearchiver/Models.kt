package com.idlearchiver

const val DAY_MILLIS: Long = 24L * 60L * 60L * 1000L

enum class ArchiveMode {
    SHIZUKU,
    ROOT,
    STANDARD
}

data class Rules(
    val thresholdDays: Int = 30,
    val includeSystem: Boolean = false,
    val autoArchive: Boolean = false,
    val mode: ArchiveMode = ArchiveMode.SHIZUKU,
    val notifications: Boolean = true
)

data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val installTime: Long,
    val lastUsed: Long?,
    val isArchivable: Boolean,
    val isWhitelisted: Boolean,
    val isSelf: Boolean
) {
    fun daysUnused(now: Long = System.currentTimeMillis()): Int? =
        UsageCalculator.daysUnused(lastUsed, now)
}

enum class ArchiveAction {
    ARCHIVE,
    UNARCHIVE
}

data class ArchiveLog(
    val packageName: String,
    val label: String,
    val action: ArchiveAction,
    val time: Long,
    val success: Boolean,
    val message: String
)

object UsageCalculator {
    fun daysUnused(lastUsed: Long?, now: Long): Int? {
        if (lastUsed == null || lastUsed <= 0L || now <= lastUsed) return null
        return ((now - lastUsed) / DAY_MILLIS).toInt()
    }
}

object ArchivePolicy {
    fun shouldAutoArchive(app: AppEntry, rules: Rules, now: Long): Boolean {
        if (app.isSelf || app.isWhitelisted || !app.isArchivable) return false
        if (app.isSystem && !rules.includeSystem) return false
        val days = app.daysUnused(now) ?: return false
        return days >= rules.thresholdDays
    }
}

/** 应用列表的筛选分类。 */
enum class AppFilter(val label: String) {
    ALL("全部"),
    OVER_THRESHOLD("超过阈值"),
    NOT_ARCHIVABLE("不可归档"),
    WHITELIST("白名单")
}

object AppFiltering {
    /**
     * 不可归档应用本来就不会被自动归档，本应用自身也被策略排除，
     * 因此这两类应用无需、也不应再提供加入白名单的操作。
     */
    fun canWhitelist(app: AppEntry): Boolean = app.isArchivable && !app.isSelf

    fun isOverThreshold(app: AppEntry, thresholdDays: Int, now: Long): Boolean {
        if (!app.isArchivable || app.isSelf) return false
        val days = app.daysUnused(now) ?: return false
        return days >= thresholdDays
    }

    fun matchesQuery(app: AppEntry, query: String): Boolean {
        val keyword = query.trim()
        if (keyword.isEmpty()) return true
        return app.label.contains(keyword, ignoreCase = true) ||
            app.packageName.contains(keyword, ignoreCase = true)
    }

    fun visibleApps(
        apps: List<AppEntry>,
        filter: AppFilter,
        query: String,
        thresholdDays: Int,
        now: Long
    ): List<AppEntry> = apps.filter { app ->
        if (!matchesQuery(app, query)) return@filter false
        when (filter) {
            AppFilter.ALL -> true
            AppFilter.OVER_THRESHOLD -> isOverThreshold(app, thresholdDays, now)
            AppFilter.NOT_ARCHIVABLE -> !app.isArchivable
            AppFilter.WHITELIST -> app.isWhitelisted && canWhitelist(app)
        }
    }
}

/** 根据归档日志推导"当前已归档"的包名，归档后出现、恢复后重新出现。 */
object ArchiveState {
    fun archivedPackages(logs: List<ArchiveLog>): Set<String> {
        val state = mutableMapOf<String, Boolean>()
        logs.sortedBy { it.time }.forEach { log ->
            if (!log.success) return@forEach
            when (log.action) {
                ArchiveAction.ARCHIVE -> state[log.packageName] = true
                ArchiveAction.UNARCHIVE -> state[log.packageName] = false
            }
        }
        return state.filterValues { it }.keys
    }
}
