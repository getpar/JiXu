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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jixu.app.core.DEFAULT_CATEGORIES
import com.jixu.app.notify.PayRules
import com.jixu.app.ui.screens.common.BDialog
import com.jixu.app.ui.screens.common.HLine
import com.jixu.app.ui.screens.common.MicroLabel
import com.jixu.app.ui.screens.common.MiniButton
import com.jixu.app.ui.theme.JiXuTheme
import com.jixu.app.ui.theme.MonoFamily
import com.jixu.app.ui.theme.SansFamily

/** 自动记账的状态（设置页一行字显示用）。 */
data class AutoBookState(
    val enabled: Boolean,
    val access: Boolean,
    val overlay: Boolean,
    val a11y: Boolean,
) {
    val summary: String
        get() = when {
            !enabled -> "未开启"
            !access && !a11y -> "待授权"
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
    rules: List<PayRules.Rule>,
    onToggle: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onSaveRule: (keyword: String, categoryKey: String, subcategoryKey: String) -> Unit,
    onRemoveRule: (keyword: String) -> Unit,
    onOpenA11ySettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = JiXuTheme.colors
    val ctx = LocalContext.current
    val body = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, color = c.dim, lineHeight = 18.sp)

    var keyword by remember { mutableStateOf("") }
    var pickedCat by remember { mutableStateOf(DEFAULT_CATEGORIES.first().key) }
    var pickedSub by remember { mutableStateOf(DEFAULT_CATEGORIES.first().subs.first().key) }
    var showPicker by remember { mutableStateOf(false) }

    // BDialog 自带 verticalScroll，这里别再套一层（会触发无限高约束崩溃）
    BDialog(title = "自动记账", en = "AUTO BOOK", onDismiss = onDismiss) {
        Column {
            Text(
                "付款成功后自动记一笔支出：先读微信 / 支付宝的通知，" +
                    "通知里没有商户信息时再读支付成功页面。识别全在本机完成，原文不会上传；" +
                    "只记支出，退款和收款到账自动忽略。",
                style = body,
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("自动记账", style = TextStyle(fontFamily = SansFamily, fontSize = 14.sp, color = c.tx))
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
                    badText = "去授权",
                    onOpen = { openNotificationAccessSettings(ctx) },
                )
                HLine()
                PermissionRow(
                    title = "无障碍读屏",
                    ok = state.a11y,
                    badText = "去授权",
                    onOpen = onOpenA11ySettings,
                )
                HLine()
                PermissionRow(
                    title = "悬浮窗权限",
                    ok = state.overlay,
                    badText = "去授权",
                    onOpen = { openOverlaySettings(ctx) },
                )
                HLine()

                Text(
                    "两个「去授权」不冲突：通知使用权是主路径（省电、不读屏），" +
                        "读屏只在通知里读不到商户时补位；悬浮窗只负责那张确认卡片，没给也能记账，只是不弹卡片、只发通知。",
                    style = body,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "小米/红米还要放两关：设置 → 应用设置 → 计序 → 自启动允许；省电策略设为「无限制」。" +
                        "授权完回到计序一次（系统要在这时候才把服务挂上）。" +
                        "微信的「通知显示消息详情」也要开着，否则通知里没有金额可读。",
                    style = body,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "注意：小米的安全策略会在每次安装/更新计序后关掉无障碍读屏，更新完回到这里看一眼，" +
                        "显示「去授权」就再点一次。",
                    style = body,
                )

                // ===== 商户规则 =====
                Spacer(Modifier.height(16.dp))
                MicroLabel("商户规则（优先于内置判断）", color = c.fnt)
                Spacer(Modifier.height(6.dp))
                if (rules.isEmpty()) {
                    Text("还没有自定义规则。比如「全家」默认进日用百货，你想记成零食饮料，就在这里加一条。", style = body)
                } else {
                    rules.forEach { rule ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                rule.label,
                                style = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, color = c.tx),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "删除",
                                style = TextStyle(fontFamily = SansFamily, fontSize = 11.5.sp, color = c.cor),
                                modifier = Modifier
                                    .clickable { onRemoveRule(rule.keyword) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("关键词", style = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, color = c.dim))
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = SansFamily, fontSize = 13.sp, color = c.tx),
                        cursorBrush = SolidColor(c.ac),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            androidx.compose.foundation.layout.Box(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            ) {
                                if (keyword.isEmpty()) {
                                    Text(
                                        "商户名里出现的词，如 全家",
                                        style = TextStyle(fontFamily = SansFamily, fontSize = 13.sp, color = c.fnt),
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPicker = !showPicker }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("分类", style = TextStyle(fontFamily = SansFamily, fontSize = 12.sp, color = c.dim))
                    Spacer(Modifier.weight(1f))
                    Text(
                        PayRules.getCatLabel(pickedCat, pickedSub),
                        style = TextStyle(fontFamily = SansFamily, fontSize = 12.5.sp, color = c.ac),
                    )
                    Text(
                        if (showPicker) "▾" else "›",
                        style = TextStyle(fontFamily = MonoFamily, fontSize = 13.sp, color = c.fnt),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                if (showPicker) {
                    DEFAULT_CATEGORIES.forEach { group ->
                        MicroLabel(group.name, color = c.fnt, modifier = Modifier.padding(top = 6.dp))
                        group.subs.forEach { sub ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        pickedCat = group.key
                                        pickedSub = sub.key
                                        showPicker = false
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    sub.name,
                                    style = TextStyle(
                                        fontFamily = SansFamily,
                                        fontSize = 12.5.sp,
                                        color = if (group.key == pickedCat && sub.key == pickedSub) c.ac else c.tx,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                if (group.key == pickedCat && sub.key == pickedSub) {
                                    Text("●", style = TextStyle(fontFamily = MonoFamily, fontSize = 9.sp, color = c.acF))
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    MiniButton("保存这条规则", primary = true, onClick = {
                        if (keyword.isBlank()) return@MiniButton
                        onSaveRule(keyword.trim(), pickedCat, pickedSub)
                        keyword = ""
                    })
                }
            }

            if (logs.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MicroLabel("最近识别的通知", color = c.fnt)
                    Spacer(Modifier.weight(1f))
                    MiniButton("清空", onClick = onClearLogs)
                }
                Spacer(Modifier.height(6.dp))
                logs.takeLast(10).forEach { line ->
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
            if (ok) "已授权" else badText,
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
