package com.jixu.app.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动记账解析规则的单测。
 *
 * 样本是三种口径：微信支付 / 支付宝 / 银行动账（银行不认，但解析器要能扛住不炸）。
 * 真机上的通知文案没有官方文档，这段测试就是「改规则前先跑一遍」的护栏。
 */
class PayParserTest {

    private fun amount(lines: List<String>): Double? = PayParser.scan(lines).draft?.amount

    // ==================== 金额 ====================

    @Test
    fun `微信支付凭证语法的金额`() {
        val scan = PayParser.scan(
            listOf("微信支付", "支付成功", "你已支付¥107.99", "杭州富阳一生二生鲜超市"),
        )
        assertEquals(107.99, scan.draft?.amount!!, 0.001)
        assertEquals("杭州富阳一生二生鲜超市", scan.draft?.merchant)
    }

    @Test
    fun `支付宝 元 结尾的金额`() {
        val scan = PayParser.scan(
            listOf("支付宝", "你已成功付款107.99元，收款方：杭州富阳一生二生鲜超市"),
        )
        assertEquals(107.99, scan.draft?.amount!!, 0.001)
        assertEquals("杭州富阳一生二生鲜超市", scan.draft?.merchant)
    }

    @Test
    fun `向 XX 付款的写法`() {
        val scan = PayParser.scan(listOf("支付宝", "向老王便利店付款23.50元"))
        assertEquals(23.5, scan.draft?.amount!!, 0.001)
        assertEquals("老王便利店", scan.draft?.merchant)
    }

    @Test
    fun `关键字后跟数字`() {
        val scan = PayParser.scan(listOf("交易提醒", "本次消费 88 元，余额 1200.00 元"))
        assertEquals(88.0, scan.draft?.amount!!, 0.001)
    }

    @Test
    fun `千分位和两位小数`() {
        val scan = PayParser.scan(listOf("支付成功", "¥1,299.00"))
        assertEquals(1299.0, scan.draft?.amount!!, 0.001)
    }

    @Test
    fun `没有金额时放弃`() {
        val scan = PayParser.scan(listOf("微信支付", "微信支付凭证", "查看详情"))
        assertNull(scan.draft)
        assertEquals("没找到金额", scan.reason)
    }

    @Test
    fun `退款通知不记`() {
        val scan = PayParser.scan(listOf("支付宝", "退款成功 ¥107.99", "原路退回"))
        assertNull(scan.draft)
        assertEquals("退款通知", scan.reason)
    }

    @Test
    fun `空通知不崩`() {
        assertNull(PayParser.scan(emptyList()).draft)
        assertNull(PayParser.scan("   ").draft)
    }

    @Test
    fun `收款方是商户标签不是收入`() {
        // 真机上遇到的坑：「收款方：XX超市」曾把整笔当收入跳过
        val scan = PayParser.scan(
            listOf("微信支付", "你已支付¥107.99，收款方：杭州富阳一生二生鲜超市"),
        )
        assertEquals(false, scan.draft?.isIncome)
        assertEquals("杭州富阳一生二生鲜超市", scan.draft?.merchant)
    }

    @Test
    fun `收款到账识别为收入`() {
        val scan = PayParser.scan(listOf("微信收款助手", "收款到账 ¥52.00"))
        assertTrue(scan.draft!!.isIncome)
    }

    @Test
    fun `付款不算收入`() {
        val scan = PayParser.scan(listOf("支付成功", "¥20.00", "收到货"))
        assertEquals(false, scan.draft!!.isIncome)
    }

    @Test
    fun `金额超上限不当金额`() {
        // 12 位纯数字多半是订单号
        assertNull(amount(listOf("支付成功", "订单号 20261122000001")))
    }

    // ==================== 商户 ====================

    @Test
    fun `商户标签优先于兜底行`() {
        val scan = PayParser.scan(
            listOf("支付宝", "商户名称：海底捞火锅", "支付成功 ¥268.00"),
        )
        assertEquals("海底捞火锅", scan.draft?.merchant)
    }

    @Test
    fun `商户名在动词处截断`() {
        val scan = PayParser.scan(listOf("微信支付", "向瑞幸咖啡付款19.90元"))
        assertEquals("瑞幸咖啡", scan.draft?.merchant)
    }

    @Test
    fun `识别不出商户就留空`() {
        val scan = PayParser.scan(listOf("微信支付", "支付成功", "¥15.00"))
        assertEquals("", scan.draft?.merchant)
    }

    // ==================== 转账 / 红包（无障碍读屏的输入） ====================

    @Test
    fun `转账成功页识别为转账`() {
        val scan = PayParser.scan(
            listOf("微信支付", "转账成功", "¥100.00", "转账给张三"),
        )
        assertEquals(PayKind.TRANSFER, scan.draft!!.kind)
        assertEquals(100.0, scan.draft!!.amount, 0.001)
        assertEquals("张三", scan.draft!!.merchant)
        assertEquals(false, scan.draft!!.isIncome)
    }

    @Test
    fun `别人转给我不算支出`() {
        val scan = PayParser.scan(listOf("微信支付", "¥66.00", "李四转账给你", "已收款"))
        assertEquals(true, scan.draft!!.isIncome)
    }

    @Test
    fun `红包识别为红包`() {
        val scan = PayParser.scan(listOf("微信红包", "红包已存入零钱", "¥8.88"))
        assertEquals(PayKind.RED_PACKET, scan.draft!!.kind)
    }

    @Test
    fun `收到红包不算支出`() {
        val scan = PayParser.scan(listOf("微信红包", "收到王五的红包 ¥9.99"))
        assertEquals(true, scan.draft!!.isIncome)
    }
}
