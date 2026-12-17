package com.moning.kebiao.imports

/**
 * 从教务系统导出文件里解析出来的原始课表数据（与 App 的内部模型解耦）。
 *
 * 各个学校的适配器（[TimetableImporter] 的实现）负责把自家格式映射到这套中间结构，
 * 再统一交给 [ImportedTimetable.toDraft] 转成可入库的学期 + 课程。
 */
data class ImportedTimetable(
    /** 学校名，用于提示 */
    val school: String,
    /** 学生姓名 */
    val student: String = "",
    /** 学年学期原文，如 "2026-2027-1" */
    val termName: String = "",
    val className: String = "",
    val major: String = "",
    val department: String = "",
    /** 第 1 周周一的日期（yyyy-MM-dd）；解析不出来则留空，导入时让用户选 */
    val firstMonday: String = "",
    /** 作息：按节次顺序给出，第 i 项即第 i+1 节 */
    val periods: List<ImportedPeriod>,
    val courses: List<ImportedCourse>,
    /** 解析过程中的告警（如不支持的周次写法），供导入界面展示 */
    val warnings: List<String> = emptyList(),
)

/** 单节课时间，单位「当天零点起的分钟数」，与 App 模型一致 */
data class ImportedPeriod(val start: Int, val end: Int)

data class ImportedCourse(
    val name: String,
    val teacher: String = "",
    val location: String = "",
    /** 1=周一 .. 7=周日 */
    val dayOfWeek: Int,
    /** 节次，从 1 开始（小节课号） */
    val startUnit: Int,
    val endUnit: Int,
    val startWeek: Int,
    val endWeek: Int,
    /** 仅单周 / 仅双周 / 全周 */
    val parity: ImportedParity = ImportedParity.ALL,
)

enum class ImportedParity { ALL, ODD, EVEN }

/**
 * 学校适配器接口。后续接入新学校时，实现它并注册到 [Importers] 即可。
 */
interface TimetableImporter {
    /** 适配器标识，例如 "demo-college" */
    val id: String
    /** 展示名，例如 "示例大学理工科测试学院" */
    val displayName: String

    /** 判断这份文件是否由本适配器处理（读文件名/内容特征） */
    fun canHandle(fileName: String, bytes: ByteArray): Boolean

    /** 解析。失败时抛 [ImportException] */
    fun parse(fileName: String, bytes: ByteArray): ImportedTimetable
}

class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)
