package com.idlearchiver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.idlearchiver.ArchiveMode
import com.idlearchiver.Rules
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SettingsActions(
    val onThreshold: (Int) -> Unit,
    val onIncludeSystem: (Boolean) -> Unit,
    val onAutoArchive: (Boolean) -> Unit,
    val onMode: (ArchiveMode) -> Unit,
    val onNotifications: (Boolean) -> Unit,
    val onOpenUsageSettings: () -> Unit,
    val onRequestShizuku: () -> Unit,
    val onRequestNotifications: () -> Unit,
    val onRunScan: () -> Unit,
    val onSelfTest: () -> Unit
)

@Composable
fun SettingsScreen(
    rules: Rules,
    usageGranted: Boolean,
    shizukuStatus: String,
    notificationGranted: Boolean,
    lastScan: Pair<Long, Int>,
    selfTestRunning: Boolean,
    actions: SettingsActions
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("自动归档规则", style = MaterialTheme.typography.titleLarge)
                    Text("未使用天数阈值")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rules.thresholdDays == 30,
                            onClick = { actions.onThreshold(30) },
                            label = { Text("30 天") }
                        )
                        FilterChip(
                            selected = rules.thresholdDays == 90,
                            onClick = { actions.onThreshold(90) },
                            label = { Text("90 天") }
                        )
                    }
                    SettingSwitch(
                        "将系统应用纳入自动检测",
                        "默认关闭；开启前请确认系统应用可以安全归档和恢复",
                        rules.includeSystem,
                        actions.onIncludeSystem
                    )
                    SettingSwitch(
                        "达到阈值后自动归档",
                        "Shizuku/Root 模式后台执行；普通模式仅发送提醒",
                        rules.autoArchive,
                        actions.onAutoArchive
                    )
                    SettingSwitch(
                        "结果通知",
                        "显示检测和归档结果",
                        rules.notifications,
                        actions.onNotifications
                    )
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("执行模式", style = MaterialTheme.typography.titleLarge)
                    ModeRow("Shizuku（推荐）", ArchiveMode.SHIZUKU, rules.mode, actions.onMode)
                    ModeRow("Root", ArchiveMode.ROOT, rules.mode, actions.onMode)
                    ModeRow("普通权限（系统确认）", ArchiveMode.STANDARD, rules.mode, actions.onMode)
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("权限与运行", style = MaterialTheme.typography.titleLarge)
                    Text("使用情况访问：${if (usageGranted) "已授权" else "未授权（无法计算未使用天数）"}")
                    OutlinedButton(onClick = actions.onOpenUsageSettings) { Text("去授权使用情况访问") }
                    Text("Shizuku：$shizukuStatus")
                    OutlinedButton(onClick = actions.onRequestShizuku) { Text("连接 / 授权 Shizuku") }
                    Text("通知权限：${if (notificationGranted) "已授权" else "未授权"}")
                    if (!notificationGranted) {
                        OutlinedButton(onClick = actions.onRequestNotifications) { Text("请求通知权限") }
                    }
                    Text(
                        if (lastScan.first == 0L) "尚未运行后台检测"
                        else "上次检测：${formatTime(lastScan.first)}，发现 ${lastScan.second} 个候选应用"
                    )
                    Button(onClick = actions.onRunScan) { Text("立即运行一次检测") }
                    Button(onClick = actions.onSelfTest, enabled = !selfTestRunning) {
                        if (selfTestRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        } else {
                            Text("归档能力自检（不处理应用）")
                        }
                    }
                }
            }
        }

        item {
            Text(
                "安全规则：白名单和本应用始终排除；无使用记录不自动归档；系统应用需单独开启；" +
                    "归档前请先用不重要的应用验证恢复流程。建议将本应用加入三星“永不自动休眠的应用”。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ModeRow(
    label: String,
    mode: ArchiveMode,
    selected: ArchiveMode,
    onSelect: (ArchiveMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected == mode, onClick = { onSelect(mode) }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected == mode, onClick = { onSelect(mode) })
        Text(label)
    }
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
