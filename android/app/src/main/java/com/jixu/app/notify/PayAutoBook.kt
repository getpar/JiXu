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
        val userRules = PayRules.load(ctx)
        val category = PayRules.match(userRules, draft.merchant)
            ?: if (draft.kind == PayKind.TRANSFER) {
                // 转账给个人属于人情往来，默认落「红包礼品」，用户可在规则里改
                PayCategory("social", "gift")
            } else {
                PayClassifier.classify(draft.merchant, hour, userRules)
            }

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
                // 红包的金额常要再点开才看得到，多给两秒确认时间（半自动）
                countdownMs = if (draft.kind == PayKind.RED_PACKET) 3000L else 1200L,
                commit = { onSaved ->
                    commit(ctx, app, draft, category, source.label, cardUi = true, onSaved = onSaved)
                },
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

        commit(ctx, app, draft, category, source.label, cardUi = false, onSaved = {})
    }

    /**
     * 调试面板用：不经过通知，直接喂一笔假支付，验证「解析→卡片→入账」整条链路。
     * @param source 传 WECHAT / ALIPAY 时备注会写成「微信扫码 / 支付宝扫码」，用来验渠道标记
     */
    fun simulate(ctx: Context, merchant: String, amount: Double, source: PaySource = PaySource.SHELL) {
        handle(
            ctx,
            source,
            listOf("支付成功", "¥" + String.format(java.util.Locale.ROOT, "%.2f", amount), merchant),
        )
    }

    private fun commit(
        ctx: Context,
        app: JiXuApp,
        draft: PayDraft,
        category: PayCategory,
        sourceLabel: String,
        cardUi: Boolean,
        onSaved: (String?) -> Unit,
    ) {
        app.container.scope.launch {
            val id = runCatching {
                app.container.repository.addRecord(toRecord(draft, category, sourceLabel))
            }.getOrNull()
            if (cardUi) {
                withContext(Dispatchers.Main) { onSaved(id) }
            }
            // 卡片只在屏幕上活 4 秒，走神就看不见 —— 每笔都留一条通知（带撤销），
            // 这是「到底记没记上」的唯一可靠落点。
            if (id != null) {
                withContext(Dispatchers.Main) {
                    PayNotifier.postSaved(ctx, id, draft.amount, draft.merchant, category.label)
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

    private fun toRecord(draft: PayDraft, category: PayCategory, sourceLabel: String) = NewRecord(
        type = "expense",
        amount = draft.amount,
        categoryKey = category.categoryKey,
        categoryName = category.categoryName,
        subcategoryKey = category.subcategoryKey,
        subcategoryName = category.subcategoryName,
        // 备注带渠道：没有商户名时账单里就是「微信扫码 / 支付宝扫码」，看得出钱从哪出去的
        note = PayNotes.forRecord(draft.merchant, draft.kind, sourceLabel),
        date = localDateStr(),
    )

    private fun isScreenOn(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return true
        return pm.isInteractive
    }
}
