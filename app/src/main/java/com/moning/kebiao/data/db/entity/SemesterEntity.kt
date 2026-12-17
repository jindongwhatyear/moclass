package com.moning.kebiao.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.Period
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.WeekParity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val JsonCodec = Json { ignoreUnknownKeys = true }

@Entity(tableName = "semesters")
data class SemesterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startDate: String,
    val totalWeeks: Int,
    val morningCount: Int,
    val afternoonCount: Int,
    val eveningCount: Int,
    val weekendEnabled: Boolean,
    val periodsJson: String,
    val archived: Boolean = false,
    val active: Boolean = false,
) {
    fun toModel(): Semester {
        // 作息串一旦解析失败就让整个 Flow 抛异常，会让 App 启动即崩且再也进不去（真实踩过：
        // 一次手改数据库把 JSON 的双引号弄丢）。这里兜底成默认作息，课表本身仍可显示。
        val periods = runCatching { JsonCodec.decodeFromString<List<Period>>(periodsJson) }
            .getOrNull()
            ?: com.moning.kebiao.data.generateDefaultPeriods(morningCount, afternoonCount, eveningCount)
        return Semester(
            id = id,
            name = name,
            startDate = startDate,
            totalWeeks = totalWeeks,
            morningCount = morningCount,
            afternoonCount = afternoonCount,
            eveningCount = eveningCount,
            weekendEnabled = weekendEnabled,
            periods = periods,
            archived = archived,
        )
    }

    fun withModel(m: Semester): SemesterEntity = copy(
        name = m.name,
        startDate = m.startDate,
        totalWeeks = m.totalWeeks,
        morningCount = m.morningCount,
        afternoonCount = m.afternoonCount,
        eveningCount = m.eveningCount,
        weekendEnabled = m.weekendEnabled,
        periodsJson = JsonCodec.encodeToString(m.periods),
        archived = m.archived,
    )

    companion object {
        fun fromModel(m: Semester, archived: Boolean, active: Boolean): SemesterEntity = SemesterEntity(
            id = m.id,
            name = m.name,
            startDate = m.startDate,
            totalWeeks = m.totalWeeks,
            morningCount = m.morningCount,
            afternoonCount = m.afternoonCount,
            eveningCount = m.eveningCount,
            weekendEnabled = m.weekendEnabled,
            periodsJson = JsonCodec.encodeToString(m.periods),
            archived = archived,
            active = active,
        )
    }
}

@Entity(
    tableName = "courses",
    indices = [Index("semesterId"), Index("dayOfWeek")],
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val semesterId: Long,
    val name: String,
    val teacher: String,
    val location: String,
    val dayOfWeek: Int,
    val startUnit: Int,
    val endUnit: Int,
    val startWeek: Int,
    val endWeek: Int,
    val parity: String,
    val colorIndex: Int,
    val note: String,
    /** -1 表示沿用全局提前量 */
    val leadMinutes: Int,
    /**
     * 精确周次集合的位掩码（第 n 周 = 第 n-1 位）。[-1][Course.WEEKS_UNSET] 表示未设置、
     * 回退到 `startWeek..endWeek + parity`。见 [Course.weeksMask]。
     */
    val weeksMask: Int = -1,
) {
    fun toModel(): Course = Course(
        id = id,
        semesterId = semesterId,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = dayOfWeek,
        startUnit = startUnit,
        endUnit = endUnit,
        startWeek = startWeek,
        endWeek = endWeek,
        parity = runCatching { WeekParity.valueOf(parity) }.getOrDefault(WeekParity.ALL),
        colorIndex = colorIndex,
        note = note,
        leadMinutes = leadMinutes.takeIf { it >= 0 },
        weeksMask = weeksMask,
    )

    fun withModel(c: Course): CourseEntity = copy(
        semesterId = c.semesterId,
        name = c.name,
        teacher = c.teacher,
        location = c.location,
        dayOfWeek = c.dayOfWeek,
        startUnit = c.startUnit,
        endUnit = c.endUnit,
        startWeek = c.startWeek,
        endWeek = c.endWeek,
        parity = c.parity.name,
        colorIndex = c.colorIndex,
        note = c.note,
        leadMinutes = c.leadMinutes ?: -1,
        weeksMask = c.weeksMask,
    )

    companion object {
        fun fromModel(c: Course): CourseEntity = CourseEntity(
            id = c.id,
            semesterId = c.semesterId,
            name = c.name,
            teacher = c.teacher,
            location = c.location,
            dayOfWeek = c.dayOfWeek,
            startUnit = c.startUnit,
            endUnit = c.endUnit,
            startWeek = c.startWeek,
            endWeek = c.endWeek,
            parity = c.parity.name,
            colorIndex = c.colorIndex,
            note = c.note,
            leadMinutes = c.leadMinutes ?: -1,
            weeksMask = c.weeksMask,
        )
    }
}
