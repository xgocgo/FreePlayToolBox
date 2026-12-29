package com.freeplay.toolbox.data

import android.content.Context
import com.freeplay.toolbox.core.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Per-package restorable settings. Null values mean that this ROM did not expose a dependable state. */
data class AppProfile(
    val id: Long,
    val name: String,
    val pkg: String,
    val label: String,
    val suspended: Boolean?,
    val hidden: Boolean?,
    val disabled: Boolean?,
    val notificationsBlocked: Boolean?,
    val backgroundLimited: Boolean?,
    val batteryWhitelisted: Boolean?,
    val createdAt: Long,
    val permissionStates: Map<String, Boolean> = emptyMap(),
    val componentStates: Map<String, Boolean> = emptyMap(),
) {
    fun summary(): String = listOfNotNull(
        suspended?.let { "冻结=${if (it) "是" else "否"}" },
        hidden?.let { "隐藏=${if (it) "是" else "否"}" },
        disabled?.let { "停用=${if (it) "是" else "否"}" },
        notificationsBlocked?.let { "通知关闭=${if (it) "是" else "否"}" },
        backgroundLimited?.let { "后台限制=${if (it) "是" else "否"}" },
        batteryWhitelisted?.let { "电池白名单=${if (it) "是" else "否"}" },
        permissionStates.takeIf { it.isNotEmpty() }?.let { "权限 ${it.size} 项" },
        componentStates.takeIf { it.isNotEmpty() }?.let { "组件 ${it.size} 项" },
    ).joinToString(" · ")
}

/** Named multi-app preset; only reliably captured states are applied. */
data class AppProfileGroup(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val members: List<AppProfile>,
) {
    fun summary(): String = "${members.size} 个应用 · " + members.take(3).joinToString("、") { it.label } +
        if (members.size > 3) " 等" else ""
}

object AppProfileStore {
    private const val PREF = "app_profiles"
    private const val KEY = "items"
    private const val GROUPS_KEY = "groups_v2"

