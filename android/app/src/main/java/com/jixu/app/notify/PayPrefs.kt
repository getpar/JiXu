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

    private fun readDedupe(ctx: Context): List<Pair<String, Long>> = readPairs(ctx, K_DEDUPE)

    private fun writeDedupe(ctx: Context, rows: List<Pair<String, Long>>) = writePairs(ctx, K_DEDUPE, rows)

    /** 通用「字符串@时间戳」列表：签名去重和通知去重共用 */
    private fun readPairs(ctx: Context, key: String): List<Pair<String, Long>> {
        val raw = sp(ctx).getString(key, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val i = line.lastIndexOf('@')
            if (i <= 0) return@mapNotNull null
            val ts = line.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            line.substring(0, i) to ts
        }
    }

    private fun writePairs(ctx: Context, key: String, rows: List<Pair<String, Long>>) {
        val s = rows.joinToString("\n") { "${it.first}@${it.second}" }
        sp(ctx).edit().putString(key, s).apply()
    }

    // ==================== 通知级去重 ====================
    //
    // 系统在「通知使用权」重新绑定 / 服务重启时，会把当前还在通知栏里的通知**重新投递一遍**，
    // 这些是几十分钟甚至几小时前的老通知，靠 90 秒的同签名窗口拦不住 ——
    // 会在账本里凭空多一笔。所以按「包名 + id + tag + postTime」给每条通知记个身份证。

    private const val K_SEEN = "seen"
    private const val MAX_SEEN = 60
    private const val SEEN_TTL_MS = 24 * 3600_000L

    fun notificationKey(pkg: String, id: Int, tag: String?, postTime: Long): String =
        "$pkg|$id|${tag ?: "-"}|$postTime"

    fun notificationSeen(ctx: Context, key: String, now: Long = System.currentTimeMillis()): Boolean =
        readPairs(ctx, K_SEEN).any { (k, ts) -> k == key && now - ts < SEEN_TTL_MS }

    fun markNotification(ctx: Context, key: String, now: Long = System.currentTimeMillis()) {
        val kept = readPairs(ctx, K_SEEN)
            .filter { now - it.second < SEEN_TTL_MS }
            .takeLast(MAX_SEEN - 1) + (key to now)
        writePairs(ctx, K_SEEN, kept)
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
