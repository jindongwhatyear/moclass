package com.moning.kebiao.ui.importer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moning.kebiao.imports.sheet.MapSheetGrid
import com.moning.kebiao.imports.sheet.SheetGrid
import com.moning.kebiao.imports.sheet.toRows
import com.moning.kebiao.imports.template.ImportTemplate
import com.moning.kebiao.imports.template.TemplateParser
import com.moning.kebiao.imports.template.TemplateStore
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine

/** 诊断表格的列宽 / 最多铺几行 */
internal val TUNER_ROW_HEAD_WIDTH = 34.dp
internal val TUNER_COL_WIDTH = 104.dp

/** 一个格子被"认到"的角色，决定高亮颜色 */
internal enum class CellMark { COURSE, TITLE, META, DAY_HEADER, DAY_COLUMN, MAJOR_COLUMN }

/**
 * 模板在网格上"认到"的位置。
 *
 * 可视化模板编辑器的核心就是它：改一个字段 → 重新解析 → 换一组标记 →
 * 用户立刻在原始表格上看到"模板现在指的是这里"。
 */
internal class SheetMarks(
    val titleRow: Int,
    val metaRow: Int,
    val dayHeaderRow: Int,
    val dayColumns: Set<Int>,
    val majorColumn: Int,
    val dataFrom: Int,
    val lastRow: Int,
    val courseCells: Set<Long>,
) {
    fun markOf(row: Int, col: Int): CellMark? {
        if (MapSheetGrid.key(row, col) in courseCells) return CellMark.COURSE
        return when {
            row == titleRow -> CellMark.TITLE
            row == metaRow -> CellMark.META
            row == dayHeaderRow && col in dayColumns -> CellMark.DAY_HEADER
            col in dayColumns && row in dataFrom..lastRow -> CellMark.DAY_COLUMN
            col == majorColumn && row in dataFrom..lastRow -> CellMark.MAJOR_COLUMN
            else -> null
        }
    }

    fun isMarkedRow(row: Int): Boolean = row == titleRow || row == metaRow || row == dayHeaderRow
}

private fun markBackground(mark: CellMark?): Color = when (mark) {
    CellMark.COURSE -> Color(0x335B8DEF)
    CellMark.TITLE, CellMark.META -> Color(0x33E0803C)
    CellMark.DAY_HEADER -> Color(0x335B8DEF)
    CellMark.DAY_COLUMN -> Color(0x1A5B8DEF)
    CellMark.MAJOR_COLUMN -> Color(0x1A3FAE7A)
    null -> Color.Transparent
}

private fun markOutline(mark: CellMark?, outlineVariant: Color, primary: Color): Color = when (mark) {
    CellMark.COURSE -> primary
    CellMark.TITLE, CellMark.META, CellMark.DAY_HEADER -> outlineVariant
    else -> outlineVariant
}

/**
 * 把 [SheetGrid] 铺成可横向滚动的表格；[marks] 非空时把模板认到的行列/格子高亮出来。
 *
 * 体检报告（P1）与可视化模板编辑器（P4）共用这一个实现 ——
 * 两处各画一份表格，早晚会画得不一样。
 */
