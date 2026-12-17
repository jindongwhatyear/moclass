package com.moning.kebiao.imports.template

import com.moning.kebiao.imports.ImportException
import com.moning.kebiao.imports.ImportedCourse
import com.moning.kebiao.imports.ImportedParity
import com.moning.kebiao.imports.ImportedPeriod
import com.moning.kebiao.imports.ImportedTimetable
import com.moning.kebiao.imports.sheet.SheetGrid
import com.moning.kebiao.imports.sheet.SheetSource

/**
 * **通用**教务课表解析引擎：完全由 [ImportTemplate] 驱动，不含任何学校特有逻辑。
 *
 * 输入是一张已经读出来的 [SheetGrid]（或文件的字节流，交给 [SheetSource] 嗅探）+ 一份模板，
 * 输出与 App 解耦的 [ImportedTimetable]。
 * 接入新学校 = 写一份模板 JSON，只要课表是「星期 × 大节」的二维表就不必改这里的代码。
 */
object TemplateParser {

    /**
     * 诊断输出。默认关闭；排查"为什么这门课没解出来"时置 true，
     * 会输出每一行的解析轨迹（**包含课表内容，别在正式环境打开**）。
     */
    @Volatile
    var debugTrace: Boolean = false

    private val trace = StringBuilder()

    private fun t(msg: String) {
        if (debugTrace) trace.appendLine(msg)
    }

    /** 取出并清空诊断轨迹 */
    fun takeTrace(): String {
        val s = trace.toString()
        trace.setLength(0)
        return s
    }

    /**
     * 打开文件并解析。文件格式由 [SheetSource] 嗅探：真 .xls、.xlsx、以及后缀写着 .xls
     * 但内容是网页表格的，都从这条口子进来。
     */
    fun parse(fileName: String, bytes: ByteArray, template: ImportTemplate): ImportedTimetable =
        parseGrid(SheetSource.open(fileName, bytes), template)

    /**
     * 直接拿一张已经读出来的网格解析。
     * 诊断视图与可视化模板编辑器会复用这条路径，免得"换个模板再试一次"反复解压/解容器。
     */
    fun parseGrid(grid: SheetGrid, template: ImportTemplate): ImportedTimetable = parseInto(grid, template, null)

    /**
     * 解析并返回「体检报告」，**不抛异常**。
     *
     * 模板不匹配是常态（用户拿着别的学校的文件、模板哪天写错了），不是异常路径：
     * 界面要能在失败时把原始表格和模板的目标位置一起摊开给用户看。
     */
    fun diagnose(grid: SheetGrid, template: ImportTemplate): ParseDiagnosis {
        val d = Diag()
        val failure = try {
            parseInto(grid, template, d)
            null
        } catch (e: Exception) {
            (e as? ImportException)?.message ?: e.message ?: "解析失败"
        }
        if (failure != null) scanSectionsOnly(grid, template, d)
        return ParseDiagnosis(
            templateId = template.id,
            templateName = template.displayName,
            titleRow = template.title.titleRow,
            titleText = d.titleText,
            titleMatched = d.titleMatched,
            metaRow = template.title.metaRow,
            metaText = d.metaText,
            dayHeaderRow = template.layout.dayHeaderRow,
            dayHeader = d.dayHeader,
            dayColumns = d.dayColumns,
            majorLabelColumn = template.layout.majorLabelColumn,
            dataRowFrom = template.layout.dataRowFrom,
            dataRowTo = template.layout.dataRowTo,
            lastRowScanned = d.lastRow,
            sections = d.sections.toList(),
            courseCells = d.courseCells.toSet(),
            blocks = d.blocks,
            timetable = d.timetable,
            error = failure,
        )
    }

