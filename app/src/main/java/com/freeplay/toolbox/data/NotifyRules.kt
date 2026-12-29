package com.freeplay.toolbox.data

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification

/**
 * 精准隐藏规则：按「包名 + 通知 id + tag」精确匹配某一条通知。
 * 存储格式：pkg\u0001id\u0001tag
 */
data class NotifyRule(
    val pkg: String,
    val id: Int,
    val tag: String?,
    val label: String,
    /** 关键词规则的“包含”关键词；旧的 pkg/id/tag 规则为空。 */
    val includeKeywords: List<String> = emptyList(),
    /** 命中任一排除关键词时不隐藏。 */
    val excludeKeywords: List<String> = emptyList(),
    /** 关键词比较是否忽略大小写。 */
    val ignoreCase: Boolean = false,
) {
    val isKeywordRule: Boolean get() = includeKeywords.isNotEmpty() || excludeKeywords.isNotEmpty()

    /**
     * 精确规则保持原有存储格式；关键词规则使用 kw 前缀。
     * 关键词单独用 \u0002 分隔，避免改变已有规则的解析语义。
     */
    val serialized: String
        get() = if (!isKeywordRule) {
            "$pkg\u0001$id\u0001${tag ?: ""}\u0001$label"
        } else {
            listOf(
                "kw", pkg,
                includeKeywords.joinToString("\u0002"),
                excludeKeywords.joinToString("\u0002"),
                ignoreCase.toString(), label,
            ).joinToString("\u0001")
        }

    fun matches(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != pkg) return false
        if (!isKeywordRule) {
            return sbn.id == id && (sbn.tag ?: "") == (tag ?: "")
        }
        val ex = sbn.notification?.extras
        val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = listOf(
            ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            ex?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
        ).filterNotNull().joinToString("\n")
        return matchesText(title, text)
    }

    fun matchesText(title: String, text: String): Boolean {
        if (!isKeywordRule) return false
        val haystack = "$title\n$text"
        val contains = { keyword: String ->
            haystack.contains(keyword, ignoreCase = ignoreCase)
        }
        // 至少需要一个包含词；排除词用于缩小命中范围，避免仅填排除词时误隐藏整个应用。
        if (includeKeywords.isEmpty() || includeKeywords.none(contains)) return false
        if (excludeKeywords.any(contains)) return false
        return true
    }

    fun matchesInfo(infoPkg: String, title: String, text: String): Boolean =
        infoPkg == pkg && matchesText(title, text)

    fun keywordDescription(): String = buildString {
        if (includeKeywords.isNotEmpty()) append("含：${includeKeywords.joinToString("、")}")
        if (excludeKeywords.isNotEmpty()) {
            if (isNotEmpty()) append("；")
            append("排除：${excludeKeywords.joinToString("、")}")
        }
        if (ignoreCase) append("（忽略大小写）")
    }

    companion object {
        fun parse(s: String): NotifyRule? {
            val f = s.split("\u0001")
            if (f.firstOrNull() == "kw" && f.size >= 6) {
                if (f[1].isBlank()) return null
                fun words(raw: String): List<String> = raw.split("\u0002")
                    .map(String::trim).filter(String::isNotEmpty).distinct()
                return NotifyRule(
                    pkg = f[1], id = -1, tag = null,
                    includeKeywords = words(f[2]),
                    excludeKeywords = words(f[3]),
                    ignoreCase = f[4].toBooleanStrictOrNull() ?: false,
                    label = f[5].ifBlank { f[1] },
                )
            }
            if (f.size < 3) return null
            return NotifyRule(
                pkg = f[0],
                id = f[1].toIntOrNull() ?: return null,
                tag = f[2].ifBlank { null },
                label = f.getOrElse(3) { f[0] },
            )
        }
    }
}

object NotifyRules {
    private const val PREF = "toolbox_prefs"
    private const val KEY = "notify_hide_rules"

    fun load(c: Context): List<NotifyRule> {
        val raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()) ?: emptySet()
        return raw.mapNotNull { NotifyRule.parse(it) }
            .sortedBy { it.label }
    }

    fun add(c: Context, rule: NotifyRule) {
        val sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val old = sp.getStringSet(KEY, emptySet()) ?: emptySet()
        sp.edit().putStringSet(KEY, old + rule.serialized).apply()
    }

    fun remove(c: Context, rule: NotifyRule) {
        val sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val old = sp.getStringSet(KEY, emptySet()) ?: emptySet()
        sp.edit().putStringSet(KEY, old - rule.serialized).apply()
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    /** Export/import serialized exact and keyword rules for local backup migration. */
    fun serialized(c: Context): List<String> {
        val raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()) ?: emptySet()
        return raw.toList().sorted()
    }

    fun replaceSerialized(c: Context, values: List<String>) {
        val valid = values.filter { NotifyRule.parse(it) != null }.toSet()
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, valid).apply()
    }
}