@Composable
internal fun SheetTableView(grid: SheetGrid, marks: SheetMarks?, maxRows: Int = 60) {
    val rows = remember(grid) { grid.toRows().take(maxRows) }
    val scroll = rememberScrollState()
    val columns = rows.maxOfOrNull { it.size } ?: 0
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) {
        Column {
            Row {
                TunerHeaderCell("")
                repeat(columns) { c ->
                    TunerHeaderCell(columnName(c), bold = marks?.dayColumns?.contains(c) == true)
                }
            }
            rows.forEachIndexed { r, cells ->
                Row(verticalAlignment = Alignment.Top) {
                    TunerHeaderCell("${r + 1}", bold = marks?.isMarkedRow(r) == true)
                    repeat(columns) { c ->
                        val text = cells.getOrNull(c).orEmpty()
                        val mark = marks?.markOf(r, c)
                        Text(
                            text.ifBlank { "·" },
                            Modifier
                                .width(TUNER_COL_WIDTH)
                                .heightIn(min = 34.dp)
                                .background(markBackground(mark))
                                .border(
                                    width = if (mark == CellMark.COURSE) 1.5.dp else 0.5.dp,
                                    color = markOutline(mark, outlineVariant, primary),
                                )
                                .padding(4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (mark == CellMark.COURSE) FontWeight.Medium else FontWeight.Normal,
                            color = if (text.isBlank()) MaterialTheme.colorScheme.outline
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TunerHeaderCell(text: String, bold: Boolean = false) {
    Text(
        text,
        Modifier.width(TUNER_ROW_HEAD_WIDTH).padding(4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 列号 → Excel 列名（0 → A，27 → AB） */
internal fun columnName(index: Int): String {
    if (index < 0) return "?"
    var i = index
    val sb = StringBuilder()
    while (true) {
        sb.append('A' + i % 26)
        i = i / 26 - 1
        if (i < 0) break
    }
    return sb.reverse().toString()
}

/** `fieldOrder` 里能选的含义 */
private val FIELD_MEANINGS = listOf("name", "teacher", "weeks", "units", "location", "ignore", "ignoreBefore")

private fun meaningLabel(v: String): String = when (v) {
    "name" -> "课程名"
    "teacher" -> "教师"
    "weeks" -> "周次"
    "units" -> "节次"
    "location" -> "地点"
    "ignore" -> "忽略"
    "ignoreBefore" -> "从这里丢掉"
    else -> v
}

/**
 * 可视化模板编辑器。
 *
 * 存在的理由：模板是 JSON，改一个 `dayHeaderRow` 要"改 JSON → 回导入页 → 选文件 → 看预览"，
 * 一轮三十秒；而且文档还得教用户"故意留个错"来确认模板生效了。
 * 这里把它变成：**改动 → 立刻在原始表格上看到高亮挪到哪了**。
 *
 * 只覆盖最常调错的那几个字段（行号、列、每行含义）；正则在「导入模板」页的 JSON 里改。
 */
@Composable
internal fun TemplateTuner(
    grid: SheetGrid,
    initial: ImportTemplate,
    store: TemplateStore,
    onClose: () -> Unit,
    onSaved: (ImportTemplate) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(initial.displayName + "（改）") }
    var saveError by remember { mutableStateOf("") }

    val diag = remember(draft, grid) { TemplateParser.diagnose(grid, draft) }
    val marks = remember(diag) {
        SheetMarks(
            titleRow = diag.titleRow,
            metaRow = diag.metaRow,
            dayHeaderRow = diag.dayHeaderRow,
            dayColumns = diag.dayColumns.keys,
            majorColumn = diag.majorLabelColumn,
            dataFrom = diag.dataRowFrom,
            lastRow = diag.lastRowScanned,
            courseCells = diag.courseCells.map { MapSheetGrid.key(it.first, it.second) }.toSet(),
        )
    }
    val maxRow = maxOf(grid.lastRow, 0)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 8.dp),
    ) {
        SectionCard("实时预览") {
            Text(
                "改下面任何一项，这里立刻重新解析，原始表格上的高亮也会跟着动。",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InfoRow("识别到", if (diag.ok) "${diag.courseCount} 门课程" else "0 门")
            if (diag.error != null) InfoRow("问题", diag.error)
            if (diag.dayColumns.isEmpty()) {
                InfoRow("星期表头", "一列都没认出来")
            } else {
                InfoRow(
                    "星期表头",
                    diag.dayColumns.entries.joinToString("，") { "${columnName(it.key)}=${it.value}" },
                )
            }
            InfoRow("切出课程块", "${diag.blocks} 块")
        }

        SectionCard("模板指向的行列") {
            TunerRowStepper(
                label = "标题行",
                value = draft.title.titleRow,
                max = maxRow,
                onChange = { draft = draft.copy(title = draft.title.copy(titleRow = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "信息行",
                value = draft.title.metaRow,
                max = maxRow,
                onChange = { draft = draft.copy(title = draft.title.copy(metaRow = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "星期表头行",
                value = draft.layout.dayHeaderRow,
                max = maxRow,
                onChange = { draft = draft.copy(layout = draft.layout.copy(dayHeaderRow = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "数据起始行",
                value = draft.layout.dataRowFrom,
                max = maxRow,
                onChange = { draft = draft.copy(layout = draft.layout.copy(dataRowFrom = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "大节标签列",
                value = draft.layout.majorLabelColumn,
                max = maxOf(grid.lastCol, 0),
                onChange = { draft = draft.copy(layout = draft.layout.copy(majorLabelColumn = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "星期起始列",
                value = draft.layout.dayColumnFrom,
                max = maxOf(grid.lastCol, 0),
                onChange = { draft = draft.copy(layout = draft.layout.copy(dayColumnFrom = it)) },
            )
            SectionLine()
            TunerRowStepper(
                label = "星期结束列",
                value = draft.layout.dayColumnTo,
                max = maxOf(grid.lastCol, 0),
                onChange = { draft = draft.copy(layout = draft.layout.copy(dayColumnTo = it)) },
            )
        }

        SectionCard("每行的含义") {
            Text(
                "格子里的第几行是什么，按行号对齐；项数要和「每门课的实际行数」一致。",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            draft.cell.fieldOrder.forEachIndexed { i, v ->
                if (i > 0) SectionLine()
                FieldMeaningRow(
                    index = i,
                    value = v,
                    onChange = { nv ->
                        val list = draft.cell.fieldOrder.toMutableList()
                        list[i] = nv
                        draft = draft.copy(cell = draft.cell.copy(fieldOrder = list))
                    },
                )
            }
        }

        SectionCard("套用到哪个模板") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("新模板名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            Text(
                "内置模板是只读的，所以改动只能另存为一份新模板（id 自动生成），" +
                    "保存后会自动切过去重新识别这份文件。",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (saveError.isNotBlank()) {
                Text(
                    saveError,
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { draft = initial; name = initial.displayName + "（改）"; saveError = "" },
                    modifier = Modifier.weight(1f),
                ) { Text("还原") }
                Button(
                    onClick = {
                        val t = draft.copy(
                            id = "custom-" + System.currentTimeMillis().toString(36),
                            displayName = name.ifBlank { "未命名模板" },
                            author = "我自己",
                            note = "用「调模板」基于「${initial.displayName}」调的",
                        )
                        store.save(t)
                            .onSuccess { onSaved(t) }
                            .onFailure { saveError = it.message ?: "保存失败" }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("另存为新模板") }
            }
        }

        SectionCard("读到的原始表格（高亮 = 模板现在认到的位置）") {
            Text(
                "橙底 = 标题/信息行；蓝底 = 星期表头/星期列；绿底 = 大节标签列；" +
                    "蓝框加粗 = 这里解出了课程。",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SheetTableView(grid, marks)
        }

        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("返回导入") }
        }
    }
}

/** 行号/列号用 1 起显示（用户看表格里的行号就是这么数的），存回去时再 -1 */
@Composable
private fun TunerRowStepper(label: String, value: Int, max: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = { onChange((value - 1).coerceIn(0, max)) }, enabled = value > 0) { Text("−") }
        Text(
            "${value + 1}",
            Modifier.width(44.dp),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
        TextButton(onClick = { onChange((value + 1).coerceIn(0, max)) }, enabled = value < max) { Text("+") }
    }
}

@Composable
private fun FieldMeaningRow(index: Int, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("第 ${index + 1} 行", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = { open = true }) { Text(meaningLabel(value)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            FIELD_MEANINGS.forEach { m ->
                DropdownMenuItem(
                    text = { Text("${meaningLabel(m)}（$m）") },
                    onClick = { onChange(m); open = false },
                )
            }
        }
    }
}
