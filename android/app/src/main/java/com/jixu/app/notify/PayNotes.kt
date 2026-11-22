package com.jixu.app.notify

/**
 * 自动记账 · 账单备注怎么写。
 *
 * 个人收款码付款时通知里没有商户名（微信只有「已支付¥1.00」），
 * 分类只能落到「其他杂项」，账单里就一行「其他」，看不出这钱从哪个 App 出去的。
 * 所以备注统一带上渠道：`微信 · 永辉超市` / `支付宝扫码` / `微信 红包`。
 *
 * 备注在账单页是第二行文字，也能被搜索命中（搜「微信」就把微信付的都筛出来）。
 */
object PayNotes {

    fun forRecord(merchant: String, kind: PayKind, sourceLabel: String): String {
        val channel = sourceLabel.trim()
        if (merchant.isNotBlank()) {
            return if (channel.isEmpty()) merchant else "$channel · $merchant"
        }
        val what = when (kind) {
            PayKind.TRANSFER -> "转账"
            PayKind.RED_PACKET -> "红包"
            else -> "扫码"
        }
        return if (channel.isEmpty()) what else "$channel$what"
    }
}
