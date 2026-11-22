package com.jixu.app.ui.screens.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jixu.app.ui.screens.common.BDialog
import com.jixu.app.ui.screens.common.HLine
import com.jixu.app.ui.screens.common.MicroLabel
import com.jixu.app.ui.screens.common.MiniButton
import com.jixu.app.ui.theme.JiXuTheme
import com.jixu.app.ui.theme.MonoFamily
import com.jixu.app.ui.theme.SansFamily

/** 自动记账的三个开关状态（设置页一行字显示用）。 */
data class AutoBookState(
    val enabled: Boolean,
    val access: Boolean,
    val overlay: Boolean,
) {
    val summary: String
        get() = when {
            !enabled -> "未开启"
            !access -> "待授权通知使用权"
            !overlay -> "已开启 · 无悬浮窗"
            else -> "已开启"
        }
}

/** 打开系统的「通知使用权」列表。 */
internal fun openNotificationAccessSettings(ctx: Context) {
    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { ctx.startActivity(intent) }
        .onFailure {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
}

/** 打开「显示在其他应用上层」授权页。 */
internal fun openOverlaySettings(ctx: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:" + ctx.packageName),
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    runCatching { ctx.startActivity(intent) }
}

@Composable
internal fun AutoBookDialog(
    state: AutoBookState,
    logs: List<String>,
    onToggle: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = JiXuTheme.colors
    val ctx = LocalContext.current
    val body = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, color = c.dim, lineHeight = 18.sp)

    // BDialog 自带 verticalScroll，这里别再套一层（会触发无限高约束崩溃）
    BDialog(title = "自动记账", en = "AUTO BOOK", onDismiss = onDismiss) {
        Column {
            Text(
                "付款成功后，从微信 / 支付宝的通知里读出金额和商户，自动记一笔支出。" +
                    "识别全在本机完成，通知原文不会上传。只记支出，退款通知自动忽略。",
                style = body,
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "自动记账",
                    style = TextStyle(fontFamily = SansFamily, fontSize = 14.sp, color = c.tx),
                )
                Spacer(Modifier.weight(1f))
                MiniButton(
                    if (state.enabled) "关闭" else "开启",
                    primary = !state.enabled,
                    danger = state.enabled,
                    onClick = { onToggle(!state.enabled) },
                )
            }

            if (state.enabled) {
                Spacer(Modifier.height(10.dp))
                HLine()

                PermissionRow(
                    title = "通知使用权",
                    ok = state.access,
                    okText = "已授权",
                    badText = "去授权",
                    onOpen = { openNotificationAccessSettings(ctx) },
                )
                HLine()
                PermissionRow(
                    title = "悬浮窗权限",
                    ok = state.overlay,
                    okText = "已授权",
                    badText = "去授权",
                    onOpen = { openOverlaySettings(ctx) },
                )
                HLine()
                Text(
                    "没给悬浮窗权限也能用：不会弹卡片，直接记账并发一条通知。",
                    style = body,
                    modifier = Modifier.padding(top = 8.dp),
                )

                Spacer(Modifier.height(6.dp))
                Text(
                    "小米/红米还要放两关：设置 → 应用设置 → 计序 → 自启动允许；" +
                        "省电策略设为「无限制」。不然系统会把监听服务杀掉。",
                    style = body,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "授权完回到计序一次（系统要在这时候才把监听服务挂上）。" +
                        "微信的「通知显示消息详情」也要开着，关了通知里就没金额可读。",
                    style = body,
                )
            }

            if (logs.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MicroLabel("最近识别的通知", color = c.fnt)
                    Spacer(Modifier.weight(1f))
                    MiniButton("清空", onClick = onClearLogs)
                }
                Spacer(Modifier.height(6.dp))
                logs.takeLast(8).forEach { line ->
                    Text(
                        line,
                        style = TextStyle(
                            fontFamily = MonoFamily,
                            fontSize = 10.sp,
                            color = c.dim,
                            lineHeight = 15.sp,
                        ),
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton("关闭", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    ok: Boolean,
    okText: String,
    badText: String,
    onOpen: () -> Unit,
) {
    val c = JiXuTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = TextStyle(fontFamily = SansFamily, fontSize = 13.sp, color = c.tx))
        Spacer(Modifier.weight(1f))
        Text(
            if (ok) okText else badText,
            style = TextStyle(
                fontFamily = SansFamily,
                fontSize = 11.5.sp,
                color = if (ok) c.acF else c.amb,
            ),
        )
        Text(
            "›",
            style = TextStyle(fontFamily = MonoFamily, fontSize = 14.sp, color = c.fnt),
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}
