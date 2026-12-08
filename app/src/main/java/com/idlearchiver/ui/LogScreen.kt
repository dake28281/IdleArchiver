package com.idlearchiver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.idlearchiver.ArchiveAction
import com.idlearchiver.ArchiveLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogScreen(logs: List<ArchiveLog>, onRestore: (ArchiveLog) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (logs.isEmpty()) {
            item { Text("暂无归档记录。手动归档或每日检测的结果会显示在这里。") }
        }
        items(logs, key = { "${it.time}-${it.packageName}-${it.action}" }) { log ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(log.label, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${if (log.action == ArchiveAction.ARCHIVE) "归档" else "恢复"} · " +
                                (if (log.success) "已受理/成功" else "失败"),
                            color = if (log.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            formatTime(log.time),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(log.message, style = MaterialTheme.typography.bodySmall)
                        Text(log.packageName, style = MaterialTheme.typography.labelSmall)
                    }
                    if (log.action == ArchiveAction.ARCHIVE && log.success) {
                        TextButton(onClick = { onRestore(log) }) { Text("恢复") }
                    }
                }
            }
        }
    }
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
