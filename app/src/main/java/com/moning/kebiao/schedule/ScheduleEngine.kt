package com.moning.kebiao.schedule

import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.data.model.Semester
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

object WeekMath {
    fun mondayOf(date: LocalDate): LocalDate = date.minusDays(date.dayOfWeek.value - 1L)
}

/**
 * 课表调度内核：把「课程模板 + 学期 + 当前时间」解析成具体某一节课。
 * 纯函数，不依赖 Android，便于单元测试。
 */
class ScheduleEngine(
    val semester: Semester,
    courses: List<Course>,
    /** 放假调休导致周次错位时整体平移 */
    private val weekAdjust: Int = 0,
) {
    /** 本学期全部课程。课表渲染要靠它找出"当前这周不上、别的周才上"的课来画灰底 */
    val allCourses: List<Course> = courses

    private val byDay: Map<Int, List<Course>> = courses
        .filter { it.semesterId == semester.id }
        .groupBy { it.dayOfWeek }

    val week1Monday: LocalDate = WeekMath.mondayOf(parseDate(semester.startDate))

    /** 该日期所处周次；学期范围外返回 null */
    fun weekOf(date: LocalDate): Int? {
        val offset = ChronoUnit.DAYS.between(week1Monday, date)
        val week = Math.floorDiv(offset, 7L).toInt() + 1 + weekAdjust
        return if (week in 1..semester.totalWeeks) week else null
    }

    fun isSchoolDay(date: LocalDate): Boolean {
        if (!semester.weekendEnabled && date.dayOfWeek >= DayOfWeek.SATURDAY) return false
        return weekOf(date) != null
    }

    /** 某天全部课程，按上课时间排序 */
    fun classesOn(date: LocalDate): List<ScheduledClass> {
        val week = weekOf(date) ?: return emptyList()
        if (!isSchoolDay(date)) return emptyList()
        return byDay[date.dayOfWeek.value].orEmpty()
            .mapNotNull { course -> resolve(course, date, week) }
            .sortedWith(compareBy({ it.startMinutes }, { it.endMinutes }))
    }

    fun resolve(course: Course, date: LocalDate, week: Int): ScheduledClass? {
        if (!course.matches(week)) return null
        val span = semester.timeRange(course.startUnit, course.endUnit) ?: return null
        return ScheduledClass(
            course = course,
            date = date.toString(),
            week = week,
            dayOfWeek = date.dayOfWeek.value,
            startUnit = course.startUnit,
            endUnit = course.endUnit,
            startMinutes = span.first.start,
            endMinutes = span.second.end,
        )
    }

    fun current(now: LocalDateTime): ScheduledClass? =
        classesOn(now.toLocalDate()).firstOrNull {
            atMinute(now.toLocalDate(), it.startMinutes) <= now && now < atMinute(now.toLocalDate(), it.endMinutes)
        }

    /** 从 now 之后最近的 [count] 节课，跨天查找但不超出 [horizonDays] 天 */
    fun upcoming(now: LocalDateTime, count: Int = 6, horizonDays: Int = 4): List<ScheduledClass> {
        val out = ArrayList<ScheduledClass>(count)
        var day = now.toLocalDate()
        var cursor = now
        for (i in 0..horizonDays) {
            if (out.size >= count) break
            if (i > 0) {
                day = day.plusDays(1)
                cursor = day.atStartOfDay()
            }
            if (!isSchoolDay(day)) continue
            for (c in classesOn(day)) {
                if (atMinute(day, c.endMinutes) <= cursor) continue
                out += c
                if (out.size >= count) break
            }
        }
        return out
    }

    fun next(now: LocalDateTime, horizonDays: Int = 4): ScheduledClass? =
        upcoming(now, 1, horizonDays).firstOrNull()

    /** 与 [target] 同一天、且在其之后的课 */
    fun laterSameDay(target: ScheduledClass): List<ScheduledClass> =
        classesOn(parseDate(target.date)).filter { it.startMinutes >= target.endMinutes }

    fun dayBounds(date: LocalDate): Pair<ScheduledClass, ScheduledClass>? {
        val list = classesOn(date)
        return if (list.isEmpty()) null else list.first() to list.last()
    }

    fun atMinute(date: LocalDate, minutes: Int): LocalDateTime =
        date.atStartOfDay().plusMinutes(minutes.toLong())
}

fun parseDate(text: String): LocalDate = runCatching { LocalDate.parse(text) }.getOrDefault(LocalDate.now())

fun ScheduledClass.startAt(): LocalDateTime = ScheduleDateCache.at(date, startMinutes)
fun ScheduledClass.endAt(): LocalDateTime = ScheduleDateCache.at(date, endMinutes)

/** 避免为同一批计算反复解析日期字符串 */
private object ScheduleDateCache {
    fun at(day: String, minutes: Int): LocalDateTime =
        parseDate(day).atStartOfDay().plusMinutes(minutes.toLong())
}
