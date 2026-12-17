package com.moning.kebiao.schedule

import com.moning.kebiao.data.model.ScheduledClass
import java.time.LocalDate

/** 一段"应当处于免打扰"的连续时间 */
data class DndSegment(
    val date: LocalDate,
    val startMinutes: Int,
    val endMinutes: Int,
) {
    /** 同一节课重复排布时用日期+起点做稳定标识 */
    val key: String get() = "$date-$startMinutes-$endMinutes"

    fun contains(minutesOfDay: Int): Boolean = minutesOfDay in startMinutes until endMinutes
}

/**
 * 把某天的课程切成免打扰区间：**一门课一段**。
 *
 * 2026-10-13 改（用户要求"把课间这个概念去掉"）。
 *
 * 以前是按空隙合并：间隔小于阈值的空隙（课间）不打断免打扰。结果只要相邻两节之间
 * 被判成"课间"，下课后免打扰和状态栏倒计时就都继续挂着 ——
 * 真机上下午四节连成了 14:00-17:40 一整段，15:40 下课既不恢复通知也不解除勿扰。
 *
 * 现在的规矩：
 *  * 每门课各自一段，区间就是它占的**第一节开始 → 最后一节结束**；
 *    所以一门横跨两节小课的大课，终点自然是后一节小课的下课时间。
 *  * 只有"相接或重叠"（gap ≤ 0）才合并 —— 那不是课间，是同一段时间被排了两次。
 */
fun buildDndSegments(classes: List<ScheduledClass>): List<DndSegment> = classes
    .groupBy { parseDate(it.date) }
    .toSortedMap()
    .flatMap { (date, list) ->
        list.sortedBy { it.startMinutes }
            .fold(mutableListOf<DndSegment>()) { acc, clazz ->
                val last = acc.lastOrNull()
                // 只处理"同一段时间被重复排"的情况；真正的空隙（课间）一律断开
                val gap = clazz.startMinutes - (last?.endMinutes ?: Int.MAX_VALUE)
                if (last != null && gap <= 0) {
                    acc[acc.lastIndex] = last.copy(endMinutes = maxOf(last.endMinutes, clazz.endMinutes))
                } else {
                    acc += DndSegment(date, clazz.startMinutes, clazz.endMinutes)
                }
                acc
            }
    }

/** 当前时刻落在哪个免打扰区间里 */
fun DndSegment?.covering(date: LocalDate, minutesOfDay: Int): DndSegment? =
    this?.takeIf { it.date == date && it.contains(minutesOfDay) }
