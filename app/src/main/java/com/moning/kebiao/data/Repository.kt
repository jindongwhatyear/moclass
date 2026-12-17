package com.moning.kebiao.data

import android.content.Context
import com.moning.kebiao.data.db.AppDatabase
import com.moning.kebiao.data.db.entity.CourseEntity
import com.moning.kebiao.data.db.entity.SemesterEntity
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.schedule.ScheduleEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction

/** 一次渲染/调度所需的完整快照 */
data class SemesterFlags(val active: Boolean, val archived: Boolean)

data class Snapshot(
    val semester: Semester,
    val courses: List<Course>,
) {
    val engine: ScheduleEngine by lazy { ScheduleEngine(semester, courses, SettingsStore.current.weekAdjust) }
}

class Repository(context: Context) {
    private val db = AppDatabase.get(context)
    private val semesterDao = db.semesterDao()
    private val courseDao = db.courseDao()

    /**
     * 把全局作息叠加到学期上。
     *
     * 作息（节数 / 每节时间）从 v1.9.0 起是**全局**的（见 `docs/设置逻辑方案.md`）：
     * 切换课表不许动它。但下游（周视图、`ScheduleEngine`、桌面小部件、课程编辑）
     * 全都是从 `Semester` 上读这几个字段的 —— 与其改十几处调用点、还要让单测都跟着造设置，
     * 不如在**读学期这一个入口**把全局值盖上去。
     *
     * 不覆盖的：`startDate` / `totalWeeks` / `weekendEnabled` —— 这些**跟着课表走**（用户已确认）。
     */
    private fun Semester.withGlobalSchedule(): Semester {
        val s = SettingsStore.current
        return copy(
            morningCount = s.morningCount,
            afternoonCount = s.afternoonCount,
            eveningCount = s.eveningCount,
            periods = s.resolvedPeriods(),
        )
    }

    /**
     * **不做全局作息叠加**的原始学期行。
     *
     * 只给 [ScheduleMigration] 用：迁移要读的正是"老数据里学期行上那份作息"，
     * 叠加之后拿到的是全局默认值，等于没迁。
     */
    suspend fun activeSemesterRaw(): Semester? = semesterDao.active()?.toModel()

    suspend fun ensureSeeded() {
        if (semesterDao.all().isEmpty()) {
            val seed = defaultSemester()
            val id = semesterDao.insert(SemesterEntity.fromModel(seed, archived = false, active = true))
            semesterDao.makeActive(id)
        }
        repairStoredSchedule()
    }

    /**
     * 把数据库里各学期存的作息刷成**全局作息**。
     *
     * v1.9.0 起"作息与时长"是全局的（切课表不动它们），学期行里那份 `periodsJson` 是历史遗留，
     * 一直没人更新 —— 一旦哪条读法漏了叠加（见 [loadSnapshotNow] 的注释），提醒就会按旧节次时间走。
     * 幂等：只在不一致时写。
     */
    private suspend fun repairStoredSchedule() {
        val settings = SettingsStore.current
        val wantPeriods = settings.resolvedPeriods()
        val wantCounts = Triple(settings.morningCount, settings.afternoonCount, settings.eveningCount)
        runCatching {
            for (entity in semesterDao.all()) {
                val model = entity.toModel()
                val counts = Triple(model.morningCount, model.afternoonCount, model.eveningCount)
                if (model.periods == wantPeriods && counts == wantCounts) continue
                semesterDao.update(
                    SemesterEntity.fromModel(
                        model.copy(
                            morningCount = wantCounts.first,
                            afternoonCount = wantCounts.second,
                            eveningCount = wantCounts.third,
                            periods = wantPeriods,
                        ),
                        archived = entity.archived,
                        active = entity.active,
                    ),
                )
            }
        }
    }