        fun load(context: Context): List<AppProfile> = runCatching {
            val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                AppProfile(
                    o.optLong("id"), o.optString("name"), o.optString("pkg"), o.optString("label"),
                    o.optNullableBool("suspended"), o.optNullableBool("hidden"), o.optNullableBool("disabled"),
                    o.optNullableBool("notificationsBlocked"), o.optNullableBool("backgroundLimited"),
                    o.optNullableBool("batteryWhitelisted"), o.optLong("createdAt"),
                    o.optBooleanMap("permissionStates"), o.optBooleanMap("componentStates"),
                )
            }
        }.getOrDefault(emptyList())

        fun save(context: Context, profiles: List<AppProfile>) {
            val arr = JSONArray()
            profiles.forEach { p ->
                arr.put(JSONObject().apply {
                    put("id", p.id); put("name", p.name); put("pkg", p.pkg); put("label", p.label)
                    putNullableBool("suspended", p.suspended); putNullableBool("hidden", p.hidden)
                    putNullableBool("disabled", p.disabled); putNullableBool("notificationsBlocked", p.notificationsBlocked)
                    putNullableBool("backgroundLimited", p.backgroundLimited); putNullableBool("batteryWhitelisted", p.batteryWhitelisted)
                    putBooleanMap("permissionStates", p.permissionStates)
                    putBooleanMap("componentStates", p.componentStates)
                    put("createdAt", p.createdAt)
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        }

        fun loadGroups(context: Context): List<AppProfileGroup> {
            val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val raw = prefs.getString(GROUPS_KEY, null)
            if (raw != null) return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    val g = arr.optJSONObject(i) ?: return@mapNotNull null
                    val memberArr = g.optJSONArray("members") ?: JSONArray()
                    val members = (0 until memberArr.length()).mapNotNull { j ->
                        runCatching { profileFromJson(memberArr.getJSONObject(j)) }.getOrNull()
                    }
                    AppProfileGroup(g.optLong("id"), g.optString("name"), g.optLong("createdAt"), members)
                }
            }.getOrDefault(emptyList())

            val migrated = load(context).map { AppProfileGroup(it.id, it.name, it.createdAt, listOf(it)) }
            if (migrated.isNotEmpty()) saveGroups(context, migrated)
            return migrated
        }

        fun saveGroups(context: Context, groups: List<AppProfileGroup>) {
            val arr = JSONArray()
            groups.forEach { group ->
                arr.put(JSONObject().apply {
                    put("id", group.id); put("name", group.name); put("createdAt", group.createdAt)
                    put("members", JSONArray().apply { group.members.forEach { put(profileToJson(it)) } })
                })
            }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(GROUPS_KEY, arr.toString()).apply()
        }

        fun profileToJson(profile: AppProfile): JSONObject = JSONObject().apply {
            put("id", profile.id); put("name", profile.name); put("pkg", profile.pkg); put("label", profile.label)
            put("createdAt", profile.createdAt)
            putNullableBool("suspended", profile.suspended); putNullableBool("hidden", profile.hidden)
            putNullableBool("disabled", profile.disabled); putNullableBool("notificationsBlocked", profile.notificationsBlocked)
            putNullableBool("backgroundLimited", profile.backgroundLimited); putNullableBool("batteryWhitelisted", profile.batteryWhitelisted)
            putBooleanMap("permissionStates", profile.permissionStates)
            putBooleanMap("componentStates", profile.componentStates)
        }

        fun profileFromJson(p: JSONObject): AppProfile = AppProfile(
            id = p.optLong("id"), name = p.optString("name"), pkg = p.optString("pkg"), label = p.optString("label"),
            suspended = p.optNullableBool("suspended"), hidden = p.optNullableBool("hidden"), disabled = p.optNullableBool("disabled"),
            notificationsBlocked = p.optNullableBool("notificationsBlocked"), backgroundLimited = p.optNullableBool("backgroundLimited"),
            batteryWhitelisted = p.optNullableBool("batteryWhitelisted"), createdAt = p.optLong("createdAt"),
            permissionStates = p.optBooleanMap("permissionStates"), componentStates = p.optBooleanMap("componentStates"),
        )

        suspend fun capture(context: Context, name: String, app: AppInfo): AppProfile {
            val dump = Shell.runAsync("dumpsys package ${app.pkg}").out
            val user = dump.lines().firstOrNull { it.trimStart().startsWith("User 0:") }
            val hidden = user?.let { Regex("\\bhidden=(true|false)").find(it)?.groupValues?.get(1)?.toBoolean() }
            val notification = runCatching { OptimizationRepository.notificationsBlocked(app.pkg) }.getOrNull()
            val background = runCatching { OptimizationRepository.backgroundLimited(app.pkg) }.getOrNull()
            val whitelist = runCatching { OptimizationRepository.batteryWhitelisted(app.pkg) }.getOrNull()
            val detail = runCatching { AppDetailRepository.loadAsync(context, app) }.getOrNull()
            val permissions = detail?.perms?.filter { it.runtime && !it.opOnly }?.associate { it.fullName to it.granted }.orEmpty()
            val components = runCatching { ComponentRepository.load(context, app.pkg) }
                .getOrNull()?.associate { it.fullName to it.enabled }.orEmpty()
            return AppProfile(
                id = System.currentTimeMillis(), name = name.trim(), pkg = app.pkg, label = app.label,
                suspended = app.isSuspended, hidden = hidden, disabled = app.isDisabled,
                notificationsBlocked = notification, backgroundLimited = background,
                batteryWhitelisted = whitelist, createdAt = System.currentTimeMillis(),
                permissionStates = permissions, componentStates = components,
            )
        }

        suspend fun apply(context: Context, profile: AppProfile): List<String> {
            val failures = mutableListOf<String>()
            suspend fun run(label: String, block: suspend () -> Boolean) {
                if (!runCatching { block() }.getOrDefault(false)) failures += label
            }
            profile.suspended?.let { want -> run("冻结", { (if (want) Shell.suspend(profile.pkg) else Shell.unsuspend(profile.pkg)).ok }) }
            profile.hidden?.let { want ->
                run("隐藏", {
                    val result = if (want) Shell.hide(profile.pkg) else Shell.unhide(profile.pkg)
                    result.ok || (com.freeplay.toolbox.core.AppState.dhizukuAvailable && runCatching {
                        com.freeplay.toolbox.core.DeviceControl.setApplicationHidden(profile.pkg, want)
                    }.getOrDefault(false))
                })
            }
            profile.disabled?.let { want -> run("停用", { (if (want) Shell.disable(profile.pkg) else Shell.enable(profile.pkg)).ok }) }
            profile.notificationsBlocked?.let { want -> run("通知", { NotificationRepository.setBlockedDetailed(profile.pkg, want).isEmpty() }) }
            profile.backgroundLimited?.let { want -> run("后台限制", {
                OptimizationRepository.setBackgroundLimited(profile.pkg, want)
                OptimizationRepository.backgroundLimited(profile.pkg) == want
            }) }
            profile.batteryWhitelisted?.let { want -> run("电池白名单", {
                OptimizationRepository.setBatteryWhitelist(profile.pkg, want)
                OptimizationRepository.batteryWhitelisted(profile.pkg) == want
            }) }
            withContext(Dispatchers.IO) {
                profile.permissionStates.forEach { (permission, want) ->
                    run("权限 ${permission.substringAfterLast('.')}", {
                        (if (want) Shell.grant(profile.pkg, permission) else Shell.revoke(profile.pkg, permission)).ok
                    })
                }
                profile.componentStates.forEach { (component, want) ->
                    run("组件 ${component.substringAfterLast('.')}", {
                        val target = if (component.contains("/")) component else "${profile.pkg}/$component"
                        Shell.runAsync("${if (want) "pm enable" else "pm disable-user --user 0"} $target").ok
                    })
                }
            }
            return failures
        }

        suspend fun apply(context: Context, group: AppProfileGroup): Map<String, List<String>> {
            val outcomes = linkedMapOf<String, List<String>>()
            group.members.forEach { profile -> outcomes[profile.pkg] = apply(context, profile) }
            return outcomes
        }

        private fun JSONObject.optNullableBool(key: String): Boolean? = if (!has(key) || isNull(key)) null else optBoolean(key)
        private fun JSONObject.putNullableBool(key: String, value: Boolean?) { if (value == null) put(key, JSONObject.NULL) else put(key, value) }
        private fun JSONObject.optBooleanMap(key: String): Map<String, Boolean> {
            val value = optJSONObject(key) ?: return emptyMap()
            return value.keys().asSequence().associateWith { value.optBoolean(it) }
        }
        private fun JSONObject.putBooleanMap(key: String, values: Map<String, Boolean>) {
            put(key, JSONObject().apply { values.forEach { (name, enabled) -> put(name, enabled) } })
        }

}
