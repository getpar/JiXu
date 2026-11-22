package com.jixu.app.notify

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 自动记账 · 本机设置与去重账本。
 *
 * 用 SharedPreferences 而不是 DataStore：NotificationListenerService 是系统随时可能拉起的
 * 独立组件，同步读最快、最不容易在冷启动竞态里拿不到值。
 * 这里存的东西都不参与云同步（开关、去重签名、调试日志），换机不带走是对的。
 */
object PayPrefs {

    private const val FILE = "jixu_pay_auto"
    private const val K_ENABLED = "enabled"
    private const val K_DEDUPE = "dedupe"
    private const val K_LOG = "log"

    /** 同一笔支付的通知常被微信/支付宝重复更新，这个窗口内同签名只记一次。 */
    private const val DEDUPE_WINDOW_MS = 90_000L
    private const val MAX_LOG = 30
    private const val MAX_DEDUPE = 40

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean(K_ENABLED, false)

    fun setEnabled(ctx: Context, value: Boolean) {
        sp(ctx).edit().putBoolean(K_ENABLED, value).apply()
    }

    /** 通知使用权（系统设置 → 通知使用权）。 */
    fun notificationAccess(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?: return false
        return flat.split(':').any { it.startsWith(ctx.packageName) }
    }

    /**
     * 悬浮窗权限（自动记账卡片要浮在微信付款页上面）。
     *
     * MIUI 上实测过：`appops set … SYSTEM_ALERT_WINDOW allow` 之后
     * `Settings.canDrawOverlays()` 仍返回 false，所以再补一次 AppOps 直查。
     */
    fun overlayAccess(ctx: Context): Boolean {
        if (Settings.canDrawOverlays(ctx)) return true
        return try {
            val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
            @Suppress("DEPRECATION")
            val mode = ops.checkOpNoThrow(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                Process.myUid(),
                ctx.packageName,
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    // ==================== 去重 ====================

    fun signature(amount: Double, merchant: String): String =
        String.format(Locale.ROOT, "%.2f", amount) + "|" + merchant

    /** 这个签名刚记过吗（90 秒内） */
    fun recentlyCommitted(ctx: Context, sig: String, now: Long = System.currentTimeMillis()): Boolean {
        return readDedupe(ctx).any { (s, ts) -> s == sig && now - ts < DEDUPE_WINDOW_MS }
    }

    fun markCommitted(ctx: Context, sig: String, now: Long = System.currentTimeMillis()) {
        val kept = readDedupe(ctx)
            .filter { now - it.second < 24 * 3600_000L }
            .takeLast(MAX_DEDUPE - 1) + (sig to now)
        writeDedupe(ctx, kept)
    }

    private fun readDedupe(ctx: Context): List<Pair<String, Long>> {
        val raw = sp(ctx).getString(K_DEDUPE, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val i = line.lastIndexOf('@')
            if (i <= 0) return@mapNotNull null
            val ts = line.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            line.substring(0, i) to ts
        }
    }

    private fun writeDedupe(ctx: Context, rows: List<Pair<String, Long>>) {
        val s = rows.joinToString("\n") { "${it.first}@${it.second}" }
        sp(ctx).edit().putString(K_DEDUPE, s).apply()
    }

    // ==================== 调试日志（最近的通知原文） ====================

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)

    /**
     * 记一条原文。真实通知的长相只有真机付款后才看得到，
     * 这份日志是修解析规则的唯一依据（设置页「最近识别的支付」里能看到）。
     */
    fun log(ctx: Context, label: String, body: String) {
        val line = timeFmt.format(Date()) + "  [" + label + "]  " + body.replace('\n', '⏎')
        val old = logs(ctx)
        val kept = (old + line).takeLast(MAX_LOG)
        sp(ctx).edit().putString(K_LOG, kept.joinToString("\n")).apply()
    }

    fun logs(ctx: Context): List<String> {
        val raw = sp(ctx).getString(K_LOG, "") ?: return emptyList()
        return if (raw.isBlank()) emptyList() else raw.split('\n')
    }

    fun clearLogs(ctx: Context) {
        sp(ctx).edit().remove(K_LOG).apply()
    }
}
