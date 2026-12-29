package com.freeplay.toolbox.ui.screens

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freeplay.toolbox.core.AppState
import com.freeplay.toolbox.core.Shell
import com.freeplay.toolbox.ui.components.NeonCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private data class UsageRow(val pkg: String, val label: String, val millis: Long)

@Composable
fun UsageStatsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<UsageRow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var accessible by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            loading = true
            val result = withContext(Dispatchers.IO) { readUsage(context) }
            accessible = result.first
            rows = result.second
            loading = false
        }
    }

    BackHandler { onBack() }
    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
            toast = ""
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Text("使用统计", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "读取中…" else "刷新") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                NeonCard {
                    Text("最近 24 小时应用前台时长", style = MaterialTheme.typography.titleMedium)
                    Text("数据由 Android UsageStatsManager 提供；系统可能延迟、截断或不公开部分应用记录。", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!accessible) {
                        Text("尚无可读记录或未获使用情况访问权限。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = AppState.shizukuGranted && !loading, onClick = {
                                scope.launch {
                                    loading = true
                                    val r = withContext(Dispatchers.IO) {
                                        Shell.runAsync("cmd appops set ${context.packageName} GET_USAGE_STATS allow")
                                    }
                                    loading = false
                                    toast = if (r.ok) "已尝试授权，请刷新" else "授权失败：${r.message().take(100)}"
                                    refresh()
                                }
                            }) { Text("用 shell 开启") }
                            OutlinedButton(onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }) { Text("去设置") }
                        }
                    } else {
                        Text("合计：${formatDuration(rows.sumOf { it.millis })} · ${rows.size} 个应用", fontSize = 11.sp)
                    }
                }
            }
            if (rows.isEmpty()) {
                item { Text("暂无可用使用记录", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(rows, key = { it.pkg }) { row ->
                    NeonCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(row.label, fontSize = 13.sp)
                                Text(row.pkg, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(formatDuration(row.millis), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

private fun readUsage(context: Context): Pair<Boolean, List<UsageRow>> {
    val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return false to emptyList()
    val end = System.currentTimeMillis()
    val start = end - TimeUnit.DAYS.toMillis(1)
    val stats = runCatching { manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end) }.getOrNull()
        ?: return false to emptyList()
    if (stats.isEmpty()) return false to emptyList()
    val rows = stats.asSequence().filter { it.totalTimeInForeground > 0 }
        .groupBy { it.packageName }
        .map { (pkg, entries) ->
            val label = runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            UsageRow(pkg, label, entries.sumOf { it.totalTimeInForeground })
        }
        .sortedByDescending { it.millis }
    return true to rows
}

private fun formatDuration(millis: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
    val hours = minutes / 60
    val rem = minutes % 60
    return if (hours > 0) "${hours}小时${rem}分" else "${rem}分钟"
}
