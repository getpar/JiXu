package com.jixu.app.notify

import org.junit.Assert.assertEquals
import org.junit.Test

/** 备注里的渠道标记：账单里要能看出这笔钱是从微信还是支付宝出去的。 */
class PayNotesTest {

    @Test
    fun `个人收款码没有商户时只写渠道`() {
        assertEquals("微信扫码", PayNotes.forRecord("", PayKind.PAY, "微信"))
        assertEquals("支付宝扫码", PayNotes.forRecord("", PayKind.PAY, "支付宝"))
    }

    @Test
    fun `有商户时渠道在前`() {
        assertEquals("微信 · 永辉超市", PayNotes.forRecord("永辉超市", PayKind.PAY, "微信"))
    }

    @Test
    fun `转账和红包单独写`() {
        assertEquals("支付宝转账", PayNotes.forRecord("", PayKind.TRANSFER, "支付宝"))
        assertEquals("微信红包", PayNotes.forRecord("", PayKind.RED_PACKET, "微信"))
    }

    @Test
    fun `商户名优先于形态`() {
        assertEquals("微信 · 张三", PayNotes.forRecord("张三", PayKind.TRANSFER, "微信"))
    }

    @Test
    fun `来源为空时兜底`() {
        assertEquals("扫码", PayNotes.forRecord("", PayKind.PAY, ""))
    }
}
