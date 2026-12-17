package com.moning.kebiao.schedule

import com.moning.kebiao.data.model.ScheduledClass
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 桌面小部件要显示的一份快照。
 *
 * 全部由 [buildWidgetPreview] 这个**纯函数**算出来，不碰任何 Android API，
 * 于是"正在上课 / 今天还有课 / 下一节在明天 / 放假"这些分支
 * 可以直接用单元测试钉住（和小部件渲染无关）。
 */
data class WidgetPreview(
    /** 左上角那颗状态文字：现在 / 今天 / 明天 / 周三 */
    val dayLabel: String,
    /** 右上角周次：第 3 周；不在学期内为空串 */
    val weekLabel: String,
    val title: String,
    val timeText: String,
    val locationText: String,
    val footerText: String,
    /** 课程颜色下标，用来给点缀上色；-1 表示没有课，用主题灰 */
    val accentIndex: Int,
    val inClass: Boolean,
) {
    val hasLocation: Boolean get() = locationText.isNotBlank()
    val hasTime: Boolean get() = timeText.isNotBlank()

    companion object {
        /** 课表还是空的（或者读库失败）时的兜底内容 */
        fun placeholder(title: String): WidgetPreview = WidgetPreview(
            dayLabel = "今天",
            weekLabel = "",
            title = title,
            timeText = "",
            locationText = "",
            footerText = "",
            accentIndex = -1,
            inClass = false,
        )
    }
}

private val weekDayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 决定小部件此刻该显示哪节课。
 *
 * 优先级：**正在上的课 > 之后最近的一节**。找不到任何课就退化成"今天没课"，
 * 学期外（假期）单独给一句提示，免得用户以为小部件坏了。
 */
fun buildWidgetPreview(engine: ScheduleEngine, now: LocalDateTime): WidgetPreview {
    val today = now.toLocalDate()
    val todayWeek = engine.weekOf(today)
    val todayClasses = engine.classesOn(today)

    engine.current(now)?.let { current ->
        val rest = todayClasses.count { it.startMinutes >= current.endMinutes }
        return WidgetPreview(
            dayLabel = "现在",
            weekLabel = "第 ${current.week} 周",
            title = current.title,
            timeText = clockRange(current),
            locationText = current.location,
            footerText = if (rest == 0) "今天没课了" else "还有 $rest 节课",
            accentIndex = current.course.colorIndex,
            inClass = true,
        )
    }

    val next = engine.next(now, horizonDays = 7)
        ?: return WidgetPreview.placeholder(
            title = if (todayWeek == null) "假期中" else "今天没课",
        ).copy(
            weekLabel = todayWeek?.let { "第 $it 周" }.orEmpty(),
            footerText = if (todayWeek == null) "开学后自动更新" else "好好休息",
        )

    val sameDay = next.date == today.toString()
    val rest = engine.classesOn(parseDate(next.date)).count { it.startMinutes >= next.startMinutes }
    val footer = when {
        sameDay && rest <= 1 -> "今天就这一节"
        sameDay -> "还有 $rest 节课"
        rest <= 1 -> "就 1 节课"
        else -> "共 $rest 节课"
    }
    return WidgetPreview(
        dayLabel = if (sameDay) "今天" else relativeDayLabel(today, parseDate(next.date)),
        weekLabel = "第 ${next.week} 周",
        title = next.title,
        timeText = clockRange(next),
        locationText = next.location,
        footerText = footer,
        accentIndex = next.course.colorIndex,
        inClass = false,
    )
}

/** 今天 / 明天 / 后天 / 周三……跨过一周就退回"周X" */
private fun relativeDayLabel(today: LocalDate, date: LocalDate): String {
    val days = ChronoUnit.DAYS.between(today, date)
    return when (days) {
        1L -> "明天"
        2L -> "后天"
        else -> weekDayLabels.getOrElse(date.dayOfWeek.value - 1) { "待定" }
    }
}

private fun clockRange(c: ScheduledClass) = "${formatClock(c.startMinutes)}-${formatClock(c.endMinutes)}"
