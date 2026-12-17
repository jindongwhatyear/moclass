package com.moning.kebiao.imports.sheet

/**
 * 读取层与解析层之间**唯一的契约**：一张已经读出来的二维表。
 *
 * 为什么要抽这一层（2026-10-08）：
 * 原来 `TemplateParser` 直接依赖 `Biff8Reader`，"读文件"和"解课表"焊死在一起，
 * 结果只认 Excel 97-2003。真实教务系统导出其实有三种常见东西：
 * 真 .xls（BIFF8）、.xlsx（ZIP + XML）、以及**后缀写着 .xls 但内容其实是网页表格**的 HTML。
 * 抽出 [SheetGrid] 之后三种格式各写一个 reader，模板解析一份代码通吃；
 * 诊断视图（P1）与可视化模板编辑器（P4）也能直接对着这张表工作。
 *
 * 约定：
 * - [cell] 越界一律返回空串，调用方不用自己判边界；
 * - **合并区域不复制值**：跨行合并的标签只有锚点那一格有值，和 BIFF8 reader 的行为看齐。
 *   横向复制会凭空造出别的星期的课（去重是按星期分组的，合并不掉），所以不做。
 *   [mergedCells] 只给诊断与可视化用，解析逻辑不读它。
 * - HTML 是例外：网页表格的 `rowspan` 在 reader 里向下展开了，理由见 [HtmlTableReader]。
 */
interface SheetGrid {

    /** 取单元格文本；行列越界或该格为空都返回 `""` */
    fun cell(row: Int, col: Int): String

    /** 有内容的单元格个数（判"什么都没读到"用） */
    val cellCount: Int

    /** 最后一个有内容的行号，空表为 -1 */
    val lastRow: Int

    /** 最后一个有内容的列号，空表为 -1 */
    val lastCol: Int

    /** 原始合并区域，每项 `[r1, r2, c1, c2]`（含端点）。仅诊断用 */
    val mergedCells: List<IntArray> get() = emptyList()
}

/**
 * 稀疏表实现的 [SheetGrid]，三个 reader 都往它里面塞。
 *
 * 键是 `(row shl 32) or col`：课表这类文件行列都很小，但用 Long 拼键比字符串键省内存也更快。
 */
class MapSheetGrid(
    private val cells: Map<Long, String>,
    override val mergedCells: List<IntArray> = emptyList(),
) : SheetGrid {

    override fun cell(row: Int, col: Int): String {
        if (row < 0 || col < 0) return ""
        return cells[key(row, col)].orEmpty()
    }

    override val cellCount: Int get() = cells.size

    override val lastRow: Int by lazy { cells.keys.maxOfOrNull { (it shr 32).toInt() } ?: -1 }

    override val lastCol: Int by lazy { cells.keys.maxOfOrNull { (it and 0xFFFFFFFFL).toInt() } ?: -1 }

    /** 供 reader 边读边写的可变版本 */
    class Builder {
        private val cells = LinkedHashMap<Long, String>()
        private val merges = ArrayList<IntArray>()

        fun put(row: Int, col: Int, text: String) {
            if (row < 0 || col < 0 || text.isEmpty()) return
            cells[key(row, col)] = text
        }

        fun merge(r1: Int, r2: Int, c1: Int, c2: Int) {
            merges.add(intArrayOf(r1, r2, c1, c2))
        }

        fun build(): MapSheetGrid = MapSheetGrid(cells, merges)
    }

    companion object {
        fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)
    }
}

/**
 * 铺开成矩形二维表（行列都补到 [SheetGrid.lastRow]/[SheetGrid.lastCol]），
 * 空表返回空 List。给诊断视图和可视化模板编辑器用。
 */
fun SheetGrid.toRows(): List<List<String>> {
    if (lastRow < 0) return emptyList()
    return (0..lastRow).map { r -> (0..maxOf(lastCol, 0)).map { c -> cell(r, c) } }
}
