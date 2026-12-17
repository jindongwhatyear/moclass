package com.moning.kebiao.imports

import com.moning.kebiao.data.generateDefaultPeriods
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.Period
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.WeekParity
import java.time.LocalDate

/**
 * 把解析结果转成 App 内部模型。
 *
 * 节次与作息的关系（**导入的关键点**）：
 * - 课表里的节次是**小节课号**（1..11），导入后按同样的小节课号存 [Course]
 * - App 的作息模型是「上/下/晚三段 × 段内节数」，而各校的划分不一样
 *   （本例：上午 2 节、下午 2 节、晚上 3 节），所以段数由用户确认后再传进来
 */
object SemesterMapper {

    /** 从导入结果推断「上午/下午/晚上」各几节（下午从 14:00 起、晚上从 18:00 起） */
    fun guessParts(periods: List<ImportedPeriod>): Triple<Int, Int, Int> {
        if (periods.isEmpty()) return Triple(4, 4, 2)
        var afternoonStart = periods.size
        var eveningStart = periods.size
        for ((i, p) in periods.withIndex()) {
            if (p.start <= 0) continue
            if (p.start >= 18 * 60 && eveningStart == periods.size) eveningStart = i
            else if (p.start >= 12 * 60 && afternoonStart == periods.size) afternoonStart = i
        }
        val morning = afternoonStart.coerceIn(0, periods.size)
        val afternoon = (eveningStart - morning).coerceAtLeast(0)
        val evening = (periods.size - eveningStart).coerceAtLeast(0)
        return if (morning + afternoon + evening == periods.size) Triple(morning, afternoon, evening)
        else Triple(4, 4, 2)
    }

    /**
     * 构造学期模型。
     *
     * @param firstMonday 第 1 周周一（yyyy-MM-dd）
     * @param periods 作息；长度必须 >= 课程用到的最大节号
     */
    fun toSemester(
        timetable: ImportedTimetable,
        firstMonday: String,
        periods: List<Period>,
        name: String,
        morning: Int,
        afternoon: Int,
        evening: Int,
        weekendEnabled: Boolean,
    ): Semester {
        val totalWeeks = (timetable.courses.maxOfOrNull { it.endWeek } ?: 20).coerceIn(1, 30)
        return Semester(
            name = name.ifBlank { timetable.termName.ifBlank { "导入的课表" } },
            startDate = firstMonday,
            totalWeeks = totalWeeks,
            morningCount = morning,
            afternoonCount = afternoon,
            eveningCount = evening,
            weekendEnabled = weekendEnabled,
            periods = periods,
        )
    }

    fun toCourses(timetable: ImportedTimetable, semesterId: Long = 0L): List<Course> =
        timetable.courses.mapIndexed { index, c ->
            val parity = when (c.parity) {
                ImportedParity.ALL -> WeekParity.ALL
                ImportedParity.ODD -> WeekParity.ODD
                ImportedParity.EVEN -> WeekParity.EVEN
            }
            // 顺便把周次落成精确集合：单双周、跨周都能被后续"自定义周次"编辑器直接继承
            val weeks = (c.startWeek..c.endWeek).filter { w ->
                when (parity) {
                    WeekParity.ALL -> true
                    WeekParity.ODD -> w % 2 == 1
                    WeekParity.EVEN -> w % 2 == 0
                }
            }
            Course(
                semesterId = semesterId,
                name = c.name,
                teacher = c.teacher,
                location = c.location,
                dayOfWeek = c.dayOfWeek,
                startUnit = c.startUnit,
                endUnit = c.endUnit,
                startWeek = c.startWeek,
                endWeek = c.endWeek,
                parity = parity,
                // 让相邻课程颜色不同，看起来更像手工排的
                colorIndex = index % 10,
                weeksMask = Course.encodeWeeks(weeks),
            )
        }

    /** 作息时长与讲解：优先用导入的时间，缺失的补默认值 */
    fun toPeriods(timetable: ImportedTimetable, count: Int): List<Period> {
        val imported = timetable.periods
        val fallback = generateDefaultPeriods(4, 4, count.coerceAtLeast(1) - 8)
        return (0 until count).map { i ->
            val p = imported.getOrNull(i)
            when {
                p != null && p.start in 1..(24 * 60) && p.end > p.start -> Period(p.start, p.end)
                else -> fallback.getOrNull(i) ?: Period(0, 0)
            }
        }
    }

    /** 本周一（用户没选日期时的默认值） */
    fun defaultFirstMonday(): String {
        val today = LocalDate.now()
        return today.minusDays(today.dayOfWeek.value - 1L).toString()
    }

    /** 从学期名（如 `2026-2027-1`）猜一个标题；猜不出就用原名 */
    fun suggestSemesterName(timetable: ImportedTimetable): String {
        val term = timetable.termName.trim()
        return when {
            term.isEmpty() -> "导入的课表"
            else -> term
        }
    }
}
