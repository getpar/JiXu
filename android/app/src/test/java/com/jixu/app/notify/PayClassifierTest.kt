package com.jixu.app.notify

import org.junit.Assert.assertEquals
import org.junit.Test

/** 商户名 → 分类规则的单测（key 必须命中三端共有的默认分类）。 */
class PayClassifierTest {

    private fun cat(merchant: String, hour: Int = 12) = PayClassifier.classify(merchant, hour)

    @Test
    fun `超市生鲜进日用百货`() {
        val c = cat("杭州富阳一生二生鲜超市")
        assertEquals("shopping", c.categoryKey)
        assertEquals("daily", c.subcategoryKey)
    }

    @Test
    fun `便利店也是日用百货`() {
        assertEquals("shopping", cat("罗森便利店").categoryKey)
    }

    @Test
    fun `咖啡奶茶进零食饮料`() {
        val c = cat("瑞幸咖啡")
        assertEquals("food", c.categoryKey)
        assertEquals("snack", c.subcategoryKey)
    }

    @Test
    fun `餐饮按时段猜早午餐`() {
        assertEquals("breakfast", cat("老王包子铺", hour = 8).subcategoryKey)
        assertEquals("lunch", cat("海底捞火锅", hour = 12).subcategoryKey)
        assertEquals("dinner", cat("海底捞火锅", hour = 19).subcategoryKey)
    }

    @Test
    fun `外卖优先于普通餐饮`() {
        assertEquals("takeout", cat("美团外卖").subcategoryKey)
    }

    @Test
    fun `加油进交通`() {
        val c = cat("中石化加油站")
        assertEquals("transport", c.categoryKey)
        assertEquals("fuel", c.subcategoryKey)
    }

    @Test
    fun `药店进医疗`() {
        val c = cat("老百姓大药房")
        assertEquals("medical", c.categoryKey)
        assertEquals("medicine", c.subcategoryKey)
    }

    @Test
    fun `数码优先于综合购物`() {
        assertEquals("digital", cat("京东数码旗舰店").subcategoryKey)
        assertEquals("daily", cat("京东").subcategoryKey)
    }

    @Test
    fun `认不出来的落到其他`() {
        val c = cat("")
        assertEquals("other", c.categoryKey)
        assertEquals("misc", c.subcategoryKey)
    }

    @Test
    fun `大小写不敏感`() {
        assertEquals("bar", cat("KTV").subcategoryKey)
        assertEquals("game", cat("STEAM").subcategoryKey)
    }
}
