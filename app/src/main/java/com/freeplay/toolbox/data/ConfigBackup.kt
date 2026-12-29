package com.freeplay.toolbox.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 配置备份与迁移：导出/导入收藏命令、应用页筛选偏好、冻结清单。
 * 文件写入 Download/DSH-Go/backup_时间戳.json
 */
object ConfigBackup {

    data class Snapshot(
        val favCommands: List<String>,
        val showSystem: Boolean,
        val sortBy: String,
        val ascending: Boolean,
        val frozenApps: List<Pair<String, String>>, // pkg to label
        val exportedAt: Long,
        val notificationRules: List<String> = emptyList(),
        val appProfiles: List<AppProfile> = emptyList(),
        val profileGroups: List<AppProfileGroup> = emptyList(),
        val settings: Map<String, Any?> = emptyMap(),
    )

    private const val PREF = "toolbox_prefs"
    private const val FILTER = "apps_filter"

    /** 导出到 Download/DSH-Go/ */
    fun export(context: Context, frozen: List<Pair<String, String>>, customTreeUri: String? = null): File? {
        return try {
            val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val flt = context.getSharedPreferences(FILTER, Context.MODE_PRIVATE)
            val cmds = prefs.getStringSet("fav_commands", emptySet())?.sorted() ?: emptyList()

            val root = JSONObject().apply {
                put("version", 1)
                put("exportedAt", System.currentTimeMillis())
                put("favCommands", JSONArray(cmds))
                put("appsFilter", JSONObject().apply {
                    put("showSystem", flt.getBoolean("showSystem", false))
                    put("sortBy", flt.getString("sortBy", "NAME"))
                    put("ascending", flt.getBoolean("ascending", true))
                })
                put("settings", JSONObject().apply {
                    val keys = listOf(
                        "net_online", "net_update", "notify_hide_rules", "read_announce_ids",
                        "guard_enabled", "install_id", "ann_cache", "ann_worker_url", "ann_edit_url",
                    )
                    keys.forEach { key ->
                        if (prefs.contains(key)) {
                            val value = prefs.all[key]
                            if (value is Set<*>) put(key, JSONArray(value.toList())) else put(key, value)
                        }
                    }
                })
                put("frozenApps", JSONArray().apply {
                    frozen.forEach { (pkg, label) ->
                        put(JSONObject().apply {
                            put("pkg", pkg)
                            put("label", label)
                        })
                    }
                })
                put("notificationRules", JSONArray(NotifyRules.serialized(context)))
                put("appProfiles", JSONArray().apply {
                    AppProfileStore.load(context).forEach { profile ->
                        put(JSONObject().apply {
                            put("id", profile.id); put("name", profile.name); put("pkg", profile.pkg)
                            put("label", profile.label); put("createdAt", profile.createdAt)
                            putNullableBool("suspended", profile.suspended)
                            putNullableBool("hidden", profile.hidden)
                            putNullableBool("disabled", profile.disabled)
                            putNullableBool("notificationsBlocked", profile.notificationsBlocked)
                            putNullableBool("backgroundLimited", profile.backgroundLimited)
                            putNullableBool("batteryWhitelisted", profile.batteryWhitelisted)
                            putBooleanMap("permissionStates", profile.permissionStates)
                            putBooleanMap("componentStates", profile.componentStates)
                        })
                    }
                })
                put("appProfileGroups", JSONArray().apply {
                    AppProfileStore.loadGroups(context).forEach { group ->
                        put(JSONObject().apply {
                            put("id", group.id); put("name", group.name); put("createdAt", group.createdAt)
                            put("members", JSONArray().apply { group.members.forEach { put(AppProfileStore.profileToJson(it)) } })
                        })
                    }
                })
            }

            val fileName = "backup_${System.currentTimeMillis()}.json"
            if (!customTreeUri.isNullOrBlank()) {
                val tree = Uri.parse(customTreeUri)
                val doc = DocumentsContract.createDocument(
                    context.contentResolver, tree, "application/json", fileName,
                ) ?: return null
                context.contentResolver.openOutputStream(doc)?.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
                return File(fileName)
            }
            val dir = File("/sdcard/Download")
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, fileName)
            f.writeText(root.toString(2))
            f
        } catch (_: Throwable) {
            null
        }
    }

    /** 从 JSON 文本读取快照 */
    fun parse(text: String): Snapshot? = try {
        val o = JSONObject(text)
        val lf = o.optJSONObject("appsFilter")
        Snapshot(
            favCommands = o.optJSONArray("favCommands")?.let { arr ->
                (0 until arr.length()).map { arr.getString(it) }
            } ?: emptyList(),
            showSystem = lf?.optBoolean("showSystem", false) ?: false,
            sortBy = lf?.optString("sortBy", "NAME") ?: "NAME",
            ascending = lf?.optBoolean("ascending", true) ?: true,
            frozenApps = o.optJSONArray("frozenApps")?.let { arr ->
                (0 until arr.length()).map {
                    val x = arr.getJSONObject(it)
                    x.optString("pkg") to x.optString("label")
                }
            } ?: emptyList(),
            exportedAt = o.optLong("exportedAt", 0L),
            notificationRules = o.optJSONArray("notificationRules")?.let { arr ->
                (0 until arr.length()).mapNotNull { index -> arr.optString(index).takeIf { NotifyRule.parse(it) != null } }
            } ?: emptyList(),
            appProfiles = o.optJSONArray("appProfiles")?.let { arr ->
                (0 until arr.length()).mapNotNull { index ->
                    runCatching {
                        val p = arr.getJSONObject(index)
                        AppProfile(
                            id = p.optLong("id"), name = p.optString("name"), pkg = p.optString("pkg"),
                            label = p.optString("label"), suspended = p.optNullableBool("suspended"),
                            hidden = p.optNullableBool("hidden"), disabled = p.optNullableBool("disabled"),
                            notificationsBlocked = p.optNullableBool("notificationsBlocked"),
                            backgroundLimited = p.optNullableBool("backgroundLimited"),
                            batteryWhitelisted = p.optNullableBool("batteryWhitelisted"),
                            createdAt = p.optLong("createdAt"),
                            permissionStates = p.optBooleanMap("permissionStates"),
                            componentStates = p.optBooleanMap("componentStates"),
                        )
                    }.getOrNull()
                }
            } ?: emptyList(),
            profileGroups = o.optJSONArray("appProfileGroups")?.let { arr ->
                (0 until arr.length()).mapNotNull { index ->
                    runCatching {
                        val group = arr.getJSONObject(index)
                        val membersArray = group.optJSONArray("members") ?: JSONArray()
                        val members = (0 until membersArray.length()).mapNotNull { memberIndex ->
                            runCatching { AppProfileStore.profileFromJson(membersArray.getJSONObject(memberIndex)) }.getOrNull()
                        }
                        AppProfileGroup(group.optLong("id"), group.optString("name"), group.optLong("createdAt"), members)
                    }.getOrNull()
                }
            } ?: emptyList(),
            settings = o.optJSONObject("settings")?.let { obj ->
                val result = mutableMapOf<String, Any?>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    result[key] = obj.opt(key)
                }
                result
            } ?: emptyMap(),
        )
    } catch (_: Throwable) {
        null
    }

    /** 应用快照（合并收藏，覆盖筛选偏好） */
    fun apply(context: Context, snap: Snapshot) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val flt = context.getSharedPreferences(FILTER, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet("fav_commands", emptySet()) ?: emptySet()
        val merged = (existing + snap.favCommands).toSet()
        prefs.edit().putStringSet("fav_commands", merged).apply()
        flt.edit()
            .putBoolean("showSystem", snap.showSystem)
            .putString("sortBy", snap.sortBy)
            .putBoolean("ascending", snap.ascending)
            .apply()
        if (snap.settings.isNotEmpty()) {
            val editor = prefs.edit()
            snap.settings.forEach { (key, value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                    is JSONArray -> editor.putStringSet(key, (0 until value.length()).map { value.optString(it) }.toSet())
                    is Number -> editor.putLong(key, value.toLong())
                }
            }
            editor.apply()
        }
        if (snap.notificationRules.isNotEmpty()) {
            val existingRules = NotifyRules.serialized(context)
            NotifyRules.replaceSerialized(context, (existingRules + snap.notificationRules).distinct())
        }
        if (snap.appProfiles.isNotEmpty()) {
            val existingProfiles = AppProfileStore.load(context)
            val incoming = snap.appProfiles.filterNot { profile ->
                existingProfiles.any { it.pkg == profile.pkg && it.name == profile.name && it.createdAt == profile.createdAt }
            }
            AppProfileStore.save(context, existingProfiles + incoming)
        }
        if (snap.profileGroups.isNotEmpty()) {
            val existingGroups = AppProfileStore.loadGroups(context)
            val incoming = snap.profileGroups.filterNot { group -> existingGroups.any { it.id == group.id && it.name == group.name } }
            AppProfileStore.saveGroups(context, existingGroups + incoming)
        }
    }


    private fun JSONObject.optNullableBool(key: String): Boolean? =
        if (!has(key) || isNull(key)) null else optBoolean(key)

    private fun JSONObject.putNullableBool(key: String, value: Boolean?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.optBooleanMap(key: String): Map<String, Boolean> {
        val value = optJSONObject(key) ?: return emptyMap()
        val result = mutableMapOf<String, Boolean>()
        val keys = value.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            result[name] = value.optBoolean(name)
        }
        return result
    }

    private fun JSONObject.putBooleanMap(key: String, values: Map<String, Boolean>) {
        put(key, JSONObject().apply { values.forEach { (name, enabled) -> put(name, enabled) } })
    }

    /** 列出已有备份文件 */
    fun listBackups(): List<File> {
        val dir = File("/sdcard/Download/DSH-Go")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.name.startsWith("backup_") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }
}
