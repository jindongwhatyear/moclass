package com.moning.kebiao.imports.template

import com.moning.kebiao.imports.ImportedTimetable

/** 一条数据行的诊断：模板在这一行的 A 列认到的大节标签 */
data class SectionDiag(
    val row: Int,
    val text: String,
    val units: List<Int>,
    val start: Int?,
    val end: Int?,
)

/**
 * 一次解析的「体检报告」。
 *
 * 存在的理由：模板不匹配时只报一句"没有解析到任何课程"没法排查 ——
 * 用户既不知道 App 读到的到底是什么，也不知道模板认为表头在哪一行。
 * 有了这份报告，界面就能把**原始表格**和**模板的目标位置**并排摊开，
 * 用户自己就能看出"星期表头在第 3 行，模板却指向第 2 行"。
 *
 * [timetable] 为 null 表示这次没解出课表，原因在 [error]。
 */
data class ParseDiagnosis(
    val templateId: String,
    val templateName: String,
    /** 模板认为标题（学校/姓名）在第几行，以及那一行第 0 列的真实内容 */
    val titleRow: Int,
    val titleText: String,
    val titleMatched: Boolean,
    /** 模板认为学期/班级等信息在第几行，以及真实内容 */
    val metaRow: Int,
    val metaText: String,
    /** 模板认为星期表头在第几行；[dayHeader] 是那一行的真实内容，[dayColumns] 是认出星期的那几列 */
    val dayHeaderRow: Int,
    val dayHeader: Map<Int, String>,
    val dayColumns: Map<Int, String>,
    /** 大节标签列 */
    val majorLabelColumn: Int,
    /** 模板配置的数据行范围（`dataRowTo < 0` 表示自动探测），[lastRowScanned] 是实际扫到的最后一行 */
    val dataRowFrom: Int,
    val dataRowTo: Int,
    val lastRowScanned: Int,
    val sections: List<SectionDiag>,
    /** 解出课程的格子 `(row, col)`（0 起）—— 可视化模板编辑器拿它高亮 */
    val courseCells: Set<Pair<Int, Int>> = emptySet(),
    /** 从单元格里切出来的课程块总数（切出多少块 vs 最终解出几门课，能看出是没切对还是没解析对） */
    val blocks: Int,
    val timetable: ImportedTimetable?,
    val error: String?,
) {
    val ok: Boolean get() = timetable != null

    val courseCount: Int get() = timetable?.let { it.courses.size } ?: 0
}
