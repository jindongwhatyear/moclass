package com.moning.kebiao.data

import android.content.Context
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.Semester
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CourseDto(
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int,
    val startUnit: Int,
    val endUnit: Int,
    val startWeek: Int = 1,
    val endWeek: Int = 20,
    val parity: String = "ALL",
    val colorIndex: Int = 0,
    val note: String = "",
    val leadMinutes: Int? = null,
)

@Serializable
data class SemesterDto(
    val name: String = "本学期",
    val startDate: String = "",
    val totalWeeks: Int = 20,
    val morningCount: Int = 4,
    val afternoonCount: Int = 4,
    val eveningCount: Int = 0,
    val weekendEnabled: Boolean = false,
    val periods: List<com.moning.kebiao.data.model.Period> = emptyList(),
)

@Serializable
data class BackupFile(
    val version: Int = 1,
    val semester: SemesterDto,
    val courses: List<CourseDto>,
)

object Backup {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun encode(snapshot: Snapshot): String = json.encodeToString(
        BackupFile.serializer(),
        BackupFile(
            semester = SemesterDto(
                name = snapshot.semester.name,
                startDate = snapshot.semester.startDate,
                totalWeeks = snapshot.semester.totalWeeks,
                morningCount = snapshot.semester.morningCount,
                afternoonCount = snapshot.semester.afternoonCount,
                eveningCount = snapshot.semester.eveningCount,
                weekendEnabled = snapshot.semester.weekendEnabled,
                periods = snapshot.semester.periods,
            ),
            courses = snapshot.courses.map {
                CourseDto(
                    name = it.name,
                    teacher = it.teacher,
                    location = it.location,
                    dayOfWeek = it.dayOfWeek,
                    startUnit = it.startUnit,
                    endUnit = it.endUnit,
                    startWeek = it.startWeek,
                    endWeek = it.endWeek,
                    parity = it.parity.name,
                    colorIndex = it.colorIndex,
                    note = it.note,
                    leadMinutes = it.leadMinutes,
                )
            },
        ),
    )

    fun decode(text: String): Result<Pair<Semester, List<Course>>> = runCatching {
        val file = json.decodeFromString(BackupFile.serializer(), text)
        val semester = Semester(
            name = file.semester.name,
            startDate = file.semester.startDate,
            totalWeeks = file.semester.totalWeeks,
            morningCount = file.semester.morningCount,
            afternoonCount = file.semester.afternoonCount,
            eveningCount = file.semester.eveningCount,
            weekendEnabled = file.semester.weekendEnabled,
            periods = file.semester.periods,
        )
        val courses = file.courses.map {
            Course(
                semesterId = 0,
                name = it.name,
                teacher = it.teacher,
                location = it.location,
                dayOfWeek = it.dayOfWeek,
                startUnit = it.startUnit,
                endUnit = it.endUnit,
                startWeek = it.startWeek,
                endWeek = it.endWeek,
                parity = runCatching { com.moning.kebiao.data.model.WeekParity.valueOf(it.parity) }
                    .getOrDefault(com.moning.kebiao.data.model.WeekParity.ALL),
                colorIndex = it.colorIndex,
                note = it.note,
                leadMinutes = it.leadMinutes,
            )
        }
        semester to courses
    }

    fun fileName(): String = "课表-${java.time.LocalDate.now()}.json"

    fun write(context: Context, uri: android.net.Uri, text: String): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            ?: error("无法写入")
    }

    fun read(context: Context, uri: android.net.Uri): Result<String> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("无法读取")
    }
}
