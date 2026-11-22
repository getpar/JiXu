package com.jixu.app.notify

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 自动记账 · 无障碍读屏（通知监听的补充，不是替代）。
 *
 * 为什么还要它：微信的支付通知有时候只有「已支付¥1.00」这种极简文案，
 * 或者用户把通知详情关了，通知里读不到商户；而支付成功页面上金额、商户、转账对象都写得很清楚。
 *
 * 边界（有意为之，别扩）：
 *  - 只监听微信 / 支付宝两个包名的窗口变化，别的一概不碰
 *  - 只读文字，不点击、不输入、不模拟操作；密码框整棵子树直接跳过
 *  - 只有页面里出现「支付成功 / 付款成功 / 已支付 / 转账成功 …」这类结果词才继续，
 *    支付进行中的页面（输密码、确认付款）不处理
 *  - 遍历有深度和节点数上限，避免卡住支付页面
 *
 * 同时打开通知监听时，两条路会拿到同一笔，靠 PayPrefs 的 90 秒同签名去重合并。
 */
class PayAccessibilityService : AccessibilityService() {

    /** 结果页才会出现的词：没有这些词，说明还在支付流程中间 */
    private val RESULT_WORDS = listOf(
        "支付成功", "付款成功", "已支付", "支付完成", "付款完成",
        "转账成功", "已转账", "转账已被接收", "收款成功", "红包已存入", "已存入零钱",
    )

    private var lastSig = ""
    private var lastAt = 0L
    private var lastWalkAt = 0L

    /** 同一段页面文字 5 分钟内只处理一次（页面还挂在后台时会被反复读到） */
    private var lastTextHash = 0
    private var lastTextAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (com.jixu.app.BuildConfig.DEBUG) Log.d(TAG, "event pkg=$pkg type=${e.eventType}")
        val source = PaySource.of(pkg) ?: return
        if (source == PaySource.SHELL) return
        // 读自己的窗口只为 debug 自测，而且只在「模拟支付成功页」显示时才读 ——
        // 否则首页/设置弹窗里的「支付成功」文案和 ¥ 数字会被当成一笔支出。
        if (source == PaySource.JIXU_SELF) {
            if (!com.jixu.app.BuildConfig.DEBUG || !PayDemoActivity.open) return
        }
        if (!PayPrefs.enabled(this)) return

        val now = System.currentTimeMillis()

        // 事件自己带的文字里就有结果词 → 立刻读整棵树（支付结果页就是这种事件）
        val hint = e.text?.joinToString(" ").orEmpty() + " " + (e.contentDescription?.toString() ?: "")
        val isWindowState = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!looksInteresting(hint)) {
            // 只对「窗口内容变化」节流：微信聊天里打字会疯狂触发，不限速每次都要遍历一遍树。
            // 换页（窗口状态变化）一律放行 —— 支付结果页往往就是这一下。
            if (!isWindowState && now - lastWalkAt < 700L) return
        }
        lastWalkAt = now

        val lines = collectVisibleText(pkg)
        if (com.jixu.app.BuildConfig.DEBUG) Log.d(TAG, "lines=${lines.size} :: " + lines.joinToString("|"))
        if (lines.isEmpty()) return
        val joined = lines.joinToString("\n")
        if (!looksInteresting(joined)) return

        val scan = PayParser.scan(lines)
        val draft = scan.draft ?: return
        if (draft.isIncome) {
            PayPrefs.log(this, "读屏", "疑似收入，未记账：¥${draft.amount}")
            return
        }

        // 同一个页面内容变化事件会连发好几次，8 秒内同一笔只处理一次
        val sig = "${source.pkg}|${draft.amount}|${draft.merchant}"
        if (sig == lastSig && now - lastAt < 8_000L) return
        // 支付页留着没关时会被反复读成同一段文字：5 分钟内同文字不再记第二次
        val hash = joined.hashCode()
        if (hash == lastTextHash && now - lastTextAt < 5 * 60_000L) return
        lastSig = sig
        lastAt = now
        lastTextHash = hash
        lastTextAt = now

        PayPrefs.log(this, "读屏", source.label + "：" + joined.replace('\n', '⏎'))
        try {
            PayAutoBook.handle(this, source, lines)
        } catch (t: Throwable) {
            PayPrefs.log(this, "异常", "读屏：" + (t.message ?: t.javaClass.simpleName))
        }
    }

    override fun onInterrupt() = Unit



    private fun looksInteresting(text: String): Boolean {
        if (text.isBlank()) return false
        if (RESULT_WORDS.none { text.contains(it) }) return false
        // 必须真的有钱数，否则只是「支付成功」这四个字的按钮/提示
        return text.contains('¥') || text.contains('￥') || text.contains("元")
    }

    /**
     * 从当前窗口根节点捞所有可见文字（有上限，别把支付页面拖住）。
     *
     * 必须核对根窗口的包名：事件包名和活动窗口不一定是同一个 ——
     * 实测下拉通知栏时，事件还是 com.jixu.app，但 rootInActiveWindow 是通知栏，
     * 整屏通知文字（含别的 App 的「已支付 ¥13.20」）会被当成本笔支付读进来。
     */
    private fun collectVisibleText(expectedPkg: String): List<String> {
        val out = ArrayList<String>(32)
        val root = rootInActiveWindow ?: return out
        val rootPkg = root.packageName?.toString()
        if (rootPkg != expectedPkg) {
            if (com.jixu.app.BuildConfig.DEBUG) Log.d(TAG, "skip window pkg=$rootPkg expect=$expectedPkg")
            @Suppress("DEPRECATION")
            runCatching { root.recycle() }
            return out
        }
        try {
            walk(root, out, 0)
        } finally {
            @Suppress("DEPRECATION")
            runCatching { root.recycle() }
        }
        return out
    }

    private fun walk(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 24 || out.size > 150) return
        // 密码框整棵子树不读
        if (node.isPassword) return
        if (node.isVisibleToUser) {
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        for (i in 0 until node.childCount) {
            walk(node.getChild(i), out, depth + 1)
        }
    }

    companion object {
        private const val TAG = "PayA11y"

        /** 无障碍服务是否已开启（读 Settings.Secure） */
        fun isEnabled(ctx: android.content.Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(
                ctx.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return flat.split(':').any { it.startsWith(ctx.packageName) }
        }

        fun openSettings(ctx: android.content.Context) {
            runCatching {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
