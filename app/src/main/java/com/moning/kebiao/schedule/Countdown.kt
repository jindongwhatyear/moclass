package com.moning.kebiao.schedule

import com.moning.kebiao.data.model.ScheduledClass
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

enum class CountdownKind { IN_CLASS, BEFORE_CLASS, IDLE }

/** 给常驻通知 / 超级岛用的倒计时快照 */
data class Countdown(
    val kind: CountdownKind,
    val minutes: Int,
    val lessonName: String,
    val location: String,
    val detail: String,
    /**
     * 已经上了多少分钟（只有 [CountdownKind.IN_CLASS] 有意义）。
     *
     * 「课中通知」的推送时间要用它：用户可以把"课中那条约不上课就出现，而是上课 5 分钟后才挂上去"。
     */
    val elapsedMinutes: Int = 0,
)

/**
 * 下一节课的快照。
 *
 * @param upcomingLeadMinutes 距上课多少分钟之内才算"快要上课了"。
 *   **传 null 表示不限**：主页面顶部那一栏要的是"今天接下来上什么"，多晚都该显示出来；
 *   状态栏常驻通知/超级岛则必须带这个上限，否则一整天都挂着一条倒计时。
 */
fun buildCountdown(
    engine: ScheduleEngine,
    now: LocalDateTime,
    upcomingLeadMinutes: Int? = null,
): Countdown {
    val today = now.toLocalDate()
    engine.current(now)?.let { c ->
        val nowMinutes = now.toLocalTime().toMinutesOfDay()
        val left = max(0, (c.endMinutes - nowMinutes))
        return Countdown(
            kind = CountdownKind.IN_CLASS,
            minutes = left,
            lessonName = c.title,
            location = c.location,
            detail = formatClock(c.endMinutes) + " 下课",
            elapsedMinutes = max(0, nowMinutes - c.startMinutes),
        )
    }

    val upcoming = engine.next(now, horizonDays = 2)
    if (upcoming == null) return Countdown(CountdownKind.IDLE, 0, "", "", "今日无课")

    val minutes = java.time.Duration.between(now, upcoming.startAt()).toMinutes()
    if (upcomingLeadMinutes != null && minutes > upcomingLeadMinutes) {
        return Countdown(CountdownKind.IDLE, minutes.toInt(), upcoming.title, upcoming.location, "近期无课")
    }
    // 顶部不限时长之后，"下一节"可能已经是明天甚至后天：不写清哪天，
    // 光看"距上课还有 840 分钟 / 08:00 上课"会误以为是今天晚些时候。
    val daysAhead = ChronoUnit.DAYS.between(today, parseDate(upcoming.date))
    val prefix = when (daysAhead) {
        0L -> ""
        1L -> "明天 "
        2L -> "后天 "
        else -> DayOfWeek.of(upcoming.dayOfWeek).getDisplayName(TextStyle.SHORT, Locale.CHINA) + " "
    }
    return Countdown(
        kind = CountdownKind.BEFORE_CLASS,
        minutes = max(0, minutes).toInt(),
        lessonName = upcoming.title,
        location = upcoming.location,
        detail = prefix + formatClock(upcoming.startMinutes) + " 上课",
    )
}

private fun java.time.LocalTime.toMinutesOfDay(): Int = hour * 60 + minute

fun formatClock(minutesOfDay: Int): String = "%02d:%02d".format(minutesOfDay / 60, minutesOfDay % 60)

fun humanMinutes(total: Long): String = when {
    total >= 60 -> "${total / 60}小时${if (total % 60 > 0) "${total % 60}分" else ""}"
    else -> "${total}分钟"
}

fun ScheduledClass.unitLabel(start: Int, end: Int): String =
    if (start == end) "第${start}节" else "第${start}-${end}节"
