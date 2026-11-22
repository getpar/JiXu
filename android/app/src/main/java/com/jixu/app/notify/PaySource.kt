package com.jixu.app.notify

/**
 * 自动记账 · 认哪些 App 的支付通知。
 *
 * 只认支付工具本身，不认银行 App —— 银行的「动账提醒」和微信/支付宝会重复推同一笔，
 * 多认一家就多一次重复记账的风险。
 */
enum class PaySource(val pkg: String, val label: String) {
    WECHAT("com.tencent.mm", "微信"),
    ALIPAY("com.eg.android.AlipayGphone", "支付宝"),
    UNIONPAY("com.unionpay", "云闪付"),

    /** 调试用：`adb shell cmd notification post` 发出的通知来自 shell，只在 debug 包放行 */
    SHELL("com.android.shell", "调试"),

    /** 调试用：本 App 自己的「模拟支付成功页」，只在 debug 包放行（release 里会被丢掉） */
    JIXU_SELF("com.jixu.app", "模拟"),

    ;

    companion object {
        fun of(pkg: String?): PaySource? = entries.firstOrNull { it.pkg == pkg }
    }
}
