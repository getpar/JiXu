package com.jixu.app.notify

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 调试用：一个长得像「微信支付成功页」的界面。
 *
 * 无障碍读屏没法用 adb 造真实的支付页面，所以拿本 App 自己的一屏当靶子 ——
 * 打开它，读屏服务读到的文字和真机支付页一样，可以完整验证「读屏 → 解析 → 卡片 → 入账」。
 * 只在 debug 包从「调试工具」里进入（release 里 PayAccessibilityService 会丢掉本包来源）。
 */
class PayDemoActivity : Activity() {

    override fun onResume() {
        super.onResume()
        open = true
    }

    override fun onPause() {
        open = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#1B1B1F"))
            setPadding(48, 160, 48, 0)
        }

        fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        root.addView(label("微信支付", 16f, Color.parseColor("#B8C4D4")))
        root.addView(label("支付成功", 22f, Color.parseColor("#4CD964"), bold = true))
        root.addView(label("¥9.90", 44f, Color.WHITE, bold = true))
        root.addView(label("收款方：测试商户有限公司", 15f, Color.parseColor("#B8C4D4")))
        root.addView(
            label(
                "（这是计序的调试页面，不是真实支付）\n关闭本页不会记账，看通知和首页即可",
                12f,
                Color.parseColor("#7E8FA3"),
            ),
        )

        setContentView(root)
    }

    companion object {
        /** 读屏服务只在这一页显示时才读本 App 的窗口（debug 自测用） */
        @Volatile
        var open: Boolean = false
            private set
    }
}
