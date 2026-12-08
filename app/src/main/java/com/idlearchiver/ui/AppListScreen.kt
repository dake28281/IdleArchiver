package com.idlearchiver.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.idlearchiver.AppEntry
import com.idlearchiver.AppFilter
import com.idlearchiver.AppFiltering
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppListScreen(
    apps: List<AppEntry>,
    systemList: Boolean,
    thresholdDays: Int,
    includeSystem: Boolean,
    onWhitelist: (AppEntry, Boolean) -> Unit,
    onArchive: (AppEntry) -> Unit
) {
    var filter by remember { mutableStateOf(AppFilter.ALL) }
    var query by remember { mutableStateOf("") }
    val now = remember { System.currentTimeMillis() }
    val visible = AppFiltering.visibleApps(apps, filter, query, thresholdDays, now)
    val counts = remember(apps, thresholdDays, now) {
        AppFilter.entries.associateWith { f ->
            AppFiltering.visibleApps(apps, f, "", thresholdDays, now).size
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            label = { Text("搜索应用名称或包名") },
            placeholder = { Text("输入关键字筛选") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text("清除") }
                }
            }
        )
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text("${f.label} ${counts[f] ?: 0}") }
                )
            }
        }
        if (systemList && !includeSystem) {
            Text(
                "系统应用默认只展示，不参与自动归档；可在设置中手动开启。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (filter == AppFilter.NOT_ARCHIVABLE) {
            Text(
                "以下应用被系统标记为不可归档，不会参与自动检测，也无需加入白名单。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (visible.isEmpty()) {
                item {
                    Text(
                        if (query.isBlank()) "当前筛选下没有应用。" else "没有匹配「$query」的应用。",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(visible, key = { it.packageName }) { app ->
                AppRow(app, thresholdDays, onWhitelist, onArchive)
            }
        }
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    thresholdDays: Int,
    onWhitelist: (AppEntry, Boolean) -> Unit,
    onArchive: (AppEntry) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        app.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            val days = app.daysUnused()
            Text(
                text = if (days == null) {
                    "无使用记录（不会自动归档）"
                } else {
                    "最后使用：${formatDate(app.lastUsed!!)} · 未使用 $days 天"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (days != null && days >= thresholdDays) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 8.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (app.isWhitelisted) Badge("白名单")
                if (app.isSystem) Badge("系统应用")
                if (!app.isArchivable) Badge("不可归档")
                if (app.isSelf) Badge("本应用")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (AppFiltering.canWhitelist(app)) {
                    TextButton(onClick = { onWhitelist(app, !app.isWhitelisted) }) {
                        Text(if (app.isWhitelisted) "移出白名单" else "加入白名单")
                    }
                } else {
                    Text(
                        if (app.isSelf) "本应用无需白名单" else "不可归档，无需白名单",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onArchive(app) },
                    enabled = AppFiltering.canWhitelist(app) && !app.isWhitelisted
                ) {
                    Text("归档")
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun AppIcon(app: AppEntry) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(initialValue = null, app.packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName)
                    .toBitmap(96, 96, Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
            }.getOrNull()
        }
    }
    val currentIcon = icon
    if (currentIcon != null) {
        Image(bitmap = currentIcon, contentDescription = null, modifier = Modifier.size(42.dp))
    } else {
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(app.label.take(1))
        }
    }
}

private fun formatDate(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(time))
