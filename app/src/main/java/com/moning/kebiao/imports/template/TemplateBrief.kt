package com.moning.kebiao.imports.template

import com.moning.kebiao.imports.sheet.SheetGrid
import com.moning.kebiao.imports.sheet.toRows
import kotlinx.serialization.json.Json

/**
 * 生成「拿去问 AI」的模板说明。
 *
 * 为什么要有它：接入一所新学校的门槛全在"写对那几段正则"上，
 * 而这件事恰好是 AI 最擅长的 —— 前提是它得知道**模板长什么样**、以及**这张表实际长什么样**。
 * 这两样东西都在 App 手里，所以由 App 拼一份自包含的说明，用户复制/导出就能直接丢给 AI。
 *
 * 拼进去的内容：
 * 1. 任务描述（要 AI 输出什么）
 * 2. 字段格式（默认值 + 每个字段干什么）
 * 3. 参考模板（当前这份的 JSON，让 AI 有个能改的骨架）
 * 4. **真实表格**（把读到的网格铺开；格内换行写成字面量 `\n`，正则作者一眼就知道该锚什么）
 * 5. 当前模板的识别结果（错在哪）
 * 6. 输出要求与自检清单
 *
 * ⚠️ 第 4 项含用户的课表内容（姓名、课名、教室）。导出的是用户自己的文件，
 * 这一点在界面上写明了。
 */
object TemplateBrief {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    /** 把一份模板编码成 JSON 文本（界面里"复制骨架"和导出用同一份实现） */
    fun encode(template: ImportTemplate): String =
        runCatching { json.encodeToString(ImportTemplate.serializer(), template) }.getOrDefault("{}")

    /** 正文最多铺多少行/列 —— 说明是用来读的，不是把整个文件倒进去 */
    private const val MAX_ROWS = 120
    private const val MAX_COLS = 40

    /** 只含格式说明（不依赖任何文件），给界面内嵌文档用 */
    val spec: String = """
## 模板是什么

模板把「怎么读这张表」写成 JSON：定位表头 → 定位网格 → 拆单元格，三步各一段规则，全是**正则 + 字段顺序**。
App 里 `TemplateParser` 完全由模板驱动，所以**接一所新学校 = 写一份模板 JSON，不用改代码**。

## 字段格式

### 基本信息
| 字段 | 默认 | 说明 |
|---|---|---|
| `id` | 必填 | 唯一标识，建议 `学校缩写-教务系统`；**不要和已有模板重复**（App 不预置任何模板） |
| `displayName` | 必填 | 显示名，出现在模板列表里 |
| `templateVersion` | 1 | 模板格式版本，当前固定 1 |
| `author` / `note` | "" | 作者与说明（分享时有用） |
| `skipDaysAfter` | 5 | 大于该值的星期列**跳过**（5 = 只导入周一到周五，7 = 含周末） |
| `dedupeAcrossCells` | true | 合并"跨大节重复出现"的同一节课，一般保持 true |

### `title`（表头识别）—— 从"某一行的整行文本"里用正则取**第 1 组**
| 字段 | 默认 | 说明 |
|---|---|---|
| `titlePattern` | 必填 | 例：`^\s*(\S+?学院)\s+(\S+)\s+学生个人课表` —— 组1=学校，组2=学生 |
| `termPattern` | "" | 例：`学年学期：\s*([^\s]+)` |
| `classPattern` / `majorPattern` / `departmentPattern` | "" | 同上，取不到就留空，不影响导入 |
| `titleRow` / `metaRow` | 0 / 1 | 标题行、附加信息行的行号（**从 0 开始**） |

### `layout`（网格定位）
| 字段 | 默认 | 说明 |
|---|---|---|
| `dayHeaderRow` | 2 | 星期表头所在行（0 起）。**最常填错的就是它** |
| `dayColumnFrom` / `dayColumnTo` | 1 / 7 | 星期列范围（含端点） |
| `dayNames` | 星期一..日 | 星期文本 → ISO 星期号(1..7)，学校写"周一"就在这里加一条 |
| `majorLabelColumn` | 0 | 大节标签所在列 |
| `majorLabelPattern` | 必填 | 必须给三个组：`(?:第[一二三四五六七八九十]+大节)\s*\(([\d,\s]+)\)\s*([\d:]+)\s*-\s*([\d:]+)` → 组1=节号列表，组2=开始时间，组3=结束时间 |
| `unitListSeparator` | "," | 节号之间的分隔符（`(01,02)` 里是逗号） |
| `dataRowFrom` | 3 | 课程数据起始行（0 起） |
| `dataRowTo` | -1 | 结束行；-1 = 自动探测（遇到整行为空就停） |

### `cell`（单元格）
| 字段 | 默认 | 说明 |
|---|---|---|
| `patterns` | 必填 | 一个正则列表，用来**校验并切开"一格多课"**；命中处会被替换掉 |
| `joinSeparator` | `"\n\n"` | 同一格内多门课的分隔符（多数导出是**空行**） |
| `separator` | `"\n"` | 一门课**内部**各行的分隔符 |
| `fieldOrder` | 必填 | 每行的含义，按行号对齐：`name` / `teacher` / `weeks` / `units` / `location` / `ignore` / `ignoreBefore`。**项数必须等于每门课的实际行数**（多写一项会让后面的字段整体错位，地点会全空） |
| `fieldPatterns.weeks` | `([\d,\-]+)\(\[?周\]?\)` | 组1=周次 |
| `fieldPatterns.units` | `\[([\d\-]+)节\]` | 组1=节次。**必须锚定在 `[..节]` 里**：写成 `([\d\-]+)` 会先抓到行首的 `1-16`，把节次解析成 1..16 节 |
| `fieldPatterns.unitSeparator` | "-" | 节次内部的分隔符 |
| `weekRule.rangeSeparator` / `listSeparator` / `stripChars` / `parityStep` | `-` / `,` / `[^\d,\-]` / 2 | 周次解析细节；`parityStep=2` 表示"相邻周次间隔 2 判为单/双周" |

> ⚠️ **JSON 里反斜杠要转义**：正则 `\d` 在 JSON 里写 `\\d`。

> 周次写法都能认：`1-16` = 1~16 周全周；`2-16` 也是**全周**（连续偶数 ≠ 双周）；
> `2,4,6,…,16` = 双周；`11,13` = 单周；`1-2,4-12` 会按 1-12 导入并在告警里提示中间断档。
""".trimIndent()

