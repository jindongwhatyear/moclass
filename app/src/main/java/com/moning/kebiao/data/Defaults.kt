package com.moning.kebiao.data

import com.moning.kebiao.data.model.Period
import com.moning.kebiao.data.model.Semester
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 默认作息：上午 8:00 起、下午 14:00 起、晚自习 19:00 起，每节 45 分钟，两节课后 30 分钟大课间 */
fun generateDefaultPeriods(morning: Int, afternoon: Int, evening: Int): List<Period> {
    val out = ArrayList<Period>(morning + afternoon + evening)
    out += block(8 * 60, morning)
    out += block(14 * 60, afternoon)
    if (evening > 0) out += block(19 * 60, evening)
    return out
}

/** 上午 / 下午 / 晚上各自的起始时刻，与 [generateDefaultPeriods] 保持一致 —— 重排时间也用它当锚点 */
const val MORNING_START_MINUTES = 8 * 60
const val AFTERNOON_START_MINUTES = 14 * 60
const val EVENING_START_MINUTES = 19 * 60

/**
 * 按「起点 + 每节时长 + 课间休息」铺出每节课的时间 —— 「按上面的设置重排时间」就是调它。
 *
 * 与 [generateDefaultPeriods] 的区别：这里是**均匀课间**（不保留"两节课后大课间"那个特例），
 * 因为用户既然手填了"课间 10 分钟"，就该老老实实每节之间都留 10 分钟，而不是偷偷插一个 30 分钟。
 * 想要大课间的人，重排之后自己点某一节改掉即可（改完不会被再冲掉，除非再按一次重排）。
 */
fun layoutPeriods(
    morning: Int,
    afternoon: Int,
    evening: Int,
    lessonMinutes: Int,
    hasBreak: Boolean,
    breakMinutes: Int,
): List<Period> {
    val lesson = lessonMinutes.coerceIn(5, 180)
    val gap = if (hasBreak) breakMinutes.coerceIn(0, 60) else 0
    val out = ArrayList<Period>(morning + afternoon + evening)
    out += layBlock(MORNING_START_MINUTES, morning, lesson, gap)
    out += layBlock(AFTERNOON_START_MINUTES, afternoon, lesson, gap)
    if (evening > 0) out += layBlock(EVENING_START_MINUTES, evening, lesson, gap)
    return out
}

private fun layBlock(startMinutes: Int, count: Int, lesson: Int, gap: Int): List<Period> {
    val list = ArrayList<Period>(count)
    var cursor = startMinutes
    repeat(count.coerceAtLeast(0)) {
        list += Period(cursor, cursor + lesson)
        cursor += lesson + gap
    }
    return list
}

/**
 * 从现有作息反推「每节时长」与「课间休息」——迁移时用。
 *
 * 做法：时长取出现次数最多的那个（end − start）；课间取相邻两节之间**出现次数最多**的间隔。
 * 这样即使有"两节课后 30 分钟大课间"的特例，也只会挑出最常见的 10 分钟，而不是被 30 带偏。
 *
 * @return `(每节时长, 有课间, 课间分钟)`；列表为空时给默认 45 / 有课间 / 10
 */
fun inferLessonAndBreak(periods: List<Period>): Triple<Int, Boolean, Int> {
    if (periods.isEmpty()) return Triple(45, true, 10)
    val lesson = periods.map { it.end - it.start }.filter { it > 0 }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 45
    val gaps = periods.zipWithNext { a, b -> b.start - a.end }.filter { it >= 0 }
    val gap = gaps.filter { it > 0 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
    return Triple(lesson.coerceIn(5, 180), gap > 0, gap.coerceIn(0, 60))
}

private val periodsJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** 作息列表 → JSON（全局设置里以字符串存，和 `SemesterEntity.periodsJson` 同一种形状） */
fun encodePeriods(list: List<Period>): String =
    runCatching { periodsJson.encodeToString(ListSerializer(Period.serializer()), list) }.getOrDefault("")

/** JSON → 作息列表；**任何异常都返回空列表**，由调用方兜底（踩过坏 JSON 让 App 启动即崩） */
fun decodePeriods(text: String): List<Period> {
    if (text.isBlank()) return emptyList()
    return runCatching {
        periodsJson.decodeFromString(ListSerializer(Period.serializer()), text)
    }.getOrDefault(emptyList())
}

private fun block(startMinutes: Int, count: Int): List<Period> {
    val list = ArrayList<Period>(count)
    var cursor = startMinutes
    repeat(count) { i ->
        val end = cursor + 45
        list += Period(cursor, end)
        val longBreak = i == 1
        cursor = end + if (longBreak) 30 else 10
    }
    return list
}

/**
 * 调整上/下/晚节数时尽量保留原时间：某一半天节数没变就整段沿用，变了的那段用默认作息重建。
 */
fun resizePeriods(
    old: List<Period>,
    oldMorning: Int,
    oldAfternoon: Int,
    oldEvening: Int,
    morning: Int,
    afternoon: Int,
    evening: Int,
): List<Period> {
    val morningSlice = if (morning == oldMorning) old.take(morning) else block(8 * 60, morning)
    val afternoonSlice = if (afternoon == oldAfternoon)
        old.drop(oldMorning).take(afternoon) else block(14 * 60, afternoon)
    val eveningSlice = if (evening == oldEvening)
        old.drop(oldMorning + oldAfternoon).take(evening) else block(19 * 60, evening)
    return (morningSlice + afternoonSlice + eveningSlice).map {
        it.copy(start = it.start.coerceIn(0, 23 * 60 + 55), end = it.end.coerceIn(1, 23 * 60 + 59))
    }
}

/** 新建时把「本周一」当作第 1 周周一，用户可在设置里改开学日期 */
fun defaultSemester(name: String = "本学期"): Semester {
    val monday = LocalDate.now().minusDays(LocalDate.now().dayOfWeek.value - 1L)
    return Semester(
        name = name,
        startDate = monday.toString(),
        totalWeeks = 20,
        morningCount = 4,
        afternoonCount = 4,
        eveningCount = 2,
        weekendEnabled = false,
        periods = generateDefaultPeriods(4, 4, 2),
    )
}
