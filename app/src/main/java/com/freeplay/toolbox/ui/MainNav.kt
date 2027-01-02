package com.freeplay.toolbox.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.freeplay.toolbox.ui.screens.AppsScreen
import com.freeplay.toolbox.ui.screens.DashboardScreen
import com.freeplay.toolbox.ui.screens.SettingsScreen
import com.freeplay.toolbox.ui.screens.ToolsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab("仪表盘", Icons.Filled.Dashboard),
    Tab("应用", Icons.Filled.Apps),
    Tab("功能", Icons.Filled.Build),
    Tab("设置", Icons.Filled.Settings),
)

@Composable
fun MainNav() {
    var current by rememberSaveable { mutableStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var unread by remember { mutableStateOf<List<com.freeplay.toolbox.core.Announcement>>(emptyList()) }
    var updateInfo by remember { mutableStateOf<com.freeplay.toolbox.core.ReleaseInfo?>(null) }
    var lastUpdateCheck by remember { mutableStateOf(0L) }

    fun checkUpdate() {
        val now = System.currentTimeMillis()
        if (now - lastUpdateCheck < 5000) return
        lastUpdateCheck = now
        scope.launch {
            val info = withContext(Dispatchers.IO) {
                com.freeplay.toolbox.core.RemoteConfig.latestRelease(context)
            } ?: return@launch
            val currentVersion = com.freeplay.toolbox.core.RemoteConfig.selfVersion(context)
            if (!com.freeplay.toolbox.core.RemoteConfig.shouldOfferUpdate(info, currentVersion)) return@launch
            if (info.versionName == com.freeplay.toolbox.core.RemoteConfig.skippedUpdateVersion(context)) return@launch
            updateInfo = info
        }
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { checkUpdate() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) checkUpdate()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 启动时只弹未读公告；关闭后标记已读，之后仅在首页常驻显示
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val list = com.freeplay.toolbox.core.RemoteConfig.fetchAnnouncements(context, onlyUnread = true)
        if (list.isNotEmpty()) unread = list
    }

    if (unread.isNotEmpty()) {
        com.freeplay.toolbox.ui.components.AnnouncementDialog(
            items = unread,
            onClose = {
                com.freeplay.toolbox.core.RemoteConfig.markRead(context, unread.map { it.id })
                unread = emptyList()
            },
        )
    }

    if (unread.isEmpty()) {
        updateInfo?.let { info ->
            com.freeplay.toolbox.ui.components.UpdateDialog(
                info = info,
                currentVersion = com.freeplay.toolbox.core.RemoteConfig.selfVersion(context),
                onDismiss = {
                    updateInfo = null
                    lastUpdateCheck = 0L
                },
            )
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = current == index,
                        onClick = { current = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (current) {
            0 -> DashboardScreen(modifier)
            1 -> AppsScreen(modifier)
            2 -> ToolsScreen(modifier)
            else -> SettingsScreen(modifier)
        }
    }
}
