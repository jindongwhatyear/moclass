package com.moning.kebiao.imports.template

import com.moning.kebiao.imports.ImportedParity

/**
 * 周次解析结果。
 *
 * [all] 保留完整周次列表，是为了：
 * - 跨大节重复的同一节课做去重 key（不能只用 start/end，否则断档写法不同的两块会被误合并）
 * - 检测断档并向用户告警
 */
data class ParsedWeeks(
    val start: Int,
    val end: Int,
    val parity: ImportedParity,
    val all: List<Int>,
) {
    /** 相邻周次间隔不为 1 的位置数量（>0 说明周次中间有断档） */
    val gapCount: Int get() = all.zipWithNext { a, b -> b - a }.count { it != 1 }

    /** 是否连续无断档 */
    val isContiguous: Boolean get() = gapCount == 0
}
