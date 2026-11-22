package com.jixu.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jixu.app.MainActivity
import com.jixu.app.R
import java.util.Locale

/**
 * 自动记账 · 没有悬浮窗权限时的降级通道。
 *
 * 卡片弹不出来就发一条普通通知，别让用户完全不知道账已经记了。
 */
object PayNotifier {

    const val CHANNEL_ID = "pay_auto"
    private const val NOTIFICATION_ID = 8501

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动记账",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "识别到微信/支付宝付款后自动记账的提示"
        }
        manager.createNotificationChannel(channel)
    }

    fun postSaved(context: Context, amount: Double, merchant: String, categoryLabel: String) {
        val manager = NotificationManagerCompat.from(context.applicationContext)
        if (!manager.areNotificationsEnabled()) return
        ensureChannel(context)

        val open = Intent(context.applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            context.applicationContext,
            NOTIFICATION_ID,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val money = String.format(Locale.ROOT, "%.2f", amount)
        val body = "支出 ¥$money · $categoryLabel" + if (merchant.isNotBlank()) "（$merchant）" else ""
        val notification = NotificationCompat.Builder(context.applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("已自动记账")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // 通知权限刚被撤：账已经记了，静默
        }
    }
}