    /**
     * 当前课表 + 它的课程。
     *
     * `combine` 了 `SettingsStore.settings`：因为作息现在是全局的、由 [withGlobalSchedule] 叠加进来，
     * **改作息不会碰数据库**，只订阅 Room 的话界面会一直显示旧时间（踩过：改完节数回周视图还是 10 节）。
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val snapshot: Flow<Snapshot> = combine(
        semesterDao.observeActive()
            .filterNotNull()
            .flatMapLatest { active ->
                courseDao.observeFor(active.id).map { active to it }
            },
        SettingsStore.settings,
    ) { (active, courses), _ ->
        Snapshot(active.toModel().withGlobalSchedule(), courses.map { it.toModel() })
    }

    val emptySnapshot: Flow<Snapshot> = flowOf(Snapshot(defaultSemester(), emptyList()))

    suspend fun activeSemester(): Semester? = semesterDao.active()?.toModel()?.withGlobalSchedule()

    suspend fun semesters(): List<Semester> =
        semesterDao.all().map { it.toModel().withGlobalSchedule() }

    suspend fun observeSemesters(): Flow<List<Semester>> =
        combine(semesterDao.observeAll(), SettingsStore.settings) { list, _ ->
            list.map { it.toModel().withGlobalSchedule() }
        }

    suspend fun saveSemester(model: Semester): Long {
        val entity = semesterDao.byId(model.id)
        return if (entity == null) {
            val id = semesterDao.insert(SemesterEntity.fromModel(model, archived = false, active = false))
            if (semesterDao.active() == null) semesterDao.makeActive(id)
            SchedulerInvalidation.signal()
            id
        } else {
            semesterDao.update(entity.withModel(model))
            SchedulerInvalidation.signal()
            model.id
        }
    }

    suspend fun setActiveSemester(id: Long) = db.withTransaction {
        semesterDao.makeActive(id)
        SchedulerInvalidation.signal()
    }

    suspend fun setArchived(id: Long, archived: Boolean) {
        semesterDao.setArchived(id, archived)
        SchedulerInvalidation.signal()
    }

    suspend fun upsertCourse(course: Course): Long {
        val entity = CourseEntity.fromModel(course)
        return if (course.id == 0L) {
            courseDao.insert(entity).also { SchedulerInvalidation.signal() }
        } else {
            courseDao.update(entity)
            SchedulerInvalidation.signal()
            course.id
        }
    }

    suspend fun deleteCourse(course: Course) {
        courseDao.delete(CourseEntity.fromModel(course))
        SchedulerInvalidation.signal()
    }

    suspend fun coursesOf(semesterId: Long): List<Course> = courseDao.forSemester(semesterId).map { it.toModel() }

    suspend fun course(id: Long): Course? = courseDao.byId(id)?.toModel()

    suspend fun semesterById(id: Long): Semester? =
        semesterDao.byId(id)?.toModel()?.withGlobalSchedule()

    /** 带「是否当前 / 是否归档」的学期条目 */
    val semesterItems: Flow<List<Pair<Semester, SemesterFlags>>> = semesterDao.observeAll().map { list ->
        list.map { it.toModel().withGlobalSchedule() to SemesterFlags(it.active, it.archived) }
    }

    suspend fun deleteSemester(id: Long) = db.withTransaction {
        courseDao.clearSemester(id)
        semesterDao.byId(id)?.let { semesterDao.delete(it) }
        if (semesterDao.active() == null) {
            semesterDao.all().firstOrNull()?.let { semesterDao.makeActive(it.id) } ?: ensureSeeded()
        }
        SchedulerInvalidation.signal()
    }

    suspend fun replaceCourses(semesterId: Long, list: List<Course>) = db.withTransaction {
        courseDao.clearSemester(semesterId)
        list.forEach { courseDao.insert(CourseEntity.fromModel(it.copy(semesterId = semesterId, id = 0))) }
        SchedulerInvalidation.signal()
    }

    /** 导入：覆盖当前学期的作息与课程表 */
    suspend fun applyImport(model: Semester, courses: List<Course>) = db.withTransaction {
        val activeEntity = semesterDao.active()
        val targetId = if (activeEntity == null) {
            semesterDao.insert(SemesterEntity.fromModel(model, archived = false, active = true))
        } else {
            semesterDao.update(
                activeEntity.withModel(
                    model.copy(
                        id = activeEntity.id,
                        startDate = model.startDate.ifBlank { activeEntity.startDate },
                        name = model.name.ifBlank { activeEntity.name },
                    ),
                ),
            )
            activeEntity.id
        }
        courseDao.clearSemester(targetId)
        courses.forEach { courseDao.insert(CourseEntity.fromModel(it.copy(semesterId = targetId, id = 0))) }
        SchedulerInvalidation.signal()
    }

    /**
     * 导入为一门**新**学期，并切为当前学期。
     *
     * 与 [applyImport] 的区别：不动现有学期，新建一条记录，避免覆盖掉用户已有的课表。
     */
    suspend fun importAsNewSemester(model: Semester, courses: List<Course>): Long = db.withTransaction {
        val newId = semesterDao.insert(SemesterEntity.fromModel(model, archived = false, active = false))
        courses.forEach { courseDao.insert(CourseEntity.fromModel(it.copy(semesterId = newId, id = 0))) }
        semesterDao.makeActive(newId)
        SchedulerInvalidation.signal()
        newId
    }

    suspend fun loadSnapshotNow(): Snapshot? {
        val active = semesterDao.active() ?: return null
        // 2026-10-13 修（真机 bug）：这里以前漏了 withGlobalSchedule()。
        // 界面走 snapshot（叠加了全局作息，显示正确），而**倒计时 / 排期 / 闹钟 / 桌面小部件**
        // 全走这个方法 —— 它们拿的是数据库里那份**旧作息**。
        // 真机表现：学期行里还是 4 节的旧表（08:20-10:00 / 10:20-12:00 / 14:00-15:40 / 16:00-17:40），
        // 而课程用的是 1~8 节，超出 4 节的节次被算到最后那一节上 ——
        // 于是"线性代数 第5-6节"被当成 16:00-17:40，16:13 时焦点通知显示
        // "上课中，距下课88分钟"，而当天那时根本没有课。
        return Snapshot(
            active.toModel().withGlobalSchedule(),
            courseDao.forSemester(active.id).map { it.toModel() },
        )
    }
}
