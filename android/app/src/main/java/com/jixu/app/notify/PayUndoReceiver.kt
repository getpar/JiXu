package com.jixu.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jixu.app.JiXuApp
import kotlinx.coroutines.launch

/**
 * 自动记账 · 通知上的「撤销」按钮。
 *
 * 走和卡片撤销同一条路：Repository.deleteRecord（软删除，账单页回收站能恢复）。
 */
class PayUndoReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val recordId = intent.getStringExtra(EXTRA_RECORD_ID)?.takeIf { it.isNotBlank() } ?: return
        val app = context.applicationContext as? JiXuApp ?: return

        app.container.scope.launch {
            runCatching { app.container.repository.deleteRecord(recordId) }
            PayPrefs.log(context, "撤销", "从通知撤销了一笔")
        }
        PayNotifier.cancel(context, intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0))
    }

    companion object {
        const val ACTION = "com.jixu.app.action.PAY_UNDO"
        const val EXTRA_RECORD_ID = "record_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
