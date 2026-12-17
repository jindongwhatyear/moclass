package com.moning.kebiao.ui.week

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moning.kebiao.R
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.ScheduledClass
import com.moning.kebiao.data.model.WeekParity
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.schedule.CountdownKind
import com.moning.kebiao.schedule.ScheduleEngine
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.ui.appViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekScreen(
    onOpenSettings: () -> Unit,
    onOpenHoliday: () -> Unit,
    onEditCourse: (Long) -> Unit,
    onAddCourse: (day: Int, unit: Int) -> Unit,
) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val vm = appViewModel { WeekViewModel(app) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var detailFor by remember { mutableStateOf<ScheduledClass?>(null) }
    var quickFor by remember { mutableStateOf<ScheduledClass?>(null) }
    var locationFor by remember { mutableStateOf<ScheduledClass?>(null) }
    /** 点到的格子里有多门课时，先把这一格的课全部列出来让用户选 */
    var slotFor by remember { mutableStateOf<List<ScheduledClass>?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            vm.tick()
        }
    }

    val semester = ui.semester
    // 首帧组合时数据还没到，ui.currentWeek 只是默认值 1。所以光靠 initialPage 不够，
    // 必须在数据到达后主动滚到本周，否则会一直停在第 1 周（踩过）。
    val pagerState = rememberPagerState(
        initialPage = max(0, ui.currentWeek - 1),
        pageCount = { semester?.totalWeeks ?: 1 },
    )
    /** 用户是否用手势翻过周。翻过就不再自动拉回本周；点「回到本周」会清掉它。 */
    var userPaged by remember { mutableStateOf(false) }

    // 数据到位后，若用户还没手动翻过，就滚到本周
    LaunchedEffect(semester?.id, ui.loading) {
        if (ui.loading || semester == null || userPaged) return@LaunchedEffect
        val target = (ui.currentWeek - 1).coerceIn(0, (semester.totalWeeks - 1).coerceAtLeast(0))
        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
    }
    // 翻页 -> 记录当前显示的周；手势翻页时标记为用户操作
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) userPaged = true
        }
    }
    LaunchedEffect(pagerState.settledPage) {
        vm.showWeek(pagerState.settledPage + 1)
    }
    // 点「回到本周」：shownWeek 追平 currentWeek 时清除标记并滚过去
    LaunchedEffect(ui.shownWeek, ui.currentWeek) {
        if (!userPaged && ui.shownWeek == ui.currentWeek) {
            val target = (ui.currentWeek - 1).coerceAtLeast(0)
            if (pagerState.currentPage != target) pagerState.animateScrollToPage(target)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 左上角放 App 图标（和桌面/启动器上那张插画一致），学期文字相应右移。
                        // 用 drawable-nodpi/ic_app_icon.png（= mipmap-xxxhdpi/ic_launcher.png 的全幅版本）：
                        // 直接引 R.mipmap.ic_launcher 在 API 26+ 会拿到自适应图标，四周带 18/108 的透明边，
                        // 缩到顶栏尺寸后又小又空。
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .border(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(9.dp),
                                ),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_app_icon),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                semester?.name ?: stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                buildString {
                                    append("第 ").append(ui.shownWeek).append(" 周")
                                    if (ui.shownWeek != ui.currentWeek) append("   ·   本周在第 ").append(ui.currentWeek).append(" 周")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (ui.shownWeek != ui.currentWeek) {
                        Text(
                            "回到本周",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable {
                                    // 清掉"手动翻过"的标记，并直接滚回本周
                                    userPaged = false
                                    scope.launch { pagerState.animateScrollToPage(ui.currentWeek - 1) }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    // 假期模式的入口就在设置左边：它是个"临时改主意"的开关，
                    // 藏在设置两级之下既难进，也看不出当前开没开。
                    val holidayOn = ui.settings.holidays.isNotEmpty()
                    val onHolidayToday = ui.settings.isHoliday(ui.today)
                    Text(
                        if (onHolidayToday) "假期中" else "假期",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (holidayOn) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            onHolidayToday -> MaterialTheme.colorScheme.primary
                            holidayOn -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenHoliday)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onAddCourse(ui.today.dayOfWeek.value, 1) }) {
                Icon(Icons.Default.Add, contentDescription = "添加课程")
            }
        },
    ) { padding ->
        if (semester == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(if (ui.loading) "加载中…" else "请先在设置里创建学期")
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize()) {
            CountdownStrip(ui)
            if (ui.courses.isEmpty()) {
                FirstRunCard(
                    onPickSemester = onOpenSettings,
                    onAddFirst = { onAddCourse(ui.today.dayOfWeek.value, 1) },
                )
            }
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val week = page + 1
                WeekGrid(
                    ui = ui,
                    week = week,
                    onOpen = { detailFor = it },
                    onOpenSlot = { slotFor = it },
                    onAddAt = { day, unit -> onAddCourse(day, unit) },
                    onQuickActions = { quickFor = it },
                )
            }
        }
    }

    detailFor?.let { clazz ->
        ClassDetailDialog(
            clazz = clazz,
            semester = ui.semester,
            onDismiss = { detailFor = null },
            onEdit = { detailFor = null; onEditCourse(clazz.course.id) },
            onDelete = { vm.delete(clazz); detailFor = null },
            onMoveLocation = { detailFor = null; locationFor = clazz },
        )
    }

    quickFor?.let { clazz ->
        AlertDialog(
            onDismissRequest = { quickFor = null },
            title = { Text(clazz.course.name) },
            text = {
                Text("${clazz.course.dayOfWeek.let { d -> com.moning.kebiao.ui.WeekDayNames.getOrElse(d - 1) { "$d" } }} " +
                    "第${clazz.startUnit}-${clazz.endUnit}节  ${formatClock(clazz.startMinutes)}-${formatClock(clazz.endMinutes)}" +
                    (clazz.location.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: ""))
            },
            confirmButton = {
                TextButton(onClick = { quickFor = null; onEditCourse(clazz.course.id) }) { Text("编辑") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { quickFor = null; locationFor = clazz }) { Text("改地点") }
                    TextButton(onClick = { quickFor = null; vm.delete(clazz) }) { Text("删除") }
                }
            },
        )
    }

    locationFor?.let { clazz ->
        var text by remember { mutableStateOf(clazz.location) }
        AlertDialog(
            onDismissRequest = { locationFor = null },
            title = { Text("改地点 · ${clazz.course.name}") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("上课地点") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.updateLocation(clazz, text.trim()); locationFor = null }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { locationFor = null }) { Text("取消") } },
        )
    }

    slotFor?.let { list ->
        SlotCoursesDialog(
            courses = list,
            shownWeek = ui.shownWeek,
            semester = ui.semester,
            onDismiss = { slotFor = null },
            onPick = { picked ->
                slotFor = null
                detailFor = picked
            },
            onEdit = { picked ->
                slotFor = null
                onEditCourse(picked.course.id)
            },
        )
    }
}