    /**
     * 拼出可以直接丢给 AI 的完整说明。
     *
     * @param fileName 用户选的文件名（写进说明里，让 AI 知道是哪份导出）
     * @param grid 已经读出来的网格（这是最关键的一段：AI 要照着它写正则）
     * @param current 当前正在用的模板；作为"能改的骨架"写进去
     * @param diagnosis 当前模板的识别结果；没有就省略这一节
     */
    fun build(
        fileName: String,
        grid: SheetGrid,
        current: ImportTemplate?,
        diagnosis: ParseDiagnosis?,
    ): String = buildString {
        appendLine("# 帮我给这所学校的教务课表写一份导入模板")
        appendLine()
        appendLine("这是一个 Android 课表 App 的导入模板。我需要你**根据下面这张真实的教务导出表格**，")
        appendLine("输出一份符合格式要求的 JSON 模板，让它能把这张表解析成课程列表。")
        appendLine()
        appendLine("## 一、模板格式")
        appendLine()
        appendLine(spec)
        appendLine()

        if (current != null) {
            appendLine("## 二、参考模板（当前在用的这份，你可以照着改）")
            appendLine()
            appendLine("```json")
            appendLine(encode(current))
            appendLine("```")
            appendLine()
        }

        appendLine("## 三、真实表格（`$fileName`，A1 在左上角）")
        appendLine()
        appendLine("说明：")
        appendLine("- 每行开头是该行行号（**从 1 数**，模板里的行号是 0 起，需要减 1）")
        appendLine("- 格子之间用 ` | ` 分隔，依次是 A、B、C… 列")
        appendLine("- 格子里原本的换行写成字面量 `\\n`，制表符写成 `\\t`（注意：这正是 `cell.patterns` / `separator` 要匹配的东西）")
        appendLine("- 空白表示这一格没有内容")
        appendLine()
        appendLine("```text")
        appendLine(gridBlock(grid))
        appendLine("```")
        appendLine()

        if (diagnosis != null) {
            appendLine("## 四、当前模板的识别结果（说明它哪里不对）")
            appendLine()
            appendLine("- 模板：${diagnosis.templateName}（`${diagnosis.templateId}`）")
            appendLine("- 标题行：第 ${diagnosis.titleRow + 1} 行 → 校名匹配${if (diagnosis.titleMatched) "成功" else "**失败**"}")
            appendLine("- 星期表头：模板指向第 ${diagnosis.dayHeaderRow + 1} 行")
            appendLine(
                if (diagnosis.dayColumns.isEmpty()) "- 这一行**一列都没认出星期**（所以大概率就是表头行指错了）"
                else "- 认出的星期列：" + diagnosis.dayColumns.entries.joinToString("，") { "${colName(it.key)}=${it.value}" },
            )
            appendLine("- 数据行：从第 ${diagnosis.dataRowFrom + 1} 行起，实际扫到第 ${diagnosis.lastRowScanned + 1} 行")
            appendLine("- 大节标签列：${colName(diagnosis.majorLabelColumn)} 列，认出 ${diagnosis.sections.size} 行大节")
            appendLine("- 切出课程块 ${diagnosis.blocks} 块，最终解出 ${diagnosis.courseCount} 门课")
            diagnosis.error?.let { appendLine("- 失败原因：$it") }
            appendLine()
        }

        appendLine("## 五、你要输出什么")
        appendLine()
        appendLine("**只输出一个 JSON 对象**（可以直接被 `ImportTemplate` 反序列化），不要额外的解释文字。要求：")
        appendLine()
        appendLine("1. `templateVersion` 固定为 `1`；`id` 用「学校缩写-jw」这种形式，别和用户已有的模板重名")
        appendLine("2. `displayName` 写学校全名")
        appendLine("3. 正则里的反斜杠在 JSON 里转义成 `\\\\`（即 Kotlin 正则 `\\d` 要写成 `\\\\d`）")
        appendLine("4. `fieldOrder` 的项数必须**正好等于**每门课在单元格里占的行数")
        appendLine("5. `fieldPatterns.units` 要锚定在 `[..节]` 上，别写成 `([\\d\\-]+)`")
        appendLine("6. 在 `note` 里用一句话写下你的自检结论：按这份模板解析上面那张表，应该能解出几门课、分别在星期几")
        appendLine("7. 如果上面那张表里有**明显不是课程**的行（页头、说明行、统计行），用 `dataRowFrom` / `dataRowTo` 避开，不要写进课程")
        appendLine()
        appendLine("写完请自查一遍：拿你自己给的 `patterns` 去切第三节那张表里的课程格，能不能切出正确数量的块；")
        appendLine("再按 `fieldOrder` 逐行对应的字段，是否和表格里每一行的实际内容一致。")
    }

