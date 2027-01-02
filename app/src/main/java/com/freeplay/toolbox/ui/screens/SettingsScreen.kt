package com.freeplay.toolbox.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.freeplay.toolbox.core.AppState
import com.freeplay.toolbox.core.CrashLogger
import com.freeplay.toolbox.core.RemoteConfig
import com.freeplay.toolbox.core.Shell
import com.freeplay.toolbox.core.ShizukuManager
import com.freeplay.toolbox.data.ConfigBackup
import com.freeplay.toolbox.guard.GuardPrefs
import com.freeplay.toolbox.guard.PowerGuardService
import com.freeplay.toolbox.ui.components.CrashReportDialog
import com.freeplay.toolbox.ui.components.HeroCard
import com.freeplay.toolbox.ui.components.KsuListItem
import com.freeplay.toolbox.ui.components.SectionTitle
import com.freeplay.toolbox.ui.theme.NeonCyan
import com.freeplay.toolbox.ui.theme.NeonGreen
import com.freeplay.toolbox.ui.theme.NeonPurple
import com.freeplay.toolbox.ui.theme.NeonRed

private data class ShizukuDiagnostic(
    val alive: Boolean,
    val authorized: Boolean,
    val version: Int,
    val shellOk: Boolean?,
    val shellDetail: String = "",
)

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var crashLog by remember { mutableStateOf(CrashLogger.read(context)) }
    var showCrash by remember { mutableStateOf(false) }
    var backups by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    var online by remember { mutableStateOf(RemoteConfig.onlineEnabled(context)) }
    var updateCheck by remember { mutableStateOf(RemoteConfig.updateEnabled(context)) }
    var showPrivacy by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<com.freeplay.toolbox.core.ReleaseInfo?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var toast by remember { mutableStateOf<String?>(null) }
    var guardOn by remember { mutableStateOf(GuardPrefs.enabled(context)) }
    var shizukuCheckRunning by remember { mutableStateOf(false) }
    var shizukuDiagnostic by remember { mutableStateOf<ShizukuDiagnostic?>(null) }
    var exportTreeUri by remember {
        mutableStateOf(context.getSharedPreferences("toolbox_prefs", 0).getString("backup_tree_uri", "") ?: "")
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val snap = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { ConfigBackup.parse(it.readText()) } }.getOrNull()
                }
                if (snap == null) toast = "备份文件解析失败"
                else {
                    ConfigBackup.apply(context, snap)
                    toast = "已导入备份：通知规则 ${snap.notificationRules.size} 条、方案 ${snap.profileGroups.size + snap.appProfiles.size} 个"
                }
            }
        }
    }
    val exportFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            exportTreeUri = uri.toString()
            context.getSharedPreferences("toolbox_prefs", 0).edit().putString("backup_tree_uri", exportTreeUri).apply()
            toast = "已设置自定义备份目录"
        }
    }

    androidx.compose.runtime.LaunchedEffect(toast) {
        toast?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            toast = null
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        backups = com.freeplay.toolbox.data.ConfigBackup.listBackups()
    }

    /** 把当前安装的 APK 复制到缓存再走 FileProvider 分享出去 */
    fun shareApk() {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val src = java.io.File(context.applicationInfo.sourceDir)
                    if (!src.exists()) return@runCatching false
                    val dir = java.io.File(context.cacheDir, "apk")
                    dir.listFiles()?.forEach { it.delete() }
                    dir.mkdirs()
                    val name = "玩机工具箱-${com.freeplay.toolbox.BuildConfig.VERSION_NAME}.apk"
                    val dst = java.io.File(dir, name)
                    src.copyTo(dst, overwrite = true)
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        dst,
                    )
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "application/vnd.android.package-archive"
                        putExtra(android.content.Intent.EXTRA_STREAM, uri as android.os.Parcelable)
                        putExtra(
                            android.content.Intent.EXTRA_SUBJECT,
                            "玩机工具箱 v${com.freeplay.toolbox.BuildConfig.VERSION_NAME}",
                        )
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(send, "分享安装包")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(false)
            }
            if (!ok) toast = "分享失败，检查存储空间"
        }
    }


    fun setGuard(on: Boolean) {
        guardOn = on
        GuardPrefs.setEnabled(context, on)
        if (on) {
            PowerGuardService.start(context)
            scope.launch {
                withContext(Dispatchers.IO) {
                    // 忽略电池优化，别让系统把常驻服务掐了
                    Shell.runAsync("dumpsys deviceidle whitelist +${context.packageName}")
                }
            }
            toast = "已开启；建议顺手开无障碍，检测更及时"
        } else {
            PowerGuardService.stop(context)
            toast = "已关闭"
        }
    }


    updateInfo?.let { info ->
        com.freeplay.toolbox.ui.components.UpdateDialog(
            info = info,
            currentVersion = com.freeplay.toolbox.core.RemoteConfig.selfVersion(context),
            onDismiss = { updateInfo = null },
        )
    }
    if (showCrash && crashLog != null) {
        CrashReportDialog(log = crashLog!!, onDismiss = { showCrash = false })
    }
    if (showPrivacy) {
        com.freeplay.toolbox.ui.components.ConsentDialog(
            firstTime = false,
            onExit = { showPrivacy = false },
            onAcceptOffline = { showPrivacy = false },
            onAcceptOnline = { showPrivacy = false },
            onClose = { showPrivacy = false },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HeroCard {
            Column {
                Text("设置", fontSize = 26.sp, style = MaterialTheme.typography.titleLarge)
                Text(
                    "玩机工具箱 v${com.freeplay.toolbox.BuildConfig.VERSION_NAME}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        SectionTitle("关机前检查")

        KsuListItem(
            icon = Icons.Filled.PowerSettingsNew,
            title = "关机拦截检查",
            subtitle = if (guardOn) {
                "已开启：按电源键关机时先拦下来，检查未解冻的应用"
            } else {
                "关闭中。开启后长按电源键关机会被拦下并弹检查面板"
            },
            tint = if (guardOn) NeonGreen else NeonRed,
            onClick = { setGuard(!guardOn) },
            trailing = {
                Switch(checked = guardOn, onCheckedChange = { setGuard(it) })
            },
        )
        if (guardOn) {
            KsuListItem(
                icon = Icons.Filled.Accessibility,
                title = "无障碍检测（可选）",
                subtitle = "开了就在关机菜单弹出的瞬间触发；不开则每 0.7 秒轮询一次",
                onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
            )
            KsuListItem(
                icon = Icons.Filled.Settings,
                title = "自启动",
                subtitle = "国产 ROM 需在系统里允许本应用自启动，否则开机后不会自动恢复服务",
                onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + context.packageName),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
            )
        }

        SectionTitle("日志")

        KsuListItem(
            icon = Icons.Filled.Warning,
            title = "崩溃日志",
            subtitle = if (crashLog != null) "存在一份崩溃日志，点击查看" else "暂无崩溃日志",
            tint = if (crashLog != null) NeonRed else NeonCyan,
            onClick = {
                crashLog = CrashLogger.read(context)
                if (crashLog != null) showCrash = true
            },
            trailing = if (crashLog != null) {
                {
                    Text(
                        "清除",
                        fontSize = 13.sp,
                        color = NeonRed,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable { CrashLogger.clear(context); crashLog = null },
                    )
                }
            } else null,
        )

        SectionTitle("配置备份")

        KsuListItem(
            icon = Icons.Filled.Description,
            title = "导出配置",
            subtitle = if (exportTreeUri.isBlank()) "默认保存到 Download/backup_*.json" else "已设置自定义目录，点击可重新选择",
            tint = NeonCyan,
            onClick = {
                scope.launch {
                    val frozen = withContext(Dispatchers.IO) {
                        com.freeplay.toolbox.data.AppListCache.getOrLoad(context)
                            .filter { it.isSuspended }
                            .map { it.pkg to it.label }
                    }
                    val f = withContext(Dispatchers.IO) {
                        com.freeplay.toolbox.data.ConfigBackup.export(context, frozen, exportTreeUri.ifBlank { null })
                    }
                    backups = com.freeplay.toolbox.data.ConfigBackup.listBackups()
                    toast = if (f != null) "已导出：${f.name}" else "导出失败（检查存储权限）"
                }
            },
        )

        KsuListItem(
            icon = Icons.Filled.Folder,
            title = "备份保存目录",
            subtitle = if (exportTreeUri.isBlank()) "默认：Download（点击选择自定义文件夹）" else "已自定义（点击更换）",
            tint = NeonPurple,
            onClick = { exportFolderLauncher.launch(null) },
        )

        KsuListItem(
            icon = Icons.Filled.Description,
            title = "从文件导入配置",
            subtitle = "选择 backup_*.json，导入收藏、通知规则、应用方案和用户设置",
            tint = NeonPurple,
            onClick = { importLauncher.launch("application/json") },
        )

        if (backups.isNotEmpty()) {
            Text(
                "手机上已有 ${backups.size} 个备份文件，可点击上方按钮选择要导入的文件。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        SectionTitle("隐私")

        KsuListItem(
            icon = Icons.Filled.Settings,
            title = "完全离线模式",
            subtitle = if (online) "已开启联网（公告 + 更新检查）" else "已完全离线，不发起任何请求",
            tint = if (online) NeonCyan else NeonGreen,
            onClick = {
                val next = !online
                RemoteConfig.setOnline(context, next)
                online = next
                if (next) { updateCheck = RemoteConfig.updateEnabled(context) }
            },
        )

        if (online) {
            KsuListItem(
                icon = Icons.Filled.Description,
                title = "清空公告缓存",
                subtitle = "公告固定从内置 Gitee 源读取；缓存异常时点这里，回首页会自动重新拉取",
                tint = NeonPurple,
                onClick = {
                    RemoteConfig.clearAnnouncementCache(context)
                    toast = "已清空本机公告缓存；回首页或重新进入应用会自动拉取"
                },
            )
            KsuListItem(
                icon = Icons.Filled.Description,
                title = "检查在线更新",
                subtitle = "优先读取 Gitee 公告里的 update 信息，否则从 GitHub 读取版本号；下载走镜像回落",
                tint = NeonPurple,
                onClick = {
                    if (checking) return@KsuListItem
                    checking = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { RemoteConfig.latestRelease(context) }
                        checking = false
                        if (r == null) {
                            toast = "检查失败（网络不通或已关闭更新）"
                        } else if (RemoteConfig.shouldOfferUpdate(r, RemoteConfig.selfVersion(context))) {
                            updateInfo = r
                        } else if (r.minVersion.isNotBlank() || r.maxVersion.isNotBlank()) {
                            toast = "当前版本 ${RemoteConfig.selfVersion(context)} 不在该更新的推送范围内"
                        } else {
                            toast = "已是最新版本 ${RemoteConfig.selfVersion(context)}"
                        }
                    }
                },
            )
        }

        SectionTitle("法律与声明")

        KsuListItem(
            icon = Icons.Filled.Description,
            title = "免责与隐私声明",
            subtitle = "含联网说明、上传范围与离线选项",
            tint = NeonGreen,

            onClick = { showPrivacy = true },
        )


        SectionTitle("关于")

        KsuListItem(
            icon = Icons.Filled.Build,
            title = "Shizuku 连接诊断",
            subtitle = shizukuDiagnostic?.let { d ->
                "Binder ${if (d.alive) "通过" else "失败"} · 授权 ${if (d.authorized) "通过" else "失败"} · 版本 ${if (d.version >= 0) d.version else "不可读"} · Shell ${d.shellOk?.let { if (it) "通过" else "失败" } ?: "未测试"}"
            } ?: "分别检查 Binder、授权、版本，并实际运行 echo DSH_OK",
            tint = if (shizukuDiagnostic?.shellOk == true) NeonGreen else NeonPurple,
            onClick = {
                if (!shizukuCheckRunning) {
                    shizukuCheckRunning = true
                    scope.launch {
                        val alive = ShizukuManager.isBinderAlive()
                        val authorized = alive && ShizukuManager.hasPermission()
                        val version = if (alive) ShizukuManager.version() else -1
                        val (shellOk, shellDetail) = if (authorized) {
                            val result = withContext(Dispatchers.IO) { Shell.runAsync("echo DSH_OK") }
                            val outputMatches = result.out.trim() == "DSH_OK"
                            (result.ok && outputMatches) to if (result.ok && outputMatches) {
                                "echo DSH_OK → DSH_OK (exit 0)"
                            } else {
                                "exit=${result.exitCode}; stdout=${result.out.trim().ifEmpty { "<空>" }}; stderr=${result.err.trim().ifEmpty { "<空>" }}"
                            }
                        } else {
                            null to if (!alive) "未执行：Shizuku Binder 不在线" else "未执行：本应用尚未获得 Shizuku 授权"
                        }
                        shizukuDiagnostic = ShizukuDiagnostic(alive, authorized, version, shellOk, shellDetail)
                        shizukuCheckRunning = false
                    }
                }
            },
        )
        shizukuDiagnostic?.let { d ->
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Binder：${if (d.alive) "通过（服务在线）" else "失败（服务离线或不可达）"}", fontSize = 12.sp)
                    Text("授权：${if (d.authorized) "通过" else "失败/未授权"}", fontSize = 12.sp)
                    Text("Shizuku version：${if (d.version >= 0) d.version else "不可读"}", fontSize = 12.sp)
                    Text("Shell 实测：${d.shellOk?.let { if (it) "通过" else "失败" } ?: "未执行"}", fontSize = 12.sp)
                    Text(d.shellDetail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (d.shellOk != true) {
                        TextButton(onClick = {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Shizuku 诊断", d.shellDetail))
                            toast = "诊断失败说明已复制"
                        }) { Text("复制失败说明") }
                    }
                }
            }
        }
        if (shizukuCheckRunning) Text("正在执行连接诊断…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        KsuListItem(
            icon = Icons.Filled.Info,
            title = "版本",
            subtitle = "v${com.freeplay.toolbox.BuildConfig.VERSION_NAME} (${com.freeplay.toolbox.BuildConfig.VERSION_CODE}) · 免 root，基于 Shizuku / Dhizuku",
            tint = NeonCyan,
        )
        KsuListItem(
            icon = Icons.Filled.Share,
            title = "分享安装包",
            subtitle = "把当前版本 APK 直接发给任意应用或好友",
            tint = NeonGreen,
            onClick = { shareApk() },
        )
        KsuListItem(
            icon = Icons.Filled.Info,
            title = "连接状态",
            subtitle = "Shizuku ${if (AppState.shizukuGranted) "已授权" else "未授权"} · Dhizuku ${if (AppState.dhizukuAvailable) "已授权" else "未授权"}",
            tint = NeonPurple,
        )
    }
}