/**
 * 一格多课时的「课程详情」弹窗：列出这一格的**全部**课程。
 *
 * 每门课都给出周次 / 节次时间 / 地点，并带「非本周」标记和编辑入口，
 * 这样学生一眼能看清"这一格平时都有什么课"。
 */
@Composable
private fun SlotCoursesDialog(
    courses: List<ScheduledClass>,
    shownWeek: Int,
    semester: com.moning.kebiao.data.model.Semester?,
    onDismiss: () -> Unit,
    onPick: (ScheduledClass) -> Unit,
    onEdit: (ScheduledClass) -> Unit,
) {
    // 本周要上的排前面
    val sorted = remember(courses, shownWeek) {
        courses.sortedWith(
            compareByDescending<ScheduledClass> { appliesInWeek(it.course, shownWeek) }
                .thenBy { it.course.startWeek }
                .thenBy { it.course.name },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "这一格有 ${courses.size} 门课",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column {
                sorted.forEachIndexed { index, c ->
                    val applicable = appliesInWeek(c.course, shownWeek)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(c) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.course.name + if (applicable) "" else "（非本周）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (applicable) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (applicable) colorAt(c.course.colorIndex)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                buildString {
                                    append(weekRangeText(c.course.startWeek, c.course.endWeek, c.course.parity))
                                    append("  |  第${c.startUnit}节")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (c.location.isNotBlank()) {
                                Text(
                                    c.location,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(onClick = { onEdit(c) }) { Text("编辑") }
                    }
                    if (index != sorted.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }
                // 节次时间只跟"这一格"有关，放在末尾说明一次即可
                val first = courses.firstOrNull()
                if (first != null) {
                    Spacer(Modifier.height(8.dp))
                    val timeRange = semester?.timeRange(first.startUnit, first.endUnit)
                        ?.let { (a, b) -> "${formatClock(a.start)}-${formatClock(b.end)}" }
                        ?: "${formatClock(first.startMinutes)}-${formatClock(first.endMinutes)}"
                    Text(
                        "第${first.startUnit}-${first.endUnit}节  $timeRange · 点课程名看完整详情",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 这门课在第 [week] 周上不上（周次范围 + 单双周） */
private fun appliesInWeek(course: com.moning.kebiao.data.model.Course, week: Int): Boolean {
    if (week < course.startWeek || week > course.endWeek) return false
    return when (course.parity) {
        WeekParity.ALL -> true
        WeekParity.ODD -> week % 2 == 1
        WeekParity.EVEN -> week % 2 == 0
    }
}

private fun weekRangeText(start: Int, end: Int, parity: WeekParity): String {
    val base = if (start == end) "第 $start 周" else "第 $start-$end 周"
    return when (parity) {
        WeekParity.ODD -> "$base（单周）"
        WeekParity.EVEN -> "$base（双周）"
        else -> base
    }
}

@Composable
private fun FirstRunCard(onPickSemester: () -> Unit, onAddFirst: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                .compositeOver(MaterialTheme.colorScheme.surface),
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("先把课表建起来", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "第 1 步 确认开学日期与每节课时间；第 2 步 点课表格子或右下角 + 添加课程。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onPickSemester, modifier = Modifier.weight(1f)) { Text("学期与作息") }
                Button(onClick = onAddFirst, modifier = Modifier.weight(1f)) { Text("添加课程") }
            }
        }
    }
}

@Composable
private fun ClassDetailDialog(
    clazz: ScheduledClass,
    semester: com.moning.kebiao.data.model.Semester?,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveLocation: () -> Unit,
) {
    val timeRange = semester?.timeRange(clazz.startUnit, clazz.endUnit)
        ?.let { (a, b) -> "${formatClock(a.start)} - ${formatClock(b.end)}" }
        ?: "${formatClock(clazz.startMinutes)} - ${formatClock(clazz.endMinutes)}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(clazz.course.name) },
        text = {
            Column {
                DetailLine("时间", "${clazz.date}  第${clazz.startUnit}-${clazz.endUnit}节  $timeRange")
                DetailLine("地点", clazz.course.location.ifBlank { "未填写" })
                DetailLine("老师", clazz.course.teacher.ifBlank { "未填写" })
                DetailLine("周次", "第${clazz.course.startWeek}-${clazz.course.endWeek}周 · ${clazz.course.parity.label}")
                if (clazz.course.note.isNotBlank()) DetailLine("备注", clazz.course.note)
                DetailLine(
                    "提前提醒",
                    clazz.course.leadMinutes?.let { "课前 $it 分钟" } ?: "跟随全局设置",
                )
            }
        },
        confirmButton = { TextButton(onClick = onEdit) { Text("编辑") } },
        dismissButton = {
            Row {
                TextButton(onClick = onMoveLocation) { Text("改地点") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.width(64.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CountdownStrip(ui: WeekUi) {
    val countdown = ui.countdown ?: return
    val inClass = countdown.kind == CountdownKind.IN_CLASS
    val accent = when (countdown.kind) {
        CountdownKind.IN_CLASS -> MaterialTheme.colorScheme.error
        CountdownKind.BEFORE_CLASS -> MaterialTheme.colorScheme.primary
        CountdownKind.IDLE -> MaterialTheme.colorScheme.outline
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = accent.copy(alpha = 0.16f)
                .compositeOver(MaterialTheme.colorScheme.surface),
        ),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when (countdown.kind) {
                        CountdownKind.IN_CLASS -> "上课中 · 距下课 ${max(1, countdown.minutes)} 分钟"
                        CountdownKind.BEFORE_CLASS -> "距上课还有 ${max(1, countdown.minutes)} 分钟"
                        CountdownKind.IDLE -> countdown.detail
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (inClass) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (countdown.kind != CountdownKind.IDLE) {
                    Text(
                        listOf(countdown.lessonName, countdown.location, countdown.detail)
                            .filter { it.isNotBlank() }.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 格高交给 GridMetrics（自动 / 手动可调），这里只负责读设置 */
/**
 * 左侧节次栏宽度。
 *
 * 2026-10-09 从 46dp 加到 54dp：那一栏现在写的是**起止时间**（`08:00-08:45`，11 个字符），
 * 只写开始时间时 46dp 够用，写全了就会顶到边。7 天每列少分到 1dp 出头，看不出来。
 */
private val GutterWidth = 54.dp

@Composable
private fun WeekGrid(
    ui: WeekUi,
    week: Int,
    onOpen: (ScheduledClass) -> Unit,
    onOpenSlot: (List<ScheduledClass>) -> Unit,
    onAddAt: (day: Int, unit: Int) -> Unit,
    onQuickActions: (ScheduledClass) -> Unit,
) {
    val semester = ui.semester ?: return
    val engine = ui.engine ?: return
    val monday = ui.week1Monday ?: return
    val days = ui.visibleDays
    // 格高可以在设置里手动调（课少的学期把格子调高，整张表更清楚），默认按节数自动
    val display by SettingsStore.settings.collectAsStateWithLifecycle()
    val units = max(1, semester.totalUnits)
    val rowH = GridMetrics.rowHeightDp(units, display.rowHeightDp).dp
    val dark = isSystemInDarkTheme()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
    ) {
        // 表头
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Spacer(Modifier.width(GutterWidth))
            days.forEach { day ->
                val date = monday.plusDays(((week - 1) * 7 + (day - 1)).toLong())
                val isToday = date == ui.today && week == ui.currentWeek
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        date.weekLabel(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${date.monthValue}/${date.dayOfMonth}",
                        fontSize = 10.sp,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

        Box(Modifier.fillMaxWidth().height(rowH * units)) {
            Row(Modifier.fillMaxSize()) {
                // 节次栏
                Column(Modifier.width(GutterWidth)) {
                    (1..units).forEach { unit ->
                        Column(
                            Modifier.height(rowH).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val period = semester.periods.getOrNull(unit - 1)
                            Text(
                                "$unit",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (period != null) {
                                // 起止时间都写上。只写开始时间的话，看一节课还得自己加时长，
                                // 而且"这节课几点下课"恰恰是课表上最常被问的一句。
                                Text(
                                    "${formatClock(period.start)}-${formatClock(period.end)}",
                                    fontSize = if (units > 10) 8.sp else 9.sp,
                                    color = MaterialTheme.colorScheme.outline,
                                    // 必须单行：换行会把这一格撑高，整张表的行高就对不齐了
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
                days.forEachIndexed { columnIndex, day ->
                    val date = monday.plusDays(((week - 1) * 7 + (day - 1)).toLong())
                    val isToday = date == ui.today && week == ui.currentWeek
                    val currentId = ui.now.takeIf { it.toLocalDate() == date }
                        ?.let { engine.current(it)?.course?.id }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(
                                if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                                    .compositeOver(MaterialTheme.colorScheme.surface)
                                else Color.Transparent,
                            ),
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            repeat(units) { index ->
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(rowH)
                                        .border(
                                            width = 0.5.dp,
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                        )
                                        .clickable { onAddAt(day, index + 1) },
                                )
                            }
                        }
                        // 该周能上的课正常上色；非本周的课画灰底；一格多课时优先显示本周的
                        DayCourses(
                            engine = engine,
                            date = date,
                            week = week,
                            rowH = rowH,
                            dark = dark,
                            currentCourseId = currentId,
                            // 关掉「显示非本周的课程」后，别的周才上的课连灰底都不画
                            showOthers = display.showOtherWeeks,
                            onOpen = onOpen,
                            onOpenSlot = onOpenSlot,
                            onQuickActions = onQuickActions,
                        )
                        // 当前时间线：只在今天这一列画
                        if (currentId != null || isToday) {
                            NowLine(semester, ui, date, rowH)
                        }
                    }
                }
            }
            // 上下晚分节线
            listOf(semester.morningCount, semester.morningCount + semester.afternoonCount)
                .filter { it in 1 until units }
                .forEach { boundary ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .offset(y = rowH * boundary)
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                }
        }
        Spacer(Modifier.height(80.dp))
    }
}

@Composable
private fun NowLine(
    semester: com.moning.kebiao.data.model.Semester,
    ui: WeekUi,
    date: LocalDate,
    rowH: androidx.compose.ui.unit.Dp,
) {
    if (ui.now.toLocalDate() != date) return
    val nowMinutes = ui.now.hour * 60 + ui.now.minute
    val index = semester.periods.indexOfFirst { nowMinutes >= it.start && nowMinutes < it.end }
    if (index < 0) return
    val period = semester.periods[index]
    val fraction = (nowMinutes - period.start).toFloat() /
        (period.end - period.start).coerceAtLeast(1)
    Box(
        Modifier
            .fillMaxWidth()
            .offset(y = rowH * (index + fraction))
            .height(1.5.dp)
            .background(MaterialTheme.colorScheme.error),
    )
}

/** 课表格子的圆角：和 [com.moning.kebiao.ui.StepperButton] 的 9dp 保持一致 */
private val CourseBlockShape = RoundedCornerShape(9.dp)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CourseBlock(
    clazz: ScheduledClass,
    rowH: androidx.compose.ui.unit.Dp,
    lanes: Map<Long, Pair<Int, Int>>,
    dark: Boolean,
    highlight: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /**
     * 这周到底上不上这门课。
     * false = 该课不在当前显示的周（单双周不匹配、或周次范围外），用**灰底 + 更淡**表示"其它周才上"。
     */
    appliesThisWeek: Boolean = true,
    /** 同一时间格（同一天 + 同节次范围）里还有别的课，右上角画小箭头提示 */
    hasMoreInCell: Boolean = false,
) {
    val span = max(1, clazz.endUnit - clazz.startUnit + 1)
    val (lane, laneCount) = lanes[clazz.course.id] ?: (0 to 1)
    val palette = colorAt(clazz.course.colorIndex)

    // 灰底：不参与上色的课用中性灰，避免和"正常课"混淆
    // 课表格子必须是"哑光实心"：格子里的课名要一眼看清，所以课程色先压暗再合成到
    // 表面色上（半透明会让课名和格子底撞色）。
    val container = if (appliesThisWeek) {
        palette.copy(alpha = if (dark) 0.42f else 0.26f)
            .compositeOver(MaterialTheme.colorScheme.surface)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.06f else 0.04f)
            .compositeOver(MaterialTheme.colorScheme.surface)
    }
    val borderColor = if (appliesThisWeek) {
        if (highlight) MaterialTheme.colorScheme.error else palette
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val labelColor = when {
        !appliesThisWeek -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
        dark -> palette.copy(alpha = 1f).compositeOver(Color.White.copy(alpha = 0.34f))
        else -> palette
    }

    // ── 块内文字：课名可以先换行，但地点那一行必须留住 ───────────────────────
    // 1) 放得下「课名 + 地点」就画地点，放不下才退回只画课名；
    // 2) 课名能占几行由"剩下的高度"决定（上限 3 行），所以长课名会换行而不是被截断，
    //    而地点永远优先占掉自己那一行（用户要求：名字换行可以，别把地点挤掉）。
    val rowHeightDp = rowH.value.toInt()
    val nameFontSp = GridMetrics.nameFontSp(rowHeightDp)
    val locationFontSp = GridMetrics.locationFontSp(rowHeightDp)
    val contentHeightDp = GridMetrics.contentHeightDp(rowHeightDp, span)
    val showLocation = GridMetrics.showLocation(contentHeightDp, nameFontSp, locationFontSp)
    val nameMaxLines = GridMetrics.nameMaxLines(contentHeightDp, showLocation, nameFontSp, locationFontSp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowH * span - 3.dp)
            .offset(y = rowH * (clazz.startUnit - 1) + 1.5.dp)
            .padding(
                start = (lane * 9).dp,
                end = ((laneCount - 1 - lane).coerceAtLeast(0) * 9).dp,
                top = 0.dp,
                bottom = 0.dp,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(container, CourseBlockShape)
            .border(
                width = if (highlight && appliesThisWeek) 1.8.dp else 0.8.dp,
                color = borderColor,
                shape = CourseBlockShape,
            ),
    ) {
        Column(Modifier.padding(horizontal = 5.dp, vertical = 4.dp)) {
            Text(
                clazz.course.name,
                style = MaterialTheme.typography.labelSmall,
                fontSize = nameFontSp.sp,
                fontWeight = if (highlight && appliesThisWeek) FontWeight.Bold else FontWeight.Medium,
                color = labelColor,
                maxLines = nameMaxLines,
                overflow = TextOverflow.Ellipsis,
                // 右上角留出箭头的位置，避免文字压住箭头
                modifier = if (hasMoreInCell) Modifier.padding(end = 11.dp) else Modifier,
            )
            if (showLocation) {
                Text(
                    clazz.location.ifBlank { formatClock(clazz.startMinutes) },
                    fontSize = locationFontSp.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (appliesThisWeek) 1f else 0.7f,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (hasMoreInCell) Modifier.padding(end = 11.dp) else Modifier,
                )
            }
        }
        if (hasMoreInCell) {
            // 同一个时间格里还有别的课，用右上角小三角提示"这里不止一门"
            Text(
                "▾",
                fontSize = 9.sp,
                color = if (appliesThisWeek) palette else MaterialTheme.colorScheme.outline,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp),
            )
        }
    }
}

/** 同一天的课程按时间冲突分到不同「车道」，避免完全重叠看不到 */
private fun assignLanes(classes: List<ScheduledClass>): Map<Long, Pair<Int, Int>> {
    if (classes.isEmpty()) return emptyMap()
    val laneEnds = ArrayList<Int>()
    val assigned = HashMap<Long, Int>()
    classes.forEach { clazz ->
        val lane = laneEnds.indexOfFirst { it <= clazz.startMinutes }.let {
            if (it >= 0) it else laneEnds.size.also { size -> laneEnds.add(clazz.endMinutes) }
        }
        if (lane < laneEnds.size) laneEnds[lane] = max(laneEnds[lane], clazz.endMinutes)
        assigned[clazz.course.id] = lane
    }
    val total = max(1, laneEnds.size)
    return assigned.mapValues { (_, lane) -> lane to total }
}

// ────────────────────────────────────────────────────────────────────────────
// 「非本周的课」与「一格多课」的支持
// ────────────────────────────────────────────────────────────────────────────

/**
 * 拼出某一天**在当前显示的周**能上的课。
 *
 * 注意与 `engine.classesOn(date)` 的区别：那个只返回该周实际成立的课。
 * 这里返回的是"这一格**可能**出现的课"，用于给不成立的课画灰底。
 */
private fun applicableClasses(
    engine: ScheduleEngine,
    date: LocalDate,
    week: Int,
): List<ScheduledClass> {
    val weekNum = engine.weekOf(date) ?: return emptyList()
    if (!engine.isSchoolDay(date)) return emptyList()
    return engine.allCourses
        .filter { it.dayOfWeek == date.dayOfWeek.value && it.matches(weekNum) }
        .mapNotNull { engine.resolve(it, date, weekNum) }
}

/** 节次范围相同的课算同一个「时间格」（同一天内） */
private fun slotKeyOf(c: ScheduledClass): Pair<Int, Int> = c.startUnit to c.endUnit

/**
 * 打一个「本周不上、但这一刻有排课」的课，用于画灰底。
 *
 * ⚠️ 不能用 `engine.resolve()` 来构造它：`resolve` 内部会校验周次，
 * 周次不匹配直接返回 null，那样灰底与"这格有多门课"的箭头就永远不会出现。
 * 这里只借节次时间，不参与周次判断。
 */
private fun offWeekClass(
    course: com.moning.kebiao.data.model.Course,
    date: LocalDate,
    semester: com.moning.kebiao.data.model.Semester,
): ScheduledClass? {
    val span = semester.timeRange(course.startUnit, course.endUnit) ?: return null
    return ScheduledClass(
        course = course,
        date = date.toString(),
        week = 0,
        dayOfWeek = course.dayOfWeek,
        startUnit = course.startUnit,
        endUnit = course.endUnit,
        startMinutes = span.first.start,
        endMinutes = span.second.end,
    )
}

/**
 * 画出一天里所有课。
 *
 * 规则（对应需求）：
 * - 这一刻该上的课 → 正常上色
 * - 不该上的课（周次/单双周对不上）→ **灰底**
 * - 同一时间格有多门课时：**优先显示该上的那门**，其余压在同一格里并淡出，
 *   右上角小箭头表示"这格不止一门"
 */
@Composable
private fun DayCourses(
    engine: ScheduleEngine,
    date: LocalDate,
    week: Int,
    rowH: androidx.compose.ui.unit.Dp,
    dark: Boolean,
    currentCourseId: Long?,
    /** 是否把"非本周的课"画成灰底占位；关掉后整格只剩本周真正要上的课 */
    showOthers: Boolean,
    onOpen: (ScheduledClass) -> Unit,
    onOpenSlot: (List<ScheduledClass>) -> Unit,
    onQuickActions: (ScheduledClass) -> Unit,
) {
    if (!engine.isSchoolDay(date)) return
    val weekNum = engine.weekOf(date) ?: return
    if (weekNum != week) return

    // 该周能上的课
    val applicable = applicableClasses(engine, date, week)
    val applicableIds = applicable.mapTo(HashSet()) { it.course.id }

    // 当天其余的排课（本周不上）——用 offWeekClass 而不是 resolve，否则会被周次校验挡掉
    val others = if (showOthers) {
        engine.allCourses
            .filter { it.dayOfWeek == date.dayOfWeek.value && it.id !in applicableIds }
            .mapNotNull { offWeekClass(it, date, engine.semester) }
    } else {
        emptyList()
    }

    // 排序两条规则：
    // 1. **不适用的课先画、适用的课后画** —— 同格里若两者节次范围相同（例如某课
    //    「1-12周」和「13周」两条记录共用一个格），后画的那条会盖住前者。
    //    必须让适用的那条在最上层，否则会出现"本周明明有课却显示成灰色"。
    // 2. 适用的课里再按节次、周次排，让更"具体"的排前面。
    val all = (applicable + others)
        .sortedWith(
            compareBy<ScheduledClass> { it.course.id in applicableIds }
                .thenBy { it.startUnit }
                .thenByDescending { it.course.startWeek }
                .thenBy { it.course.name },
        )
    if (all.isEmpty()) return

    // 按时间格归组：点一下要把这格里**所有**课都列出来，而不只是最上面那门
    val bySlot = LinkedHashMap<Pair<Int, Int>, MutableList<ScheduledClass>>()
    all.forEach { c -> bySlot.getOrPut(slotKeyOf(c)) { ArrayList() }.add(c) }

    val lanes = assignLanes(applicable)
    all.forEach { clazz ->
        val applies = clazz.course.id in applicableIds
        val slotCourses = bySlot[slotKeyOf(clazz)].orEmpty()
        CourseBlock(
            clazz = clazz,
            rowH = rowH,
            lanes = lanes,
            dark = dark,
            highlight = currentCourseId == clazz.course.id,
            appliesThisWeek = applies,
            hasMoreInCell = slotCourses.size > 1,
            onClick = {
                // 一格多课时先让用户看到这一格的全部课程
                if (slotCourses.size > 1) onOpenSlot(slotCourses) else onOpen(clazz)
            },
            onLongClick = { onQuickActions(clazz) },
        )
    }
}
