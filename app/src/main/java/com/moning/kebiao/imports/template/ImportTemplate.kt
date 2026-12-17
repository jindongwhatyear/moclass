package com.moning.kebiao.imports.template

import kotlinx.serialization.Serializable

/**
 * 学校导入模板 —— **纯数据**，不含任何代码。
 *
 * 设计目标：接入一所新学校 = 新建/编辑一份模板 JSON，不需要改代码、不需要重新发版。
 * 模板可导出分享，别人导入你的模板就能用同一所学校。
 *
 * 所有 `pattern` 字段都是**正则表达式**，在解析时用 `Regex(pattern)` 编译；
 * 其中的捕获组顺序即取值顺序（见各字段说明）。
 */
@Serializable
data class ImportTemplate(
    /** 模板唯一标识，建议 `学校缩写-教务系统名`，如 `demo-college` */
    val id: String,
    /** 展示名，如「示例大学理工科测试学院」 */
    val displayName: String,
    /** 模板格式版本，将来改结构时用它做兼容 */
    val templateVersion: Int = 1,
    /** 作者/来源，便于分享时标注 */
    val author: String = "",
    /** 说明（显示在模板列表里） */
    val note: String = "",

    val title: TitleRule,
    val layout: LayoutRule,
    val cell: CellRule,

    /** 大于该值的星期列跳过（5 = 只导入周一到周五；7 = 全部导入） */
    val skipDaysAfter: Int = 5,
    /**
     * 同一节课跨多个大节格重复出现时的去重合并。
     * key 由 (课程名, 教师, 地点, 星期, 周次集合, 单双周) 组成，合并节次范围。
     */
    val dedupeAcrossCells: Boolean = true,
)

/** 表头识别规则 */
@Serializable
data class TitleRule(
    /** 第 0 行：`^\s*(\S+?学院)\s+(\S+)\s+学生个人课表` —— 组1=学校，组2=学生 */
    val titlePattern: String,
    /** 第 1 行里的学期：`学年学期：\s*([^\s]+)` —— 组1=学期名 */
    val termPattern: String = "",
    val classPattern: String = "",
    val majorPattern: String = "",
    val departmentPattern: String = "",
    /** 标题所在行索引（0 起）。多数导出是 0 */
    val titleRow: Int = 0,
    /** 附加信息所在行索引。多数导出是 1 */
    val metaRow: Int = 1,
)

/** 网格布局规则 */
@Serializable
data class LayoutRule(
    /** 星期表头所在行（0 起） */
    val dayHeaderRow: Int = 2,
    /** 星期列范围（含端点） */
    val dayColumnFrom: Int = 1,
    val dayColumnTo: Int = 7,
    /** 星期文本 -> ISO 星期号(1..7) */
    val dayNames: Map<String, Int> = mapOf(
        "星期一" to 1, "星期二" to 2, "星期三" to 3, "星期四" to 4,
        "星期五" to 5, "星期六" to 6, "星期日" to 7, "星期天" to 7,
    ),
    /** 大节标签所在列 */
    val majorLabelColumn: Int = 0,
    /**
     * 大节标签解析：`(?:第[一二三四五六七八九十]+大节)\s*\(([\d,\s]+)\)\s*([\d:]+)\s*-\s*([\d:]+)`
     * 组1=节号列表，组2=开始时间，组3=结束时间
     */
    val majorLabelPattern: String,
    /** 节号之间的分隔符 */
    val unitListSeparator: String = ",",
    /** 课程数据起始行（含） */
    val dataRowFrom: Int = 3,
    /** 课程数据结束行（含）。-1 = 自动探测（遇到全空行即停） */
    val dataRowTo: Int = -1,
)

/**
 * 单元格内容规则。
 *
 * 解析分两步：
 * 1. **拆多门课**：把所有 `pattern` 命中处替换成分隔符，再按 `joinSeparator` 切开
 * 2. **解析字段**：对每门课按 `separator` 切行，按 `fieldOrder` 取字段，再用各字段的 `pattern` 提取值
 */
@Serializable
data class CellRule(
    /**
     * 匹配「一门课」的片段正则。命中处会被替换掉，用来把一格多课切开。
     * 例：`[^\n\[\]]+\n[^\n\[\]]+\n[\d,\-\s]+\(\[?周\]?\)\[[\d\-]+节\]\n[^\n]*`
     */
    val patterns: List<String>,
    /** 同一格内多门课之间的分隔符 */
    val joinSeparator: String = "\n\n",
    /** 一门课内部各字段的分隔符 */
    val separator: String = "\n",
    /**
     * 字段顺序：`name|teacher|weeks|units|location`
     * 支持 `ignore`（占位不取值）与 `ignoreBefore`（从该字段起丢弃剩余全部）。
     * 例：`ignoreBefore|name|teacher|ignoreBefore`
     */
    val fieldOrder: List<String>,
    val fieldPatterns: FieldPatterns,
    /** 周次解析规则 */
    val weekRule: WeekRule = WeekRule(),
)

@Serializable
data class FieldPatterns(
    /** 周次字段：`([\d,\-]+)\(\[?周\]?\)` —— 组1=周次描述 */
    val weeks: String = """([\d,\-]+)\(\[?周\]?\)""",
    /**
     * 节次字段。**必须锚定在 `[..节]` 里**，不能写成 `([\d\-]+)`：
     * 在 `1-16([周])[03-04节]` 这种"周次与节次同一行"的写法里，
     * 贪婪的 `([\d\-]+)` 会先抓到行首的周次 `1-16`，把节次解析成 1..16。
     */
    val units: String = """\[([\d\-]+)节\]""",
    /** 节次内部的分隔符 */
    val unitSeparator: String = "-",
)

@Serializable
data class WeekRule(
    /** 区间分隔符，如 `1-16` 里的 `-` */
    val rangeSeparator: String = "-",
    /** 列举分隔符，如 `1,2,3` 里的 `,` */
    val listSeparator: String = ",",
    /** 从周次描述里剔除的字符（正则字符类内容），如剔除 `([周])` */
    val stripChars: String = """[^\d,\-]""",
    /**
     * 单双周判定：列表中相邻周次的间隔是否恒为该值。
     * 2 表示「每隔一周」→ 单周/双周；连续周次（间隔 1）算全周。
     */
    val parityStep: Int = 2,
)
