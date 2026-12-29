package com.freeplay.toolbox.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import com.freeplay.toolbox.data.AppInfo
import com.freeplay.toolbox.data.AppListCache
import com.freeplay.toolbox.data.AppProfile
import com.freeplay.toolbox.data.AppProfileGroup
import com.freeplay.toolbox.data.AppProfileStore
import com.freeplay.toolbox.data.OpRecord
import com.freeplay.toolbox.data.OperationLog
import com.freeplay.toolbox.ui.components.NeonCard
import com.freeplay.toolbox.ui.components.SectionTitle
import com.freeplay.toolbox.ui.components.SmallPill
import com.freeplay.toolbox.ui.theme.NeonGreen
import com.freeplay.toolbox.ui.theme.NeonRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用总览：集中查看已冻结 / 已停用 / 已隐藏的应用，以及可还原的操作记录。
 */
@Composable
fun ManageScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var logs by remember { mutableStateOf<List<OpRecord>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<AppProfileGroup>>(emptyList()) }
    var profileSearch by remember { mutableStateOf("") }
    val selectedProfileApps = remember { mutableStateMapOf<String, AppInfo>() }
    var showCreateProfile by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    var applyProfile by remember { mutableStateOf<AppProfileGroup?>(null) }
    var logFilter by remember { mutableStateOf("全部") }
    var batchConfirm by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    fun reload() {
        scope.launch {
            apps = withContext(Dispatchers.IO) { AppListCache.getOrLoad(context) }
            logs = OperationLog.load(context)
            profiles = AppProfileStore.loadGroups(context)
            loaded = true
        }
    }
    LaunchedEffect(Unit) { reload() }

    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            toast = null
        }
    }

    val suspended = apps.filter { it.isSuspended }
    val disabled = apps.filter { it.isDisabled && !it.isSuspended }

    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Text("应用总览", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!AppState.shizukuGranted) {
                item {
                    NeonCard {
                        Text(
                            "Shizuku 未授权，仅能查看记录，无法执行还原",
                            fontSize = 12.sp,
                            color = NeonRed,
                        )
                    }
                }
            }

            // ---- 已冻结 ----
            item {
                SectionTitle("已冻结（${suspended.size}）")
            }
            if (suspended.isEmpty()) {
                item { HintRow("没有被冻结的应用") }
            } else {
                items(suspended, key = { "s-${it.pkg}" }) { app ->
                    ActionRow(
                        title = app.label,
                        subtitle = app.pkg,
                        badge = "已冻结",
                        enabled = AppState.shizukuGranted && busy == null,
                        onUndo = {
                            busy = app.pkg
                            scope.launch {
                                val before = if (app.isSuspended) "冻结" else if (app.isDisabled) "停用" else "可用"
                                val r = Shell.unsuspend(app.pkg)
                                toast = if (r.ok) "已解冻 ${app.label}" else r.message()
                                OperationLog.append(
                                    context, app.pkg, app.label,
                                    OperationLog.Action.UNFREEZE.label,
                                    "pm suspend --user 0 ${app.pkg}",
                                    beforeState = before,
                                    afterState = if (r.ok) "可用" else "未改变",
                                )
                                busy = null
                                reload()
                            }
                        },
                    )
                }
            }

            // ---- 已停用 ----
            item {
                SectionTitle("已停用（${disabled.size}）")
            }
            if (disabled.isEmpty()) {
                item { HintRow("没有被停用的应用") }
            } else {
                items(disabled, key = { "d-${it.pkg}" }) { app ->
                    ActionRow(
                        title = app.label,
                        subtitle = app.pkg,
                        badge = "已停用",
                        enabled = AppState.shizukuGranted && busy == null,
                        onUndo = {
                            busy = app.pkg
                            scope.launch {
                                val before = if (app.isDisabled) "停用" else if (app.isSuspended) "冻结" else "可用"
                                val r = Shell.enable(app.pkg)
                                toast = if (r.ok) "已启用 ${app.label}" else r.message()
                                OperationLog.append(
                                    context, app.pkg, app.label,
                                    OperationLog.Action.ENABLE.label,
                                    "pm disable-user --user 0 ${app.pkg}",
                                    beforeState = before,
                                    afterState = if (r.ok) "可用" else "未改变",
                                )
                                busy = null
                                reload()
                            }
                        },
                    )
                }
            }

            // ---- 操作记录 ----
            item { SectionTitle("应用配置方案（${profiles.size}）") }
            item { HintRow("先搜索并勾选多个应用，再保存为“游戏模式/省电模式”等方案。方案包含可读取的权限、组件、冻结/隐藏/停用、通知、后台与白名单状态。") }
            item {
                OutlinedTextField(
                    value = profileSearch,
                    onValueChange = { profileSearch = it },
                    label = { Text("搜索要保存方案的应用") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val profileCandidates = if (profileSearch.isBlank()) emptyList() else apps.filter {
                it.label.contains(profileSearch.trim(), ignoreCase = true) || it.pkg.contains(profileSearch.trim(), ignoreCase = true)
            }.take(20)
            if (profileCandidates.isEmpty()) {
                item { HintRow(if (profileSearch.isBlank()) "输入应用名或包名后选择，最多展示 20 个匹配结果" else "没有匹配应用") }
            } else {
                items(profileCandidates, key = { "profile-app-${it.pkg}" }) { app ->
                    NeonCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontSize = 14.sp)
                                Text(app.pkg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(
                                checked = selectedProfileApps.containsKey(app.pkg),
                                enabled = busy == null,
                                onCheckedChange = { checked ->
                                    if (checked) selectedProfileApps[app.pkg] = app else selectedProfileApps.remove(app.pkg)
                                },
                            )
                        }
                    }
                }
            }
            if (selectedProfileApps.isNotEmpty()) {
                item {
                    Button(onClick = { profileName = ""; showCreateProfile = true }) {
                        Text("保存所选 ${selectedProfileApps.size} 个应用为方案")
                    }
                }
            }
            if (profiles.isNotEmpty()) {
                items(profiles, key = { "profile-${it.id}" }) { profile ->
                    NeonCard {
                        Column {
                            Text(profile.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(profile.summary(), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            profile.members.take(8).forEach { member ->
                                Text("• ${member.label}：${member.summary().ifBlank { "状态未知（不应用）" }}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (profile.members.size > 8) Text("另有 ${profile.members.size - 8} 个应用…", fontSize = 10.sp)
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(enabled = busy == null, onClick = { applyProfile = profile }) { Text("应用方案") }
                                TextButton(onClick = {
                                    profiles = profiles.filterNot { it.id == profile.id }
                                    AppProfileStore.saveGroups(context, profiles)
                                    toast = "已删除方案 ${profile.name}"
                                }) { Text("删除") }
                            }
                        }
                    }
                }
            }

            // ---- 操作记录 ----
            val filteredLogs = when (logFilter) {
                "可撤销" -> logs.filter { it.undoable }
                "冻结/停用" -> logs.filter { it.action in setOf("冻结", "解冻", "停用", "启用") }
                "权限/通知" -> logs.filter { it.action.contains("权限") || it.action.contains("通知") || it.action.contains("后台") || it.action.contains("白名单") }
                else -> logs
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("最近操作（${filteredLogs.size}/${logs.size}）")
                    Spacer(Modifier.weight(1f))
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = { batchConfirm = true }, enabled = AppState.shizukuGranted && filteredLogs.any { it.undoable }) {
                            Text("批量撤销", fontSize = 12.sp)
                        }
                        TextButton(onClick = {
                            OperationLog.clear(context)
                            logs = emptyList()
                            toast = "记录已清空"
                        }) { Text("清空", fontSize = 12.sp) }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("全部", "可撤销", "冻结/停用", "权限/通知").forEach { filter ->
                        FilterChip(selected = logFilter == filter, onClick = { logFilter = filter }, label = { Text(filter, fontSize = 10.sp) })
                    }
                }
            }
            if (filteredLogs.isEmpty()) {
                item { HintRow("暂无操作记录") }
            } else {
                items(filteredLogs.take(100), key = { "l-${it.time}-${it.pkg}-${it.action}" }) { rec ->
                    NeonCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${rec.action} · ${rec.label}", fontSize = 14.sp)
                                Text(
                                    "${rec.pkg} · ${fmt.format(Date(rec.time))}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (rec.beforeState.isNotBlank() || rec.afterState.isNotBlank()) {
                                    Text(
                                        "${rec.beforeState.ifBlank { "未知" }} → ${rec.afterState.ifBlank { "未知" }}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (rec.undoable) {
                                SmallPill("撤销", false, AppState.shizukuGranted) {
                                    scope.launch {
                                        val ok = OperationLog.undo(context, rec)
                                        toast = if (ok) "已撤销：${rec.action} ${rec.label}" else "撤销失败"
                                        reload()
                                    }
                                }
                            } else {
                                SmallPill("不可撤销", false, false) {}
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.padding(bottom = 24.dp)) }
        }
    }

    if (showCreateProfile) {
        AlertDialog(
            onDismissRequest = { showCreateProfile = false },
            title = { Text("保存多应用配置方案") },
            text = {
                Column {
                    Text("将为已勾选的 ${selectedProfileApps.size} 个应用读取状态；读不到的权限或组件会留空，不会猜测。")
                    OutlinedTextField(value = profileName, onValueChange = { profileName = it }, label = { Text("方案名称") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = profileName.isNotBlank() && busy == null && selectedProfileApps.isNotEmpty(), onClick = {
                    showCreateProfile = false
                    busy = "__profile_capture__"
                    scope.launch {
                        val members = selectedProfileApps.values.toList().map { app ->
                            withContext(Dispatchers.IO) { AppProfileStore.capture(context, profileName, app) }
                        }
                        val group = AppProfileGroup(System.currentTimeMillis(), profileName.trim(), System.currentTimeMillis(), members)
                        profiles = listOf(group) + profiles
                        AppProfileStore.saveGroups(context, profiles)
                        members.forEach { member ->
                            OperationLog.append(context, member.pkg, member.label, "快照方案：${group.name}")
                        }
                        selectedProfileApps.clear()
                        toast = "已保存方案 ${group.name}（${members.size} 个应用）"
                        busy = null
                    }
                }) { Text("保存方案") }
            },
            dismissButton = { TextButton(onClick = { showCreateProfile = false }) { Text("取消") } },
        )
    }
    applyProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { applyProfile = null },
            title = { Text("应用配置方案？") },
            text = { Text("将尝试恢复 ${profile.members.size} 个应用的已记录状态。部分机型/系统版本可能不支持个别项目，执行后请检查结果。") },
            confirmButton = {
                Button(enabled = busy == null, onClick = {
                    applyProfile = null
                    busy = "__profile_group__"
                    scope.launch {
                        val outcomes = AppProfileStore.apply(context, profile)
                        val failures = mutableListOf<String>()
                        profile.members.forEach { member ->
                            val memberFailures = outcomes[member.pkg].orEmpty()
                            OperationLog.append(
                                context, member.pkg, member.label,
                                "应用方案：${profile.name}" + if (memberFailures.isEmpty()) "（完成）" else "（失败：${memberFailures.joinToString()}）",
                            )
                            failures += memberFailures.map { "${member.label}：$it" }
                        }
                        toast = if (failures.isEmpty()) "已应用方案 ${profile.name}" else "部分失败：${failures.take(6).joinToString("、")}"
                        busy = null
                        reload()
                    }
                }) { Text("确认应用") }
            },
            dismissButton = { TextButton(onClick = { applyProfile = null }) { Text("取消") } },
        )
    }
    if (batchConfirm) {
        val candidates = when (logFilter) {
            "可撤销" -> logs.filter { it.undoable }
            "冻结/停用" -> logs.filter { it.undoable && it.action in setOf("冻结", "解冻", "停用", "启用") }
            "权限/通知" -> logs.filter { it.undoable && (it.action.contains("权限") || it.action.contains("通知") || it.action.contains("后台") || it.action.contains("白名单")) }
            else -> logs.filter { it.undoable }
        }
        AlertDialog(
            onDismissRequest = { batchConfirm = false },
            title = { Text("批量撤销 ${candidates.size} 条操作？") },
            text = { Text("将按最近到最早的顺序逐条执行撤销命令。部分 ROM 或已变化的应用状态可能导致个别失败；每条结果都会保留在操作记录中。") },
            confirmButton = {
                Button(enabled = busy == null && candidates.isNotEmpty(), onClick = {
                    batchConfirm = false
                    busy = "__batch__"
                    scope.launch {
                        val (ok, failed) = OperationLog.undoBatch(context, candidates)
                        toast = "批量撤销完成：成功 $ok 条，失败 $failed 条"
                        busy = null
                        reload()
                    }
                }) { Text("开始撤销") }
            },
            dismissButton = { TextButton(onClick = { batchConfirm = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun HintRow(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
    )
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    badge: String,
    enabled: Boolean,
    onUndo: () -> Unit,
) {
    NeonCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp)
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SmallPill(badge, true) {}
            Spacer(Modifier.padding(end = 6.dp))
            SmallPill("恢复", false, enabled, onUndo)
        }
    }
}
