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
