package com.moning.kebiao.data.model

import kotlinx.serialization.Serializable

/** 一节课的起止时间，单位为「当天零点起的分钟数」 */
@Serializable
data class Period(
    val start: Int,
    val end: Int,
)

enum class DayPart {
    MORNING, AFTERNOON, EVENING,
}

/** 周次类型：全周 / 单周 / 双周 */
enum class WeekParity {
    ALL, ODD, EVEN;

    fun matches(week: Int): Boolean = when (this) {
        ALL -> true
        ODD -> week % 2 == 1
        EVEN -> week % 2 == 0
    }

    val label: String
        get() = when (this) {
            ALL -> "全周"
            ODD -> "单周"
            EVEN -> "双周"
        }
}

/**
 * 课程模板。实际某天某周是否上课由 [matches] 决定。
 * 节次索引从 1 开始，指向 SemesterEntity.resolvedPeriods() 的下标 (index-1)。
 */
data class Course(
    val id: Long = 0,
    val semesterId: Long,
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int,
    val startUnit: Int,
    val endUnit: Int,
    val startWeek: Int = 1,
    val endWeek: Int = 20,
    val parity: WeekParity = WeekParity.ALL,
    val colorIndex: Int = 0,
    val note: String = "",
    /** 为空时用全局提前量 */
    val leadMinutes: Int? = null,
    /**
     * 精确周次集合的位掩码：第 n 周对应第 (n-1) 位。
     *
     * 为什么需要它：`startWeek..endWeek` + [parity] 只能表达"连续区间"或"整段单/双周"，
     * 无法表达"去掉第 6 周"这种任意子集。掩码是权威来源，
     * `startWeek/endWeek/parity` 由掩码推导出来（供展示与兼容）。
     *
     * 掩码语义：
     * - `-1`（[WEEKS_UNSET]）表示**未设置**，回退到 `startWeek..endWeek + parity` 的旧判定
     *   （老数据 / 从没动过周次选择器的课）
     * - `0` 表示**明确选了 0 周**（用户把周次全清空了）
     * - 其它值：第 n 周对应第 (n-1) 位
     */
    val weeksMask: Int = WEEKS_UNSET,
) {
    /** 这门课在第 [week] 周是否上课 */
    fun matches(week: Int): Boolean {
        if (weeksMask != WEEKS_UNSET) {
            if (week !in 1..31) return false
            return (weeksMask ushr (week - 1)) and 1 == 1
        }
        return week in startWeek..endWeek && parity.matches(week)
    }

    fun leadOrDefault(fallback: Int): Int = leadMinutes ?: fallback

    companion object {
        /**
         * `weeksMask` 的"未设置"哨兵。
         *
         * 用它而不是 0，是因为必须区分"从没设过"（走旧的区间+单双周判定）
         * 与"用户明确清空了所有周"（0 周，永远不上）。
         */
        const val WEEKS_UNSET = -1

        /** 把周次集合编成位掩码 */
        fun encodeWeeks(weeks: Collection<Int>): Int =
            weeks.filter { it in 1..31 }.fold(0) { acc, w -> acc or (1 shl (w - 1)) }

        /** 从位掩码解出周次列表 */
        fun decodeWeeks(mask: Int): List<Int> =
            if (mask <= 0) emptyList() else (1..31).filter { (mask ushr (it - 1)) and 1 == 1 }

        /**
         * 掩码是否恰好等价于"整段单周/双周"。
         * 仅用于展示更友好的标签；不改变判定。
         */
        fun parityOf(mask: Int): WeekParity {
            val weeks = decodeWeeks(mask)
            if (weeks.size <= 1) return WeekParity.ALL
            val gaps = weeks.zipWithNext { a, b -> b - a }
            if (gaps.all { it == 2 }) {
                return if (weeks.first() % 2 == 1) WeekParity.ODD else WeekParity.EVEN
            }
            return WeekParity.ALL
        }
    }
}

data class Semester(
    val id: Long = 0,
    val name: String,
    /** 用户选择的开学日期，所在周的周一即第 1 周周一 */
    val startDate: String,
    val totalWeeks: Int = 20,
    val morningCount: Int = 4,
    val afternoonCount: Int = 4,
    val eveningCount: Int = 2,
    val weekendEnabled: Boolean = false,
    val periods: List<Period> = emptyList(),
    val archived: Boolean = false,
) {
    val totalUnits: Int get() = morningCount + afternoonCount + eveningCount

    fun partOf(unit: Int): DayPart = when {
        unit <= morningCount -> DayPart.MORNING
        unit <= morningCount + afternoonCount -> DayPart.AFTERNOON
        else -> DayPart.EVENING
    }

    /** 节次区间 from..to 的实际上课时间 */
    fun timeRange(from: Int, to: Int): Pair<Period, Period>? {
        val a = periods.getOrNull(from - 1) ?: return null
        val b = periods.getOrNull(to - 1) ?: return null
        return a to b
    }
}

/** 课表上一节已排定的课（模板 + 具体日期解析后的结果） */
data class ScheduledClass(
    val course: Course,
    val date: String,
    val week: Int,
    val dayOfWeek: Int,
    val startUnit: Int,
    val endUnit: Int,
    val startMinutes: Int,
    val endMinutes: Int,
) {
    val title: String get() = course.name
    val location: String get() = course.location
}
