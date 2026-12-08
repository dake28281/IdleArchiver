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

        pm.getInstalledApplications(PackageManager.MATCH_ALL)
            .asSequence()
            .filter { it.packageName in launchable }
            .map { info ->
                val installTime = runCatching {
                    pm.getPackageInfo(info.packageName, 0).firstInstallTime
                }.getOrDefault(0L)
                AppEntry(
                    packageName = info.packageName,
                    label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName),
                    isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    installTime = installTime,
                    lastUsed = lastUsed[info.packageName],
                    isArchivable = isAppArchivable(pm, info.packageName, info),
                    isWhitelisted = settings.isWhitelisted(info.packageName),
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