    /** 诊断收集器。正常解析传 null，两条路径共用同一段解析代码，不会各自漂移。 */
    private class Diag {
        var titleText = ""
        var metaText = ""
        var titleMatched = false
        var lastRow = -1
        var blocks = 0
        var timetable: ImportedTimetable? = null
        /** 解出课程的格子 (row, col) —— 可视化模板编辑器靠它高亮"模板认得的位置" */
        val courseCells = LinkedHashSet<Pair<Int, Int>>()
        val dayHeader = LinkedHashMap<Int, String>()
        val dayColumns = LinkedHashMap<Int, String>()
        val sections = ArrayList<SectionDiag>()
    }

    /** 把 A 列一行文本按模板的大节规则解析出来；不是大节行返回 null */
    private fun sectionDiag(row: Int, label: String, layout: LayoutRule): SectionDiag? {
        val m = regexOrNull(layout.majorLabelPattern)?.find(label) ?: return null
        val units = m.groupValues.getOrNull(1).orEmpty()
            .split(layout.unitListSeparator)
            .mapNotNull { it.trim().toIntOrNull() }
            // 上限 30：真实的节号不可能更大。不加这道保险，一旦模板/数据异常
            // 会补出几百个节次（踩过：periods 变成 404）
            .filter { it in 1..30 }
        return SectionDiag(
            row = row,
            text = label,
            units = units,
            start = parseClock(m.groupValues.getOrNull(2).orEmpty()),
            end = parseClock(m.groupValues.getOrNull(3).orEmpty()),
        )
    }

    /**
     * 解析在"星期表头没认出来"那一步就中断了，此时还没扫过数据行。
     * 为了让体检报告能告诉用户"大节标签其实在第几行"，单独轻扫一遍 A 列。
     * 只在失败路径跑，成功路径上这些信息由 [parseInto] 顺手记下。
     */
    private fun scanSectionsOnly(grid: SheetGrid, template: ImportTemplate, d: Diag) {
        val layout = template.layout
        if (layout.dataRowFrom < 0 || grid.cellCount == 0) return
        val last = if (layout.dataRowTo >= 0) layout.dataRowTo else autoLastRow(grid, layout)
        d.lastRow = last
        for (row in layout.dataRowFrom..last) {
            val label = normLine(grid.cell(row, layout.majorLabelColumn))
            sectionDiag(row, label, layout)?.let { d.sections.add(it) }
        }
    }

    private fun parseInto(grid: SheetGrid, template: ImportTemplate, d: Diag?): ImportedTimetable {
        if (grid.cellCount == 0) throw ImportException("没有读到任何单元格")

        val warnings = ArrayList<String>()

        // ---------------- 表头 ----------------
        val titleText = normLine(grid.cell(template.title.titleRow, 0))
        val metaText = normLine(grid.cell(template.title.metaRow, 0))
        if (d != null) {
            d.titleText = titleText
            d.metaText = metaText
        }
        val school: String
        val student: String
        run {
            val m = regexOrNull(template.title.titlePattern)?.find(titleText)
            if (d != null) d.titleMatched = m != null
            school = m?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "未知学校" }
            student = m?.groupValues?.getOrNull(2)?.trim().orEmpty()
        }
        fun grab(pattern: String): String =
            if (pattern.isBlank()) "" else
                regexOrNull(pattern)?.find(metaText)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val termName = grab(template.title.termPattern)
        val className = grab(template.title.classPattern)
        val major = grab(template.title.majorPattern)
        val department = grab(template.title.departmentPattern)

        // ---------------- 星期列映射 ----------------
        val layout = template.layout
        val dayOfCol = LinkedHashMap<Int, Int>()
        for (c in layout.dayColumnFrom..layout.dayColumnTo) {
            val v = grid.cell(layout.dayHeaderRow, c).trim()
            if (v.isNotEmpty()) d?.dayHeader?.put(c, v)
            if (v.isEmpty()) continue
            layout.dayNames[v]?.let {
                dayOfCol[c] = it
                d?.dayColumns?.put(c, v)
            }
        }
        if (dayOfCol.isEmpty()) {
            throw ImportException("没找到星期表头（模板「${template.displayName}」可能不匹配这份文件）")
        }

