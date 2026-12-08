package com.idlearchiver

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.idlearchiver.archive.ArchiveManager
import com.idlearchiver.archive.ArchiveWorker
import com.idlearchiver.archive.ShellExecutor
import com.idlearchiver.data.AppRepository
import com.idlearchiver.data.SettingsStore
import com.idlearchiver.ui.AppListScreen
import com.idlearchiver.ui.LogScreen
import com.idlearchiver.ui.SettingsActions
import com.idlearchiver.ui.SettingsScreen
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private lateinit var store: SettingsStore
    private lateinit var repository: AppRepository
    private lateinit var archiveManager: ArchiveManager

    private var tab by mutableIntStateOf(0)
    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var logs by mutableStateOf<List<ArchiveLog>>(emptyList())
    private var rules by mutableStateOf(Rules())
    private var loading by mutableStateOf(false)
    private var usageGranted by mutableStateOf(false)
    private var notificationGranted by mutableStateOf(true)
    private var shizukuStatus by mutableStateOf("检测中")
    private var lastScan by mutableStateOf(0L to 0)
    private var pendingArchive by mutableStateOf<AppEntry?>(null)
    private var selfTestRunning by mutableStateOf(false)
    private var selfTestResult by mutableStateOf<String?>(null)

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        shizukuStatus = ShellExecutor.shizukuStatus()
        val message = if (grantResult == PackageManager.PERMISSION_GRANTED) "Shizuku 已授权" else "Shizuku 未授权"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SettingsStore(this)
        repository = AppRepository(this)
        archiveManager = ArchiveManager(this)
        rules = store.rules()
        logs = store.logs()
        lastScan = store.lastScan()
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        setContent {
            MaterialTheme {
                MainScreen()
                ArchiveDialogs()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionState()
        refreshApps()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun refreshPermissionState() {
        usageGranted = AppRepository.hasUsageAccess(this)
        notificationGranted = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        shizukuStatus = ShellExecutor.shizukuStatus()
        lastScan = store.lastScan()
        logs = store.logs()
    }

    private fun refreshApps() {
        if (loading) return
        loading = true
        lifecycleScope.launch {
            try {
                apps = repository.loadApps()
            } catch (error: Exception) {
                Toast.makeText(this@MainActivity, "读取应用失败：${error.message}", Toast.LENGTH_LONG).show()
            } finally {
                loading = false
            }
        }
    }

    private fun updateRules() {
        rules = store.rules()
    }

    private fun setWhitelist(app: AppEntry, whitelisted: Boolean) {
        if (!AppFiltering.canWhitelist(app)) return
        store.setWhitelisted(app.packageName, whitelisted)
        apps = apps.map {
            if (it.packageName == app.packageName) it.copy(isWhitelisted = whitelisted) else it
        }
    }

    private fun archive(app: AppEntry) {
        lifecycleScope.launch {
            val result = archiveManager.archive(app)
            logs = store.logs()
            if (result.success) {
                // 归档成功后立即从当前列表撤下，超过阈值页面不再显示该应用。
                apps = apps.filterNot { it.packageName == app.packageName }
            }
            Toast.makeText(
                this@MainActivity,
                if (result.success) "${app.label}：${result.message}" else "归档失败：${result.message}",
                Toast.LENGTH_LONG
            ).show()
            refreshApps()
        }
    }

    private fun restore(log: ArchiveLog) {
        lifecycleScope.launch {
            val result = archiveManager.unarchive(log.packageName, log.label)
            logs = store.logs()
            Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
            refreshApps()
        }
    }

    private fun requestShizuku() {
        runCatching {
            if (!Shizuku.pingBinder()) {
                val launchIntent = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launchIntent != null) {
                    startActivity(launchIntent)
                    Toast.makeText(this, "请先在 Shizuku 中启动服务，再返回授权", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "未找到 Shizuku，请先安装并启动", Toast.LENGTH_LONG).show()
                }
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Shizuku 已授权", Toast.LENGTH_SHORT).show()
            } else {
                Shizuku.requestPermission(1001)
            }
            shizukuStatus = ShellExecutor.shizukuStatus()
        }.onFailure {
            shizukuStatus = "不可用"
            Toast.makeText(this, "Shizuku 调用失败：${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun MainScreen() {
        val titles = listOf("第三方应用", "系统应用", "归档记录", "设置")
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(title = { Text("闲置归档 · ${titles[tab]}") })
                    if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            bottomBar = {
                NavigationBar {
                    val labels = listOf("第三方", "系统", "记录", "设置")
                    val icons = listOf("应", "系", "录", "设")
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Text(icons[index]) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    0 -> AppListScreen(
                        apps = apps.filter { !it.isSystem },
                        systemList = false,
                        thresholdDays = rules.thresholdDays,
                        includeSystem = rules.includeSystem,
                        onWhitelist = ::setWhitelist,
                        onArchive = { pendingArchive = it }
                    )
                    1 -> AppListScreen(
                        apps = apps.filter { it.isSystem },
                        systemList = true,
                        thresholdDays = rules.thresholdDays,
                        includeSystem = rules.includeSystem,
                        onWhitelist = ::setWhitelist,
                        onArchive = { pendingArchive = it }
                    )
                    2 -> LogScreen(logs = logs, onRestore = ::restore)
                    3 -> SettingsScreen(
                        rules = rules,
                        usageGranted = usageGranted,
                        shizukuStatus = shizukuStatus,
                        notificationGranted = notificationGranted,
                        lastScan = lastScan,
                        selfTestRunning = selfTestRunning,
                        actions = SettingsActions(
                            onThreshold = { store.setThresholdDays(it); updateRules() },
                            onIncludeSystem = { store.setIncludeSystem(it); updateRules() },
                            onAutoArchive = { store.setAutoArchive(it); updateRules() },
                            onMode = { store.setMode(it); updateRules() },
                            onNotifications = { store.setNotifications(it); updateRules() },
                            onOpenUsageSettings = {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_USAGE_ACCESS_SETTINGS,
                                        Uri.parse("package:$packageName")
                                    )
                                )
                            },
                            onRequestShizuku = ::requestShizuku,
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= 33) {
                                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002)
                                }
                            },
                            onRunScan = {
                                ArchiveWorker.runOnce(this@MainActivity)
                                Toast.makeText(this@MainActivity, "已加入后台检测队列，请稍后查看记录和通知", Toast.LENGTH_LONG).show()
                            },
                            onSelfTest = {
                                if (!selfTestRunning) {
                                    selfTestRunning = true
                                    lifecycleScope.launch {
                                        selfTestResult = archiveManager.selfTest()
                                        selfTestRunning = false
                                    }
                                }
                            }
                        )
                    )
                }
            }
        }
    }

    @Composable
    private fun ArchiveDialogs() {
        pendingArchive?.let { app ->
            AlertDialog(
                onDismissRequest = { pendingArchive = null },
                title = { Text("归档 ${app.label}？") },
                text = {
                    Text(
                        "归档会移除 APK 和缓存，但保留用户数据。恢复通常需要应用商店重新下载。\n\n" +
                            (if (app.isSystem) "这是系统应用，操作可能影响系统功能。请确认已实测可恢复。\n\n" else "") +
                            "建议先用不重要的应用验证完整流程。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingArchive = null
                        archive(app)
                    }) { Text("确认归档") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingArchive = null }) { Text("取消") }
                }
            )
        }
        selfTestResult?.let { result ->
            AlertDialog(
                onDismissRequest = { selfTestResult = null },
                title = { Text("归档能力自检") },
                text = { Text(result) },
                confirmButton = {
                    TextButton(onClick = { selfTestResult = null }) { Text("知道了") }
                }
            )
        }
    }
}
