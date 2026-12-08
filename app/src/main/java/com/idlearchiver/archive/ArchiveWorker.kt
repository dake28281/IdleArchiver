package com.idlearchiver.archive

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.idlearchiver.ArchiveMode
import com.idlearchiver.ArchivePolicy
import com.idlearchiver.MainActivity
import com.idlearchiver.data.AppRepository
import com.idlearchiver.data.SettingsStore
import java.util.concurrent.TimeUnit

class ArchiveWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val rules = store.rules()
        val apps = AppRepository(applicationContext).loadApps()
        val now = System.currentTimeMillis()
        val candidates = apps.filter { ArchivePolicy.shouldAutoArchive(it, rules, now) }
        store.recordScan(candidates.size)

        if (candidates.isEmpty()) return Result.success()
        if (!rules.autoArchive || rules.mode == ArchiveMode.STANDARD) {
            Notifier.show(
                applicationContext,
                "发现 ${candidates.size} 个闲置应用",
                "已达到 ${rules.thresholdDays} 天阈值，打开闲置归档查看。"
            )
            return Result.success()
        }

        val manager = ArchiveManager(applicationContext)
        var successCount = 0
        val archivedLabels = mutableListOf<String>()
        candidates.forEach { app ->
            // 本轮候选来自刚刚完成的实时扫描；执行前再次检查白名单和当前天数。
            if (store.isWhitelisted(app.packageName) ||
                (app.daysUnused() ?: -1) < rules.thresholdDays
            ) {
                return@forEach
            }
            val log = manager.archive(app)
            if (log.success) {
                successCount++
                archivedLabels += app.label
            }
        }
        Notifier.show(
            applicationContext,
            "自动归档完成",
            "成功 $successCount / ${candidates.size} 个" +
                if (archivedLabels.isNotEmpty()) "：${archivedLabels.take(3).joinToString("、")}" else ""
        )
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK = "idle_archive_periodic"
        private const val ONE_TIME_WORK = "idle_archive_once"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ArchiveWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun runOnce(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ArchiveWorker>().build()
            )
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ArchiveWorker.schedule(context)
    }
}

object Notifier {
    private const val CHANNEL_ID = "archive_results"
    private const val NOTIFICATION_ID = 1001

    fun show(context: Context, title: String, text: String) {
        if (!SettingsStore(context).rules().notifications) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "归档结果", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
