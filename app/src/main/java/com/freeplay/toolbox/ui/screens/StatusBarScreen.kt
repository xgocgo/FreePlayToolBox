package com.freeplay.toolbox.ui.screens

import android.content.Context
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.freeplay.toolbox.ui.components.SmallPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val STATUS_ICONS = listOf(
    "alarm_clock" to "闹钟", "bluetooth" to "蓝牙", "location" to "定位",
    "hotspot" to "热点", "zen" to "勿扰", "volume" to "音量",
    "cast" to "投屏", "wifi" to "Wi‑Fi", "ethernet" to "以太网",
    "mobile" to "移动网络", "airplane" to "飞行模式", "battery" to "电池",
)

@Composable
fun StatusBarScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hidden = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            val value = withContext(Dispatchers.IO) {
                Shell.runAsync("settings get secure icon_blacklist").out.trim()
            }
            hidden.clear()
            if (value.isNotBlank() && value != "null") hidden.addAll(value.split(',').map { it.trim() }.filter { it.isNotEmpty() })
        }
    }

    fun apply(next: List<String>) {
        scope.launch {
            busy = true
            val value = if (next.isEmpty()) "null" else next.sorted().joinToString(",")
            val result = withContext(Dispatchers.IO) {
                Shell.runAsync("settings put secure icon_blacklist ${shellQuote(value)}")
            }
            busy = false
            toast = if (result.ok) "状态栏图标设置已更新" else "修改失败：${result.message().take(120)}"
            reload()
        }
    }

    BackHandler { onBack() }
    LaunchedEffect(Unit) { reload() }
    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
            toast = ""
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Text("状态栏图标", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { reload() }, enabled = !busy) { Text("刷新") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                NeonCard {
                    Text("隐藏恼人的状态栏图标", style = MaterialTheme.typography.titleMedium)
                    Text("此功能修改 Android secure 设置；不同 ROM 支持的图标名可能不同，部分 ROM 会忽略。重启后设置通常仍保留。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("当前隐藏：${if (hidden.isEmpty()) "无" else hidden.joinToString("、")}", fontSize = 11.sp)
                    Button(enabled = AppState.shizukuGranted && !busy && hidden.isNotEmpty(), onClick = { apply(emptyList()) }) { Text("恢复全部图标") }
                }
            }
            items(STATUS_ICONS, key = { it.first }) { (key, title) ->
                val isHidden = key in hidden
                NeonCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge)
                            Text(key, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SmallPill(if (isHidden) "隐藏中" else "显示", isHidden) {
                            if (!busy) apply(if (isHidden) hidden - key else hidden + key)
                        }
                    }
                }
            }
            item {
                Text("需要 Shizuku 授权。只修改图标显示黑名单，不改变网络、电量或设备实际状态。", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
