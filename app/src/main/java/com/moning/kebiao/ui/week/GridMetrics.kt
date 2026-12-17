package com.moning.kebiao.ui.week

/**
 * 课表网格的尺寸计算。
 *
 * 为什么抽成纯 Kotlin（不碰 Compose）：格高怎么取、课名能占几行，以前埋在两三个 `when` 里，
 * 只能靠肉眼在真机上试；抽出来之后能单测（见 `GridMetricsTest`），改动时不怕把地点挤出格子。
 */
object GridMetrics {

    /** 格高可调范围（dp）。40 是「课名一行 + 地点一行」还能塞下的下限 */
    const val MIN_ROW_HEIGHT_DP = 40
    const val MAX_ROW_HEIGHT_DP = 160

    /** 课名最多画几行：再多就成一堵字墙，也会挤掉地点 */
    const val MAX_NAME_LINES = 3

    /** 估算「屏上能留给课表的高度」时要扣掉：状态栏 + 标题栏 + 星期表头 + FAB 余量 */
    private const val CHROME_DP = 210

    /**
     * 行高估算系数：字号 × 1.45（`sp.toDp()` 已含用户 fontScale）。
     * 故意估大一点 —— 宁可少画一行，也不能让文字溢出格子（Box 默认不裁剪）。
     */
    const val LINE_HEIGHT_FACTOR = 1.45f

    /** 自动格高：节数越多越紧，保证 12 节课也能一屏看到大半 */
    fun autoRowHeightDp(units: Int): Int = when {
        units <= 6 -> 72
        units <= 8 -> 62
        units <= 10 -> 55
        units <= 12 -> 50
        else -> 46
    }

    /** 实际使用的格高：手动值优先（<= 0 表示自动） */
    fun rowHeightDp(units: Int, manualDp: Int): Int =
        if (manualDp > 0) manualDp.coerceIn(MIN_ROW_HEIGHT_DP, MAX_ROW_HEIGHT_DP) else autoRowHeightDp(units)

    /**
     * 建议格高：把 [units] 行大致铺满一屏。
     *
     * 课少的学期（比如一天就四节大课）自动值会偏紧、下面留一大片空白，
     * 这里按屏幕高度给一个"铺满"的数值让用户一键采用。
     */
    fun suggestedRowHeightDp(screenHeightDp: Int, units: Int): Int =
        ((screenHeightDp - CHROME_DP) / units.coerceAtLeast(1))
            .coerceIn(MIN_ROW_HEIGHT_DP, MAX_ROW_HEIGHT_DP)

    /** 课名字号：格子越高字越大（手动调高格高时不会显得空） */
    fun nameFontSp(rowHeightDp: Int): Float = when {
        rowHeightDp >= 100 -> 15f
        rowHeightDp >= 84 -> 14f
        rowHeightDp >= 68 -> 13f
        rowHeightDp >= 54 -> 12f
        rowHeightDp >= 46 -> 11f
        else -> 10f
    }

    fun locationFontSp(rowHeightDp: Int): Float = when {
        rowHeightDp >= 84 -> 11f
        rowHeightDp >= 54 -> 10f
        else -> 9f
    }

    /** 一行文字实际占的高度（dp） */
    fun lineDp(fontSp: Float): Float = fontSp * LINE_HEIGHT_FACTOR

    /** 块内可用高度 = 格高 × 跨节数 − 3dp 块体余量 − Column 上下 padding（各 4dp） */
    fun contentHeightDp(rowHeightDp: Int, span: Int): Float =
        rowHeightDp * span.coerceAtLeast(1) - 3f - 8f

    /** 放得下「课名一行 + 地点一行」才画地点 */
    fun showLocation(contentHeightDp: Float, nameFontSp: Float, locationFontSp: Float): Boolean =
        contentHeightDp >= lineDp(nameFontSp) + lineDp(locationFontSp)

    /**
     * 课名最多画几行。
     *
     * ⚠️ 顺序不能反：**先给地点留一行**，剩下的高度才归课名 ——
     * 用户的要求是"名字长可以换行，但不能把上课地点挤掉"。
     */
    fun nameMaxLines(
        contentHeightDp: Float,
        showLocation: Boolean,
        nameFontSp: Float,
        locationFontSp: Float,
    ): Int {
        val location = if (showLocation) lineDp(locationFontSp) else 0f
        val budget = contentHeightDp - location
        val line = lineDp(nameFontSp)
        if (budget <= 0f || line <= 0f) return 1
        return (budget / line).toInt().coerceIn(1, MAX_NAME_LINES)
    }
}
