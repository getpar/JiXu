package com.jixu.app.notify

import android.content.Context
import android.os.PowerManager
import com.jixu.app.JiXuApp
import com.jixu.app.core.localDateStr
import com.jixu.app.data.NewRecord
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 自动记账 · 从一条通知走到一笔账单。
 *
 * 解析 → 分类 → 去重 → 弹卡片 → 落库。落库走 Repository.addRecord，
 * 和手动记一笔是同一条路（同一张 Room 表、同一套同步），所以云端/小程序/桌面端都能看见。
 */
object PayAutoBook {

    fun handle(ctx: Context, source: PaySource, lines: List<String>) {
        if (!PayPrefs.enabled(ctx)) return

        val scan = PayParser.scan(lines)
        val draft = scan.draft
        if (draft == null) {
            PayPrefs.log(ctx, "跳过", scan.reason)
            return
        }
        if (draft.isIncome) {
            // 只自动记支出：收款到账的文案和付款太像，自动记收入容易记反
            PayPrefs.log(ctx, "跳过", "疑似收入通知，未记账")
            return
        }

        val app = ctx.applicationContext as? JiXuApp ?: return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val category = PayClassifier.classify(draft.merchant, hour)

        val sig = PayPrefs.signature(draft.amount, draft.merchant)
        if (PayPrefs.recentlyCommitted(ctx, sig)) return
        // 先占坑：卡片倒计时那 1 秒里，同一条通知被系统重发也不会再弹一张
        PayPrefs.markCommitted(ctx, sig)

        // 悬浮窗权限可能在两处状态不一致：MIUI 的 canDrawOverlays 会报 false 而 appops 已放行，
        // 反过来也有。PayPrefs.overlayAccess 把两边取「或」，任一放行就试着弹卡片；
        // addView 真抛异常（权限被撤/窗口被拒）再降级成静默记账。
        if (PayPrefs.overlayAccess(ctx) && isScreenOn(ctx)) {
            val card = PayOverlayCard(
                ctx = ctx,
                draft = draft,
                category = category,
                sourceLabel = source.label,
                commit = { onSaved -> commit(ctx, app, draft, category, cardUi = true, onSaved = onSaved) },
                undoCommitted = { id ->
                    app.container.scope.launch {
                        runCatching { app.container.repository.deleteRecord(id) }
                        PayPrefs.log(ctx, "撤销", "已删除 ¥${draft.amount} ${draft.merchant}")
                    }
                },
                onCanceled = {
                    PayPrefs.log(ctx, "撤销", "倒计时内取消，未记账")
                },
            )
            // 卡片被 MIUI 拒掉（权限假授权/窗口被挡）时，别让这笔账丢掉
            if (card.show()) return
            PayPrefs.log(ctx, "降级", "卡片没弹出来，改为静默记账")
        }

        commit(ctx, app, draft, category, cardUi = false, onSaved = {})
    }

    /** 调试面板用：不经过通知，直接喂一笔假支付，验证「解析→卡片→入账」整条链路。 */
    fun simulate(ctx: Context, merchant: String, amount: Double) {
        handle(
            ctx,
            PaySource.SHELL,
            listOf("支付成功", "¥" + String.format(java.util.Locale.ROOT, "%.2f", amount), merchant),
        )
    }

    private fun commit(
        ctx: Context,
        app: JiXuApp,
        draft: PayDraft,
        category: PayCategory,
        cardUi: Boolean,
        onSaved: (String?) -> Unit,
    ) {
        app.container.scope.launch {
            val id = runCatching { app.container.repository.addRecord(toRecord(draft, category)) }.getOrNull()
            if (cardUi) {
                withContext(Dispatchers.Main) { onSaved(id) }
            } else if (id != null) {
                withContext(Dispatchers.Main) {
                    PayNotifier.postSaved(ctx, draft.amount, draft.merchant, category.label)
                }
            }
            PayPrefs.log(
                ctx,
                when {
                    id == null -> "记账失败"
                    cardUi -> "已记账"
                    else -> "已记账（无卡片）"
                },
                "¥${draft.amount} ${category.label} ${draft.merchant}",
            )
        }
    }

    private fun toRecord(draft: PayDraft, category: PayCategory) = NewRecord(
        type = "expense",
        amount = draft.amount,
        categoryKey = category.categoryKey,
        categoryName = category.categoryName,
        subcategoryKey = category.subcategoryKey,
        subcategoryName = category.subcategoryName,
        note = draft.merchant,
        date = localDateStr(),
    )

    private fun isScreenOn(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return true
        return pm.isInteractive
    }
}
