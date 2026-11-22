package com.jixu.app.notify

import android.content.Context

/**
 * 自动记账 · 用户自定义的「商户关键词 → 分类」规则。
 *
 * 优先级高于内置词表：命中多条时取关键词最长的那条（「星巴克臻选」比「星巴克」更具体）。
 * 只存本机 SharedPreferences，一行一条：`关键词 \t 大类key \t 小类key`。
 */
object PayRules {

    data class Rule(val keyword: String, val categoryKey: String, val subcategoryKey: String) {
        val label: String get() = "$keyword → ${getCatLabel(categoryKey, subcategoryKey)}"
    }

    private const val FILE = "jixu_pay_rules"
    private const val K_RULES = "rules"
    private const val MAX_RULES = 200

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context): List<Rule> {
        val raw = sp(ctx).getString(K_RULES, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            val kw = parts[0].trim()
            if (kw.isEmpty()) return@mapNotNull null
            Rule(kw, parts[1].trim(), parts[2].trim())
        }
    }

    private fun save(ctx: Context, rules: List<Rule>) {
        val raw = rules.takeLast(MAX_RULES).joinToString("\n") {
            it.keyword + "\t" + it.categoryKey + "\t" + it.subcategoryKey
        }
        sp(ctx).edit().putString(K_RULES, raw).apply()
    }

    /** 同关键词覆盖旧的；返回是否成功（关键词不能为空） */
    fun upsert(ctx: Context, keyword: String, categoryKey: String, subcategoryKey: String): Boolean {
        val kw = keyword.trim()
        if (kw.isEmpty()) return false
        val next = load(ctx).filterNot { it.keyword == kw } + Rule(kw, categoryKey, subcategoryKey)
        save(ctx, next)
        return true
    }

    fun remove(ctx: Context, keyword: String) {
        save(ctx, load(ctx).filterNot { it.keyword == keyword })
    }

    fun clear(ctx: Context) {
        sp(ctx).edit().remove(K_RULES).apply()
    }

    /** 命中规则（关键词最长者优先），没有就返回 null 交给内置词表 */
    fun match(rules: List<Rule>, merchant: String): PayCategory? {
        if (merchant.isEmpty()) return null
        val m = merchant.lowercase()
        return rules
            .filter { m.contains(it.keyword.lowercase()) }
            .maxByOrNull { it.keyword.length }
            ?.let { PayCategory(it.categoryKey, it.subcategoryKey) }
    }

    fun getCatLabel(categoryKey: String, subKey: String): String =
        com.jixu.app.core.getCategoryName(categoryKey) + " · " +
            com.jixu.app.core.getSubcategoryName(categoryKey, subKey)
}
