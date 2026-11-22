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
 * 自动记账 · 入账通知。
 *
 * 卡片只在屏幕上待 4 秒，走神就看不见 —— 所以每笔自动记账都会留一条通知，
 * 告诉你「记了什么」，并且能直接点「撤销」（Android 通知会自己保留到用户清掉）。
 */
object PayNotifier {

    const val CHANNEL_ID = "pay_auto"
    private const val BASE_ID = 8500

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动记账",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "识别到微信/支付宝付款后自动记账的提示，点开可撤销"
        }
        manager.createNotificationChannel(channel)
    }

    /** @param recordId 新账单 id，非空时通知上带「撤销」按钮 */
    fun postSaved(
        context: Context,
        recordId: String?,
        amount: Double,
        merchant: String,
        categoryLabel: String,
    ) {
        val manager = NotificationManagerCompat.from(context.applicationContext)
        if (!manager.areNotificationsEnabled()) return
        ensureChannel(context)

        // 每笔一个 id，连续几笔不会互相覆盖（同一笔的重复更新会自动合并）
        val id = BASE_ID + ((recordId ?: amount.toString()).hashCode() and 0xFF)
        val open = Intent(context.applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_HISTORY, true)
        }
        val pi = PendingIntent.getActivity(
            context.applicationContext,
            id,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val money = String.format(Locale.ROOT, "%.2f", amount)
        val body = "支出 ¥$money · $categoryLabel" + if (merchant.isNotBlank()) "（$merchant）" else "" +
            " · 点开账单可撤销"

        val builder = NotificationCompat.Builder(context.applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("已自动记账")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (recordId != null) {
            val undo = Intent(context.applicationContext, PayUndoReceiver::class.java).apply {
                action = PayUndoReceiver.ACTION
                putExtra(PayUndoReceiver.EXTRA_RECORD_ID, recordId)
                putExtra(PayUndoReceiver.EXTRA_NOTIFICATION_ID, id)
            }
            val undoPi = PendingIntent.getBroadcast(
                context.applicationContext,
                id,
                undo,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "撤销", undoPi)
        }

        try {
            manager.notify(id, builder.build())
        } catch (_: SecurityException) {
            // 通知权限刚被撤：账已经记了，静默
        }
    }

    fun cancel(context: Context, notificationId: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId) }
    }
}
