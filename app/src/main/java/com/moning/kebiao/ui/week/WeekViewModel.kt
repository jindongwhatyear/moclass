package com.moning.kebiao.ui.week

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.Snapshot
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.schedule.Countdown
import com.moning.kebiao.schedule.ScheduleEngine
import com.moning.kebiao.schedule.buildCountdown
import com.moning.kebiao.schedule.parseDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

data class WeekUi(
    val loading: Boolean = true,
    val semester: Semester? = null,
    val courses: List<Course> = emptyList(),
    val engine: ScheduleEngine? = null,
    val week1Monday: LocalDate? = null,
    val currentWeek: Int = 1,
    val shownWeek: Int = 1,
    val today: LocalDate = LocalDate.now(),
    val countdown: Countdown? = null,
    val settings: AppSettings = AppSettings(),
    val now: LocalDateTime = LocalDateTime.now(),
) {
    fun datesOfWeek(engine: ScheduleEngine?, monday: LocalDate?, week: Int): List<LocalDate> {
        val base = monday ?: return emptyList()
        return (0..6).map { base.plusDays(((week - 1) * 7 + it).toLong()) }
    }

    fun classesOn(date: LocalDate): List<ScheduledClass> = engine?.classesOn(date).orEmpty()

    val hasWeekend: Boolean get() = semester?.weekendEnabled == true

    /**
     * 周视图从左到右显示哪几天。
     *
     * - 不含周末：周一到周五（只有这一种）
     * - 含周末 + 每周起始日 = 周一：`1..7`
     * - 含周末 + 每周起始日 = 周日：把周日挪到最前面（`7,1..6`）。
     *   **只改排列顺序**：每个格子对应的日期仍按"周一是第 (day-1) 天"算，
     *   所以周日那一列是**这一周的第 7 天**，不是上一周的最后一天 —— 用户已确认只要显示顺序。
     */
    val visibleDays: List<Int>
        get() = when {
            !hasWeekend -> (1..5).toList()
            settings.weekStartsOn == 7 -> listOf(7) + (1..6).toList()
            else -> (1..7).toList()
        }
}

class WeekViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = Repository(app)

    private val shownWeekOverride = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    private val clockTick = kotlinx.coroutines.flow.MutableStateFlow(0)

    private val data = combine(
        repository.snapshot,
        shownWeekOverride,
        clockTick,
        SettingsStore.settings,
    ) { snapshot, override, _, settings -> Quad(snapshot, override, settings) }

    private data class Quad(val snapshot: Snapshot?, val override: Int?, val settings: AppSettings)

    val ui: StateFlow<WeekUi> = data
        .map { (snapshot, override, settings) -> build(snapshot, settings, override) }
        .stateIn(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default),
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = WeekUi(),
        )

    private fun build(snapshot: Snapshot?, settings: AppSettings, override: Int?): WeekUi {
        if (snapshot == null) return WeekUi(loading = false, settings = settings)
        val now = LocalDateTime.now()
        val engine = snapshot.engine
        val todayWeek = engine.weekOf(now.toLocalDate()) ?: 1
        return WeekUi(
            loading = false,
            semester = snapshot.semester,
            courses = snapshot.courses,
            engine = engine,
            week1Monday = engine.week1Monday,
            currentWeek = todayWeek,
            shownWeek = override ?: todayWeek,
            today = now.toLocalDate(),
            // 顶部那一栏不限时长：今天后面还有课就该一直显示着，多晚都一样
            countdown = buildCountdown(engine, now),
            settings = settings,
            now = now,
        )
    }

    fun showWeek(week: Int) {
        shownWeekOverride.value = week
    }

    fun backToToday() {
        shownWeekOverride.value = null
    }

    /** 界面每 30 秒调用一次，让倒计时文案推进 */
    fun tick() {
        clockTick.value += 1
    }

    fun delete(clazz: ScheduledClass) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteCourse(clazz.course)
            SchedulerInvalidation.signal()
        }
    }

    fun updateLocation(clazz: ScheduledClass, location: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertCourse(clazz.course.copy(location = location))
            SchedulerInvalidation.signal()
        }
    }
}

fun LocalDate.isSameDay(other: LocalDate): Boolean = this == other

fun LocalDate.shortLabel(): String = "${monthValue}/${dayOfMonth}"

fun LocalDate.weekLabel(): String = when (dayOfWeek.value) {
    1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"; 5 -> "周五"; 6 -> "周六"; else -> "周日"
}

fun parseToday(text: String): LocalDate = parseDate(text)