    /** 把网格铺成带行号/列号的等宽文本块 */
    private fun gridBlock(grid: SheetGrid): String {
        val rows = grid.toRows()
        if (rows.isEmpty()) return "（这个文件没有读到任何单元格）"
        val cols = minOf(grid.lastCol + 1, MAX_COLS)
        val sb = StringBuilder()
        sb.append("行  | ")
        sb.append((0 until cols).joinToString(" | ") { colName(it) })
        sb.appendLine()
        val last = minOf(rows.size, MAX_ROWS)
        for (r in 0 until last) {
            val cells = rows[r]
            // 整行都空的就跳过，省得说明里全是空行
            if ((0 until cols).all { cells.getOrNull(it).isNullOrBlank() }) continue
            sb.append(r + 1).append(" | ")
            sb.append((0 until cols).joinToString(" | ") { escapeCell(cells.getOrNull(it).orEmpty()) })
            sb.appendLine()
        }
        if (rows.size > last) sb.appendLine("…（还有 ${rows.size - last} 行没写进来）")
        if (grid.lastCol + 1 > cols) sb.appendLine("…（还有 ${grid.lastCol + 1 - cols} 列没写进来）")
        return sb.toString().trimEnd()
    }

    /** 格内换行/制表符写成字面量，其余原样 —— 正则作者要看到真实的分隔符 */
    private fun escapeCell(s: String): String =
        s.replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\\n").replace("\t", "\\t")

    /** 列号 → Excel 列名（0 → A） */
    private fun colName(index: Int): String {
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
}
