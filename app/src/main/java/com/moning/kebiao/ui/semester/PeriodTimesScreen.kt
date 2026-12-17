package com.moning.kebiao.ui.semester

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.encodePeriods
import com.moning.kebiao.data.generateDefaultPeriods
import com.moning.kebiao.data.layoutPeriods
import com.moning.kebiao.data.model.DayPart
import com.moning.kebiao.data.model.Period
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.data.resizePeriods
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.ui.GroupLine
import com.moning.kebiao.ui.InfoRow
import com.moning.kebiao.ui.LeadingIcon
import com.moning.kebiao.ui.NavChevron
import com.moning.kebiao.ui.NumericInputRow
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.SettingsGroup
import com.moning.kebiao.ui.Stepper
import com.moning.kebiao.ui.SwitchLine
import com.moning.kebiao.ui.week.GridMetrics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Update
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * 课表设置（原来的「上下课时间」页面）。
 *
 * 2026-10-09 起作息是**全局**的（见 `docs/设置逻辑方案.md`）：以前它挂在一份课表上，
 * 于是换课表就把作息一起换了。现在这里直接读写 `SettingsStore`，改完发一次
 * `SchedulerInvalidation` 让提醒和小部件跟着重排。
 *
 * 版式按 §1.2：一组一框、框内第一行是组标题、组标题与设置项不间隔；
 * 数值/步进行不配图标。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodTimesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val periods = settings.resolvedPeriods()
    val totalUnits = settings.totalUnits

    // 不含周末时只能从周一排（用户定的规则）：一周只显示周一到周五，再从周日排起会多出一个空列。
    // 「是否含周末」跟着课表走，所以这里读一次当前课表。
    val app = context.applicationContext as android.app.Application
    val repository = remember { Repository(app) }
    var weekendEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { weekendEnabled = repository.activeSemester()?.weekendEnabled == true }

    fun save(next: AppSettings) {
        SettingsStore.update { next }
        SchedulerInvalidation.signal()
    }

    // 格高：0 = 自动。建议值按"把 totalUnits 行铺满一屏"估算
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val autoRowHeight = if (totalUnits > 0) GridMetrics.autoRowHeightDp(totalUnits) else 55
    val currentRowHeight = if (settings.rowHeightDp > 0) settings.rowHeightDp else autoRowHeight
    val suggestedRowHeight = GridMetrics.suggestedRowHeightDp(screenHeightDp, totalUnits.coerceAtLeast(1))

    Scaffold(
        topBar = { PageTopBar("课表设置", onBack) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SettingsGroup("节数") {
                Stepper("上午", settings.morningCount, 1..12, { v ->
                    save(settings.copy(morningCount = v, periodsJson = resized(settings, periods, v, settings.afternoonCount, settings.eveningCount)))
                }, "节")
                GroupLine()
                Stepper("下午", settings.afternoonCount, 0..12, { v ->
                    save(settings.copy(afternoonCount = v, periodsJson = resized(settings, periods, settings.morningCount, v, settings.eveningCount)))
                }, "节")
                GroupLine()
                Stepper("晚上", settings.eveningCount, 0..12, { v ->
                    save(settings.copy(eveningCount = v, periodsJson = resized(settings, periods, settings.morningCount, settings.afternoonCount, v)))
                }, "节")
                GroupLine()
                InfoRow("合计", "$totalUnits 节 · " + rangeSummary(periods), leading = { LeadingIcon(Icons.Filled.Tune, colorAt(2)) })
            }

            listOf(DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING).forEach { part ->
                val indices = unitsOf(part, settings)
                if (indices.isEmpty()) return@forEach

                SettingsGroup(partLabel(part)) {
                    indices.forEachIndexed { offset, unit ->
                        val period = periods.getOrNull(unit - 1) ?: return@forEachIndexed
                        PeriodRow(
                            unit = unit,
                            period = period,
                            onPickStart = {
                                pickTime(context, period.start) { minute ->
                                    save(settings.copy(periodsJson = encodePeriods(replace(periods, unit, period.copy(start = minute)))))
                                }
                            },
                            onPickEnd = {
                                pickTime(context, period.end) { minute ->
                                    save(settings.copy(periodsJson = encodePeriods(replace(periods, unit, period.copy(end = minute)))))
                                }
                            },
                        )
                        if (offset != indices.size - 1) GroupLine()
                    }
                }
            }

            SettingsGroup("时长与课间") {
                NumericInputRow(
                    label = "默认课时时长",
                    value = settings.lessonMinutes,
                    range = 5..180,
                    onValueChange = { v -> save(settings.copy(lessonMinutes = v)) },
                    suffix = "分钟",
                )
                GroupLine()
                SwitchLine(
                    "有课间休息",
                    "关掉则每节首尾相接",
                    checked = settings.hasBreak,
                    onChange = { on -> save(settings.copy(hasBreak = on)) },
                )
                GroupLine()
                NumericInputRow(
                    label = "课间休息",
                    value = settings.breakMinutes,
                    range = 0..60,
                    onValueChange = { v -> save(settings.copy(breakMinutes = v)) },
                    suffix = "分钟",
                    enabled = settings.hasBreak,
                )
                GroupLine()
                // 手动重排：改上面的数字**不会**立刻动你已经调好的每节时间，得按这一下
                SettingRow(
                    label = "按上面的设置重排时间",
                    hint = "从 8:00 / 14:00 / 19:00 起，按每节 ${settings.lessonMinutes} 分钟" +
                        (if (settings.hasBreak) "、课间 ${settings.breakMinutes} 分钟" else "、首尾相接") +
                        "重算；会覆盖你手工调过的每节时间",
                    leading = { LeadingIcon(Icons.Filled.Update, colorAt(0)) },
                    trailing = NavChevron,
                    onClick = {
                        save(
                            settings.copy(
                                periodsJson = encodePeriods(
                                    layoutPeriods(
                                        settings.morningCount, settings.afternoonCount, settings.eveningCount,
                                        settings.lessonMinutes, settings.hasBreak, settings.breakMinutes,
                                    ),
                                ),
                            ),
                        )
                    },
                )
                GroupLine()
                SettingRow(
                    label = "恢复默认作息",
                    hint = "上午 8:00 起、下午 14:00 起、晚自习 19:00 起，每节 45 分钟",
                    leading = { LeadingIcon(Icons.Filled.Restore, colorAt(4)) },
                    trailing = NavChevron,
                    onClick = {
                        save(
                            settings.copy(
                                periodsJson = encodePeriods(
                                    generateDefaultPeriods(settings.morningCount, settings.afternoonCount, settings.eveningCount),
                                ),
                            ),
                        )
                    },
                )
            }

            SettingsGroup("每周") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WeekStartChip("周一开始", selected = settings.weekStartsOn != 7, enabled = weekendEnabled) {
                        save(settings.copy(weekStartsOn = 1))
                    }
                    WeekStartChip("周日开始", selected = settings.weekStartsOn == 7, enabled = weekendEnabled) {
                        save(settings.copy(weekStartsOn = 7))
                    }
                }
                GroupLine()
                // 说明行：长句子放 hint 里换行，别塞到右侧的 value 位上（会被挤成两行）
                SettingRow(
                    label = "每周起始日",
                    hint = if (weekendEnabled) {
                        "只影响周视图的排列顺序；「第几周」仍从开学那天所在周算起"
                    } else {
                        "不含周末时只能从周一开始"
                    },
                    leading = { LeadingIcon(Icons.Filled.Today, colorAt(1)) },
                )
            }

            SettingsGroup("课表显示") {
                SwitchLine(
                    "自动格高",
                    if (totalUnits > 0) "按总节数自动算：$totalUnits 节约 ${GridMetrics.autoRowHeightDp(totalUnits)}dp" else "按总节数自动算",
                    checked = settings.rowHeightDp <= 0,
                    leading = { LeadingIcon(Icons.Filled.Straighten, colorAt(3)) },
                    onChange = { on ->
                        // 关掉自动时立刻落到"建议值"，免得用户以为开关坏了没反应
                        save(settings.copy(rowHeightDp = if (on) 0 else suggestedRowHeight))
                    },
                )
                GroupLine()
                NumericInputRow(
                    label = "格子高度",
                    value = currentRowHeight,
                    range = GridMetrics.MIN_ROW_HEIGHT_DP..GridMetrics.MAX_ROW_HEIGHT_DP,
                    onValueChange = { v -> save(settings.copy(rowHeightDp = v)) },
                    suffix = "dp",
                    enabled = settings.rowHeightDp > 0,
                )
                GroupLine()
                SettingRow(
                    label = "采用建议格高",
                    hint = if (totalUnits > 0) "按屏幕高度估算：把 $totalUnits 行铺满一屏（当前 $currentRowHeight dp）" else "按屏幕高度估算铺满一屏的格高",
                    leading = { LeadingIcon(Icons.Filled.GridView, colorAt(5)) },
                    value = "${suggestedRowHeight}dp",
                    trailing = NavChevron,
                    onClick = { save(settings.copy(rowHeightDp = suggestedRowHeight)) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.WeekStartChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        modifier = Modifier.weight(1f),
    )
}

/** 某半天包含第几节（1 基） */
private fun unitsOf(part: DayPart, settings: AppSettings): List<Int> = when (part) {
    DayPart.MORNING -> 1..settings.morningCount
    DayPart.AFTERNOON -> (settings.morningCount + 1)..(settings.morningCount + settings.afternoonCount)
    DayPart.EVENING -> (settings.morningCount + settings.afternoonCount + 1)..settings.totalUnits
}.filter { it in 1..settings.totalUnits }

private fun partLabel(part: DayPart): String = when (part) {
    DayPart.MORNING -> "上午"
    DayPart.AFTERNOON -> "下午"
    DayPart.EVENING -> "晚上"
}

private fun rangeSummary(periods: List<Period>): String =
    if (periods.isEmpty()) "未设置" else "${formatClock(periods.first().start)} - ${formatClock(periods.last().end)}"

/** 改节数时尽量保留原时间（某半天节数没变就整段沿用） */
private fun resized(settings: AppSettings, periods: List<Period>, m: Int, a: Int, e: Int): String =
    encodePeriods(
        resizePeriods(
            periods,
            settings.morningCount, settings.afternoonCount, settings.eveningCount,
            m, a, e,
        ),
    )

/** 改某一节的时间；列表不够长时先补到总节数 */
private fun replace(periods: List<Period>, unit: Int, period: Period): List<Period> {
    val out = periods.toMutableList()
    while (out.size < unit) {
        val last = out.lastOrNull()
        out += Period(last?.end?.plus(10) ?: (8 * 60), last?.end?.plus(55) ?: (8 * 60 + 45))
    }
    out[unit - 1] = period.copy(
        start = period.start.coerceAtMost(period.end - 1),
        end = period.end.coerceAtLeast(period.start + 1),
    )
    return out
}

private fun pickTime(context: Context, minutes: Int, onPicked: (Int) -> Unit) {
    TimePickerDialog(
        context,
        { _, hour, minute -> onPicked(hour * 60 + minute) },
        minutes / 60, minutes % 60,
        true,
    ).show()
}

@Composable
private fun PeriodRow(unit: Int, period: Period, onPickStart: () -> Unit, onPickEnd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("第${unit}节", Modifier.width(64.dp), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.width(8.dp))
        TimeCell(formatClock(period.start), "上课", onPickStart)
        Text("—", Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outline)
        TimeCell(formatClock(period.end), "下课", onPickEnd)
    }
}

@Composable
private fun TimeCell(value: String, hint: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}
