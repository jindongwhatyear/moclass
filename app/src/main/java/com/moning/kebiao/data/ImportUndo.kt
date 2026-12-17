package com.moning.kebiao.data

import android.content.Context
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.Semester
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 导入前的自动快照 —— 「撤销这次导入」靠它。
 *
 * 导入是**破坏性**操作（「替换当前学期」会把现有课表清掉），而误导入的代价很高：
 * 课表是用户一学期都要看的东西。所以在 `applyImport` / `importAsNewSemester` 之前
 * 先把当前学期的完整内容写一份到 App 私有目录，导入成功后弹窗给一个「撤销」。
 *
 * 只留**一份**，而且是**一次性**的：`take()` 读完就删掉。
 * 不做多步撤销 —— 那是备份/恢复该管的事（见「数据与关于 → 导出/导入备份」）。
 *
 * 接口刻意收在 [File] 上（而不是 Context）：这一层是纯读写 + 序列化，
 * 拿文件就能单测，不必拖一个 Android 环境进来。
 */
object ImportUndo {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 一次导入之前的"现场" */
    data class Point(
        /** 导入前处于当前状态的学期 id */
        val activeSemesterId: Long,
        /** 「导入为新学期」新建出来的学期 id；替换模式为 null */
        val createdSemesterId: Long?,
        val semester: Semester,
        val courses: List<Course>,
    )

    @Serializable
    private data class Record(
        val version: Int = 1,
        val activeSemesterId: Long,
        val createdSemesterId: Long? = null,
        /** 导入前当前学期的完整内容，就是 `Backup.encode` 出来的那份 JSON */
        val backup: String,
    )

    /** App 私有目录里的那一份快照 */
    fun file(context: Context): File = File(context.filesDir, "import_undo.json")

    /** 记下导入前的现场；覆盖上一份（只保留最近一次） */
    fun save(file: File, semester: Semester, courses: List<Course>) {
        val record = Record(
            activeSemesterId = semester.id,
            createdSemesterId = null,
            backup = Backup.encode(Snapshot(semester, courses)),
        )
        runCatching { file.writeText(json.encodeToString(Record.serializer(), record)) }
    }

    /** 「导入为新学期」成功后再补上新学期 id，撤销时要把它删掉 */
    fun markCreated(file: File, semesterId: Long) {
        val old = runCatching { json.decodeFromString(Record.serializer(), file.readText()) }.getOrNull() ?: return
        runCatching {
            file.writeText(json.encodeToString(Record.serializer(), old.copy(createdSemesterId = semesterId)))
        }
    }

    /** 有没有可撤销的现场 */
    fun available(file: File): Boolean = file.exists()

    /** 取出并**删掉**（一次性）；内容解不开就当作没有 */
    fun take(file: File): Point? {
        if (!file.exists()) return null
        val record = runCatching { json.decodeFromString(Record.serializer(), file.readText()) }.getOrNull()
        runCatching { file.delete() }
        if (record == null) return null
        val decoded = Backup.decode(record.backup).getOrNull() ?: return null
        return Point(
            activeSemesterId = record.activeSemesterId,
            createdSemesterId = record.createdSemesterId,
            // Backup 是"给人看的导出格式"，里面不带学期 id（导出/恢复时 id 本来就没意义）。
            // 撤销必须落回**原来那条**学期记录，所以把 id 补回去 ——
            // 否则 saveSemester/replaceCourses 会拿 0 去写，凭空多出一条学期来。
            semester = decoded.first.copy(id = record.activeSemesterId),
            courses = decoded.second,
        )
    }

    fun clear(file: File) {
        runCatching { file.delete() }
    }
}
