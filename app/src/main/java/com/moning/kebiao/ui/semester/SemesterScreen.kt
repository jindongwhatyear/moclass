package com.moning.kebiao.ui.semester

import android.app.Application
import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moning.kebiao.data.Backup
import com.moning.kebiao.data.Repository
import com.moning.kebiao.data.SemesterFlags
import com.moning.kebiao.data.SettingsStore
import com.moning.kebiao.data.Snapshot
import com.moning.kebiao.data.defaultSemester
import com.moning.kebiao.data.model.Semester
import com.moning.kebiao.data.model.colorAt
import com.moning.kebiao.ui.GroupLine
import com.moning.kebiao.ui.LeadingIcon
import com.moning.kebiao.ui.NavChevron
import com.moning.kebiao.ui.PageTopBar
import com.moning.kebiao.ui.SettingRow
import com.moning.kebiao.ui.SettingsGroup
import com.moning.kebiao.ui.SwitchLine
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 课表管理（原来的「学期管理」）。
 *
 * 这里的核心承诺：**切换课表只换课程与开学日期，节数 / 上下课时间 / 时长一动不动**
 * —— 作息从 v1.9.0 起是全局的（见 `docs/设置与作息.md`），所以这份页面根本没有改作息的能力。
 *
 * 版式按 `docs/设置逻辑方案.md` §3.4：一张课表一行，点进去是该课表的操作面板；
 * 非本周显示、导入、新建各自一组。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SemesterScreen(
    onBack: () -> Unit,
    onOpenPeriods: () -> Unit,
    onOpenImport: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val repository = remember { Repository(app) }
    val scope = rememberCoroutineScope()
    val items by repository.semesterItems.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<Semester?>(null) }
    var pendingNew by remember { mutableStateOf<Semester?>(null) }
    var actionsFor by remember { mutableStateOf<Semester?>(null) }
    var pendingExport by remember { mutableStateOf<Semester?>(null) }
    var pendingDelete by remember { mutableStateOf<Semester?>(null) }
    /** 每张课表的课程数，副标题上要显示 */
    var counts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }

    LaunchedEffect(items.map { it.first.id }) {
        counts = items.associate { (s, _) -> s.id to repository.coursesOf(s.id).size }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val target = pendingExport
        pendingExport = null
        uri ?: return@rememberLauncherForActivityResult
        if (target == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val courses = repository.coursesOf(target.id)
                Backup.write(app, uri, Backup.encode(Snapshot(target, courses)))
            }.onSuccess {
                Toast.makeText(app, "已导出「${target.name}」", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(app, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            PageTopBar("课表管理", onBack) {
                IconButton(onClick = { pendingNew = defaultSemester(name = "新学期").copy(id = 0) }) {
                    Icon(Icons.Default.Add, contentDescription = "新建课表")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SettingsGroup("已保存的课表") {
                if (items.isEmpty()) {
                    SettingRow("还没有课表", "点右上角 + 新建一份空白课表")
                } else {
                    items.forEachIndexed { index, (semester, flags) ->
                        val count = counts[semester.id]
                        SettingRow(
                            label = semester.name.ifBlank { "未命名课表" },
                            hint = "${semester.startDate} 起 · 共 ${semester.totalWeeks} 周 · " +
                                (if (count != null) "$count 门课" else "…") +
                                (if (flags.active) " · 当前使用中" else if (flags.archived) " · 已归档" else ""),
                            leading = {
                                LeadingIcon(
                                    Icons.Filled.School,
                                    if (flags.active) colorAt(index) else MaterialTheme.colorScheme.outline,
                                )
                            },
                            trailing = NavChevron,
                            onClick = { actionsFor = semester },
                        )
                        if (index != items.lastIndex) GroupLine()
                    }
                }
            }

            SettingsGroup("显示") {
                SwitchLine(
                    "显示非本周的课程",
                    "关掉后，别的周才上的课不再画成灰底占位",
                    checked = settings.showOtherWeeks,
                    leading = {
                        LeadingIcon(
                            if (settings.showOtherWeeks) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            colorAt(3),
                        )
                    },
                    onChange = { on -> SettingsStore.update { it.copy(showOtherWeeks = on) } },
                )
            }

            SettingsGroup("导入") {
                SettingRow(
                    label = "导入课表",
                    hint = "选择教务导出的文件；没模板会先提示去建模板",
                    leading = { LeadingIcon(Icons.Filled.FileDownload, colorAt(0)) },
                    trailing = NavChevron,
                    onClick = onOpenImport,
                )
                GroupLine()
                SettingRow(
                    label = "模板管理",
                    hint = "模板在这里统一管：导入、导出、说明与给 AI 的说明",
                    leading = { LeadingIcon(Icons.AutoMirrored.Filled.Article, colorAt(1)) },
                    trailing = NavChevron,
                    onClick = onOpenTemplates,
                )
            }

            SettingsGroup("新建") {
                SettingRow(
                    label = "新建一份空白课表",
                    hint = "节数与上下课时间沿用全局作息，不会新建一套",
                    leading = { LeadingIcon(Icons.Filled.Add, colorAt(4)) },
                    trailing = NavChevron,
                    onClick = { pendingNew = defaultSemester(name = "新学期").copy(id = 0) },
                )
            }
        }
    }

    // ── 某张课表的操作面板
    actionsFor?.let { semester ->
        val flags = items.firstOrNull { it.first.id == semester.id }?.second
        AlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(semester.name.ifBlank { "未命名课表" }) },
            confirmButton = { TextButton(onClick = { actionsFor = null }) { Text("关闭") } },
            text = {
                Column {
                    SettingRow(
                        label = "编辑",
                        hint = "名称、开学日期、总周数、是否含周末",
                        leading = { LeadingIcon(Icons.Filled.DriveFileRenameOutline, colorAt(2)) },
                        trailing = NavChevron,
                        onClick = { actionsFor = null; editing = semester },
                    )
                    GroupLine()
                    if (flags?.active != true) {
                        SettingRow(
                            label = "设为当前课表",
                            hint = "只换课程与开学日期，作息一动不动",
                            leading = { LeadingIcon(Icons.Filled.SwapHoriz, colorAt(0)) },
                            trailing = NavChevron,
                            onClick = {
                                actionsFor = null
                                scope.launch { repository.setActiveSemester(semester.id) }
                            },
                        )
                        GroupLine()
                    }
                    SettingRow(
                        label = if (flags?.archived == true) "取消归档" else "归档",
                        hint = "归档后不参与自动识别与提醒",
                        leading = { LeadingIcon(Icons.Filled.Inventory2, colorAt(5)) },
                        trailing = NavChevron,
                        onClick = {
                            actionsFor = null
                            scope.launch { repository.setArchived(semester.id, flags?.archived != true) }
                        },
                    )
                    GroupLine()
                    SettingRow(
                        label = "导出这张课表的 JSON",
                        hint = "课程 + 开学日期，可以再导回来",
                        leading = { LeadingIcon(Icons.Filled.FileUpload, colorAt(1)) },
                        trailing = NavChevron,
                        onClick = {
                            actionsFor = null
                            pendingExport = semester
                            exportLauncher.launch("课表-${semester.name.ifBlank { "未命名" }}.json")
                        },
                    )
                    GroupLine()
                    SettingRow(
                        label = "删除",
                        hint = "连同这份课表的课程一起删掉，且不可恢复",
                        leading = { LeadingIcon(Icons.Filled.Delete, MaterialTheme.colorScheme.error) },
                        trailing = NavChevron,
                        onClick = { actionsFor = null; pendingDelete = semester },
                    )
                }
            },
        )
    }

    // ── 删除二次确认
    pendingDelete?.let { semester ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除「${semester.name.ifBlank { "未命名课表" }}」？") },
            text = { Text("删除后这份课表的课程会一起删掉，且不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    val id = semester.id
                    pendingDelete = null
                    scope.launch { repository.deleteSemester(id) }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    // ── 新建 / 编辑
    val target = editing ?: pendingNew
    if (target != null) {
        SemesterDialog(
            semester = target,
            onDismiss = { editing = null; pendingNew = null },
            onOpenPeriods = { onOpenPeriods() },
            onSave = { saved ->
                val isNew = pendingNew != null
                scope.launch {
                    val id = repository.saveSemester(saved)
                    // 新建的第一份课表自动设为当前，否则用户要在"空课表"上再点一次
                    if (isNew && items.none { it.first.id == id } && repository.activeSemester() == null) {
                        repository.setActiveSemester(id)
                    }
                }
                editing = null
                pendingNew = null
            },
        )
    }
}

@Composable
private fun SemesterDialog(
    semester: Semester,
    onDismiss: () -> Unit,
    onOpenPeriods: () -> Unit,
    onSave: (Semester) -> Unit,
) {
    val context = LocalContext.current
    var draft by remember(semester) { mutableStateOf(semester) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (semester.id == 0L) "新建课表" else "编辑课表") },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { v -> draft = draft.copy(name = v) },
                    label = { Text("课表名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SettingRow(
                    "开学第一天",
                    draft.startDate,
                    onClick = {
                        val initial = runCatching { LocalDate.parse(draft.startDate) }.getOrDefault(LocalDate.now())
                        DatePickerDialog(
                            context,
                            { _, year, month, day ->
                                draft = draft.copy(startDate = LocalDate.of(year, month + 1, day).toString())
                            },
                            initial.year, initial.monthValue - 1, initial.dayOfMonth,
                        ).show()
                    },
                )
                Text(
                    "开学那天所在周的周一即第 1 周",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                com.moning.kebiao.ui.Stepper("总周数", draft.totalWeeks, 1..30, { v -> draft = draft.copy(totalWeeks = v) }, "周")
                com.moning.kebiao.ui.SectionLine()
                com.moning.kebiao.ui.SwitchLine("周末也有课", checked = draft.weekendEnabled) { on ->
                    draft = draft.copy(weekendEnabled = on)
                }
                com.moning.kebiao.ui.SectionLine()
                // 节数 / 每节课时间从 v1.9.0 起是**全局**设置（切课表不动它），主体在「课表设置」里，
                // 这里只留一个入口，并说明它为什么不跟着这份课表走。
                SettingRow(
                    "节数与上下课时间",
                    "所有课表共用 · 在「课表设置」里改",
                    onClick = onOpenPeriods,
                )
            }
        },
    )
}
