package com.moning.kebiao.ui.settings

import android.app.Application
import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moning.kebiao.data.AppSettings
import com.moning.kebiao.data.Backup
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.notify.ClassDnd
import com.moning.kebiao.notify.CountdownService
import com.moning.kebiao.notify.HyperIslandAdapter
import com.moning.kebiao.notify.PromotedNotifications
import com.moning.kebiao.notify.ReminderHealth
import com.moning.kebiao.notify.ReminderScheduler
import com.moning.kebiao.notify.SchedulerInvalidation
import com.moning.kebiao.notify.SystemAccess
import com.moning.kebiao.schedule.formatClock
import com.moning.kebiao.ui.InfoRow
import com.moning.kebiao.ui.LeadingIcon
import com.moning.kebiao.ui.NavChevron
import com.moning.kebiao.ui.NumericInputRow
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.PermissionRow
import com.moning.kebiao.ui.ROW_DIVIDER_INDENT
import com.moning.kebiao.ui.GroupLine
import com.moning.kebiao.ui.SectionCard
import com.moning.kebiao.ui.SettingsGroup
import com.moning.kebiao.ui.SectionLine
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.Stepper
import com.moning.kebiao.ui.SwitchLine
import com.moning.kebiao.ui.week.GridMetrics
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 设置的一级 / 二级页面。二级页在这一个入口内切换，不额外占导航路由。 */
private enum class Page { ROOT, NOTIFY, COURSE, KEEPALIVE, DATA }

