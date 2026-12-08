package com.idlearchiver.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.idlearchiver.AppEntry
import com.idlearchiver.ArchiveState
import com.idlearchiver.DAY_MILLIS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppRepository(private val context: Context) {
    private val settings = SettingsStore(context)

    suspend fun loadApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchable = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
        val lastUsed = readLastUsed(now)
        // 成功归档的应用仍可能出现在 MATCH_ALL 列表中，按日志推导后统一排除，
        // 保证"超过阈值"页面归档后立刻移除该条目，且不会重复自动归档。
        val archived = ArchiveState.archivedPackages(settings.logs())

        val infos = pm.getInstalledApplications(PackageManager.MATCH_ALL)
            .asSequence()
            .filter { it.packageName in launchable }
            .filter { it.packageName !in archived }
            .toList()

        // 不可归档应用无需白名单保护：清理默认白名单里的系统组件残留。
        val archivable = infos
            .filter { isAppArchivable(pm, it.packageName, it) }
            .map { it.packageName }
            .toSet()
        settings.pruneWhitelist(archivable)

        infos.asSequence()
            .map { info ->
                val installTime = runCatching {
                    pm.getPackageInfo(info.packageName, 0).firstInstallTime
                }.getOrDefault(0L)
                val canArchive = info.packageName in archivable
                AppEntry(
                    packageName = info.packageName,
                    label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName),
                    isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    installTime = installTime,
                    lastUsed = lastUsed[info.packageName],
                    isArchivable = canArchive,
                    isWhitelisted = canArchive && settings.isWhitelisted(info.packageName),
                    isSelf = info.packageName == context.packageName
                )
            }
            .sortedWith(
                compareByDescending<AppEntry> { it.daysUnused(now) ?: -1 }
                    .thenBy { it.label.lowercase() }
            )
            .toList()
    }

    private fun readLastUsed(now: Long): Map<String, Long> {
        if (!hasUsageAccess(context)) return emptyMap()
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        return runCatching {
            manager.queryUsageStats(
                UsageStatsManager.INTERVAL_BEST,
                now - USAGE_LOOKBACK_DAYS * DAY_MILLIS,
                now
            ).orEmpty()
                .filter { it.lastTimeUsed > 0L }
                .groupBy { it.packageName }
                .mapValues { entry -> entry.value.maxOf { it.lastTimeUsed } }
        }.getOrDefault(emptyMap())
    }

    private fun isAppArchivable(
        pm: PackageManager,
        packageName: String,
        info: ApplicationInfo
    ): Boolean {
        if (Build.VERSION.SDK_INT < 35 || packageName == context.packageName) return false
        return runCatching {
            pm.javaClass.getMethod("isAppArchivable", String::class.java)
                .invoke(pm, packageName) as Boolean
        }.getOrDefault(info.flags and ApplicationInfo.FLAG_SYSTEM == 0)
    }

    companion object {
        private const val USAGE_LOOKBACK_DAYS = 400L

        fun hasUsageAccess(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
