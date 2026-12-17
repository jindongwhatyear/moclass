package com.moning.kebiao.ui.settings

import android.app.Application
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.moning.kebiao.notify.ReminderHealth
import com.moning.kebiao.notify.ReminderScheduler
import com.moning.kebiao.notify.SystemAccess
import com.moning.kebiao.ui.InfoRow
import com.moning.kebiao.ui.LeadingIcon
import com.moning.kebiao.ui.NavChevron
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.PermissionRow
import com.moning.kebiao.ui.ROW_DIVIDER_INDENT
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 「提醒自检」页。
 *
 * 存在的理由：被「强行停止 / 安全中心一键清理」之后，系统会把本应用的闹钟**连同 PendingIntent
 * 一起删掉**，应用在被强停期间收不到任何广播，自己救不了自己 —— 只能等用户再打开一次应用。
 * 用户能做的判断是"到底是系统把提醒清了，还是我没设置"；这一页就是把这件事说清楚，
 * 并提供一键重建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderHealthScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val scope = rememberCoroutineScope()
    var health by remember { mutableStateOf<ReminderHealth?>(null) }
    var rebuilding by remember { mutableStateOf(false) }
    var showHardening by remember { mutableStateOf(false) }

    fun refresh() {
        health = ReminderScheduler.health(app)
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
                topBar = { PageTopBar("提醒自检", onBack) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            val status = health?.let { statusOf(it) }
            SectionCard(
                title = status?.first ?: "正在检测…",
                desc = status?.second,
            ) {
                // 这几行都是"现在是什么状态"，一律只读：值靠右显示，没有箭头
                InfoRow(
                    label = "课表排期",
                    value = health?.let { h ->
                        if (h.plannedCount == 0) "暂无" else "${h.plannedCount} 个 · 未来 6 天"
                    } ?: "…",
                    leading = { LeadingIcon(Icons.Filled.CalendarMonth) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                InfoRow(
                    label = "下一次提醒",
                    value = health?.let { formatReminderTime(it.nextAtMillis) } ?: "…",
                    leading = { LeadingIcon(Icons.Filled.Alarm) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                InfoRow(
                    label = "上次闹钟响过",
                    value = health?.let {
                        if (it.lastFiredAtMillis <= 0) "还没有记录" else formatMoment(it.lastFiredAtMillis)
                    } ?: "…",
                    leading = { LeadingIcon(Icons.Filled.NotificationsActive) },
                )
                val lost = health?.lastLossAtMillis ?: -1L
                if (lost > 0) {
                    SectionLine(ROW_DIVIDER_INDENT)
                    InfoRow(
                        label = "上次被系统清理",
                        value = health?.let { formatMoment(it.lastLossAtMillis) } ?: "",
                        valueColor = MaterialTheme.colorScheme.tertiary,
                        leading = { LeadingIcon(Icons.Filled.Warning, MaterialTheme.colorScheme.tertiary) },
                    )
                }
            }

            SectionCard("放行状态", "MIUI/澎湃上这几项没放行，提醒会延迟或不弹") {
                PermissionRow(
                    label = "通知权限",
                    granted = health?.notificationsAllowed == true,
                    grantedText = "已授权",
                    deniedHint = "未授权，收不到任何提醒",
                    icon = Icons.Filled.Notifications,
                    onClick = { SystemAccess.openNotificationSettings(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                PermissionRow(
                    label = "精确闹钟",
                    granted = health?.exactAlarmsAllowed == true,
                    grantedText = "已允许",
                    deniedHint = "未允许，提醒可能延迟",
                    icon = Icons.Filled.Alarm,
                    onClick = { SystemAccess.openExactAlarmSettings(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                PermissionRow(
                    label = "忽略电池优化",
                    granted = health?.batteryIgnored == true,
                    grantedText = "已忽略",
                    deniedHint = "未忽略，后台可能被冻结",
                    icon = Icons.Filled.BatteryChargingFull,
                    onClick = { SystemAccess.requestIgnoreBattery(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                // 自启动没有可靠的"是否已允许"回读手段，所以它永远是待办行，不做成只读状态行
                SettingRow(
                    label = "自启动管理",
                    hint = "MIUI 上需手动允许",
                    leading = { LeadingIcon(Icons.Filled.PhoneAndroid, MaterialTheme.colorScheme.tertiary) },
                    trailing = NavChevron,
                    onClick = { SystemAccess.openAutostart(app) },
                )
            }

            SectionCard("重建") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Button(
                        onClick = {
                            rebuilding = true
                            scope.launch {
                                runCatching { ReminderScheduler.reschedule(app) }
                                    .onFailure {
                                        Toast.makeText(app, "重建失败：${it.message}", Toast.LENGTH_LONG).show()
                                    }
                                refresh()
                                rebuilding = false
                            }
                        },
                        enabled = !rebuilding,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (rebuilding) "正在重建…" else "立即重建提醒")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "按当前课表重排未来 6 天的全部提醒；重建后上面的「下一次提醒」会立刻刷新。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "root 加固命令",
                    hint = "展开可复制的 adb 命令",
                    leading = { LeadingIcon(Icons.Filled.Security) },
                    trailing = NavChevron,
                    onClick = { showHardening = true },
                )
            }

            SectionCard("为什么会漏提醒", "先说结论：这不是「应用没后台」的问题") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        "· 提醒不依赖联网、也不依赖应用常驻后台。闹钟存在系统里，进程被划掉、" +
                            "被省电策略回收，到点系统都会把应用拉起来弹提醒。\n\n" +
                            "· 唯一救不了的是「强行停止 / 安全中心一键清理」：系统会把本应用的闹钟连同" +
                            "登记信息一起删掉，并且在被强停期间不投递任何广播，应用自己无法自救" +
                            "（云端推送也一样进不来，只能等用户再打开一次应用）。\n\n" +
                            "· 所以做法是：每次打开应用、开机、改时间/换时区都会自动重排；" +
                            "再加每 15 分钟一次的看门狗兜底自愈。本页就是让你确认「有没有被清理」，" +
                            "以及一键重建。\n\n" +
                            "· 手机重启后即使还没解锁，也会按本地排期把闹钟重建（开机直启），" +
                            "这一段的提醒不会再丢。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showHardening) {
        AlertDialog(
            onDismissRequest = { showHardening = false },
            title = { Text("root 加固命令") },
            text = {
                Column {
                    SystemAccess.hardeningCommands().forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHardening = false }) { Text("关闭") } },
        )
    }
}

/** 状态标题 + 说明 */
private fun statusOf(health: ReminderHealth): Pair<String, String> = when {
    !health.hasPlan -> "还没有排期" to "添加课程后会自动排提醒；如果明明有课却是 0，点下面的「立即重建提醒」"
    health.currentlyLost -> "提醒已被系统清理" to
        "排期里最早的闹钟早该响了，却没有任何闹钟响过的记录 —— 多半刚被「一键清理 / 强行停止」过，" +
        "推算漏了 ${health.lostCount} 个提醒。点下面的按钮即可全部重建"
    health.wasLost -> "提醒正常（上次被清理过，已重建）" to
        "上次判定被系统清理是 ${formatMoment(health.lastLossAtMillis)}，" +
        "推算漏了 ${health.lastLossCount} 个提醒；现在闹钟已经重建好了"
    else -> "提醒正常" to "闹钟都还在系统队列里，进程被划掉也会按时提醒"
}

/** 时刻 → `MM-dd HH:mm` */
internal fun formatMoment(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

/** 把下一次提醒时刻格式化；已经过期（说明没重排上）会额外提示 */
internal fun formatReminderTime(nextAtMillis: Long): String {
    if (nextAtMillis <= 0) return "暂无"
    val text = formatMoment(nextAtMillis)
    return if (nextAtMillis < System.currentTimeMillis()) "$text（已过期）" else text
}
