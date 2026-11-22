package com.jixu.app.notify

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.jixu.app.MainActivity
import java.util.Locale

/**
 * 自动记账 · 顶部确认卡片（对应视频里 Momi 那张浮在付款成功页上的卡片）。
 *
 * 用经典 View 而不是 Compose：它挂在 WindowManager 上、没有 Activity 生命周期，
 * ComposeView 在这种场景要手动挂 ViewTreeLifecycleOwner，得不偿失。
 *
 * 流程：识别完成 → 倒计时 → 自动入账 → 留 2.6 秒可撤销 → 自己消失。
 * 「撤销」在入账前 = 不记；在入账后 = 把那笔软删除。
 */
class PayOverlayCard(
    private val ctx: Context,
    private val draft: PayDraft,
    private val category: PayCategory,
    private val sourceLabel: String,
    private val countdownMs: Long = 1200L,
    /** 真正落库：回调里给回新账单 id（失败给 null） */
    private val commit: (onSaved: (String?) -> Unit) -> Unit,
    private val undoCommitted: (String) -> Unit,
    private val onCanceled: () -> Unit,
) {

    private enum class State { IDLE, COUNTING, SAVING, SAVED, CANCELED, CLOSED }

    private val handler = Handler(Looper.getMainLooper())
    private var state = State.IDLE
    private var recordId: String? = null
    private var wm: WindowManager? = null
    private lateinit var root: LinearLayout
    private lateinit var lineState: TextView
    private lateinit var btnUndo: TextView

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    companion object {
        @Volatile
        private var active: PayOverlayCard? = null

        /** 服务被系统回收时把残留在屏幕上的卡片收掉，避免留个僵尸窗口。 */
        fun dismissActive() {
            active?.dismiss()
            active = null
        }
    }

    /** @return false = 卡片没弹出来（没权限/被系统挡住），调用方应退回静默记账 */
    fun show(): Boolean {
        // 上一张还在倒计时就被顶掉：那笔钱也得记，只是不再更新它的界面
        active?.supersede()
        active = this

        val title = TextView(ctx).apply {
            text = "支出 " + money(draft.amount) + " · " + category.subcategoryName
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        }
        val badge = TextView(ctx).apply {
            text = sourceLabel
            setTextColor(Color.parseColor("#9FD3FF"))
            textSize = 11f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#2A3A4E"))
            }
        }
        btnUndo = TextView(ctx).apply {
            text = "撤销"
            setTextColor(Color.parseColor("#79D2FF"))
            textSize = 13f
            setPadding(dp(10), dp(6), dp(4), dp(6))
            isClickable = true
            setOnClickListener { onUndoTap() }
        }

        val row1 = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(badge, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) })
            addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            addView(btnUndo)
        }

        val merchantLine = TextView(ctx).apply {
            text = "商户：" + draft.merchant.ifBlank { "未识别" }
            setTextColor(Color.parseColor("#A7B8CB"))
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        }

        lineState = TextView(ctx).apply {
            text = countdownText()
            setTextColor(Color.parseColor("#7E8FA3"))
            textSize = 11f
            setPadding(0, dp(6), 0, 0)
        }

        root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F21C2431"))
                setStroke(dp(1), Color.parseColor("#33465C"))
            }
            addView(row1, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(merchantLine)
            addView(lineState)
            setOnClickListener { openApp() }
        }

        val manager = ctx.getSystemService(WindowManager::class.java) ?: run {
            active = null
            return false
        }
        val width = ctx.resources.displayMetrics.widthPixels - dp(20) * 2
        val params = WindowManager.LayoutParams(
            width.coerceAtLeast(dp(200)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight() + dp(6)
        }

        try {
            manager.addView(root, params)
        } catch (e: Exception) {
            // 权限刚被撤、或 WindowManager 被系统拒绝：别让异常把服务带崩
            PayPrefs.log(ctx, "卡片", "addView 失败：" + (e.message ?: e.javaClass.simpleName))
            active = null
            return false
        }
        wm = manager
        root.alpha = 0f
        root.translationY = -dp(14).toFloat()
        root.animate().alpha(1f).translationY(0f).setDuration(160).start()

        state = State.COUNTING
        handler.postDelayed({ doCommit() }, countdownMs)
        return true
    }

    // ==================== 内部流程 ====================

    private fun doCommit() {
        if (state != State.COUNTING) return
        state = State.SAVING
        lineState.text = "正在记账…"
        btnUndo.text = "取消"
        commit { id -> onSaved(id) }
    }

    private fun onSaved(id: String?) {
        if (state != State.SAVING) return
        recordId = id
        if (id == null) {
            state = State.CLOSED
            lineState.text = "记账失败，请手动补记"
            btnUndo.visibility = View.GONE
            handler.postDelayed({ dismiss() }, 2400)
            return
        }
        state = State.SAVED
        btnUndo.text = "撤销"
        lineState.text = "已自动记账 · 撤销会删除这笔"
        handler.postDelayed({ dismiss() }, 2600)
    }

    private fun onUndoTap() {
        when (state) {
            State.COUNTING -> {
                state = State.CANCELED
                handler.removeCallbacksAndMessages(null)
                lineState.text = "已撤销，未记账"
                btnUndo.visibility = View.GONE
                onCanceled()
                handler.postDelayed({ dismiss() }, 500)
            }
            State.SAVED -> {
                val id = recordId ?: return
                state = State.CLOSED
                handler.removeCallbacksAndMessages(null)
                undoCommitted(id)
                lineState.text = "已撤销，这笔已删除"
                btnUndo.visibility = View.GONE
                handler.postDelayed({ dismiss() }, 700)
            }
            else -> Unit
        }
    }

    /**
     * 被新的一笔顶掉。
     *
     * 关键：如果这张卡片还在倒计时（还没入账），直接 dismiss 会把那笔账单默默丢掉 ——
     * 连续两笔支付间隔不到 1 秒时必然发生，等于吞钱。所以这里立刻补记一笔（只发通知，不再弹卡片）。
     */
    private fun supersede() {
        if (state == State.COUNTING) {
            handler.removeCallbacksAndMessages(null)
            state = State.SAVING
            commit { }
        }
        dismiss()
    }

    fun dismiss() {
        handler.removeCallbacksAndMessages(null)
        val manager = wm ?: return
        val view: View = if (this::root.isInitialized) root else return
        try {
            manager.removeView(view)
        } catch (_: Exception) {
            // 已经不在窗口上
        }
        wm = null
        if (active === this) active = null
    }

    // ==================== 小工具 ====================

    private fun countdownText(): String {
        val sec = (countdownMs / 1000.0)
        val shown = if (sec >= 1.0) String.format(Locale.ROOT, "%.0f", sec) + " 秒" else "很快"
        return "约 $shown 后自动记账"
    }

    private fun money(v: Double): String =
        if (v % 1.0 == 0.0) "¥" + v.toLong().toString() else String.format(Locale.ROOT, "¥%.2f", v)

    private fun statusBarHeight(): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun openApp() {
        try {
            val i = Intent(ctx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            ctx.startActivity(i)
        } catch (_: Exception) {
        }
        dismiss()
    }
}
