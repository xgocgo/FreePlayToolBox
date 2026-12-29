package com.freeplay.toolbox.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class AppInfo(
    val pkg: String,
    val label: String,
    val versionName: String,
    val isSystem: Boolean,
    val isSuspended: Boolean,
    val isDisabled: Boolean,
    val icon: Drawable?,
    val lastUpdateTime: Long = 0L,   // 最后一次更新时间
    val firstInstallTime: Long = 0L, // 首次安装时间
    val addedPermissions: List<String> = emptyList(),
    val removedPermissions: List<String> = emptyList(),
    val addedComponents: List<String> = emptyList(),
    val removedComponents: List<String> = emptyList(),
) {
    /** 列表用缩略图，首次解码后缓存，避免每次重组重复解码 */
    val thumb: ImageBitmap? by lazy {
        icon?.let { d ->
            runCatching { d.toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
}

object AppRepository {

    private const val SNAPSHOT_PREFS = "app_permission_snapshots"

    private data class ChangeSnapshot(val added: List<String>, val removed: List<String>)

    /** 保存当前请求权限作为基线；只在已有同一安装实例的快照且版本变化时报告差异。 */
    private fun permissionChanges(
        context: Context,
        packageName: String,
        versionCode: Long,
        firstInstallTime: Long,
        current: Set<String>,
    ): ChangeSnapshot {
        val prefs = context.getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE)
        val key = packageName
        val hadSnapshot = prefs.contains("$key.version") && prefs.contains("$key.firstInstall")
        val oldVersion = prefs.getLong("$key.version", -1L)
        val oldFirstInstall = prefs.getLong("$key.firstInstall", -1L)
        val oldPermissions = prefs.getStringSet("$key.permissions", null)?.toSet()
        val sameInstall = hadSnapshot && oldFirstInstall == firstInstallTime
        val changedVersion = sameInstall && oldVersion != versionCode
        val added = when {
            changedVersion && oldPermissions != null -> (current - oldPermissions).sorted()
            sameInstall -> prefs.getStringSet("$key.added", emptySet())?.toList()?.sorted().orEmpty()
            else -> emptyList()
        }
        val removed = when {
            changedVersion && oldPermissions != null -> (oldPermissions - current).sorted()
            sameInstall -> prefs.getStringSet("$key.removed", emptySet())?.toList()?.sorted().orEmpty()
            else -> emptyList()
        }

        // 每次扫描都更新基线，避免重复提醒；缺失/重装场景仅建立新基线。
        prefs.edit()
            .putLong("$key.version", versionCode)
            .putLong("$key.firstInstall", firstInstallTime)
            .putStringSet("$key.permissions", current.toSet())
            .putStringSet("$key.added", added.toSet())
            .putStringSet("$key.removed", removed.toSet())
            .apply()
        return ChangeSnapshot(added, removed)
    }

    fun listApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val result = mutableListOf<AppInfo>()
        val packages = pm.getInstalledPackages(
            PackageManager.GET_META_DATA or PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS,
        )
        for (pkgInfo in packages) {
            val ai: ApplicationInfo = pkgInfo.applicationInfo ?: continue
            val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
            val versionCode = pkgInfo.longVersionCode
            val permissionDiff = permissionChanges(
                context, ai.packageName, versionCode, pkgInfo.firstInstallTime, requested,
            )
            val componentNames = buildSet {
                pkgInfo.activities.orEmpty().forEach { add("Activity: ${it.name}") }
                pkgInfo.services.orEmpty().forEach { add("Service: ${it.name}") }
                pkgInfo.receivers.orEmpty().forEach { add("Receiver: ${it.name}") }
                pkgInfo.providers.orEmpty().forEach { add("Provider: ${it.name}") }
            }
            val componentDiff = componentChanges(context, ai.packageName, versionCode, pkgInfo.firstInstallTime, componentNames)
            val label = try {
                pm.getApplicationLabel(ai).toString()
            } catch (_: Throwable) {
                ai.packageName
            }
            val icon = try {
                pm.getApplicationIcon(ai)
            } catch (_: Throwable) {
                null
            }
            result.add(
                AppInfo(
                    pkg = ai.packageName,
                    label = label,
                    versionName = pkgInfo.versionName ?: "-",
                    isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    isSuspended = (ai.flags and ApplicationInfo.FLAG_SUSPENDED) != 0,
                    isDisabled = !ai.enabled,
                    icon = icon,
                    lastUpdateTime = pkgInfo.lastUpdateTime,
                    firstInstallTime = pkgInfo.firstInstallTime,
                    addedPermissions = permissionDiff.added,
                    removedPermissions = permissionDiff.removed,
                    addedComponents = componentDiff.added,
                    removedComponents = componentDiff.removed,
                )
            )
        }
        return result.sortedBy { it.label.lowercase() }
    }

    private fun componentChanges(
        context: Context,
        packageName: String,
        versionCode: Long,
        firstInstallTime: Long,
        current: Set<String>,
    ): ChangeSnapshot {
        val prefs = context.getSharedPreferences(SNAPSHOT_PREFS, Context.MODE_PRIVATE)
        val key = "$packageName.components"
        val old = prefs.getStringSet(key, null)?.toSet()
        val oldVersion = prefs.getLong("$key.version", -1L)
        val oldFirstInstall = prefs.getLong("$key.firstInstall", -1L)
        val sameInstall = old != null && oldFirstInstall == firstInstallTime
        val changedVersion = sameInstall && oldVersion != versionCode
        val added = if (old != null && sameInstall && changedVersion) (current - old).sorted()
            else if (sameInstall) prefs.getStringSet("$key.added", emptySet())?.toList()?.sorted().orEmpty() else emptyList()
        val removed = if (old != null && sameInstall && changedVersion) (old - current).sorted()
            else if (sameInstall) prefs.getStringSet("$key.removed", emptySet())?.toList()?.sorted().orEmpty() else emptyList()
        prefs.edit()
            .putStringSet(key, current.toSet())
            .putLong("$key.version", versionCode)
            .putLong("$key.firstInstall", firstInstallTime)
            .putStringSet("$key.added", added.toSet())
            .putStringSet("$key.removed", removed.toSet())
            .apply()
        return ChangeSnapshot(added, removed)
    }
}
