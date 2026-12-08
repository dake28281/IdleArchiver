package com.idlearchiver.archive

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.idlearchiver.AppEntry
import com.idlearchiver.ArchiveAction
import com.idlearchiver.ArchiveLog
import com.idlearchiver.ArchiveMode
import com.idlearchiver.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ArchiveManager(private val context: Context) {
    private val store = SettingsStore(context)

    suspend fun archive(app: AppEntry): ArchiveLog = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) {
            return@withContext saveResult(app, ArchiveAction.ARCHIVE, false, "归档需要 Android 15 或更高版本")
        }
        if (!app.isArchivable) {
            return@withContext saveResult(app, ArchiveAction.ARCHIVE, false, "系统标记此应用不可归档")
        }
        val mode = store.rules().mode
        if (mode == ArchiveMode.STANDARD) {
            return@withContext try {
                requestStandard(app.packageName, app.label, ArchiveAction.ARCHIVE)
                saveResult(app, ArchiveAction.ARCHIVE, true, "已发起系统归档请求，请在系统界面确认")
            } catch (error: Exception) {
                saveResult(app, ArchiveAction.ARCHIVE, false, error.message ?: "无法发起归档")
            }
        }
        runShell(app.packageName, app.label, ArchiveAction.ARCHIVE, mode)
    }

    suspend fun unarchive(packageName: String, label: String): ArchiveLog = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) {
            return@withContext saveResult(packageName, label, ArchiveAction.UNARCHIVE, false, "需要 Android 15 或更高版本")
        }
        val mode = store.rules().mode
        if (mode == ArchiveMode.STANDARD) {
            return@withContext try {
                requestStandard(packageName, label, ArchiveAction.UNARCHIVE)
                saveResult(packageName, label, ArchiveAction.UNARCHIVE, true, "已发起恢复请求")
            } catch (error: Exception) {
                saveResult(packageName, label, ArchiveAction.UNARCHIVE, false, error.message ?: "无法发起恢复")
            }
        }
        runShell(packageName, label, ArchiveAction.UNARCHIVE, mode)
    }

    suspend fun selfTest(): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35) {
            return@withContext "当前系统低于 Android 15，只能检测和提醒，不能归档。"
        }
        val rules = store.rules()
        if (rules.mode == ArchiveMode.STANDARD) {
            return@withContext "Android 15+ 检测通过。普通模式将调用系统归档界面，是否出现确认页及能否恢复由系统决定。请先用不重要的应用手动测试。"
        }
        runCatching {
            val result = ShellExecutor.execute("pm help", rules.mode)
            buildString {
                append("Android API：").append(Build.VERSION.SDK_INT).append('\n')
                append("执行模式：").append(if (rules.mode == ArchiveMode.SHIZUKU) "Shizuku" else "Root").append('\n')
                append("命令退出码：").append(result.exitCode).append('\n')
                if (result.output.contains("archive", ignoreCase = true)) {
                    append("系统命令中包含 archive，可继续用不重要的应用进行手动归档/恢复测试。")
                } else {
                    append("未在 pm help 中确认 archive。仍可选择不重要的应用实测；请勿直接开启批量自动归档。\n\n输出：\n")
                    append(result.output.take(1200))
                }
            }
        }.getOrElse { "自检失败：${it.message ?: it.javaClass.simpleName}" }
    }

    private fun runShell(
        packageName: String,
        label: String,
        action: ArchiveAction,
        mode: ArchiveMode
    ): ArchiveLog {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
            return saveResult(packageName, label, action, false, "包名格式异常，已停止操作")
        }
        val command = when (action) {
            ArchiveAction.ARCHIVE -> "pm archive --user current '$packageName'"
            ArchiveAction.UNARCHIVE -> "pm request-unarchive --user current '$packageName'"
        }
        return runCatching {
            val result = ShellExecutor.execute(command, mode)
            val lowerOutput = result.output.lowercase()
            val success = result.exitCode == 0 &&
                !lowerOutput.contains("failure") &&
                !lowerOutput.contains("exception") &&
                !lowerOutput.contains("error")
            saveResult(packageName, label, action, success, result.output.take(500))
        }.getOrElse {
            saveResult(packageName, label, action, false, it.message ?: it.javaClass.simpleName)
        }
    }

    private fun requestStandard(packageName: String, label: String, action: ArchiveAction) {
        val intent = Intent(context, ArchiveResultReceiver::class.java).apply {
            this.action = if (action == ArchiveAction.ARCHIVE) ACTION_ARCHIVE_RESULT else ACTION_UNARCHIVE_RESULT
            putExtra(EXTRA_PACKAGE, packageName)
            putExtra(EXTRA_LABEL, label)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            (packageName + action.name).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val installer = context.packageManager.packageInstaller
        if (action == ArchiveAction.ARCHIVE) {
            installer.requestArchive(packageName, pendingIntent.intentSender)
        } else {
            installer.requestUnarchive(packageName, pendingIntent.intentSender)
        }
    }

    private fun saveResult(
        app: AppEntry,
        action: ArchiveAction,
        success: Boolean,
        message: String
    ): ArchiveLog = saveResult(app.packageName, app.label, action, success, message)

    private fun saveResult(
        packageName: String,
        label: String,
        action: ArchiveAction,
        success: Boolean,
        message: String
    ): ArchiveLog {
        val log = ArchiveLog(packageName, label, action, System.currentTimeMillis(), success, message)
        store.addLog(log)
        return log
    }

    companion object {
        const val ACTION_ARCHIVE_RESULT = "com.idlearchiver.ARCHIVE_RESULT"
        const val ACTION_UNARCHIVE_RESULT = "com.idlearchiver.UNARCHIVE_RESULT"
        const val EXTRA_PACKAGE = "package_name"
        const val EXTRA_LABEL = "label"
        private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9._]+$")
    }
}

class ArchiveResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.getStringExtra(ArchiveManager.EXTRA_PACKAGE) ?: return
        val label = intent.getStringExtra(ArchiveManager.EXTRA_LABEL) ?: packageName
        val action = if (intent.action == ArchiveManager.ACTION_UNARCHIVE_RESULT) {
            ArchiveAction.UNARCHIVE
        } else {
            ArchiveAction.ARCHIVE
        }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "系统状态码：$status"
        SettingsStore(context).addLog(
            ArchiveLog(
                packageName = packageName,
                label = label,
                action = action,
                time = System.currentTimeMillis(),
                success = status == PackageInstaller.STATUS_SUCCESS,
                message = message
            )
        )
    }
}
