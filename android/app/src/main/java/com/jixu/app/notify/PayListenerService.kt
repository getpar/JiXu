package com.jixu.app.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jixu.app.BuildConfig

/**
 * 自动记账 · 通知监听（开发文档外的新模块）。
 *
 * 系统把「通知使用权」给到计序后，微信/支付宝每推一条通知都会进 [onNotificationPosted]。
 * 这里只做两件事：把通知里所有可见文字抓出来（原文记进调试日志），交给 [PayAutoBook] 判断。
 *
 * 注意：拿不到通知内容通常是用户没给「通知使用权」，或 MIUI 把服务杀了 ——
 * 设置页里有对应的状态与跳转。
 */
class PayListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val sbn = sbn ?: return
        val source = PaySource.of(sbn.packageName) ?: return
        // shell 只在 debug 包放行（adb 模拟支付用），release 包不允许外部包冒充支付 App
        if (source == PaySource.SHELL && !BuildConfig.DEBUG) return
        // 自己发的「已自动记账」通知里也有 ¥金额，绝不能反过来又被自己解析一遍
        if (source == PaySource.JIXU_SELF) return

        val ctx = applicationContext
        val lines = textsOf(sbn.notification)
        if (lines.isEmpty()) return

        // 原文日志只留「像支付」的：微信聊天消息里也常带数字，全记下来既没用又侵犯隐私
        val joined = lines.joinToString(" / ")
        if (looksLikePayment(joined)) {
            PayPrefs.log(ctx, source.label, joined)
        }
        try {
            PayAutoBook.handle(ctx, source, lines)
        } catch (t: Throwable) {
            // 静默失败最难查：把异常写进调试日志，设置页里能直接看到
            PayPrefs.log(ctx, "异常", t.message ?: t.javaClass.simpleName)
        }
    }

    override fun onDestroy() {
        PayOverlayCard.dismissActive()
        super.onDestroy()
    }

    /** 值不值得记进调试日志：带支付类字眼或有金额符号。 */
    private fun looksLikePayment(text: String): Boolean =
        listOf("¥", "￥", "元", "支付", "付款", "消费", "支出", "扣款", "交易", "转账", "红包").any { text.contains(it) }

    /** 标题、正文、大文本、子标题、多行消息全抓出来，宁可多抓不漏抓。 */
    private fun textsOf(n: Notification): List<String> {
        val out = ArrayList<String>(8)
        fun add(cs: CharSequence?) {
            val s = cs?.toString()?.trim().orEmpty()
            if (s.isNotEmpty()) out.add(s)
        }
        add(n.tickerText)
        val extras = n.extras ?: return out
        add(extras.getCharSequence(Notification.EXTRA_TITLE))
        add(extras.getCharSequence(Notification.EXTRA_TITLE_BIG))
        add(extras.getCharSequence(Notification.EXTRA_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it) }
        return out
    }
}
