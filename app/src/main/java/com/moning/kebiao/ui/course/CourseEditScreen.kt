package com.moning.kebiao.ui.course

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.Course
import com.moning.kebiao.data.model.CoursePalette
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.WeekParity
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.ui.ChipRow
import com.moning.kebiao.ui.ColorPicker
import com.moning.kebiao.ui.NumericInputRow
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.Stepper
import com.moning.kebiao.ui.SwitchLine
import com.moning.kebiao.ui.WeekDayNames
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditScreen(
    semesterId: Long,
    courseId: Long,
    presetDay: Int,
    presetUnit: Int,
    onBack: () -> Unit,
) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val repository = remember { Repository(app) }
    val scope = rememberCoroutineScope()

    var semester by remember { mutableStateOf<Semester?>(null) }
    var draft by remember { mutableStateOf<Course?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(courseId) {
        val existing = if (courseId > 0) repository.course(courseId) else null
        val target = existing?.let { repository.semesterById(it.semesterId) }
            ?: repository.semesterById(semesterId)
            ?: repository.activeSemester()
        semester = target
        draft = existing ?: target?.let {
            Course(
                semesterId = it.id,
                name = "",
                dayOfWeek = presetDay.coerceIn(1, if (it.weekendEnabled) 7 else 5),
                startUnit = presetUnit.coerceIn(1, it.totalUnits),
                endUnit = presetUnit.coerceIn(1, it.totalUnits),
                startWeek = 1,
                endWeek = it.totalWeeks,
                colorIndex = (0 until CoursePalette.size).random(),
            )
        }
        loaded = true
    }

    val current = draft
    val term = semester

    Scaffold(
                topBar = {
            PageTopBar(if (courseId > 0) "编辑课程" else "添加课程", onBack) {
                if (courseId > 0 && current != null) {
                    IconButton(onClick = {
                        scope.launch {
                            repository.deleteCourse(current)
                            SchedulerInvalidation.signal()
                            onBack()
                        }
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除")
                    }
                }
                IconButton(
                    enabled = current != null && current.name.isNotBlank() && term != null,
                    onClick = {
                        val course = current ?: return@IconButton
                        scope.launch {
                            repository.upsertCourse(course.copy(name = course.name.trim()))
                            SchedulerInvalidation.signal()
                            onBack()
                        }
                    },
                ) {
                    Icon(Icons.Default.Check, contentDescription = "保存")
                }
                // 连着排课时的批量入口：存完直接跳到下一节，保留星期与地点
                if (term != null && courseId == 0L) {
                    IconButton(
                        enabled = current?.name?.isNotBlank() == true,
                        onClick = {
                            val course = current ?: return@IconButton
                            val nextUnit = (course.endUnit + 1).coerceAtMost(term.totalUnits)
                            scope.launch {
                                repository.upsertCourse(course.copy(name = course.name.trim()))
                                SchedulerInvalidation.signal()
                                draft = course.copy(
                                    id = 0,
                                    name = "",
                                    startUnit = nextUnit,
                                    endUnit = nextUnit,
                                    colorIndex = (course.colorIndex + 1) % CoursePalette.size,
                                )
                            }
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "保存并继续添加")
                    }
                }
            }
        },
    ) { padding ->
        if (!loaded || current == null || term == null) {
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (loaded) Text(
                    "没有可用学期，请先在设置中创建",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            return@Scaffold
        }

        val units = term.totalUnits
        fun update(patch: Course.() -> Course) {
            draft = current.patch()
        }
        val timeRange = term.timeRange(current.startUnit, current.endUnit)?.let { (a, b) ->
            "${formatClock(a.start)} - ${formatClock(b.end)}"
        } ?: "时间待设置"
        val dayName = WeekDayNames.getOrElse(current.dayOfWeek - 1) { "周${current.dayOfWeek}" }

        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SectionCard("课程信息") {
                OutlinedTextField(
                    value = current.name,
                    onValueChange = { v -> update { copy(name = v) } },
                    label = { Text("课程名称") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
                OutlinedTextField(
                    value = current.location,
                    onValueChange = { v -> update { copy(location = v) } },
                    label = { Text("上课地点") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
                OutlinedTextField(
                    value = current.teacher,
                    onValueChange = { v -> update { copy(teacher = v) } },
                    label = { Text("老师") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
                OutlinedTextField(
                    value = current.note,
                    onValueChange = { v -> update { copy(note = v) } },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            SectionCard("时间", "当前：$dayName · 第${current.startUnit}-${current.endUnit}节 · $timeRange") {
                ChipRow(
                    options = WeekDayNames,
                    selected = current.dayOfWeek - 1,
                    onSelect = { index -> update { copy(dayOfWeek = index + 1) } },
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Spacer(Modifier.height(4.dp))
                Stepper(
                    label = "开始节次",
                    value = current.startUnit,
                    range = 1..units,
                    onValueChange = { v ->
                        update { copy(startUnit = v, endUnit = v.coerceAtLeast(endUnit)) }
                    },
                    hint = term.periods.getOrNull(current.startUnit - 1)?.let { "${formatClock(it.start)} 上课" },
                )
                SectionLine()
                Stepper(
                    label = "结束节次",
                    value = current.endUnit,
                    range = 1..units,
                    onValueChange = { v -> update { copy(endUnit = v.coerceAtLeast(startUnit)) } },
                    hint = term.periods.getOrNull(current.endUnit - 1)?.let { "${formatClock(it.end)} 下课" },
                )
            }

            SectionCard("周次", "点格子开关某一周；也可以先用下面的快捷按钮打底，再单独去掉某几周") {
                // 没设过掩码的课：用 startWeek..endWeek 作为初始集合
                val initialMask = if (current.weeksMask != Course.WEEKS_UNSET) {
                    current.weeksMask
                } else {
                    // IntRange 是 Iterable 不是 Collection，先转成 List
                    Course.encodeWeeks((current.startWeek..current.endWeek).toList())
                }
                WeekCustomPicker(
                    totalWeeks = term.totalWeeks,
                    mask = initialMask,
                    onMaskChange = { newMask ->
                        val weeks = Course.decodeWeeks(newMask)
                        update {
                            copy(
                                weeksMask = newMask,
                                // 同步旧的区间/单双周字段，保证导出、备份和旧逻辑也能看懂
                                startWeek = weeks.firstOrNull() ?: startWeek,
                                endWeek = weeks.lastOrNull() ?: endWeek,
                                parity = Course.parityOf(newMask),
                            )
                        }
                    },
                )
            }

            SectionCard("颜色") {
                ColorPicker(
                    selected = current.colorIndex,
                    onSelect = { index -> update { copy(colorIndex = index) } },
                    palette = CoursePalette,
                )
            }

            SectionCard(
                "提前提醒",
                "全局设置为课前 ${SettingsStore.current.leadMinutes} 分钟",
            ) {
                val custom = current.leadMinutes != null
                SwitchLine(
                    "为这门课单独设置",
                    checked = custom,
                    onChange = { on -> update { copy(leadMinutes = if (on) 10 else null) } },
                )
                if (custom) {
                    SectionLine()
                    // 可以直接输入分钟数，也可以点加减微调
                    NumericInputRow(
                        label = "课前提醒",
                        value = current.leadMinutes ?: 10,
                        range = 0..120,
                        onValueChange = { v -> update { copy(leadMinutes = v) } },
                        suffix = "分钟",
                        hint = "可直接输入数字",
                    )
                }
                SettingRow("下课后", "自动播报今日下一节课，可在设置中关闭")
            }
        }
    }
}

/**
 * 自定义周次选择：**每一周都能单独开关**。
 *
 * 为什么不用"区间 + 单双周"：那套只能表达连续区间或整段单/双周，
 * 没法表达"整学期都上，但第 6 周调课不上"这种常见需求。
 *
 * 交互：
 * - 点某一周 -> 切换它的选中状态（这就是"单独去掉第 6 周"的做法）
 * - 快捷按钮打底：全选 / 清空 / 单周 / 双周，再手动微调
 * - 掩码最多支持 31 周（位宽限制），学期周数超过时提示
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WeekCustomPicker(
    totalWeeks: Int,
    mask: Int,
    onMaskChange: (Int) -> Unit,
) {
    val selected = Course.decodeWeeks(mask).toSet()
    val limit = minOf(totalWeeks, 31)

    fun toggle(week: Int) {
        val now = selected.toMutableSet()
        if (!now.add(week)) now.remove(week)
        onMaskChange(Course.encodeWeeks(now))
    }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        // 快捷打底
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                onMaskChange(Course.encodeWeeks((1..limit).toList()))
            }) { Text("全选") }
            OutlinedButton(onClick = {
                onMaskChange(Course.encodeWeeks((1..limit).filter { it % 2 == 1 }))
            }) { Text("单周") }
            OutlinedButton(onClick = {
                onMaskChange(Course.encodeWeeks((1..limit).filter { it % 2 == 0 }))
            }) { Text("双周") }
            OutlinedButton(onClick = { onMaskChange(0) }) { Text("清空") }
        }

        Spacer(Modifier.height(10.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (1..limit).forEach { w ->
                val on = w in selected
                Surface(
                    onClick = { toggle(w) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (on) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            "$w",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (on) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            buildString {
                append("已选 ${selected.size} 周")
                if (selected.isEmpty()) {
                    append("（这门课将不会出现在任何一周）")
                } else {
                    val gaps = selected.sorted().let { list ->
                        buildList {
                            var start = list.first(); var prev = start
                            for (w in list.drop(1)) {
                                if (w == prev + 1) { prev = w; continue }
                                add(if (start == prev) "$start" else "$start-$prev")
                                start = w; prev = w
                            }
                            add(if (start == prev) "$start" else "$start-$prev")
                        }
                    }
                    append("：第 ").append(gaps.joinToString("、")).append(" 周")
                }
                if (totalWeeks > 31) append("\n注意：一学期最多支持逐周选择 31 周")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
