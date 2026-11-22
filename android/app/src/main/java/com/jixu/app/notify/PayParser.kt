package com.jixu.app.notify

/**
 * 自动记账 · 通知解析（纯函数，不碰 Android API，单测见 PayParserTest）。
 *
 * 输入是通知里所有可见文字压成的一行/多行，输出金额 + 商户（+ 是否收入）。
 * 真实通知文案会变（微信/支付宝/银行各版本都不一样），所以：
 *   1. 金额按「¥107.99 → 107.99元 → 关键字后跟数字 → 裸小数」四档兜底；
 *   2. 商户先按「收款方/商户/向…」显式标签抓，抓不到再拿最像名字的那一行；
 *   3. 抓不到金额就返回 null —— 宁可漏记，也不要记错一笔账。
 */

/** 这笔钱是什么形态：普通支付 / 转账 / 红包（分类和提示语不一样）。 */
enum class PayKind { PAY, TRANSFER, RED_PACKET }

/** 解析出来的支付草稿（还没定分类、还没落库）。 */
data class PayDraft(
    val amount: Double,
    val merchant: String,
    val isIncome: Boolean,
    val kind: PayKind = PayKind.PAY,
)

/** 解析结果：draft 为空时 reason 说明为什么放弃（写进调试日志用）。 */
data class PayScan(val draft: PayDraft?, val reason: String)

object PayParser {

    /** 金额上限：超过这个数多半是把订单号/卡号当金额了。 */
    private const val MAX_AMOUNT = 1_000_000.0

