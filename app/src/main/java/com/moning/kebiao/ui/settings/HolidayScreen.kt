package com.moning.kebiao.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.notify.CountdownService
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 假期模式。入口在主页顶栏（齿轮左边），不放设置里 —— 放假是要临时改主意的操作，
 * 藏在「设置 → 假期模式」两级之下每次都要翻进去，而且看不出当前开没开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HolidayScreen(onBack: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()

    Scaffold(
                topBar = { PageTopBar("假期模式", onBack) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            SectionCard("选日子", "选中的日子里：课前/下课提醒全不响，状态栏倒计时和上课免打扰一并停掉") {
                HolidayDayPicker(selected = settings.holidayDates) { days ->
                    SettingsStore.update {
                        it.copy(holidays = days.sortedBy { d -> d.toEpochDay() }.joinToString(",") { d -> d.toString() })
                    }
                    SchedulerInvalidation.signal()
                    CountdownService.sync(app)
                }
            }
            SectionCard("边界") {
                SettingRow("周课表照常显示", "假期那几天仍然画着原来的课，只是到点什么都不响")
                SectionLine()
                SettingRow("假期里改课表也照常生效", "选中的日子之外的课照旧提醒，不用先关掉假期模式")
                SectionLine()
                SettingRow("不会自动到期", "过了最后一天它还是开着的，记得回来清空")
            }
        }
    }
}

private val HolidayDay: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

/** 往后给多少天可选：足够盖住寒暑假那种"下个月还得接着放"的情况 */
private const val HOLIDAY_SPAN_DAYS = 70

/**
 * 按天多选。交互照搬课程编辑里的周次选择器（快捷按钮打底 + 格子逐个开关），
 * 因为用户就是拿它当"按时长开启"用的：先按 7/14/30 天铺满，再抠掉要补课的那几天。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HolidayDayPicker(selected: Set<LocalDate>, onChange: (Set<LocalDate>) -> Unit) {
    val today = LocalDate.now()
    val days = (0 until HOLIDAY_SPAN_DAYS).map { today.plusDays(it.toLong()) }
    val months = selected.map { it.year to it.monthValue }.distinct()
        .sortedBy { it.first * 100 + it.second }

    fun pick(count: Int) = onChange((0 until count).map { today.plusDays(it.toLong()) }.toSet())

    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pick(7) }) { Text("未来 7 天") }
            OutlinedButton(onClick = { pick(14) }) { Text("未来 14 天") }
            OutlinedButton(onClick = { pick(30) }) { Text("未来 30 天") }
            OutlinedButton(onClick = { onChange(emptySet()) }) { Text("清空") }
        }
        Spacer(Modifier.height(12.dp))

        // 按月分组：不分组的话跨月时两三个"1 号"挨在一起，点错根本发现不了
        days.groupBy { it.year to it.monthValue }.forEach { (yearMonth, list) ->
            Text(
                "${yearMonth.first}年${yearMonth.second}月",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                list.forEach { day ->
                    val on = day in selected
                    Surface(
                        onClick = {
                            val next = selected.toMutableSet()
                            if (!next.add(day)) next.remove(day)
                            onChange(next)
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = if (on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                if (day == today) "今" else "${day.dayOfMonth}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (on) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        Text(
            "已选 ${selected.size} 天" +
                if (selected.isEmpty()) "（等于没开）"
                else " · 最后一天 ${selected.maxByOrNull { it.toEpochDay() }?.format(HolidayDay)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // 跨月份一定要提醒：放假放到下个月，最容易忘的就是"回来把它关掉"
        if (months.size > 1) {
            Spacer(Modifier.height(8.dp))
            Text(
                "已跨 ${months.size} 个月（${months.joinToString("、") { "${it.second}月" }}），" +
                    "这段日期里不会有任何提醒。假期提前结束时记得回来清空，否则不会自动恢复。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
