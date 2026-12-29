package com.freeplay.toolbox.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freeplay.toolbox.core.AppState
import com.freeplay.toolbox.core.Shell
import com.freeplay.toolbox.ui.components.NeonCard
import com.freeplay.toolbox.ui.components.SmallPill
import com.freeplay.toolbox.ui.theme.NeonRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CapabilityRow(val key: String, val title: String, val detail: String, val granted: Boolean?)

/** 本应用实际权限与特殊访问检查。 */
@Composable
fun CapabilityScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<CapabilityRow>>(emptyList()) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch { rows = withContext(Dispatchers.IO) { inspectCapabilities(context) } }
    }

    androidx.activity.compose.BackHandler { onBack() }
    LaunchedEffect(Unit) { refresh() }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Text("能力与权限", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { refresh() }, enabled = !working) { Text("刷新") }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                NeonCard {
                    Text("本应用实际拿到哪些权限", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "特殊访问状态以 Android 当前设置为准。授权有些项目会让系统重启本应用。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!AppState.shizukuGranted) {
                        Text("Shizuku 未授权，shell 快捷操作不可用。", fontSize = 11.sp, color = NeonRed)
                    }
                }
            }
            items(rows, key = { it.key }) { row ->
                NeonCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, fontSize = 14.sp)
                            Text(row.detail, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SmallPill(when (row.granted) { true -> "可用"; false -> "未开启"; null -> "未知" }, row.granted == true) {}
                    }
                    when (row.key) {
                        "appops:MANAGE_EXTERNAL_STORAGE" -> {
                            Text(
                                "shell 设置该项后系统可能立即结束本应用；授权命令会尝试在 1 秒后重新打开主界面。",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = AppState.shizukuGranted && !working && row.granted != true,
                                    onClick = {
                                        working = true
                                        status = "正在授权…"
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) { grantAllFiles(context) }
                                            working = false
                                            status = if (result.first) "授权命令已执行；若系统重启应用，请等待应用返回。" else "授权命令失败：${result.second}"
                                            refresh()
                                        }
                                    },
                                ) { Text("用 shell 开启") }
                                OutlinedButton(onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                Uri.parse("package:${context.packageName}"))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }) { Text("去设置") }
                            }
                        }
                        "appops:GET_USAGE_STATS" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = AppState.shizukuGranted && !working && row.granted != true,
                                onClick = {
                                    working = true
                                    scope.launch {
                                        val r = withContext(Dispatchers.IO) {
                                            Shell.runAsync("cmd appops set ${context.packageName} GET_USAGE_STATS allow")
                                        }
                                        working = false
                                        status = if (r.ok) "已尝试授权使用情况访问" else "授权失败：${r.message().take(100)}"
                                        refresh()
                                    }
                                },
                            ) { Text("用 shell 开启") }
                            OutlinedButton(onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }) { Text("去设置") }
                        }
                        "appops:WRITE_SETTINGS" -> OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) { Text("去设置") }
                        "appops:SYSTEM_ALERT_WINDOW" -> OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }) { Text("去设置") }
                    }
                }
            }
            if (status.isNotBlank()) item {
                Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private suspend fun grantAllFiles(context: Context): Pair<Boolean, String> {
    val pkg = context.packageName
    val cmd = "cmd appops set $pkg MANAGE_EXTERNAL_STORAGE allow; result=\$?; sleep 1; am start -n $pkg/.MainActivity >/dev/null 2>&1; exit \$result"
    val result = Shell.runAsync(cmd)
    return result.ok to result.message()
}

private fun inspectCapabilities(context: Context): List<CapabilityRow> {
    val pm = context.packageManager
    val packageInfo = runCatching {
        pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
    }.getOrNull()
    val requested = packageInfo?.requestedPermissions?.toSet().orEmpty()
    val rows = mutableListOf<CapabilityRow>()
    listOf(
        "android.permission.POST_NOTIFICATIONS" to ("发送通知" to "发送应用通知；显示仍由系统和通知渠道控制"),
        "android.permission.CAMERA" to ("相机" to "应用清单声明相机权限"),
        "android.permission.READ_CONTACTS" to ("读取联系人" to "应用清单声明联系人权限"),
    ).forEach { (permission, info) ->
        if (permission in requested) {
            val state = runCatching {
                pm.checkPermission(permission, context.packageName) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }.getOrNull()
            rows += CapabilityRow("perm:$permission", info.first, info.second, state)
        }
    }
    rows += CapabilityRow(
        "appops:MANAGE_EXTERNAL_STORAGE", "所有文件访问",
        "读写 /sdcard 全部目录；可由 shell 或系统设置授权",
        runCatching { android.os.Environment.isExternalStorageManager() }.getOrNull(),
    )
    rows += CapabilityRow(
        "appops:GET_USAGE_STATS", "使用情况访问",
        "用于读取应用前台时长；需特殊访问授权",
        runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow("android:get_usage_stats", android.os.Process.myUid(), context.packageName) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrNull(),
    )
    rows += CapabilityRow("appops:WRITE_SETTINGS", "修改系统设置", "亮度、铃声等系统设置能力", runCatching { Settings.System.canWrite(context) }.getOrNull())
    rows += CapabilityRow("appops:SYSTEM_ALERT_WINDOW", "悬浮窗", "在其他应用上方显示", runCatching { Settings.canDrawOverlays(context) }.getOrNull())
    return rows
}