        // 大节标签正则在下面每行都要用；这里只是提前报错，
        // 免得正则写错时用户看到的是"没有解析到任何课程"
        if (regexOrNull(layout.majorLabelPattern) == null) throw ImportException("模板的大节标签正则不合法")
        val cellPatterns = template.cell.patterns.map { p ->
            regexOrNull(p) ?: throw ImportException("模板的课程块正则不合法：$p")
        }
        val weekPattern = regexOrNull(template.cell.fieldPatterns.weeks)
        val unitPattern = regexOrNull(template.cell.fieldPatterns.units)

        // ---------------- 逐行解析 ----------------
        val periods = sortedMapOf<Int, ImportedPeriod>()
        val raws = ArrayList<Raw>()

        val lastRow = if (layout.dataRowTo >= 0) layout.dataRowTo else autoLastRow(grid, layout)
        if (d != null) d.lastRow = lastRow
        t("rows ${layout.dataRowFrom}..$lastRow  dayCols=$dayOfCol")
        var row = layout.dataRowFrom
        while (row <= lastRow) {
            val label = normLine(grid.cell(row, layout.majorLabelColumn))
            val section = sectionDiag(row, label, layout)
            if (section != null) {
                val unitNumbers = section.units
                val start = section.start
                val end = section.end
                d?.sections?.add(section)
                if (unitNumbers.isNotEmpty() && start != null && end != null) {
                    for (u in unitNumbers) if (u !in periods) periods[u] = ImportedPeriod(start, end)
                }

                for ((col, day) in dayOfCol) {
                    if (day > template.skipDaysAfter) continue
                    val text = grid.cell(row, col)
                    if (text.isBlank()) continue
                    val blocks = splitCourses(text, cellPatterns, template.cell.joinSeparator)
                    if (d != null) d.blocks += blocks.size
                    t("  row$row col$col day$day -> ${blocks.size} blocks")
                    for (block in blocks) {
                        val course = parseBlock(block, template, day, weekPattern, unitPattern)
                        if (course == null) {
                            t("    block -> null (解析失败) '${block.replace("\n", "\\n")}'")
                            continue
                        }
                        t("    block -> ${course.first.name} units=${course.first.startUnit}-${course.first.endUnit} weeks=${course.second?.all}")
                        if (course.second == null) {
                            warnings.add("无法识别的周次（${course.first.name}），已跳过")
                            continue
                        }
                        raws.add(Raw(course.first, course.second!!, course.third))
                        d?.courseCells?.add(row to col)
                    }
                }
            }
            row++
        }

        if (raws.isEmpty()) {
            throw ImportException("没有解析到任何课程（模板「${template.displayName}」可能不匹配这份文件）")
        }

        // ---------------- 去重合并（跨大节重复的同一节课） ----------------
        val courses = if (template.dedupeAcrossCells) dedupe(raws) else raws.map { it.course }

        // 断档告警：周次在 start..end 之间有缺号时提示
        for (r in raws) {
            if (r.weeks.parity == ImportedParity.ALL) {
                val gaps = r.weeks.all.zipWithNext { a, b -> b - a }.filter { it != 1 }
                if (gaps.isNotEmpty()) {
                    warnings.add(
                        "「${r.course.name}」周次中间有断档，已按 ${r.course.startWeek}-${r.course.endWeek} 周整体导入",
                    )
                }
            }
        }

        // ---------------- 作息补齐 ----------------
        val maxUnit = maxOf(
            periods.keys.maxOrNull() ?: 1,
            courses.maxOfOrNull { it.endUnit } ?: 1,
        )
        val periodList = (1..maxUnit).map { periods[it] ?: ImportedPeriod(0, 0) }
        if (periodList.any { it.start == 0 && it.end == 0 }) {
            warnings.add("有节次缺少时间信息，导入后请在「上下课时间」里补全")
        }