    private val BY_SYMBOL = Regex("""[¥￥]\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    private val BY_YUAN = Regex("""([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*元""")
    private val BY_KEYWORD = Regex(
        """(?:支付|付款|消费|支出|扣款|交易|金额|实付|付了)[^0-9¥￥\n]{0,8}?([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    )
    private val BY_BARE = Regex("""(?<![\d.])([0-9]{1,7}\.[0-9]{2})(?![\d])""")

    /** 「向 XX 付款」这类显式商户标签。 */
    private val MERCHANT_LABELED = listOf(
        Regex("""(?:收款方|收款人|商户名称|商户全称|商户|商家名称|商家|付款给|付给|付款至|向)\s*[:：]?\s*([^\n，,。；;、|]{2,32})"""),
        Regex("""(?:在)\s*([^\n，,。；;、|]{2,32}?)\s*(?:消费|付款|支付)"""),
    )

    /** 商户名在这些词处截断（标签正则容易把后半句一起吞掉）。 */
    private val MERCHANT_CUTS = listOf(
        "付款", "支付", "消费", "扣款", "交易", "金额", "余额", "时间", "成功", "元", "¥", "￥", "（", "(", " ", "\t",
    )

    private val NOISE_LINES = setOf(
        "微信支付", "微信", "支付宝", "云闪付", "付款成功", "支付成功", "微信支付凭证",
        "支付宝支付", "服务通知", "通知", "交易提醒", "你有一条新消息", "查看详情", "详情",
    )

    private val REFUND_WORDS = listOf("退款", "退回", "已退", "退票", "撤销了付款")

    /**
     * 收入判定用完整词组，不能只认「收款」两个字 ——
     * 「收款方：XX超市」是商户标签，不是进账。支出类词一旦出现就一律当支出。
     */
    private val INCOME_WORDS = listOf("收款到账", "到账", "入账", "收到一笔", "已收款", "收款成功", "向你付款")
    private val EXPENSE_WORDS = listOf("支付", "付款", "消费", "扣款", "支出")

    /** 解析一段通知文字。lines 用 ``\n`` 连接后交给 [scan]。 */
    fun scan(lines: List<String>): PayScan = scan(lines.joinToString("\n") { it.trim() })

    fun scan(text: String): PayScan {
        val t = text.replace('\u00A0', ' ').trim()
        if (t.isEmpty()) return PayScan(null, "空通知")

        // 退款不是支出，记进去等于把账算反了，直接放弃
        if (REFUND_WORDS.any { t.contains(it) }) return PayScan(null, "退款通知")

        val amount = extractAmount(t) ?: return PayScan(null, "没找到金额")
        val kind = when {
            t.contains("红包") -> PayKind.RED_PACKET
            t.contains("转账") -> PayKind.TRANSFER
            else -> PayKind.PAY
        }
        val isIncome = isIncomeText(t)
        val merchant = if (kind == PayKind.TRANSFER) {
            extractPayee(t) ?: extractMerchant(t)
        } else {
            extractMerchant(t)
        }
        return PayScan(
            draft = PayDraft(amount = amount, merchant = merchant, isIncome = isIncome, kind = kind),
            reason = "ok",
        )
    }

    /** App 名字本身就带「支付」二字，判收支前先抹掉，否则「微信支付 / 转账给你」会被当成支出。 */
    private val APP_NAMES = listOf("微信支付", "支付宝支付", "支付宝", "云闪付", "微信")

    private fun stripAppNames(t: String): String {
        var s = t
        for (n in APP_NAMES) s = s.replace(n, " ")
        return s
    }

    /** 收入判定：既要看到进账词，又完全不能出现支出词。 */
    private fun isIncomeText(t: String): Boolean {
        val core = stripAppNames(t)
        if (EXPENSE_WORDS.any { core.contains(it) }) return false
        if (INCOME_WORDS.any { core.contains(it) }) return true
        // 「XXX 转账给你」「收到 XX 的红包」
        return t.contains("转账给你") || t.contains("收到") && t.contains("红包")
    }

    /** 转账的收款人/付款人：「转账给张三」「转账-张三」 */
    private fun extractPayee(t: String): String? {
        val re = Regex("""转账\s*(?:给|至|-|—|：|:)\s*([^，,。;；、|\n]{1,20})""")
        re.find(t)?.let { m -> cleanMerchant(m.groupValues[1])?.let { return it } }
        return null
    }

    // ==================== 金额 ====================

    private fun extractAmount(text: String): Double? {
        for (re in listOf(BY_SYMBOL, BY_YUAN)) {
            re.find(text)?.let { m -> toAmount(m.groupValues[1])?.let { return it } }
        }
        // 「支付成功 107.99」这种没有单位和符号的，要求上下文里确实有支付类词
        if (listOf("支付", "付款", "消费", "支出", "扣款", "交易").any { text.contains(it) }) {
            BY_KEYWORD.find(text)?.let { m -> toAmount(m.groupValues[1])?.let { return it } }
            BY_BARE.find(text)?.let { m -> toAmount(m.groupValues[1])?.let { return it } }
        }
        return null
    }

    private fun toAmount(raw: String): Double? {
        val v = raw.replace(",", "").toDoubleOrNull() ?: return null
        if (v <= 0.0 || v > MAX_AMOUNT) return null
        return v
    }

    // ==================== 商户 ====================

    private fun extractMerchant(text: String): String {
        for (re in MERCHANT_LABELED) {
            re.find(text)?.let { m -> cleanMerchant(m.groupValues[1])?.let { return it } }
        }
        // 兜底：挑最像商户名的一行（长度 2~24、不含金额和支付字样）
        var best: String? = null
        for (line in text.split('\n')) {
            val s = line.trim()
            if (s.length < 2 || s.length > 24) continue
            if (s in NOISE_LINES) continue
            if (s.any { it.isDigit() }) continue
            if (listOf("支付", "付款", "消费", "成功", "余额", "元", "金额", "时间", "详情").any { s.contains(it) }) continue
            if (best == null || s.length > best.length) best = s
        }
        return best ?: ""
    }

    private fun cleanMerchant(raw: String): String? {
        var s = raw.trim()
        // 在第一个「动词/单位」处截断
        var cut = s.length
        for (w in MERCHANT_CUTS) {
            val i = s.indexOf(w)
            if (i in 1 until cut) cut = i
        }
        s = s.substring(0, cut).trim()
        // 去掉两端的标点和残留连接词
        s = s.trim(' ', ':', '：', '，', ',', '。', '.', '、', '-', '—', '|', '·')
        s = s.removePrefix("的").trim()
        if (s.length < 2) return null
        if (s.all { it.isDigit() }) return null
        return s
    }
}