/**
 * 设置页。
 *
 * 一级页只列分类，外加"这个分类现在是什么状况"的一句话摘要；具体开关全部下沉到二级页。
 * 之前所有东西平铺在一屏长列表里：改个课前提醒要翻半天，保活到底还差哪几项也看不出来。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSemesters: () -> Unit,
    onOpenPeriods: () -> Unit,
    onOpenImport: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onOpenHealth: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as Application
    val repository = remember { Repository(app) }
    val scope = rememberCoroutineScope()
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(Page.ROOT) }
    /**
     * 每页一个滚动状态（一级页 / 二级页各自一份）。
     *
     * 用户报的 bug："点进一级之后返回会回到顶上"。它有两个来源，**必须同时治**：
     *
     * 1. **切分支**：一级页与二级页是 `when` 的不同分支，切分支时 Compose 会把
     *    `rememberScrollState()` 那份状态整个丢掉 → 所以状态对象得由父级持有（这个 map）。
     * 2. **离开导航目的地**：从设置进「课表管理 / 课表设置」这类独立页面再返回时，
     *    整个设置页会被销毁重建，普通 `remember` 也留不住 → 所以偏移要另存一份到
     *    [rememberSaveable] 里（`ScrollState(初值)` 恢复滚动位置是官方支持的用法，
     *    NavHost 自己也是这么恢复的）。
     *
     * 两条都只做一半的话，另一半仍然会回到顶部 —— 这是实测出来的（见提交说明）。
     */
    val scrollStates = remember { mutableMapOf<Page, ScrollState>() }
    val scrollOffsets = rememberSaveable(
        saver = Saver<MutableMap<String, Int>, ArrayList<String>>(
            save = { map -> ArrayList(map.map { "${it.key}=${it.value}" }) },
            restore = { list ->
                list.associate { it.substringBefore('=') to it.substringAfter('=').toInt() }.toMutableMap()
            },
        ),
    ) { mutableMapOf() }

    fun scrollOf(p: Page): ScrollState =
        scrollStates.getOrPut(p) { ScrollState(scrollOffsets[p.name] ?: 0) }

    // 当前页滚到哪就记下来，好让"离开导航目的地"那条也能恢复
    LaunchedEffect(page) {
        val state = scrollOf(page)
        snapshotFlow { state.value }.collect { scrollOffsets[page.name] = it }
    }
    var semesterName by remember { mutableStateOf("") }
    var periodSummary by remember { mutableStateOf("") }
    var totalUnits by remember { mutableStateOf(0) }
    /** 当前课表：首页几个基础设置项要直接改它（开学第一天 / 总周数 / 是否含周末） */
    var semester by remember { mutableStateOf<Semester?>(null) }
    var weekText by remember { mutableStateOf("—") }
    var showIslandHelp by remember { mutableStateOf(false) }
    var showIslandMode by remember { mutableStateOf(false) }
    var showHardening by remember { mutableStateOf(false) }
    var health by remember { mutableStateOf<ReminderHealth?>(null) }
    /** 本机是哪家 ROM；null = 标准 Android，没有厂商私有的自启动/省电页面 */
    val vendor = remember(app) { SystemAccess.vendorLabel(app) }

    // 系统返回键先回一级页，不要一下退出整个设置
    BackHandler(enabled = page != Page.ROOT) { page = Page.ROOT }

    LaunchedEffect(Unit) { health = ReminderScheduler.health(app) }

    // 周次校准一改，"当前周数"要跟着变，所以把它也当 key
    LaunchedEffect(settings.weekAdjust) {
        val snapshot = repository.loadSnapshotNow()
        semester = snapshot?.semester
        semesterName = snapshot?.semester?.name.orEmpty()
        totalUnits = snapshot?.semester?.totalUnits ?: 0
        periodSummary = snapshot?.semester?.periods?.let { periods ->
            if (periods.isEmpty()) "未设置" else "${formatClock(periods.first().start)} - ${formatClock(periods.last().end)}"
        } ?: "未设置"
        // 当前周数 = 今天落在第几周（第 1 周从开学那天所在周算起），只读
        weekText = snapshot?.engine?.weekOf(LocalDate.now())?.let { "第 $it 周" } ?: "不在学期内"
    }

    fun patch(action: AppSettings.() -> AppSettings) {
        SettingsStore.update(action)
        SchedulerInvalidation.signal()
        CountdownService.sync(app)
    }

    /** 改当前课表本身（开学日期 / 总周数 / 是否含周末）。作息不在这里改 —— 它是全局的 */
    fun editSemester(transform: (Semester) -> Semester) {
        val current = semester ?: return
        val next = transform(current)
        semester = next
        scope.launch { repository.saveSemester(next) }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val snapshot = repository.loadSnapshotNow()
            if (snapshot == null) {
                Toast.makeText(app, "没有可导出的数据", Toast.LENGTH_SHORT).show()
            } else {
                Backup.write(app, uri, Backup.encode(snapshot))
                    .onSuccess { Toast.makeText(app, "已导出", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(app, "导出失败：${it.message}", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            Backup.read(app, uri)
                .mapCatching { text ->
                    Backup.decode(text).getOrThrow().also { (semester, courses) ->
                        repository.applyImport(semester, courses)
                    }
                }
                .onSuccess { (_, courses) ->
                    Toast.makeText(app, "已导入 ${courses.size} 门课程", Toast.LENGTH_SHORT).show()
                    ReminderScheduler.reschedule(app)
                }
                .onFailure { Toast.makeText(app, "导入失败：${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    val backToRoot = { page = Page.ROOT }

    when (page) {
        // 首页：一级（组标题）与二级（设置项）平铺在一起，靠样式区分；复杂项排在各自组内最后。
        // 规矩写在 docs/设置逻辑方案.md §1.2，别改回去。
        Page.ROOT -> SettingsPage("设置", onBack, scrollOf(Page.ROOT)) {
            SettingsGroup("基础设置") {
                SettingRow(
                    label = "开学第一天",
                    value = semester?.startDate ?: "—",
                    leading = { LeadingIcon(Icons.Filled.Event, colorAt(0)) },
                    trailing = NavChevron,
                    onClick = {
                        val s = semester
                        if (s != null) {
                            val initial = runCatching { LocalDate.parse(s.startDate) }.getOrDefault(LocalDate.now())
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    editSemester { it.copy(startDate = LocalDate.of(year, month + 1, day).toString()) }
                                },
                                initial.year, initial.monthValue - 1, initial.dayOfMonth,
                            ).show()
                        }
                    },
                )
                GroupLine()
                // 只读：放假调休导致对不上时用「周次校准」，所以给个箭头指过去
                SettingRow(
                    label = "当前周数",
                    value = weekText,
                    leading = { LeadingIcon(Icons.Filled.CalendarMonth, colorAt(1)) },
                    trailing = NavChevron,
                    onClick = { page = Page.COURSE },
                )
                GroupLine()
                Stepper(
                    label = "本学期总周数",
                    value = semester?.totalWeeks ?: 20,
                    range = 4..30,
                    onValueChange = { v -> editSemester { it.copy(totalWeeks = v) } },
                    suffix = "周",
                )
                GroupLine()
                SwitchLine(
                    "排课时包含周末",
                    "关掉后周六周日不显示课程",
                    checked = semester?.weekendEnabled == true,
                    leading = { LeadingIcon(Icons.Filled.Weekend, colorAt(4)) },
                    onChange = { on -> editSemester { it.copy(weekendEnabled = on) } },
                )
                GroupLine()
                // ↓ 复杂项：点进去才能改完的，排在组内最后
                SettingRow(
                    label = "课表设置",
                    hint = "节数与时间 · $periodSummary",
                    leading = { LeadingIcon(Icons.Filled.Tune, colorAt(2)) },
                    trailing = NavChevron,
                    onClick = onOpenPeriods,
                )
                GroupLine()
                SettingRow(
                    label = "课表管理",
                    hint = "${semesterName.ifBlank { "未设置学期" }} · 切换 / 新建 / 导入",
                    leading = { LeadingIcon(Icons.Filled.School, colorAt(5)) },
                    trailing = NavChevron,
                    onClick = onOpenSemesters,
                )
            }

            SettingsGroup("通知提醒") {
                SwitchLine(
                    "提醒总开关",
                    "关掉后本节下面的选项都不生效",
                    checked = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.Notifications, colorAt(0)) },
                    onChange = { on -> patch { copy(reminderMasterEnabled = on) } },
                )
                GroupLine()
                SwitchLine(
                    "弹窗提醒",
                    "到点弹一条通知",
                    checked = settings.popupEnabled,
                    enabled = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.Campaign, colorAt(3)) },
                    onChange = { on -> patch { copy(popupEnabled = on) } },
                )
                GroupLine()
                NumericInputRow(
                    label = "课前推送时间",
                    value = settings.leadMinutes,
                    range = 0..120,
                    onValueChange = { v -> patch { copy(leadMinutes = v) } },
                    suffix = "分钟",
                    enabled = settings.popupActive,
                    leading = { LeadingIcon(Icons.Filled.Alarm, colorAt(1)) },
                )
                GroupLine()
                // ↓ 复杂项：点进去才能改完的，排在组内最后
                SettingRow(
                    label = "焦点通知",
                    hint = focusSummary(settings),
                    leading = { LeadingIcon(Icons.Filled.NotificationsActive, colorAt(4)) },
                    trailing = NavChevron,
                    onClick = { page = Page.NOTIFY },
                )
                GroupLine()
                SettingRow(
                    label = "提醒自检",
                    hint = healthSummary(health),
                    value = if (health?.currentlyLost == true) "去修复" else null,
                    valueColor = MaterialTheme.colorScheme.error,
                    leading = { LeadingIcon(Icons.Filled.BugReport, colorAt(2)) },
                    trailing = NavChevron,
                    onClick = onOpenHealth,
                )
            }

            // 免打扰是"上课自动静音"，跟提醒总开关不是一回事：关掉提醒不代表想一直静音
            SettingsGroup("上课免打扰") {
                SwitchLine(
                    "上课自动静音",
                    "上课时段静音、下课自动恢复；需要系统勿扰权限",
                    checked = settings.dndEnabled,
                    leading = { LeadingIcon(Icons.Filled.DoNotDisturbOn, colorAt(5)) },
                    onChange = { on -> patch { copy(dndEnabled = on) } },
                )
            }

            SettingsGroup("后台与保活") {
                SettingRow(
                    label = "保活设置",
                    hint = when (val gaps = keepAliveGaps(app, health)) {
                        0 -> "通知、闹钟、电池、自启动都已放开"
                        else -> "还有 $gaps 项没放开，提醒可能不响"
                    },
                    leading = { LeadingIcon(Icons.Filled.Security, colorAt(1)) },
                    trailing = NavChevron,
                    onClick = { page = Page.KEEPALIVE },
                )
            }

            SettingsGroup("数据与关于") {
                SettingRow(
                    label = "导出 / 导入备份",
                    hint = "版本 ${com.moning.kebiao.BuildConfig.VERSION_NAME}",
                    leading = { LeadingIcon(Icons.Filled.Info, colorAt(3)) },
                    trailing = NavChevron,
                    onClick = { page = Page.DATA },
                )
            }
        }

        Page.NOTIFY -> SettingsPage("焦点通知", backToRoot, scrollOf(Page.NOTIFY)) {
            SettingsGroup("焦点通知") {
                SwitchLine(
                    "课前通知",
                    "上课前推到状态栏 / 锁屏上",
                    checked = settings.focusBeforeEnabled,
                    enabled = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.NotificationsActive, colorAt(0)) },
                    onChange = { on -> patch { copy(focusBeforeEnabled = on) } },
                )
                GroupLine()
                NumericInputRow(
                    label = "课前推送时间",
                    value = settings.countdownLeadMinutes,
                    range = 5..240,
                    onValueChange = { v -> patch { copy(countdownLeadMinutes = v) } },
                    suffix = "分钟",
                    hint = "距上课多少分钟内开始挂着，与弹窗提醒的时间各自独立",
                    enabled = settings.reminderMasterEnabled && settings.focusBeforeEnabled,
                    leading = { LeadingIcon(Icons.Filled.Timer, colorAt(1)) },
                )
                GroupLine()
                SwitchLine(
                    "课中通知",
                    "显示距离下课还有多少时间",
                    checked = settings.focusDuringEnabled,
                    enabled = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.Timer, colorAt(4)) },
                    onChange = { on -> patch { copy(focusDuringEnabled = on) } },
                )
                GroupLine()
                NumericInputRow(
                    label = "课中推送时间",
                    value = settings.classFocusAfterMinutes,
                    range = 0..30,
                    onValueChange = { v -> patch { copy(classFocusAfterMinutes = v) } },
                    suffix = "分钟",
                    hint = "上课后多久把它挂上去（0 = 一上课就显示）",
                    enabled = settings.reminderMasterEnabled && settings.focusDuringEnabled,
                    leading = { LeadingIcon(Icons.Filled.Alarm, colorAt(2)) },
                )
                GroupLine()
                SettingRow(
                    label = "焦点通知",
                    hint = "调用系统的焦点通知：在状态栏 / 锁屏上直接显示「下一节课」或「正在上课」",
                    leading = { LeadingIcon(Icons.Filled.Info, colorAt(3)) },
                )
                GroupLine()
                SettingRow(
                    label = "系统支持",
                    hint = "部分系统 / 机型不支持焦点通知，届时会退化成普通通知",
                    leading = { LeadingIcon(Icons.Filled.Info, colorAt(5)) },
                )
            }

            SettingsGroup("下课后") {
                SwitchLine(
                    "下课后播报下一节",
                    "下课瞬间弹窗提示今日剩下的课；最后一节则提示今日课程结束",
                    checked = settings.notifyAfterClass,
                    enabled = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.Campaign, colorAt(3)) },
                    onChange = { on -> patch { copy(notifyAfterClass = on) } },
                )
                GroupLine()
                SwitchLine(
                    "提醒震动",
                    checked = settings.vibrate,
                    enabled = settings.reminderMasterEnabled,
                    leading = { LeadingIcon(Icons.Filled.Vibration, colorAt(5)) },
                    onChange = { on -> patch { copy(vibrate = on) } },
                )
            }

            SettingsGroup("实现细节") {
                if (PromotedNotifications.isAvailable(app)) {
                    // 已经拿到了：这行只是告诉用户"能用"，点它没有任何事会发生，
                    // 所以用只读状态行，不给箭头 —— 免得用户以为点进去还有设置。
                    InfoRow(
                        label = "实时通知（超级岛）",
                        value = "已开启",
                        leading = { LeadingIcon(Icons.Filled.NotificationsActive, colorAt(1)) },
                    )
                } else {
                    SettingRow(
                        label = "实时通知（超级岛）",
                        hint = "当前系统未开放实时通知，正降级为普通常驻通知",
                        leading = { LeadingIcon(Icons.Filled.NotificationsActive, colorAt(2)) },
                        value = "去开启",
                        valueColor = MaterialTheme.colorScheme.tertiary,
                        trailing = NavChevron,
                        onClick = { PromotedNotifications.openSettings(app) },
                    )
                }
                GroupLine()
                SettingRow(
                    label = "超级岛渲染方式",
                    hint = "关闭 / 原生 AOSP / HyperIsland / 自带悬浮岛，四选一互斥；后两种都不再发原生岛，避免抢显示",
                    value = when (settings.islandMode) {
                        "off" -> "关闭"
                        "hyperisland" -> "HyperIsland"
                        "overlay" -> "自带悬浮岛"
                        else -> "原生 AOSP"
                    },
                    leading = { LeadingIcon(Icons.Filled.Notifications, colorAt(4)) },
                    trailing = NavChevron,
                    onClick = { showIslandMode = true },
                )
                GroupLine()
                SettingRow(
                    label = "超级岛说明",
                    hint = "授权与降级逻辑是怎么定的",
                    leading = { LeadingIcon(Icons.Filled.Info, colorAt(0)) },
                    trailing = NavChevron,
                    onClick = { showIslandHelp = true },
                )
            }

            DndSection()
        }

        Page.COURSE -> SettingsPage("课程与学期", backToRoot, scrollOf(Page.COURSE)) {
            SectionCard("学期与作息") {
                SettingRow(
                    label = "当前学期",
                    hint = semesterName.ifBlank { "未设置" } + " · 周末是否排课也在这里改",
                    leading = { LeadingIcon(Icons.Filled.School) },
                    trailing = NavChevron,
                    onClick = onOpenSemesters,
                )
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "课表设置",
                    hint = "所有课表共用 · $periodSummary",
                    leading = { LeadingIcon(Icons.Filled.Alarm) },
                    trailing = NavChevron,
                    onClick = onOpenPeriods,
                )
                SectionLine(ROW_DIVIDER_INDENT)
                Stepper(
                    label = "周次校准",
                    value = settings.weekAdjust,
                    range = -10..10,
                    onValueChange = { v -> patch { copy(weekAdjust = v) } },
                    suffix = "周",
                    hint = "放假调休导致周次对不上时，用这个把整张表平移",
                    leading = { LeadingIcon(Icons.Filled.Tune) },
                )
            }

            SectionCard(
                "从教务系统导入",
                "导入学校导出的 .xls 课表；每所学校的格式由「模板」描述，可自建与分享",
            ) {
                SettingRow(
                    label = "导入课表文件",
                    hint = "选择教务导出的课表，可解析后预览再入库",
                    leading = { LeadingIcon(Icons.Filled.FileDownload) },
                    trailing = NavChevron,
                    onClick = onOpenImport,
                )
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "导入模板",
                    hint = "查看/导入学校模板，自建模板可导出分享",
                    leading = { LeadingIcon(Icons.AutoMirrored.Filled.Article) },
                    trailing = NavChevron,
                    onClick = onOpenTemplates,
                )
            }
        }

        Page.KEEPALIVE -> SettingsPage("后台与保活", backToRoot, scrollOf(Page.KEEPALIVE)) {
            // 分成"标准 Android"和"厂商私有"两张卡：前者在 Pixel / 三星 / OV 上都成立，
            // 后者是各家自己加的关卡，入口名还会随 ROM 版本变，混在一起列会让人以为
            // 全放开就够了 —— 实际上澎湃那一关 AOSP 的电池优化根本管不到。
            // 每一行都读系统真实授权状态：已经放开的用只读状态行（没有箭头、点不动），
            // 还差一步的才给箭头 + 高亮提示 —— 把"能点的"和"只是看一眼的"分开。
            SectionCard(
                "系统通用",
                "这几项是 Android 标准能力，任何厂商都一样",
            ) {
                SettingRow(
                    label = "提醒自检",
                    hint = healthSummary(health),
                    leading = { LeadingIcon(Icons.Filled.BugReport) },
                    value = if (health?.currentlyLost == true) "去修复" else null,
                    valueColor = MaterialTheme.colorScheme.error,
                    trailing = NavChevron,
                    onClick = onOpenHealth,
                )
                SectionLine(ROW_DIVIDER_INDENT)
                PermissionRow(
                    label = "通知权限",
                    granted = SystemAccess.hasNotificationPermission(app),
                    grantedText = "已授权",
                    deniedHint = "未授权，收不到任何提醒",
                    icon = Icons.Filled.Notifications,
                    onClick = { SystemAccess.openNotificationSettings(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                PermissionRow(
                    label = "精确闹钟",
                    granted = SystemAccess.exactAlarmsAllowed(app),
                    grantedText = "已允许",
                    deniedHint = "未允许，提醒可能延迟",
                    icon = Icons.Filled.Alarm,
                    onClick = { SystemAccess.openExactAlarmSettings(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                PermissionRow(
                    label = "忽略电池优化",
                    granted = SystemAccess.batteryIgnored(app),
                    grantedText = "已忽略",
                    deniedHint = "未忽略，后台可能被冻结",
                    icon = Icons.Filled.BatteryChargingFull,
                    onClick = { SystemAccess.requestIgnoreBattery(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "root 加固命令",
                    hint = "展开可复制的 adb 命令",
                    leading = { LeadingIcon(Icons.Filled.Security) },
                    trailing = NavChevron,
                    onClick = { showHardening = true },
                )
            }

            SectionCard(
                vendor?.let { "厂商私有 · $it" } ?: "厂商私有",
                vendor?.let {
                    "已识别为 $it。这一层管的是「省电策略 / 后台限制」，上面的「忽略电池优化」管不到它"
                } ?: "没认出厂商，或该 ROM 的入口名没收录 —— 只能自己进系统设置找",
            ) {
                SettingRow(
                    label = "自启动管理",
                    hint = "必须允许自启动 + 后台运行，否则一键清理会把闹钟一起删掉",
                    leading = { LeadingIcon(Icons.Filled.PhoneAndroid, MaterialTheme.colorScheme.tertiary) },
                    trailing = NavChevron,
                    onClick = { SystemAccess.openAutostart(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "省电策略 / 后台限制",
                    hint = "先试厂商自己的后台管理页，认不出来就打开系统「电池优化」列表 —— " +
                        "两处都是给本应用设「无限制 / 不优化」的地方",
                    leading = { LeadingIcon(Icons.Filled.BatteryChargingFull, MaterialTheme.colorScheme.tertiary) },
                    trailing = NavChevron,
                    onClick = { SystemAccess.openVendorBattery(app) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                // 这行没有任何可跳转的页面，只能靠用户自己在最近任务里下拉上锁 ——
                // 所以它是说明、不是按钮：没有箭头，点了也不会有反应。
                SettingRow(
                    label = "锁定最近任务",
                    hint = "在最近任务里下拉给本应用上锁，防止一键清理连它一起清 —— 各家都没有可供跳转的页面",
                    leading = { LeadingIcon(Icons.Filled.Security, MaterialTheme.colorScheme.outline) },
                )
            }
        }

        Page.DATA -> SettingsPage("数据与关于", backToRoot, scrollOf(Page.DATA)) {
            SectionCard("备份") {
                SettingRow(
                    label = "导出课表",
                    hint = "生成 JSON 文件，换机时导入",
                    leading = { LeadingIcon(Icons.Filled.Backup) },
                    trailing = NavChevron,
                    onClick = { exportLauncher.launch(Backup.fileName()) },
                )
                SectionLine(ROW_DIVIDER_INDENT)
                SettingRow(
                    label = "导入课表（备份）",
                    hint = "会覆盖当前学期的课程与作息",
                    leading = { LeadingIcon(Icons.Filled.FileDownload) },
                    trailing = NavChevron,
                    onClick = {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                )
            }
            SectionCard("关于") {
                InfoRow(label = "版本", value = com.moning.kebiao.BuildConfig.VERSION_NAME)
                SectionLine()
                SettingRow(
                    label = "提醒实现",
                    hint = "精确闹钟 + 15 分钟看门狗自愈；改课表后会自动重排",
                )
            }
        }
    }

    if (showIslandMode) {
        val hiInstalled = HyperIslandAdapter.installed(app)
        AlertDialog(
            onDismissRequest = { showIslandMode = false },
            title = { Text("超级岛渲染方式") },
            text = {
                Column {
                    Text(
                        "四选一，互斥。除「原生 AOSP」外都不会再发系统原生岛，避免两者抢显示。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { patch { copy(islandMode = "off") }; showIslandMode = false }) {
                        Text(if (settings.islandMode == "off") "● 关闭（普通通知）" else "○ 关闭（普通通知）")
                    }
                    TextButton(onClick = { patch { copy(islandMode = "native") }; showIslandMode = false }) {
                        Text(if (settings.islandMode == "native") "● 原生 AOSP（实时通知）" else "○ 原生 AOSP（实时通知）")
                    }
                    if (hiInstalled) {
                        TextButton(onClick = { patch { copy(islandMode = "hyperisland") }; showIslandMode = false }) {
                            Text(if (settings.islandMode == "hyperisland") "● HyperIsland（左状态 / 右倒计时）" else "○ HyperIsland（左状态 / 右倒计时）")
                        }
                    }
                    TextButton(onClick = {
                        patch { copy(islandMode = "overlay") }
                        showIslandMode = false
                        // 没授权「显示在其他应用上层」就先把用户送到授权页，回来倒计时会自己挂上去
                        if (!android.provider.Settings.canDrawOverlays(app)) {
                            runCatching {
                                app.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:${app.packageName}"),
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    }) {
                        Text(
                            if (settings.islandMode == "overlay") "● 自带悬浮岛（本应用自己画）"
                            else "○ 自带悬浮岛（本应用自己画，需悬浮窗权限）",
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showIslandMode = false }) { Text("取消") } },
        )
    }

    if (showIslandHelp) {
        AlertDialog(
            onDismissRequest = { showIslandHelp = false },
            title = { Text("关于超级岛") },
            text = {
                Text(
                    "本应用已按小米「焦点通知 / 超级岛」协议在通知 extras 中写入 miui.focus.param，" +
                        "并在每分钟刷新时递增 sequence、下课时发送 cancel。\n\n" +
                        "小米按包名+签名做白名单校验：未申请到授权时，系统会把它当普通常驻通知展示，" +
                        "倒计时内容依旧可见，只是不会在挖孔处成岛。\n\n" +
                        "拿到授权后（小米开发者平台 → 特色能力 → 焦点通知，需要应用包名与签名指纹，" +
                        "通常还要求服务端推送通道），无需改动倒计时逻辑即可成岛。\n\n" +
                        "选「自带悬浮岛」时改由本应用自己用悬浮窗绘制（需授予「显示在其他应用上层」权限）：" +
                        "布局完全由本应用决定，不依赖 LSPosed 或 HyperIsland；代价是它画在状态栏那一带，" +
                        "锁屏、下拉通知栏时会被系统盖住。",
                )
            },
            confirmButton = { TextButton(onClick = { showIslandHelp = false }) { Text("知道了") } },
        )
    }

    if (showHardening) {
        AlertDialog(
            onDismissRequest = { showHardening = false },
            title = { Text("root 加固命令") },
            text = {
                Column {
                    SystemAccess.hardeningCommands().forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHardening = false }) { Text("关闭") } },
        )
    }
}

/** 设置页统一外壳：标题栏 + 可滚动卡片列。一级、二级页共用。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    /** 由 [SettingsScreen] 按页持有：切页与离开导航目的地都要靠它留住位置 */
    scroll: ScrollState,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
                topBar = { PageTopBar(title, onBack) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(bottom = 28.dp),
            content = content,
        )
    }
}

/** 焦点通知那一行的摘要：开没开、什么时候推 */
private fun focusSummary(settings: AppSettings): String = when {
    !settings.reminderMasterEnabled -> "提醒总开关关着"
    settings.focusBeforeEnabled && settings.focusDuringEnabled ->
        "课前提前 ${settings.countdownLeadMinutes} 分钟 · 课中显示距下课"
    settings.focusBeforeEnabled -> "只推课前（提前 ${settings.countdownLeadMinutes} 分钟）"
    settings.focusDuringEnabled -> "只推课中（显示距下课）"
    else -> "课前与课中都没开"
}

private fun AppSettings.notifySummary(): String = buildString {
    append(if (leadMinutes > 0) "课前 $leadMinutes 分钟提醒" else "不提前提醒")
    if (countdownEnabled) append(" · 倒计时开")
    if (dndEnabled) append(" · 上课免打扰开")
}

/** 保活里还差几项；0 = 都已放开 */
private fun keepAliveGaps(app: Application, health: ReminderHealth?): Int {
    var gaps = 0
    if (!SystemAccess.hasNotificationPermission(app)) gaps++
    if (!SystemAccess.exactAlarmsAllowed(app)) gaps++
    if (!SystemAccess.batteryIgnored(app)) gaps++
    if (health?.currentlyLost == true) gaps++
    return gaps
}

private fun healthSummary(health: ReminderHealth?): String = when {
    health == null -> "正在检测…"
    health.currentlyLost -> "排期该响却没响（可能刚被一键清理）· 点我重建"
    // 丢过一次就一直说着（排期会被重建，"此刻还在丢"这个条件很快就变回正常，
    // 于是用户什么都看不到 —— 真机上就是这样漏报的，见 ReminderHealth.lastLossDetail 的注释）
    health.wasLost && health.lastLossDetail.isNotBlank() ->
        "上次丢过 ${health.lastLossCount} 个提醒：${health.lastLossDetail} · 点我重建"
    health.wasLost -> "上次丢过 ${health.lastLossCount} 个提醒 · 点我重建"
    health.hasPlan -> "${health.plannedCount} 个待提醒 · 下一次 ${formatReminderTime(health.nextAtMillis)}"
    else -> "还没有排期"
}

/**
 * 上课免打扰设置区。
 *
 * 状态是**从系统实时读**的（不是我们自己的记号），因为用户可能随时在下拉栏或系统设置里
 * 手动改勿扰状态，只有读真实值才不会骗人。
 *
 * 版式按"能不能点"分成三类，和系统设置一致：
 * - 唯一的开关（[SwitchLine]）
 * - 只读状态行（[InfoRow]，没有箭头、点不动）
 * - 明确写了"刷新"的可点行 + 纯说明块
 * 以前把一长句 `DndStatus.describe()` 塞在 hint 里、还把整行做成"点按刷新"，
 * 结果既读不清又像是能改设置。
 */
@Composable
private fun DndSection() {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    var tick by remember { mutableStateOf(0) }
    val status = remember(tick, settings.dndEnabled) {
        DndStatus(
            supported = ClassDnd.supported,
            hasAccess = ClassDnd.hasAccess(app),
            filter = ClassDnd.currentFilter(app),
            ruleActive = ClassDnd.isRuleActive(app),
            desired = ClassDnd.storedDesired(app),
        )
    }

    SectionCard(
        "上课免打扰",
        "上课时段自动静音、下课自动恢复。需要你在系统里授予「勿扰权限」",
    ) {
        SwitchLine(
            label = "上课期间自动免打扰",
            hint = if (!status.supported) {
                "需要 Android 10 及以上，当前系统不支持"
            } else {
                "课间不会反复开关；午休、晚饭时段会自动退出"
            },
            checked = settings.dndEnabled,
            enabled = status.supported,
            leading = { LeadingIcon(Icons.Filled.DoNotDisturbOn) },
            onChange = { on ->
                SettingsStore.update { it.copy(dndEnabled = on) }
                SchedulerInvalidation.signal()
                tick++
            },
        )

        // 权限：已授予就是只读一行，没授予才是要去处理的按钮
        SectionLine(ROW_DIVIDER_INDENT)
        PermissionRow(
            label = "勿扰权限",
            granted = status.hasAccess,
            grantedText = "已授权",
            deniedHint = "未授权 —— 开着也不会生效",
            icon = Icons.Filled.Security,
            onClick = { ClassDnd.openAccessSettings(app); tick++ },
        )

        // 下面三行纯粹是"现在到底怎么样了"的回读，一律做成只读状态行
        if (status.supported && status.hasAccess) {
            SectionLine(ROW_DIVIDER_INDENT)
            InfoRow(
                label = "系统勿扰",
                value = ClassDnd.filterLabel(status.filter),
                leading = { LeadingIcon(Icons.Filled.Notifications, MaterialTheme.colorScheme.secondary) },
            )
            SectionLine(ROW_DIVIDER_INDENT)
            InfoRow(
                label = "本课规则",
                value = when (status.ruleActive) {
                    true -> "生效中"
                    false -> "未激活"
                    null -> "未建立"
                },
                leading = { LeadingIcon(Icons.Filled.Timer, MaterialTheme.colorScheme.secondary) },
            )
            SectionLine(ROW_DIVIDER_INDENT)
            InfoRow(
                label = "本课意图",
                value = if (status.desired) "上课中" else "已下课",
                leading = { LeadingIcon(Icons.Filled.School, MaterialTheme.colorScheme.secondary) },
            )
        }

        SectionLine(ROW_DIVIDER_INDENT)
        SettingRow(
            label = "刷新状态",
            hint = "重新从系统读一遍上面的值",
            leading = { LeadingIcon(Icons.Filled.Refresh) },
            trailing = NavChevron,
            onClick = { tick++ },
        )

        if (settings.dndEnabled) {
            // 这行是诊断日志，不是状态值 —— 它很长、也不能点，所以当说明块排（灰标题 + 正文）
            SectionLine()
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    "上一次判断",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    ClassDnd.lastTrace(app) ?: "还没有判断过",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SectionLine()
        // 解释性文字，也不可点
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                "免打扰期间仍会响",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "闹钟类提示音保留，所以本 App 的「课前提醒」照常出声；其他通知、来电、短信全部静音",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class DndStatus(
    val supported: Boolean,
    val hasAccess: Boolean,
    val filter: Int?,
    val ruleActive: Boolean?,
    val desired: Boolean,
)