        val result = ImportedTimetable(
            school = school.ifBlank { template.displayName },
            student = student,
            termName = termName,
            className = className,
            major = major,
            department = department,
            firstMonday = "",
            periods = periodList,
            courses = courses,
            warnings = warnings.distinct(),
        )
        if (d != null) d.timetable = result
        return result
    }

    // ---------------------------------------------------------------- 内部

    private data class Raw(val course: ImportedCourse, val weeks: ParsedWeeks, val spec: String)

    /** 自动探测最后一行：从 dataRowFrom 起，第一整行为空时停 */
    private fun autoLastRow(grid: SheetGrid, layout: LayoutRule): Int {
        var r = layout.dataRowFrom
        while (r < layout.dataRowFrom + 400) {
            val empty = (layout.majorLabelColumn..layout.dayColumnTo).all { grid.cell(r, it).isBlank() }
            if (empty) return r - 1
            r++
        }
        return r - 1
    }

    /**
     * 把一格内容切成多门课。
     *
     * 做法：**先按模板的 [CellRule.joinSeparator] 切**（原始格式通常用空行分隔同一格里的多门课），
     * 再用 [CellRule.patterns] 校验每一段确实是课程块，不是就丢掉。
     *
     * ⚠️ 不要改成"用正则匹配去找课程块、相邻命中之间的内容当分隔符丢掉"。
     * 那样做过，结果是：一格多课时正则会把后面的内容一起吞进来，
     * 导致字段错位（实测把地点里的房间号 403 当成了节次），而且分块数量也不对。
     * 按分隔符切 + 校验，才能保证每段的字段位置正确。
     */
    private fun splitCourses(text: String, patterns: List<Regex>, joinSeparator: String): List<String> {
        if (patterns.isEmpty()) return emptyList()
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        return normalized
            .split(joinSeparator)
            .map { it.trim() }
            .filter { it.isNotEmpty() && patterns.any { p -> p.containsMatchIn(it) } }
    }

    /**
     * 解析一个课程块。
     *
     * ⚠️ `weeks` 与 `units` **通常在同一行**（例如 `1-16([周])[01-02节]`），
     * 所以这两个字段一律按正则从「该行」里提取，**不能**各自去取 fields[下标]：
     * 那样 units 会取到下一行（地点），把房间号当成节次（踩过：节次变成 403）。
     * `fieldOrder` 的下标只对 name/teacher/location 这类"整行就是一个值"的字段有效。
     *
     * @return Triple(课程, 周次, 周次原文)；周次无法识别时 weeks 为 null
     */
    private fun parseBlock(
        block: String,
        template: ImportTemplate,
        day: Int,
        weekPattern: Regex?,
        unitPattern: Regex?,
    ): Triple<ImportedCourse, ParsedWeeks?, String>? {
        val cell = template.cell
        val fields = block.split(cell.separator).map { it.trim() }

        var name = ""
        var teacher = ""
        var location = ""
        var weekSpec = ""
        var unitSpec = ""

        // 按**行**对齐模板字段：
        // - 一行一个值的字段（name/teacher/location）按行号取
        // - weeks/units 总在同一行，所以两者都从任何带该模式的行里提取
        // 这样即使模板的 fieldOrder 项数与实际行数不一致，也不会整体错位
        // （踩过：模板多写了一个 units，location 就取到了不存在的行 → 地点全空）
        for ((index, kind) in cell.fieldOrder.withIndex()) {
            if (index >= fields.size) break
            val v = fields[index]
            when (kind) {
                // 占位符：该位置的值忽略（例如某些导出没有地点列）
                "ignore", "ignoreBefore" -> Unit
                "name" -> name = v
                "teacher" -> teacher = v
                "location" -> location = v
                "weeks", "units" -> {
                    weekPattern?.find(v)?.groupValues?.getOrNull(1)?.trim()?.let { if (it.isNotEmpty()) weekSpec = it }
                    unitPattern?.find(v)?.groupValues?.getOrNull(1)?.trim()?.let { if (it.isNotEmpty()) unitSpec = it }
                }
            }
        }
        t("      parse fields=$fields")
        t("      name='$name' teacher='$teacher' weekSpec='$weekSpec' unitSpec='$unitSpec' location='$location'")
        if (name.isBlank()) return null

        val units = unitSpec
            .split(cell.fieldPatterns.unitSeparator)
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..30 }
        t("      units=$units")
        if (units.isEmpty()) return null

        val weeks = parseWeeks(weekSpec, cell.weekRule)
        val course = ImportedCourse(
            name = name,
            teacher = teacher,
            location = location,
            dayOfWeek = day,
            startUnit = units.min(),
            endUnit = units.max(),
            startWeek = weeks?.start ?: 1,
            endWeek = weeks?.end ?: 1,
            parity = weeks?.parity ?: ImportedParity.ALL,
        )
        return Triple(course, weeks, weekSpec)
    }

    /**
     * 解析周次：支持 `1-16` / `1-2,4-12` / `2,4,6` / `11,13`。
     *
     * 单双周判定：只有**相邻周次间隔恒为 parityStep(默认2)** 才算单/双周。
     * 不能只看"是否全为偶数"——`2-16` 是连续偶数，其实每周都上。
     */
    fun parseWeeks(spec: String, rule: WeekRule): ParsedWeeks? {
        if (spec.isBlank()) return null
        val cleaned = regexOrNull(rule.stripChars)?.replace(spec, "") ?: spec
        val weeks = LinkedHashSet<Int>()
        for (part in cleaned.split(rule.listSeparator)) {
            val t = part.trim()
            if (t.isEmpty()) continue
            val dash = t.split(rule.rangeSeparator)
            if (dash.size == 2) {
                val a = dash[0].trim().toIntOrNull() ?: return null
                val b = dash[1].trim().toIntOrNull() ?: return null
                if (a > b || a <= 0) return null
                for (w in a..b) weeks.add(w)
            } else {
                val v = t.toIntOrNull() ?: return null
                if (v <= 0) return null
                weeks.add(v)
            }
        }
        if (weeks.isEmpty()) return null
        val list = weeks.sorted()
        val gaps = list.zipWithNext { a, b -> b - a }
        val parity = when {
            gaps.isNotEmpty() && gaps.all { it == rule.parityStep } && list.first() % 2 == 1 -> ImportedParity.ODD
            gaps.isNotEmpty() && gaps.all { it == rule.parityStep } && list.first() % 2 == 0 -> ImportedParity.EVEN
            else -> ImportedParity.ALL
        }
        return ParsedWeeks(list.first(), list.last(), parity, list)
    }

    private fun dedupe(raws: List<Raw>): List<ImportedCourse> {
        val merged = LinkedHashMap<String, ImportedCourse>()
        for (r in raws) {
            val c = r.course
            val key = listOf(c.name, c.teacher, c.location, c.dayOfWeek, r.weeks.all, c.parity)
                .joinToString("|")
            val exist = merged[key]
            merged[key] = if (exist == null) {
                c
            } else {
                exist.copy(
                    startUnit = minOf(exist.startUnit, c.startUnit),
                    endUnit = maxOf(exist.endUnit, c.endUnit),
                )
            }
        }
        return merged.values.sortedWith(compareBy({ it.dayOfWeek }, { it.startUnit }, { it.name }))
    }

    private fun regexOrNull(pattern: String): Regex? =
        if (pattern.isBlank()) null else runCatching { Regex(pattern) }.getOrNull()

    private fun normLine(s: String): String = s.replace("\r\n", "\n").replace('\r', '\n').trim()

    private fun parseClock(s: String): Int? {
        val parts = s.trim().split(":")
        if (parts.size < 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        return h * 60 + m
    }
}
